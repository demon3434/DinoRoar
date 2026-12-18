"""
管理端背景画布系列、商品套与多比例实例 CRUD 及排序接口。
"""

from typing import List, Optional
from fastapi import APIRouter, Depends, HTTPException, status, UploadFile, Form, File
from sqlalchemy.orm import Session

from ..database import get_db
from ..models import User, CanvasSeries
from ..schemas import (
    CanvasSeriesResponse,
    CanvasSetResponse,
    CanvasInstanceResponse,
    CanvasSeriesCreate,
    CanvasSetCreate,
    CanvasSeriesUpdate,
    CanvasSetUpdate,
    CanvasSeriesSortPayload,
    CanvasSetSortPayload,
    CanvasSetBatchDeleteRequest,
)
from ..auth import get_current_admin
from ..services import canvases_service
from ..services.shop.items import compute_effective_asset_active, sync_asset_shop_item

router = APIRouter(prefix="/api/canvases", tags=["Canvases Admin"])

SUPPORTED_ASPECT_RATIOS = {"16:9", "4:3", "1:1", "2:1", "9:16", "3:4"}


@router.get("/admin/config", response_model=List[CanvasSeriesResponse])
async def get_admin_canvases_config(
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    管理员获取系统中所有未被删除的画布系列、套件及图片列表 (包含启用的与停用的)
    """
    return canvases_service.get_canvases_config(db, only_active=False, apply_promo=False)


@router.post("/admin/series", response_model=CanvasSeriesResponse)
async def create_canvas_series(
    payload: CanvasSeriesCreate,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    新建画布系列分类（强制绑定有效主题合集）(仅限管理员)
    """
    return canvases_service.create_canvas_series(db, payload.name, payload.sort_order, payload.collection_id)


@router.put("/admin/series/sort")
@router.post("/admin/series/sort")
@router.post("/admin/series/reorder")
async def sort_canvas_series(
    payload: CanvasSeriesSortPayload,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    对画布分类系列进行拖拽重新排序 (仅限管理员)
    """
    canvases_service.sort_canvas_series(db, payload.get_ids())
    return {"detail": "系列分类排序更新成功"}


@router.put("/admin/series/{series_id}", response_model=CanvasSeriesResponse)
async def update_canvas_series(
    series_id: int,
    payload: CanvasSeriesUpdate,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    单事务修改画布系列分类名称、所属主题合集及顺位 (仅限管理员)
    """
    return canvases_service.update_canvas_series(
        db=db,
        series_id=series_id,
        name=payload.name,
        sort_order=payload.sort_order,
        collection_id=payload.collection_id,
    )


@router.post("/admin/series/{series_id}/toggle-active", response_model=CanvasSeriesResponse)
async def toggle_canvas_series_active(
    series_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    切换系列启用/停用状态 (仅限管理员)
    """
    return canvases_service.toggle_canvas_series_active(db, series_id)


@router.delete("/admin/series/{series_id}")
@router.delete("/admin/series/{series_id}/cascade")
async def delete_canvas_series_cascade(
    series_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    级联软删除画布分类系列及内部套件、图片实例 (仅限管理员)
    """
    canvases_service.delete_canvas_series_cascade(db, series_id)
    return {"detail": "已级联软删除该系列分类及下属套件、图片"}


@router.post("/admin/sets", response_model=CanvasSetResponse)
async def create_canvas_set(
    payload: CanvasSetCreate,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    新建画布套件商品 (仅限管理员)
    """
    if not payload.series_id:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="缺少 series_id 参数")
    res = canvases_service.create_canvas_set(
        db,
        payload.series_id,
        payload.name,
        payload.description,
        payload.exchange_price,
        payload.sort_order
    )
    series = db.query(CanvasSeries).filter(CanvasSeries.id == payload.series_id).first()
    effective_active = compute_effective_asset_active(
        series_active=bool(series.is_active) if series else True,
        series_deleted=bool(series.is_deleted) if series else False,
        asset_active=bool(res.is_active),
        asset_deleted=False,
    )
    sync_asset_shop_item(
        db,
        item_type="CANVAS_SET",
        target_id=res.id,
        original_price=payload.exchange_price,
        sort_order=payload.sort_order,
        is_active=effective_active,
    )
    db.commit()
    return res


@router.post("/admin/series/{series_id}/sets", response_model=CanvasSetResponse)
async def create_canvas_set_by_series(
    series_id: int,
    payload: CanvasSetCreate,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    payload.series_id = series_id
    return await create_canvas_set(payload, current_user, db)


@router.put("/admin/sets/sort")
@router.post("/admin/sets/sort")
@router.post("/admin/sets/reorder")
async def sort_canvas_sets(
    payload: CanvasSetSortPayload,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    对系列内的画布商品套进行拖拽重新排序 (仅限管理员)
    """
    canvases_service.sort_canvas_sets(db, payload.get_ids())
    return {"detail": "商品套件排序更新成功"}


@router.post("/admin/sets/batch-delete")
async def batch_delete_canvas_sets(
    payload: CanvasSetBatchDeleteRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    批量软删除画布商品套件及下属所有图片实例 (仅限管理员)
    """
    count = canvases_service.batch_delete_canvas_sets(db, payload.set_ids)
    return {
        "status": "success",
        "message": f"已成功批量删除 {count} 套画布及其下属裁剪图片",
        "deleted_count": count
    }


@router.put("/admin/sets/{set_id}", response_model=CanvasSetResponse)
async def update_canvas_set(
    set_id: int,
    payload: CanvasSetUpdate,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    修改画布商品套信息 (仅限管理员)
    """
    res = canvases_service.update_canvas_set(
        db,
        set_id,
        payload.series_id,
        payload.name,
        payload.description,
        payload.exchange_price,
        payload.sort_order
    )
    series = db.query(CanvasSeries).filter(CanvasSeries.id == res.series_id).first()
    effective_active = compute_effective_asset_active(
        series_active=bool(series.is_active) if series else True,
        series_deleted=bool(series.is_deleted) if series else False,
        asset_active=bool(res.is_active),
        asset_deleted=False,
    )
    sync_asset_shop_item(
        db,
        item_type="CANVAS_SET",
        target_id=set_id,
        original_price=payload.exchange_price,
        sort_order=payload.sort_order,
        is_active=effective_active,
    )
    db.commit()
    return res


@router.post("/admin/sets/{set_id}/toggle-active", response_model=CanvasSetResponse)
async def toggle_canvas_set_active(
    set_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    切换商品套启用/停用状态 (仅限管理员)
    """
    return canvases_service.toggle_canvas_set_active(db, set_id)


@router.delete("/admin/sets/{set_id}")
async def delete_canvas_set(
    set_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    软删除画布商品套件 (仅限管理员)
    """
    canvases_service.delete_canvas_set(db, set_id)
    return {"detail": "商品套件及内部图片实例已成功软删除"}


@router.post("/admin/upload", response_model=CanvasInstanceResponse)
@router.post("/admin/instances", response_model=CanvasInstanceResponse)
async def upload_canvas_instance(
    canvas_set_id: Optional[int] = Form(None),
    set_id: Optional[int] = Form(None),
    aspect_ratio: str = Form(...),
    file: UploadFile = File(...),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    管理员上传特定宽高比的裁剪画布图片 (仅限管理员)
    """
    target_set_id = canvas_set_id or set_id
    if not target_set_id:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="缺少 canvas_set_id 或 set_id 参数"
        )

    if aspect_ratio not in SUPPORTED_ASPECT_RATIOS:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="不支持的长宽比")

    return await canvases_service.process_and_save_canvas_instance(
        db, target_set_id, aspect_ratio, file
    )


@router.post("/admin/sets/{set_id}/upload-ratio", response_model=CanvasInstanceResponse)
async def upload_canvas_instance_by_set(
    set_id: int,
    aspect_ratio: str = Form(...),
    file: UploadFile = File(...),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    return await upload_canvas_instance(
        canvas_set_id=set_id,
        set_id=set_id,
        aspect_ratio=aspect_ratio,
        file=file,
        current_user=current_user,
        db=db
    )


@router.post("/admin/instances/{instance_id}/toggle-active", response_model=CanvasInstanceResponse)
async def toggle_canvas_instance_active(
    instance_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    切换单个图片实例的启用/停用状态 (仅限管理员)
    """
    return canvases_service.toggle_canvas_instance_active(db, instance_id)


@router.delete("/admin/instances/{instance_id}")
async def delete_canvas_instance(
    instance_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db)
):
    """
    软删除单个画布图片实例 (仅限管理员)
    """
    canvases_service.delete_canvas_instance(db, instance_id)
    return {"detail": "画布图片实例已成功软删除"}
