"""
管理端背景画布包 ZIP 导出、导入预览（含原图按需读取）、取消与确认落库接口。
"""

import os
import datetime
from typing import Optional
from fastapi import APIRouter, Depends, HTTPException, UploadFile, File
from fastapi.responses import StreamingResponse, FileResponse
from sqlalchemy.orm import Session

from ..database import get_db
from ..models import User, CanvasSeries
from ..schemas import (
    CanvasExportPayload,
    CanvasImportConfirmRequest,
    CanvasImportCancelRequest,
)
from ..auth import get_current_admin, get_optional_current_user
from ..services.canvases import import_export as canvases_import_export

router = APIRouter(prefix="/api/canvases", tags=["Canvases IO"])


@router.get("/admin/export")
@router.get("/export")
@router.post("/admin/export")
@router.post("/export")
async def export_canvases(
    series_ids: Optional[str] = None,
    payload: Optional[CanvasExportPayload] = None,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    导出所选系列的画布为 Zip 压缩包 (仅限管理员)
    """
    try:
        if payload and payload.series_ids:
            id_list = payload.series_ids
        elif series_ids:
            id_list = [int(x) for x in series_ids.split(",") if x.strip()]
        else:
            id_list = [s.id for s in db.query(CanvasSeries).filter(CanvasSeries.is_deleted == False).all()]
    except Exception:
        raise HTTPException(status_code=400, detail="非法的 series_ids 格式")

    try:
        zip_file = canvases_import_export.export_canvas_series_zip(db, id_list)
        time_str = datetime.datetime.now().strftime("%Y%m%d%H%M%S")
        filename = f"dinoroar_canvases_export_{time_str}.zip"
        return StreamingResponse(
            zip_file,
            media_type="application/zip",
            headers={"Content-Disposition": f"attachment; filename={filename}"}
        )
    except Exception as e:
        raise HTTPException(status_code=400, detail=str(e))


@router.post("/admin/import/preview")
@router.post("/import/preview")
async def import_canvases_preview(
    file: UploadFile = File(...),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    上传画布压缩包进行安全性检验和预览 (仅限管理员)
    """
    try:
        content = await file.read()
        return canvases_import_export.preview_import_canvas_zip(content, db)
    except Exception as e:
        raise HTTPException(status_code=400, detail=str(e))


@router.get("/admin/import/preview-file")
@router.get("/import/preview-file")
async def get_import_preview_file(
    temp_token: str,
    file_path: str,
    current_user: Optional[User] = Depends(get_optional_current_user)
):
    """
    按需获取导入缓存中的原图（供 Lightbox 查看，避免将全部原图打包进初始 JSON 导致前端卡顿）
    """
    safe_token = os.path.basename(temp_token.strip())
    if not safe_token:
        raise HTTPException(status_code=400, detail="Invalid token")
    target_base = canvases_import_export.TEMP_IMPORT_DIR / safe_token
    real_target_base = os.path.realpath(target_base)
    requested_file = os.path.realpath(target_base / file_path)
    # 防止路径穿越读取缓存目录之外的文件
    if not requested_file.startswith(real_target_base) or not os.path.exists(requested_file):
        raise HTTPException(status_code=404, detail="图片不存在或已过期")
    return FileResponse(requested_file)


@router.post("/admin/import/cancel")
@router.post("/import/cancel")
async def import_canvases_cancel(
    payload: CanvasImportCancelRequest,
    current_user: User = Depends(get_current_admin)
):
    """
    取消画布包导入并清理临时解压目录 (仅限管理员)
    """
    canvases_import_export.cancel_import_temp(payload.temp_token)
    return {"status": "success", "message": "临时导入数据已清理"}


@router.post("/admin/import/confirm")
@router.post("/import/confirm")
async def import_canvases_confirm(
    payload: CanvasImportConfirmRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    确认从临时目录导入画布包并应用冲突策略规避后正式落库 (仅限管理员)
    """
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

