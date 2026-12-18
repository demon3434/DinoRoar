"""
贴纸系列 CRUD、同合集重名校验、停启用联动及级联删除服务。
"""

from typing import Optional
from sqlalchemy.orm import Session
from ...models import AssetCollection, StickerSeries, StickerConfig
from ..sort_utils import (
    batch_update_sort_order,
    get_next_collection_series_sort_order,
    reorder_series_in_collection,
)
from ..shop.items import (
    soft_delete_asset_shop_items,
    sync_series_shop_items_active,
)


def _attach_collection_meta(series_obj: StickerSeries, col: Optional[AssetCollection]) -> None:
    """为贴纸系列对象附加所属主题合集透传属性，供 Pydantic 响应序列化。"""
    series_obj.collection_name = col.name if col else None
    series_obj.collection_sort_order = col.sort_order if col else 0
    series_obj.collection_is_active = bool(col.is_active and not col.is_deleted) if col else True
    series_obj.collection_cover_image_url = col.cover_image_url if col else None


def _get_series_collection(db: Session, series: Optional[StickerSeries]) -> Optional[AssetCollection]:
    """根据系列的 collection_id 查询所属主题合集实体。"""
    if not series or series.collection_id is None:
        return None
    return db.query(AssetCollection).filter(AssetCollection.id == series.collection_id).first()


def create_sticker_series(db: Session, collection_id: int, name: str, sort_order: int = 0) -> StickerSeries:
    """在指定主题合集下创建贴纸系列，强制校验合集存在且同合集内不重名。"""
    col = db.query(AssetCollection).filter(
        AssetCollection.id == collection_id,
        AssetCollection.is_deleted == False,
    ).first()
    if not col:
        raise ValueError("指定的主题合集不存在或已删除")

    clean_name = (name or "").strip()
    if not clean_name:
        raise ValueError("贴纸系列名称不能为空")

    dup = db.query(StickerSeries).filter(
        StickerSeries.collection_id == collection_id,
        StickerSeries.name == clean_name,
        StickerSeries.is_deleted == False,
    ).first()
    if dup:
        raise ValueError(f"主题合集「{col.name}」下已存在同名系列「{clean_name}」")

    max_id = db.query(StickerSeries.id).order_by(StickerSeries.id.desc()).first()
    next_id = 101
    if max_id and max_id[0] >= 101:
        next_id = max_id[0] + 1

    final_sort = sort_order if sort_order > 0 else get_next_collection_series_sort_order(db, StickerSeries, collection_id)
    series = StickerSeries(
        id=next_id,
        collection_id=collection_id,
        name=clean_name,
        sort_order=final_sort,
        is_active=True,
    )
    db.add(series)
    db.flush()
    if sort_order > 0:
        reorder_series_in_collection(db, StickerSeries, collection_id, series.id, sort_order)
    db.commit()
    db.refresh(series)
    _attach_collection_meta(series, col)
    series.stickers = []
    return series


