"""
背景画布系列 CRUD、同合集重名校验、跨合集原子编辑、顺位联动及停启用联动服务。
"""

from typing import List, Optional
from fastapi import HTTPException
from sqlalchemy.orm import Session

from ...models import AssetCollection, CanvasSeries, CanvasSet, CanvasInstance
from ..sort_utils import (
    batch_update_sort_order,
    get_next_collection_series_sort_order,
    reorder_series_in_collection,
)
from ..shop.items import soft_delete_asset_shop_items, sync_series_shop_items_active


def _serialize_canvas_series_with_col(db: Session, series: CanvasSeries) -> CanvasSeries:
    """为画布系列对象附加所属主题合集透传元数据。"""
    col = (
        db.query(AssetCollection).filter(AssetCollection.id == series.collection_id).first()
        if series.collection_id is not None
        else None
    )
    series.collection_name = col.name if col else None
    series.collection_sort_order = col.sort_order if col else 0
    series.collection_is_active = bool(col.is_active and not col.is_deleted) if col else True
    series.collection_cover_image_url = col.cover_image_url if col else None
    return series


def create_canvas_series(
    db: Session,
    name: str,
    sort_order: int = 0,
    collection_id: Optional[int] = None,
) -> CanvasSeries:
    """在指定主题合集下新建画布分类系列（支持指定顺位插入联动）。"""
    if not collection_id:
        raise HTTPException(status_code=400, detail="缺少所属主题合集 collection_id 参数")
    col = db.query(AssetCollection).filter(
        AssetCollection.id == collection_id,
        AssetCollection.is_deleted == False,
    ).first()
    if not col:
        raise HTTPException(status_code=400, detail="指定的主题合集不存在或已删除")

    clean_name = (name or "").strip()
    if not clean_name:
        raise HTTPException(status_code=400, detail="画布系列名称不能为空")

    dup = db.query(CanvasSeries).filter(
        CanvasSeries.collection_id == collection_id,
        CanvasSeries.name == clean_name,
        CanvasSeries.is_deleted == False,
    ).first()
    if dup:
        raise HTTPException(status_code=400, detail=f"主题合集「{col.name}」下已存在同名画布系列「{clean_name}」")

    max_id = db.query(CanvasSeries.id).order_by(CanvasSeries.id.desc()).first()
    next_id = 1 if not max_id else max_id[0] + 1
    final_sort = sort_order if sort_order > 0 else get_next_collection_series_sort_order(db, CanvasSeries, collection_id)
    series = CanvasSeries(
        id=next_id,
        collection_id=collection_id,
        name=clean_name,
        sort_order=final_sort,
        is_active=True,
    )
    db.add(series)
    db.flush()
    if sort_order > 0:
        reorder_series_in_collection(db, CanvasSeries, collection_id, series.id, sort_order)
    db.commit()
    db.refresh(series)
    series.sets = []
    return _serialize_canvas_series_with_col(db, series)


