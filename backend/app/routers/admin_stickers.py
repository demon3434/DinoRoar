"""
管理端贴纸与系列分类 CRUD、排序、启停与批量删除接口。
"""

import io
import os
import uuid
from typing import List, Optional
from fastapi import APIRouter, Body, Depends, HTTPException, status, UploadFile, File, Form
from PIL import Image
from sqlalchemy.orm import Session

from ..database import get_db
from ..models import User, StickerSeries, StickerConfig
from ..schemas import (
    StickerConfigResponse,
    StickerSeriesResponse,
    StickerSeriesCreate,
    StickerSortRequest,
    StickerSeriesRenameRequest,
    StickerSeriesToggleActiveRequest,
    StickerSeriesSortRequest,
    StickerBatchDeleteRequest,
    StickerToggleActiveRequest,
)
from ..auth import get_current_admin
from ..services import stickers as stickers_service

router = APIRouter(prefix="/api/stickers", tags=["Stickers Admin"])


@router.post("/admin/series", response_model=StickerSeriesResponse)
async def create_sticker_series(
    payload: StickerSeriesCreate,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    新建贴纸系列分类（强制绑定至有效主题合集）(仅限管理员)
    """
    try:
        return stickers_service.create_sticker_series(
            db=db,
            collection_id=payload.collection_id,
            name=payload.name,
            sort_order=payload.sort_order,
        )
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


def _validate_sticker_meta_and_series(
    db: Session, series_id: int, name: str
) -> str:
    """校验贴纸名称长度（<=6）与目标系列存在性，返回清洗后的贴纸名称。"""
    if not series_id:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="缺少 series_id 参数")
    clean_name = (name or "").strip()
    if not clean_name:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="贴纸名称不能为空")
    if len(clean_name) > 6:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="贴纸名称最多限制 6 个汉字/字符",
        )
    series = db.query(StickerSeries).filter(StickerSeries.id == series_id).first()
    if not series:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="指定的贴纸系列不存在")
    return clean_name


def _persist_new_sticker(
    db: Session,
    series_id: int,
    name: str,
    image_url: str,
    description: Optional[str],
    sort_order: int,
    exchange_price: int,
) -> StickerConfig:
    """将贴纸配置落库、重排系列内序号并同步统一商城条目。"""
    try:
        return stickers_service.create_sticker_record(
            db=db,
            series_id=series_id,
            name=name,
            image_url=image_url,
            description=description,
            sort_order=sort_order,
            exchange_price=exchange_price,
        )
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.post("/admin/upload", response_model=StickerConfigResponse)
async def upload_sticker(
    file: UploadFile,
    series_id: int = Form(...),
    name: str = Form(...),
    description: Optional[str] = Form(None),
    sort_order: int = Form(0),
    exchange_price: int = Form(20),
    remove_background: bool = Form(False),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    上传贴纸图片（支持静态图或直传 .webp/.gif 多帧动图）并绑定系列分类 (仅限管理员)。
    """
    clean_name = _validate_sticker_meta_and_series(db, series_id, name)

    file_ext = (os.path.splitext(file.filename or "")[1] or ".png").lower()
    unique_filename = f"{uuid.uuid4().hex}{file_ext}"

    try:
        content = await file.read()
        image_url = stickers_service.save_sticker_image_file(
            series_id, unique_filename, content, remove_background=remove_background
        )
    except Exception as e:
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail=f"图片写入磁盘失败: {str(e)}"
        )

    return _persist_new_sticker(
        db=db,
        series_id=series_id,
        name=clean_name,
        image_url=image_url,
        description=description,
        sort_order=sort_order,
        exchange_price=exchange_price,
    )


async def _synthesize_and_save_animated_frames(
    series_id: int,
    files: List[UploadFile],
    fps: int,
    pixel_upscale: bool,
    remove_black_glow: bool,
    auto_crop: bool,
) -> str:
    """校验有序帧图片、在线合成 Animated WebP 并写盘返回相对 URL。"""
    if not files or len(files) > 60:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="序列帧数量必须在 1 至 60 帧之间")
    if fps < 1 or fps > 30:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="动图帧率 FPS 必须在 1 至 30 之间")

    frames: List[Image.Image] = []
    for idx, up in enumerate(files):
        raw_bytes = await up.read()
        if not raw_bytes:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=f"第 {idx + 1} 帧文件内容为空")
        try:
            with Image.open(io.BytesIO(raw_bytes)) as im:
                frames.append(im.convert("RGBA"))
        except Exception as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=f"第 {idx + 1} 帧图像解析失败: {exc}")

    try:
        webp_bytes = stickers_service.build_animated_webp(
            frames=frames,
            fps=fps,
            pixel_upscale=pixel_upscale,
            remove_black_glow=remove_black_glow,
            auto_crop=auto_crop,
        )
        unique_filename = f"{uuid.uuid4().hex}.webp"
        return stickers_service.save_sticker_image_file(
            series_id, unique_filename, webp_bytes, remove_background=False
        )
    except Exception as exc:
        raise HTTPException(status_code=status.HTTP_500_INTERNAL_SERVER_ERROR, detail=f"动图合成或存盘失败: {exc}")