def rename_sticker_series(
    db: Session,
    series_id: int,
    new_name: str,
    collection_id: Optional[int] = None,
    sort_order: Optional[int] = None,
):
    """单事务原子修改贴纸系列名称、归属主题合集及合集内排序顺位（含重名校验与三层商城联动）。"""
    series = (
        db.query(StickerSeries)
        .filter(StickerSeries.id == series_id, StickerSeries.is_deleted == False)
        .first()
    )
    if not series:
        raise ValueError("指定分类系列不存在")
    clean_name = (new_name or "").strip()
    if not clean_name:
        raise ValueError("贴纸系列名称不能为空")

    old_cid = series.collection_id
    target_cid = collection_id if collection_id is not None else old_cid
    if target_cid is None:
        raise ValueError("必须指定有效主题合集归属")

    target_col = db.query(AssetCollection).filter(
        AssetCollection.id == target_cid,
        AssetCollection.is_deleted == False,
    ).first()
    if not target_col:
        raise ValueError(f"指定的主题合集不存在或已删除 (#{target_cid})")

    dup = db.query(StickerSeries).filter(
        StickerSeries.collection_id == target_cid,
        StickerSeries.name == clean_name,
        StickerSeries.is_deleted == False,
        StickerSeries.id != series_id,
    ).first()
    if dup:
        raise ValueError(f"目标合集「{target_col.name}」下已存在同名系列「{clean_name}」")

    series.name = clean_name
    moved_collection = (old_cid != target_cid)
    if moved_collection:
        series.collection_id = target_cid
        db.flush()
        desired = sort_order if (sort_order is not None and sort_order > 0) else None
        reorder_series_in_collection(
            db,
            StickerSeries,
            collection_id=target_cid,
            current_series_id=series.id,
            desired_sort_order=desired,
            old_collection_id=old_cid,
        )
        sync_series_shop_items_active(
            db=db,
            item_type="STICKER",
            series_id=series.id,
            series_is_active=bool(target_col.is_active and series.is_active),
        )
    elif sort_order is not None and sort_order > 0:
        db.flush()
        reorder_series_in_collection(
            db,
            StickerSeries,
            collection_id=target_cid,
            current_series_id=series.id,
            desired_sort_order=sort_order,
        )

    db.commit()
    db.refresh(series)
    _attach_collection_meta(series, target_col)
    return series


def toggle_sticker_series_active(db: Session, series_id: int, is_active: bool):
    """切换分类系列的停启用状态，并联动重算下属贴纸的商城 ShopItem 上架状态。"""
    series = (
        db.query(StickerSeries)
        .filter(StickerSeries.id == series_id, StickerSeries.is_deleted == False)
        .first()
    )
    if not series:
        raise ValueError("指定分类系列不存在")
    series.is_active = is_active
    col = _get_series_collection(db, series)
    col_active = True if col is None else bool(col.is_active and not col.is_deleted)
    sync_series_shop_items_active(db, "STICKER", series_id, bool(col_active and is_active))
    db.commit()
    _attach_collection_meta(series, col)
    return series


def soft_delete_sticker_series(db: Session, series_id: int):
    """逻辑软删除分类系列，若有未删除贴纸则强拦截抛异常。"""
    series = (
        db.query(StickerSeries)
        .filter(StickerSeries.id == series_id, StickerSeries.is_deleted == False)
        .first()
    )
    if not series:
        raise ValueError("指定分类系列不存在或已被删除")

    if series.name == "3D恐龙" or series.id == 1:
        raise ValueError("系统内置贴纸系列不允许删除，但可以停用")

    active_count = (
        db.query(StickerConfig)
        .filter(StickerConfig.series_id == series_id, StickerConfig.is_deleted == False)
        .count()
    )
    if active_count > 0:
        raise ValueError("该系列下还有未删除的贴纸，请先删除该系列下的所有贴纸")

    series.is_deleted = True
    db.commit()
    return series


def sort_sticker_series(db: Session, series_ids: list):
    """批量更新系列分类文件夹之间的 sort_order 顺序 (1..N)。"""
    batch_update_sort_order(db, StickerSeries, series_ids, commit=True)


def cascade_delete_series(db: Session, series_id: int) -> bool:
    """级联软删除贴纸系列、下属所有贴纸并同步下架关联 ShopItem。"""
    series = db.query(StickerSeries).filter(StickerSeries.id == series_id).first()
    if not series:
        return False
    if series.name == "3D恐龙" or series.id == 1:
        raise ValueError("系统内置贴纸系列不允许删除，但可以停用")

    sticker_ids = [
        row[0]
        for row in db.query(StickerConfig.id).filter(StickerConfig.series_id == series_id).all()
    ]
    series.is_deleted = True
    if sticker_ids:
        db.query(StickerConfig).filter(StickerConfig.id.in_(sticker_ids)).update(
            {StickerConfig.is_deleted: True}, synchronize_session=False
        )
        soft_delete_asset_shop_items(db, "STICKER", sticker_ids)

    db.commit()
    return True

