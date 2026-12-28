"""
主题合集 CRUD、多品类计数与促销汇总、防误删保护及跨合集系列迁移服务。
"""

from collections import defaultdict
from typing import Optional, List, Set
from sqlalchemy import func
from sqlalchemy.orm import Session

from ...models import (
    AssetCollection,
    StickerSeries,
    CanvasSeries,
)
from ..sort_utils import (
    batch_update_sort_order,
    compact_collection_series_sort_order,
    compact_global_sort_order,
    get_next_collection_series_sort_order,
    reorder_global_item,
)
from ..shop.items import sync_collection_shop_items_active, sync_series_shop_items_active
from .query import list_collections  # noqa: F401 向后兼容重导出
from .storage import save_collection_cover_bytes

COLLECTION_START_ID = 8001


def get_next_collection_id(db: Session) -> int:
    """获取下一个主题合集自增 ID（8001 起步）。"""
    max_id = db.query(func.max(AssetCollection.id)).scalar()
    if max_id is None or max_id < COLLECTION_START_ID - 1:
        return COLLECTION_START_ID
    return int(max_id) + 1


def get_next_collection_sort_order(db: Session) -> int:
    """获取新建主题合集默认尾部排序号。"""
    max_sort = db.query(func.max(AssetCollection.sort_order)).filter(
        AssetCollection.is_deleted == False
    ).scalar()
    return int(max_sort or 0) + 1


def get_collection_or_raise(db: Session, collection_id: int) -> AssetCollection:
    col = db.query(AssetCollection).filter(
        AssetCollection.id == collection_id,
        AssetCollection.is_deleted == False,
    ).first()
    if not col:
        raise ValueError(f"指定的主题合集不存在或已删除 (#{collection_id})")
    return col


def _check_collection_name_unique(db: Session, name: str, exclude_id: Optional[int] = None) -> str:
    clean_name = (name or "").strip()
    if not clean_name:
        raise ValueError("主题合集名称不能为空")
    query = db.query(AssetCollection).filter(
        AssetCollection.name == clean_name,
        AssetCollection.is_deleted == False,
    )
    if exclude_id is not None:
        query = query.filter(AssetCollection.id != exclude_id)
    if query.first():
        raise ValueError(f"已存在同名主题合集「{clean_name}」")
    return clean_name


def create_collection(
    db: Session,
    name: str,
    description: Optional[str] = None,
    sort_order: int = 0,
    cover_bytes: Optional[bytes] = None,
    cover_image_url: Optional[str] = None,
) -> AssetCollection:
    clean_name = _check_collection_name_unique(db, name)
    new_id = get_next_collection_id(db)

    saved_cover_url = cover_image_url
    if cover_bytes is not None:
        saved_cover_url = save_collection_cover_bytes(new_id, cover_bytes)

    col = AssetCollection(
        id=new_id,
        name=clean_name,
        description=(description or "").strip() or None,
        cover_image_url=saved_cover_url,
        sort_order=sort_order if sort_order > 0 else 999999,
        is_active=True,
        is_deleted=False,
    )
    db.add(col)
    db.flush()
    if sort_order > 0:
        reorder_global_item(db, AssetCollection, col.id, sort_order)
    else:
        compact_global_sort_order(db, AssetCollection)
    db.commit()
    db.refresh(col)
    return col


def update_collection(
    db: Session,
    collection_id: int,
    name: Optional[str] = None,
    description: Optional[str] = None,
    sort_order: Optional[int] = None,
    cover_bytes: Optional[bytes] = None,
) -> AssetCollection:
    col = get_collection_or_raise(db, collection_id)
    if name is not None:
        col.name = _check_collection_name_unique(db, name, exclude_id=collection_id)
    if description is not None:
        col.description = description.strip() or None
    if cover_bytes is not None:
        col.cover_image_url = save_collection_cover_bytes(collection_id, cover_bytes)
    db.flush()
    if sort_order is not None:
        reorder_global_item(db, AssetCollection, col.id, max(1, int(sort_order)))
    db.commit()
    db.refresh(col)
    return col


def reorder_collections(db: Session, ordered_ids: List[int]) -> None:
    if not ordered_ids:
        return
    batch_update_sort_order(db, AssetCollection, ordered_ids, commit=True)


def toggle_collection_active(
    db: Session,
    collection_id: int,
    desired_state: Optional[bool] = None,
) -> AssetCollection:
    col = get_collection_or_raise(db, collection_id)
    col.is_active = desired_state if desired_state is not None else (not col.is_active)
    sync_collection_shop_items_active(db, collection_id=col.id, collection_is_active=col.is_active)
    db.commit()
    db.refresh(col)
    return col


def delete_collection(db: Session, collection_id: int) -> None:
    col = get_collection_or_raise(db, collection_id)
    st_count = db.query(StickerSeries).filter(
        StickerSeries.collection_id == collection_id,
        StickerSeries.is_deleted == False,
    ).count()
    cv_count = db.query(CanvasSeries).filter(
        CanvasSeries.collection_id == collection_id,
        CanvasSeries.is_deleted == False,
    ).count()
    if st_count > 0 or cv_count > 0:
        raise ValueError(
            f"无法删除主题合集「{col.name}」：其下仍包含 {st_count} 个贴纸系列与 {cv_count} 个画布系列，请先迁移或删除后再操作"
        )
    col.is_deleted = True
    col.is_active = False
    db.flush()
    compact_global_sort_order(db, AssetCollection, exclude_id=col.id)
    db.commit()


def move_series_to_collection(
    db: Session,
    asset_kind: str,
    series_ids: List[int],
    target_collection_id: int,
) -> int:
    """
    将单个或多个贴纸/画布系列原子迁移至目标主题合集，
    校验目标合集内无重名冲突、追加末尾顺位、紧凑重排源合集并同步 ShopItem 启用态。
    """
    target_col = get_collection_or_raise(db, target_collection_id)
    if asset_kind == "STICKER":
        model_cls = StickerSeries
    elif asset_kind == "CANVAS_SET":
        model_cls = CanvasSeries
    else:
        raise ValueError(f"不支持的资产类型: {asset_kind}")

    series_rows = (
        db.query(model_cls)
        .filter(model_cls.id.in_(series_ids), model_cls.is_deleted == False)
        .order_by(model_cls.sort_order.asc(), model_cls.id.asc())
        .all()
    )
    if not series_rows:
        raise ValueError("未找到需要迁移的系列")

    existing_target_names = {
        row[0]
        for row in db.query(model_cls.name).filter(
            model_cls.collection_id == target_col.id,
            model_cls.is_deleted == False,
        ).all()
    }

    old_collection_ids: Set[int] = set()
    next_sort = get_next_collection_series_sort_order(db, model_cls, target_col.id)
    moved_count = 0

    for ser in series_rows:
        if ser.collection_id == target_col.id:
            continue
        if ser.name in existing_target_names:
            raise ValueError(f"目标合集「{target_col.name}」中已存在同名系列「{ser.name}」，请先重命名后再移动")
        if ser.collection_id is not None:
            old_collection_ids.add(ser.collection_id)
        ser.collection_id = target_col.id
        ser.sort_order = next_sort
        next_sort += 1
        existing_target_names.add(ser.name)
        sync_series_shop_items_active(
            db=db,
            item_type=asset_kind,
            series_id=ser.id,
            series_is_active=bool(target_col.is_active and ser.is_active),
        )
        moved_count += 1

    for old_cid in old_collection_ids:
        compact_collection_series_sort_order(db, model_cls, old_cid)

    db.commit()
    return moved_count

