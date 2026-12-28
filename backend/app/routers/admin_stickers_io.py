"""
管理端贴纸包 ZIP 导出（含票据原生下载）、流式导入预览、取消与确认落库接口。
"""

import asyncio
import uuid
from typing import Optional
from fastapi import APIRouter, Depends, HTTPException, UploadFile, status
from fastapi.responses import FileResponse
from sqlalchemy.orm import Session
from starlette.background import BackgroundTask

from ..auth import get_current_admin
from ..database import get_db
from ..models import StickerSeries, User
from ..schemas import (
    ExportPrepareResponse,
    StickerExportPayload,
    StickerImportCancelRequest,
    StickerImportConfirmRequest,
)
from ..services.admin_asset_query import resolve_export_series_ids
from ..services.asset_io_config import get_import_limit_bytes
from ..services.export_ticket_store import (
    allocate_export_zip_path,
    get_exports_temp_dir,
    register_export_ticket,
    remove_export_ticket_files,
)
from ..services.pack_io_utils import stream_upload_file_to_temp
from ..services.stickers import import_export as stickers_ie

router = APIRouter(prefix="/api/stickers", tags=["Stickers IO"])


def _resolve_sticker_ids(db: Session, series_ids: Optional[str], payload: Optional[StickerExportPayload]):
    explicit_ids = None
    if payload and payload.series_ids:
        explicit_ids = payload.series_ids
    elif series_ids:
        explicit_ids = [int(x.strip()) for x in series_ids.split(",") if x.strip()]
    col_ids = payload.collection_ids if (payload and payload.collection_ids) else None
    return resolve_export_series_ids(db, StickerSeries, explicit_ids, col_ids)


@router.get("/export")
@router.get("/admin/export")
@router.post("/export")
@router.post("/admin/export")
def export_stickers(
    series_ids: Optional[str] = None,
    payload: Optional[StickerExportPayload] = None,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """兼容旧版直传下载：经临时磁盘 ZIP 打包并通过 FileResponse 下发后自动清理。"""
    tmp_zip = get_exports_temp_dir() / f".direct_stickers_{uuid.uuid4().hex}.zip"
    try:
        ids = _resolve_sticker_ids(db, series_ids, payload)
        meta = stickers_ie.export_sticker_series_zip_to_path(db, ids, tmp_zip, check_limit=True)
        return FileResponse(
            path=str(tmp_zip),
            media_type="application/zip",
            filename=meta["filename"],
            headers={"Cache-Control": "no-store"},
            background=BackgroundTask(lambda p=tmp_zip: p.unlink(missing_ok=True)),
        )
    except ValueError as e:
        tmp_zip.unlink(missing_ok=True)
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))
    except Exception:
        tmp_zip.unlink(missing_ok=True)
        raise


@router.post("/admin/export/prepare", response_model=ExportPrepareResponse)
@router.post("/export/prepare", response_model=ExportPrepareResponse)
def prepare_export_stickers(
    payload: Optional[StickerExportPayload] = None,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """大包贴纸导出：落盘 ZIP 并签发短时下载票据供浏览器原生流式下载。"""
    ticket, zip_path = allocate_export_zip_path()
    try:
        ids = _resolve_sticker_ids(db, None, payload)
        meta = stickers_ie.export_sticker_series_zip_to_path(db, ids, zip_path, check_limit=True)
        return register_export_ticket(
            ticket=ticket,
            zip_path=zip_path,
            filename=meta["filename"],
            pack_mode=meta["pack_mode"],
            estimated_bytes=meta["estimated_bytes"],
            owner_user_id=current_user.id,
        )
    except ValueError as e:
        remove_export_ticket_files(ticket, zip_path)
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))
    except Exception as exc:
        remove_export_ticket_files(ticket, zip_path)
        raise HTTPException(status_code=status.HTTP_500_INTERNAL_SERVER_ERROR, detail=f"打包贴纸失败: {exc}")


@router.post("/import/preview")
@router.post("/admin/import/preview")
async def preview_import_stickers(
    file: UploadFile,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """流式接收贴纸包或主题综合包并安全解压预检（仅限管理员）。"""
    tmp_zip = None
    file_closed = False
    try:
        max_bytes = get_import_limit_bytes(db, "sticker")
        tmp_zip, _ = await stream_upload_file_to_temp(
            upload_file=file,
            temp_dir=stickers_ie.TEMP_IMPORT_DIR,
            max_size_bytes=max_bytes,
            label="贴纸包",
        )
        # 落盘完毕立刻释放 multipart spool 临时文件，并将解压与缩略图解析移出事件循环
        await file.close()
        file_closed = True
        return await asyncio.to_thread(stickers_ie.preview_import_zip_from_file, tmp_zip, db)
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))
    finally:
        if tmp_zip is not None:
            tmp_zip.unlink(missing_ok=True)
        if not file_closed:
            await file.close()


@router.post("/import/cancel")
@router.post("/admin/import/cancel")
def cancel_import_stickers(
    payload: StickerImportCancelRequest,
    current_user: User = Depends(get_current_admin),
):
    """取消贴纸包导入并清理临时解压目录（仅限管理员）。"""
    stickers_ie.cancel_import_temp(payload.temp_token)
    return {"status": "success", "message": "临时导入数据已清理"}


@router.post("/import/confirm")
@router.post("/admin/import/confirm")
def confirm_import_stickers(
    payload: StickerImportConfirmRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """确认精细化导入贴纸包或综合包贴纸子域（仅限管理员）。"""
    try:
        return stickers_ie.confirm_import_stickers(
            temp_token=payload.temp_token,
            selected_series_names=payload.selected_series_names,
            conflict_resolution=payload.conflict_resolution,
            db=db,
            target_collection_id=payload.target_collection_id,
            new_collection_name=payload.new_collection_name,
            new_collection_description=payload.new_collection_description,
            use_pack_collections=payload.use_pack_collections,
        )
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))
