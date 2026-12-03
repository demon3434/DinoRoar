"""
管理端贴纸与系列分类 CRUD、排序、启停与批量删除接口。
"""

import os
import uuid
from typing import Optional
from fastapi import APIRouter, Depends, HTTPException, status, UploadFile, Form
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
)
from ..auth import get_current_admin
from ..services import stickers as stickers_service
from ..services.shop.items import sync_asset_shop_item

router = APIRouter(prefix="/api/stickers", tags=["Stickers Admin"])


@router.post("/admin/series", response_model=StickerSeriesResponse)
async def create_sticker_series(
    payload: StickerSeriesCreate,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    新建贴纸系列分类 (仅限管理员)
    """
    max_id = db.query(StickerSeries.id).order_by(StickerSeries.id.desc()).first()
    next_id = 101
    if max_id and max_id[0] >= 101:
        next_id = max_id[0] + 1

    series = StickerSeries(
        id=next_id,
        name=payload.name,
        sort_order=payload.sort_order,
        is_active=True
    )
    db.add(series)
    db.commit()
    db.refresh(series)
    series.stickers = []
    return series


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
    上传贴纸图片并绑定系列分类 (仅限管理员)，支持可选 remove_background 去背景。
    """
    if not series_id:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="缺少 series_id 参数")
    if len(name) > 6:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="贴纸名称最多限制 6 个汉字/字符"
        )

    series = db.query(StickerSeries).filter(StickerSeries.id == series_id).first()
    if not series:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="指定的贴纸系列不存在")

    file_ext = os.path.splitext(file.filename)[1] or ".png"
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

    sticker_cfg = StickerConfig(
        series_id=series_id,
        name=name,
        image_url=image_url,
        description=description,
        sort_order=sort_order,
        exchange_price=exchange_price,
        is_active=True
    )
    db.add(sticker_cfg)
    db.flush()
    stickers_service.reorder_stickers_in_series(db, series_id, sticker_cfg.id, sort_order)

    sync_asset_shop_item(
        db=db,
        item_type="STICKER",
        target_id=sticker_cfg.id,
        original_price=exchange_price,
        sort_order=sort_order,
        is_active=True
    )

    db.commit()
    db.refresh(sticker_cfg)
    return sticker_cfg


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
        series = stickers_service.rename_sticker_series(db, series_id, payload.name)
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
    file: Optional[UploadFile] = None,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    修改单个贴纸的配置与字段属性 (仅限管理员)
    """
    if len(name) > 6:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="贴纸名称最多限制 6 个汉字/字符"
        )

    image_url = None
    if file is not None and file.filename:
        st_obj = db.query(StickerConfig).filter(StickerConfig.id == sticker_id).first()
        if not st_obj:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="指定贴纸配置不存在")
        file_ext = os.path.splitext(file.filename)[1] or ".png"
        unique_filename = f"{uuid.uuid4().hex}{file_ext}"

        try:
            content = await file.read()
            image_url = stickers_service.save_sticker_image_file(
                st_obj.series_id, unique_filename, content
            )
        except Exception as e:
            raise HTTPException(
                status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
                detail=f"图片写入磁盘失败: {str(e)}"
            )

    try:
        sticker = stickers_service.update_sticker(
            db,
            sticker_id,
            name,
            exchange_price,
            sort_order,
            description,
            image_url
        )
        sync_asset_shop_item(
            db=db,
            item_type="STICKER",
            target_id=sticker.id,
            original_price=exchange_price,
            sort_order=sort_order,
            is_active=sticker.is_active
        )
        db.commit()
        db.refresh(sticker)
        return sticker
    except ValueError as e:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(e))
