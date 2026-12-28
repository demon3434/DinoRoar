"""
管理端资产包体积上限配置、临时导出票据原生下载及主题合集综合包 IO 路由。
"""

import asyncio
import os
from fastapi import APIRouter, Depends, File, HTTPException, UploadFile, status
from fastapi.responses import FileResponse
from sqlalchemy.orm import Session

from ..auth import get_current_admin, get_optional_current_user
from ..database import get_db
from ..models import User
from ..schemas import (
    AssetIoConfigResponse,
    AssetIoConfigUpdateRequest,
    CollectionBundleEstimateResponse,
    CollectionBundleExportRequest,
    CollectionBundleImportCancelRequest,
    CollectionBundleImportConfirmRequest,
    ExportPrepareResponse,
)
from ..services.asset_io_config import (
    get_asset_io_config,
    get_import_limit_bytes,
    reset_asset_io_config,
    serialize_asset_io_config,
    update_asset_io_config,
)
from ..services.collections.bundle_io import (
    cancel_bundle_import_temp,
    confirm_import_collection_bundle,
    estimate_collection_bundle_export,
    export_collection_bundle_zip_to_path,
    get_bundle_temp_dir,
    preview_import_collection_bundle_from_file,
)
from ..services.export_ticket_store import (
    allocate_export_zip_path,
    register_export_ticket,
    remove_export_ticket_files,
    resolve_export_ticket,
)
from ..services.pack_io_utils import stream_upload_file_to_temp

router = APIRouter(tags=["Asset IO Admin"])


@router.get("/api/admin/asset-io/config", response_model=AssetIoConfigResponse)
def get_admin_asset_io_config(
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """管理员查询贴纸/画布/主题合集导入导出文件体积上限配置。"""
    return serialize_asset_io_config(get_asset_io_config(db))


@router.put("/api/admin/asset-io/config", response_model=AssetIoConfigResponse)
def update_admin_asset_io_config(
    payload: AssetIoConfigUpdateRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """管理员热更新导入导出文件体积上限配置（立即生效，无需重启容器）。"""
    try:
        cfg = update_asset_io_config(db, payload.model_dump())
        return serialize_asset_io_config(cfg)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.post("/api/admin/asset-io/config/reset", response_model=AssetIoConfigResponse)
def reset_admin_asset_io_config(
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """管理员一键恢复默认导入导出体积上限（贴纸 50 / 画布 50 / 合集 100 MB）。"""
    return serialize_asset_io_config(reset_asset_io_config(db))


@router.get("/api/admin/asset-io/download/{ticket}")
def download_prepared_export_zip(ticket: str):
    """
    凭短时高熵票据原生流式下载已准备好的导出 ZIP 文件。
    不要求在 URL 中暴露 JWT，返回 Content-Length 以便浏览器展示下载进度。
    """
    resolved = resolve_export_ticket(ticket)
    if resolved is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="导出文件不存在或已过期，请重新生成导出")
    zip_path, meta = resolved
    filename = str(meta.get("filename") or "dinoroar_export.zip")
    return FileResponse(
        path=str(zip_path),
        media_type="application/zip",
        filename=filename,
        headers={
            "Cache-Control": "no-store, no-cache, must-revalidate",
            "Pragma": "no-cache",
        },
    )


@router.post("/api/admin/collections/export/estimate", response_model=CollectionBundleEstimateResponse)
def estimate_collections_export(
    payload: CollectionBundleExportRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """轻量估算所选主题合集及勾选品类的导出文件总大小与上限对比结果。"""
    try:
        return estimate_collection_bundle_export(
            db=db,
            collection_ids=payload.collection_ids,
            include_stickers=payload.include_stickers,
            include_canvases=payload.include_canvases,
        )
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.post("/api/admin/collections/export/prepare", response_model=ExportPrepareResponse)
def prepare_collections_export(
    payload: CollectionBundleExportRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """按勾选品类流式落盘打包主题合集导出包并签发短时下载票据。"""
    ticket, zip_path = allocate_export_zip_path()
    try:
        meta = export_collection_bundle_zip_to_path(
            db=db,
            collection_ids=payload.collection_ids,
            include_stickers=payload.include_stickers,
            include_canvases=payload.include_canvases,
            out_zip_path=zip_path,
        )
        return register_export_ticket(
            ticket=ticket,
            zip_path=zip_path,
            filename=meta["filename"],
            pack_mode=meta["pack_mode"],
            estimated_bytes=meta["estimated_bytes"],
            owner_user_id=current_user.id,
        )
    except ValueError as exc:
        remove_export_ticket_files(ticket, zip_path)
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))
    except Exception as exc:
        remove_export_ticket_files(ticket, zip_path)
        raise HTTPException(status_code=status.HTTP_500_INTERNAL_SERVER_ERROR, detail=f"打包导出失败: {exc}")


@router.post("/api/admin/collections/import/preview")
async def preview_import_collection_bundle(
    file: UploadFile = File(...),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """流式接收并安全预检主题综合包（同时兼容单品类贴纸包与画布包）。"""
    tmp_zip = None
    file_closed = False
    try:
        max_bytes = get_import_limit_bytes(db, "collection")
        tmp_zip, _ = await stream_upload_file_to_temp(
            upload_file=file,
            temp_dir=get_bundle_temp_dir(),
            max_size_bytes=max_bytes,
            label="主题合集包",
        )
        # 落盘完毕立刻释放 multipart spool 临时文件，并将解压与缩略图解析移出事件循环
        await file.close()
        file_closed = True
        return await asyncio.to_thread(preview_import_collection_bundle_from_file, tmp_zip, db)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))
    finally:
        if tmp_zip is not None:
            tmp_zip.unlink(missing_ok=True)
        if not file_closed:
            await file.close()


@router.get("/api/admin/collections/import/preview-file")
def get_collection_import_preview_file(
    temp_token: str,
    file_path: str,
    current_user: User | None = Depends(get_optional_current_user),
):
    """按需获取综合包临时解压目录中的原图（供灯箱预览，严格防路径穿越）。"""
    safe_token = os.path.basename((temp_token or "").strip())
    if not safe_token:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Invalid token")
    target_base = get_bundle_temp_dir() / safe_token
    real_target_base = os.path.realpath(target_base)
    requested_file = os.path.realpath(target_base / file_path)
    safe_prefix = real_target_base + os.sep
    if not requested_file.startswith(safe_prefix) or not os.path.isfile(requested_file):
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="图片不存在或已过期")
    return FileResponse(requested_file)


@router.post("/api/admin/collections/import/cancel")
def cancel_import_collection_bundle(
    payload: CollectionBundleImportCancelRequest,
    current_user: User = Depends(get_current_admin),
):
    """取消主题包导入并清理临时解压目录。"""
    cancel_bundle_import_temp(payload.temp_token)
    return {"status": "success", "message": "临时导入数据已清理"}


@router.post("/api/admin/collections/import/confirm")
def confirm_import_collection_bundle_endpoint(
    payload: CollectionBundleImportConfirmRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """单事务确认导入主题综合包或单品类包。"""
    try:
        return confirm_import_collection_bundle(
            temp_token=payload.temp_token,
            selected_sticker_series_names=payload.selected_sticker_series_names,
            selected_canvas_series_names=payload.selected_canvas_series_names,
            selected_canvas_sets_map=payload.selected_canvas_sets_map,
            conflict_resolution=payload.conflict_resolution,
            db=db,
            target_collection_id=payload.target_collection_id,
            new_collection_name=payload.new_collection_name,
            new_collection_description=payload.new_collection_description,
            use_pack_collections=payload.use_pack_collections,
        )
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))