def update_canvas_series(
    db: Session,
    series_id: int,
    name: str,
    sort_order: Optional[int] = None,
    collection_id: Optional[int] = None,
) -> CanvasSeries:
    """单事务原子修改画布系列名称、归属主题合集及合集内顺位（含重名校验与三层商城联动）。"""
    series = db.query(CanvasSeries).filter(
        CanvasSeries.id == series_id, CanvasSeries.is_deleted == False
    ).first()
    if not series:
        raise HTTPException(status_code=404, detail="画布分类系列不存在")
    clean_name = (name or "").strip()
    if not clean_name:
        raise HTTPException(status_code=400, detail="画布系列名称不能为空")

    old_cid = series.collection_id
    target_cid = collection_id if collection_id is not None else old_cid
    if target_cid is None:
        raise HTTPException(status_code=400, detail="必须指定有效主题合集归属")

    target_col = db.query(AssetCollection).filter(
        AssetCollection.id == target_cid,
        AssetCollection.is_deleted == False,
    ).first()
    if not target_col:
        raise HTTPException(status_code=400, detail=f"指定的主题合集不存在或已删除 (#{target_cid})")

    dup = db.query(CanvasSeries).filter(
        CanvasSeries.collection_id == target_cid,
        CanvasSeries.name == clean_name,
        CanvasSeries.is_deleted == False,
        CanvasSeries.id != series_id,
    ).first()
    if dup:
        raise HTTPException(status_code=400, detail=f"目标合集「{target_col.name}」下已存在同名画布系列「{clean_name}」")

    series.name = clean_name
    if old_cid != target_cid:
        series.collection_id = target_cid
        db.flush()
        desired = sort_order if (sort_order is not None and sort_order > 0) else None
        reorder_series_in_collection(
            db,
            CanvasSeries,
            collection_id=target_cid,
            current_series_id=series.id,
            desired_sort_order=desired,
            old_collection_id=old_cid,
        )
        sync_series_shop_items_active(
            db=db,
            item_type="CANVAS_SET",
            series_id=series.id,
            series_is_active=bool(target_col.is_active and series.is_active),
        )
    elif sort_order is not None and sort_order > 0:
        db.flush()
        reorder_series_in_collection(
            db,
            CanvasSeries,
            collection_id=target_cid,
            current_series_id=series.id,
            desired_sort_order=sort_order,
        )

    db.commit()
    db.refresh(series)
    return _serialize_canvas_series_with_col(db, series)


def toggle_canvas_series_active(db: Session, series_id: int) -> CanvasSeries:
    """切换画布系列启用/停用状态，并联动重算下属画布套的商城 ShopItem 上架状态。"""
    series = db.query(CanvasSeries).filter(
        CanvasSeries.id == series_id, CanvasSeries.is_deleted == False
    ).first()
    if not series:
        raise HTTPException(status_code=404, detail="画布分类系列不存在")
    series.is_active = not series.is_active
    col = db.query(AssetCollection).filter(AssetCollection.id == series.collection_id).first() if series.collection_id else None
    col_active = True if col is None else bool(col.is_active and not col.is_deleted)
    sync_series_shop_items_active(db, "CANVAS_SET", series_id, bool(col_active and series.is_active))
    db.commit()
    db.refresh(series)
    return _serialize_canvas_series_with_col(db, series)


def delete_canvas_series_cascade(db: Session, series_id: int) -> None:
    """级联软删除画布分类系列、下属画布套与图片实例，并同步下架 ShopItem。"""
    series = db.query(CanvasSeries).filter(
        CanvasSeries.id == series_id, CanvasSeries.is_deleted == False
    ).first()
    if not series:
        raise HTTPException(status_code=404, detail="画布分类系列不存在")

    has_builtin_set = db.query(CanvasSet).filter(
        CanvasSet.series_id == series_id,
        CanvasSet.id == 3001,
        CanvasSet.is_deleted == False,
    ).first()
    if series.name == "恐龙世界" or series.id == 1 or has_builtin_set:
        raise HTTPException(status_code=400, detail="系统内置画布系列（恐龙世界）不允许删除，但可以停用")

    series.is_deleted = True
    sets = db.query(CanvasSet).filter(CanvasSet.series_id == series_id).all()
    set_ids = [cset.id for cset in sets]
    if set_ids:
        db.query(CanvasSet).filter(CanvasSet.id.in_(set_ids)).update(
            {"is_deleted": True}, synchronize_session=False
        )
        db.query(CanvasInstance).filter(CanvasInstance.canvas_set_id.in_(set_ids)).update(
            {"is_deleted": True}, synchronize_session=False
        )
        soft_delete_asset_shop_items(db, "CANVAS_SET", set_ids)

    db.commit()


def sort_canvas_series(db: Session, series_ids: List[int]) -> None:
    """更新画布分类系列排序顺序 (1..N)。"""
    batch_update_sort_order(db, CanvasSeries, series_ids, commit=True)