@router.post("/admin/upload-animated", response_model=StickerConfigResponse)
async def upload_animated_sticker(
    files: List[UploadFile] = File(...),
    series_id: int = Form(...),
    name: str = Form(...),
    description: Optional[str] = Form(None),
    sort_order: int = Form(0),
    exchange_price: int = Form(20),
    fps: int = Form(8),
    pixel_upscale: bool = Form(True),
    remove_black_glow: bool = Form(False),
    auto_crop: bool = Form(True),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """
    接收有序多帧图片（PNG/WebP 等），在线合成高清 Animated WebP 动图并入库同步商城（仅限管理员）。
    """
    clean_name = _validate_sticker_meta_and_series(db, series_id, name)
    image_url = await _synthesize_and_save_animated_frames(
        series_id=series_id,
        files=files,
        fps=fps,
        pixel_upscale=pixel_upscale,
        remove_black_glow=remove_black_glow,
        auto_crop=auto_crop,
    )
    return _persist_new_sticker(
        db=db,
        series_id=series_id,
        name=clean_name,
        image_url=image_url,
        description=description,
        sort_order=sort_order,
        exchange_price=exchange_price,
    )


@router.post("/admin/series/{series_id}/stickers", response_model=StickerConfigResponse)
async def upload_sticker_by_series(
    series_id: int,
    file: UploadFile,
    name: str = Form(...),
    description: Optional[str] = Form(None),
    sort_order: int = Form(0),
    exchange_price: int = Form(20),
    remove_background: bool = Form(False),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    return await upload_sticker(
        file=file,
        series_id=series_id,
        name=name,
        description=description,
        sort_order=sort_order,
        exchange_price=exchange_price,
        remove_background=remove_background,
        current_user=current_user,
        db=db
    )


@router.put("/admin/sort")
@router.post("/admin/sort")
async def sort_admin_stickers(
    payload: StickerSortRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    更新一系列贴纸的展示排序 (仅限管理员)
    """
    ids = payload.get_ids()
    stickers_service.sort_stickers(db, ids)
    return {"status": "success", "message": "重排序保存成功"}


@router.post("/admin/series/{series_id}/stickers/reorder")
@router.put("/admin/series/{series_id}/stickers/reorder")
async def sort_admin_stickers_by_series(
    series_id: int,
    payload: StickerSortRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    return await sort_admin_stickers(payload, current_user, db)


@router.put("/admin/series/sort")
@router.post("/admin/series/sort")
@router.post("/admin/series/reorder")
async def sort_admin_series(
    payload: StickerSeriesSortRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    更新分类文件夹之间的展示排序 (仅限管理员)
    """
    ids = payload.get_ids()
    stickers_service.sort_sticker_series(db, ids)
    return {"status": "success", "message": "分类重排序保存成功"}


@router.put("/admin/series/{series_id}", response_model=StickerSeriesResponse)
async def rename_admin_series(
    series_id: int,
    payload: StickerSeriesRenameRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    修改系列分类的名称 (仅限管理员)
    """
    try:
        series = stickers_service.rename_sticker_series(
            db=db,
            series_id=series_id,
            new_name=payload.name,
            collection_id=payload.collection_id,
            sort_order=payload.sort_order,
        )
        active_stickers = db.query(StickerConfig).filter(
            StickerConfig.series_id == series_id,
            StickerConfig.is_deleted == False
        ).order_by(StickerConfig.sort_order.asc()).all()
        series.stickers = active_stickers
        return series
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))


@router.post("/admin/series/{series_id}/toggle-active", response_model=StickerSeriesResponse)
async def toggle_active_admin_series(
    series_id: int,
    payload: StickerSeriesToggleActiveRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    停用/启用贴纸分类系列 (仅限管理员)
    """
    try:
        series = stickers_service.toggle_sticker_series_active(db, series_id, payload.is_active)
        active_stickers = db.query(StickerConfig).filter(
            StickerConfig.series_id == series_id,
            StickerConfig.is_deleted == False
        ).order_by(StickerConfig.sort_order.asc()).all()
        series.stickers = active_stickers
        return series
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))


@router.delete("/admin/series/{series_id}/cascade")
async def cascade_delete_series(
    series_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    级联删除贴纸系列及其下的所有贴纸与图片 (仅限管理员)
    """
    try:
        stickers_service.cascade_delete_series(db, series_id)
        return {"message": "系列及其下关联贴纸已成功级联删除"}
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))


@router.delete("/admin/series/{series_id}")
async def delete_admin_series(
    series_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    软删除分类系列，若有未删除贴纸则抛 400 阻断 (仅限管理员)
    """
    try:
        stickers_service.soft_delete_sticker_series(db, series_id)
        return {"status": "success", "message": "分类系列已成功软删除"}
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))


@router.post("/admin/batch-delete")
async def batch_delete_stickers(
    payload: StickerBatchDeleteRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    批量物理清理并删除贴纸 (仅限管理员)
    """
    try:
        count = stickers_service.batch_delete_stickers(db, payload.sticker_ids)
        return {"deleted_count": count}
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))


@router.delete("/admin/{sticker_id}")
@router.delete("/admin/stickers/{sticker_id}")
async def delete_admin_sticker(
    sticker_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    软删除特定贴纸 (仅限管理员)
    """
    try:
        stickers_service.soft_delete_sticker(db, sticker_id)
        return {"status": "success", "message": "贴纸已成功软删除"}
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))


