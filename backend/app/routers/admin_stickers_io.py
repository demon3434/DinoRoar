"""
管理端贴纸包 ZIP 导出、导入预览、取消与确认落库接口。
"""

import datetime
from typing import Optional
from fastapi import APIRouter, Depends, HTTPException, status, UploadFile
from fastapi.responses import StreamingResponse
from sqlalchemy.orm import Session

from ..database import get_db
from ..models import User, StickerSeries
from ..schemas import (
    StickerExportPayload,
    StickerImportConfirmRequest,
    StickerImportCancelRequest,
)
from ..auth import get_current_admin
from ..services import stickers as stickers_service

router = APIRouter(prefix="/api/stickers", tags=["Stickers IO"])


@router.get("/export")
@router.get("/admin/export")
@router.post("/export")
@router.post("/admin/export")
async def export_stickers(
    series_ids: Optional[str] = None,
    payload: Optional[StickerExportPayload] = None,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    导出指定系列为符合标准规范的 Zip 打包流 (仅限管理员)
    """
    try:
        if payload and payload.series_ids:
            ids = payload.series_ids
        elif series_ids:
            ids = [int(x.strip()) for x in series_ids.split(",") if x.strip()]
        else:
            ids = [s.id for s in db.query(StickerSeries).filter(StickerSeries.is_deleted == False).all()]
        zip_io = stickers_service.export_sticker_series_zip(db, ids)
        time_str = datetime.datetime.now().strftime("%Y%m%d%H%M%S")
        filename = f"dinoroar_stickers_export_{time_str}.zip"
        return StreamingResponse(
            zip_io,
            media_type="application/zip",
            headers={"Content-Disposition": f"attachment; filename={filename}"}
        )
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))


@router.post("/import/preview")
@router.post("/admin/import/preview")
async def preview_import_stickers(
    file: UploadFile,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    上传贴纸包解压预检解析 (仅限管理员)
    """
    try:
        content = await file.read()
        return stickers_service.preview_import_zip(content, db)
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))


@router.post("/import/cancel")
@router.post("/admin/import/cancel")
async def cancel_import_stickers(
    payload: StickerImportCancelRequest,
    current_user: User = Depends(get_current_admin)
):
    """
    取消贴纸包导入并清理临时解压目录 (仅限管理员)
    """
    stickers_service.cancel_import_temp(payload.temp_token)
    return {"status": "success", "message": "临时导入数据已清理"}


@router.post("/import/confirm")
@router.post("/admin/import/confirm")
async def confirm_import_stickers(
    payload: StickerImportConfirmRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    确认精细化导入贴纸包 (仅限管理员)
    """
    try:
        return stickers_service.confirm_import_stickers(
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

