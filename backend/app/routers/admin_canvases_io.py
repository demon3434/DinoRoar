"""
管理端背景画布包 ZIP 导出（含票据原生下载）、流式导入预览（含原图按需读取）、取消与确认落库接口。
"""

import asyncio
import os
import uuid
from typing import Optional
from fastapi import APIRouter, Depends, File, HTTPException, UploadFile, status
from fastapi.responses import FileResponse
from sqlalchemy.orm import Session
from starlette.background import BackgroundTask

from ..auth import get_current_admin, get_optional_current_user
from ..database import get_db
from ..models import CanvasSeries, User
from ..schemas import (
    CanvasExportPayload,
    CanvasImportCancelRequest,
    CanvasImportConfirmRequest,
    ExportPrepareResponse,
)
from ..services.admin_asset_query import resolve_export_series_ids
from ..services.asset_io_config import get_import_limit_bytes
from ..services.canvases import import_export as canvases_import_export
from ..services.export_ticket_store import (
    allocate_export_zip_path,
    get_exports_temp_dir,
    register_export_ticket,
    remove_export_ticket_files,
)
from ..services.pack_io_utils import stream_upload_file_to_temp

router = APIRouter(prefix="/api/canvases", tags=["Canvases IO"])


def _resolve_canvas_ids(db: Session, series_ids: Optional[str], payload: Optional[CanvasExportPayload]):
    explicit_ids = None
    if payload and payload.series_ids:
        explicit_ids = payload.series_ids
    elif series_ids:
        explicit_ids = [int(x) for x in series_ids.split(",") if x.strip()]
    col_ids = payload.collection_ids if (payload and payload.collection_ids) else None
    return resolve_export_series_ids(db, CanvasSeries, explicit_ids, col_ids)


@router.get("/admin/export")
@router.get("/export")
@router.post("/admin/export")
@router.post("/export")
def export_canvases(
    series_ids: Optional[str] = None,
    payload: Optional[CanvasExportPayload] = None,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """兼容旧版直传下载：经临时磁盘 ZIP 打包并通过 FileResponse 下发后自动清理。"""
    tmp_zip = get_exports_temp_dir() / f".direct_canvases_{uuid.uuid4().hex}.zip"
    try:
        try:
            id_list = _resolve_canvas_ids(db, series_ids, payload)
        except Exception:
            raise HTTPException(status_code=400, detail="非法的 series_ids 格式或所选范围为空")
        meta = canvases_import_export.export_canvas_series_zip_to_path(
            db, id_list, tmp_zip, check_limit=True
        )
        return FileResponse(
            path=str(tmp_zip),
            media_type="application/zip",
            filename=meta["filename"],
            headers={"Cache-Control": "no-store"},
            background=BackgroundTask(lambda p=tmp_zip: p.unlink(missing_ok=True)),
        )
    except HTTPException:
        tmp_zip.unlink(missing_ok=True)
        raise
    except Exception as e:
        tmp_zip.unlink(missing_ok=True)
        raise HTTPException(status_code=400, detail=str(e))


@router.post("/admin/export/prepare", response_model=ExportPrepareResponse)
@router.post("/export/prepare", response_model=ExportPrepareResponse)
def prepare_export_canvases(
    payload: Optional[CanvasExportPayload] = None,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """大包画布导出：落盘 ZIP 并签发短时下载票据供浏览器原生流式下载。"""
    ticket, zip_path = allocate_export_zip_path()
    try:
        id_list = _resolve_canvas_ids(db, None, payload)
        meta = canvases_import_export.export_canvas_series_zip_to_path(
            db, id_list, zip_path, check_limit=True
        )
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
        raise HTTPException(status_code=status.HTTP_500_INTERNAL_SERVER_ERROR, detail=f"打包画布失败: {exc}")


@router.post("/admin/import/preview")
@router.post("/import/preview")
async def import_canvases_preview(
    file: UploadFile = File(...),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """流式接收画布包或主题综合包并进行安全性检验和预览（仅限管理员）。"""
    tmp_zip = None
    file_closed = False
    try:
        max_bytes = get_import_limit_bytes(db, "canvas")
        tmp_zip, _ = await stream_upload_file_to_temp(
            upload_file=file,
            temp_dir=canvases_import_export.TEMP_IMPORT_DIR,
            max_size_bytes=max_bytes,
            label="画布包",
        )
        # 落盘完毕立刻释放 multipart spool 临时文件，并将解压与缩略图解析移出事件循环
        await file.close()
        file_closed = True
        return await asyncio.to_thread(canvases_import_export.preview_import_canvas_zip_from_file, tmp_zip, db)
    except Exception as e:
        raise HTTPException(status_code=400, detail=str(e))
    finally:
        if tmp_zip is not None:
            tmp_zip.unlink(missing_ok=True)
        if not file_closed:
            await file.close()


@router.get("/admin/import/preview-file")
@router.get("/import/preview-file")
def get_import_preview_file(
    temp_token: str,
    file_path: str,
    current_user: Optional[User] = Depends(get_optional_current_user),
):
    """按需获取导入缓存中的原图（供 Lightbox 查看，严格防路径穿越）。"""
    safe_token = os.path.basename((temp_token or "").strip())
    if not safe_token:
        raise HTTPException(status_code=400, detail="Invalid token")
    target_base = canvases_import_export.TEMP_IMPORT_DIR / safe_token
    real_target_base = os.path.realpath(target_base)
    requested_file = os.path.realpath(target_base / file_path)
    safe_prefix = real_target_base + os.sep
    if not requested_file.startswith(safe_prefix) or not os.path.isfile(requested_file):
        raise HTTPException(status_code=404, detail="图片不存在或已过期")
    return FileResponse(requested_file)


@router.post("/admin/import/cancel")
@router.post("/import/cancel")
def import_canvases_cancel(
    payload: CanvasImportCancelRequest,
    current_user: User = Depends(get_current_admin),
):
    """取消画布包导入并清理临时解压目录（仅限管理员）。"""
    canvases_import_export.cancel_import_temp(payload.temp_token)
    return {"status": "success", "message": "临时导入数据已清理"}


@router.post("/admin/import/confirm")
@router.post("/import/confirm")
def import_canvases_confirm(
    payload: CanvasImportConfirmRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """确认从临时目录导入画布包或综合包画布子域并单事务落库（仅限管理员）。"""
    try:
        return canvases_import_export.confirm_import_canvases(
            temp_token=payload.temp_token,
            selected_series_names=payload.selected_series_names,
            conflict_resolution=payload.conflict_resolution,
            selected_sets_map=payload.selected_sets_map,
            db=db,
            target_collection_id=payload.target_collection_id,
            new_collection_name=payload.new_collection_name,
            new_collection_description=payload.new_collection_description,
            use_pack_collections=payload.use_pack_collections,
        )
    except Exception as e:
        raise HTTPException(status_code=400, detail=str(e))