@router.put("/admin/{sticker_id}", response_model=StickerConfigResponse)
@router.put("/admin/stickers/{sticker_id}", response_model=StickerConfigResponse)
async def update_admin_sticker(
    sticker_id: int,
    name: str = Form(...),
    exchange_price: int = Form(...),
    sort_order: int = Form(...),
    description: Optional[str] = Form(None),
    file: Optional[UploadFile] = File(default=None),
    files: Optional[List[UploadFile]] = File(default=None),
    fps: int = Form(8),
    pixel_upscale: bool = Form(True),
    remove_black_glow: bool = Form(False),
    auto_crop: bool = Form(True),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    修改单个贴纸的配置与字段属性，支持单图替换与多帧合成动图替换 (仅限管理员)
    """
    clean_name = (name or "").strip()
    if not clean_name:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="贴纸名称不能为空")
    if len(clean_name) > 6:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="贴纸名称最多限制 6 个汉字/字符")

    st_obj = db.query(StickerConfig).filter(
        StickerConfig.id == sticker_id,
        StickerConfig.is_deleted == False
    ).first()
    if not st_obj:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="指定贴纸配置不存在")

    image_url = None
    valid_frames = [f for f in (files or []) if f is not None and f.filename]
    if valid_frames:
        image_url = await _synthesize_and_save_animated_frames(
            series_id=st_obj.series_id,
            files=valid_frames,
            fps=fps,
            pixel_upscale=pixel_upscale,
            remove_black_glow=remove_black_glow,
            auto_crop=auto_crop,
        )
    elif file is not None and file.filename:
        file_ext = (os.path.splitext(file.filename)[1] or ".png").lower()
        unique_filename = f"{uuid.uuid4().hex}{file_ext}"
        try:
            content = await file.read()
            image_url = stickers_service.save_sticker_image_file(
                st_obj.series_id, unique_filename, content
            )
        except Exception as e:
            raise HTTPException(status_code=status.HTTP_500_INTERNAL_SERVER_ERROR, detail=f"图片写入磁盘失败: {str(e)}")

    try:
        sticker = stickers_service.update_sticker(
            db, sticker_id, clean_name, exchange_price, sort_order, description, image_url
        )
        return sticker
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))


@router.post("/admin/stickers/{sticker_id}/toggle-active", response_model=StickerConfigResponse)
@router.post("/admin/{sticker_id}/toggle-active", response_model=StickerConfigResponse)
@router.post("/{sticker_id}/toggle-active", response_model=StickerConfigResponse)
async def toggle_active_admin_sticker(
    sticker_id: int,
    payload: Optional[StickerToggleActiveRequest] = Body(default=None),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """
    切换单张贴纸的启用/停用状态并联动商城上架状态 (仅限管理员)
    """
    try:
        desired_state = payload.is_active if payload is not None else None
        return stickers_service.toggle_sticker_active(db, sticker_id, desired_state)
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))
