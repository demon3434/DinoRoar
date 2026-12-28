"""
贴纸系列与贴纸配置 CRUD、排序及统一商城联动服务。
"""

from collections import defaultdict
from typing import Optional, Set
from sqlalchemy.orm import Session
from ...models import AssetCollection, StickerSeries, StickerConfig
from ..sort_utils import (
    batch_update_sort_order,
    compact_series_sort_order,
    reorder_item_in_series,
)
from ..shop.items import (
    compute_effective_asset_active,
    get_shop_item_map,
    soft_delete_asset_shop_items,
    sync_asset_shop_item,
)
from ..shop.pricing import calculate_item_price
from ..shop.promotions import get_active_promotion_targets
from .series_crud import (
    _attach_collection_meta,
    _get_series_collection,
    create_sticker_series,
    rename_sticker_series,
    toggle_sticker_series_active,
    soft_delete_sticker_series,
    sort_sticker_series,
    cascade_delete_series,
)


def get_nested_stickers_config(
    db: Session,
    only_active: bool = True,
    apply_promo: bool = True,
    owned_sticker_ids: Optional[Set[int]] = None,
    collection_id: Optional[int] = None,
):
    """
    拉取按系列分类的嵌套贴纸列表（批量预取合集、贴纸与 ShopItem，消除 N+1 查询）。
    - only_active=False: 管理端查看全部未删除系列与贴纸（含已停用、空系列）
    - only_active=True & owned_sticker_ids is None: 仅返回合集、系列与贴纸均有效启用中的非空系列
    - only_active=True & owned_sticker_ids is not None: 策略 B 模式，返回启用中贴纸 + 用户已购停用贴纸
    - apply_promo: True 则 exchange_price 为当前促销实付价；False 则为基础原价（供 Admin 端使用）
    - collection_id: 可选仅筛选指定主题合集下的系列
    """
    active_targets = get_active_promotion_targets(db) if apply_promo else []

    col_map = {
        c.id: c
        for c in db.query(AssetCollection).filter(AssetCollection.is_deleted == False).all()
    }

    series_query = db.query(StickerSeries).filter(StickerSeries.is_deleted == False)
    if collection_id is not None:
        series_query = series_query.filter(StickerSeries.collection_id == collection_id)
    if only_active and owned_sticker_ids is None:
        series_query = series_query.filter(StickerSeries.is_active == True)

    series_list = series_query.order_by(StickerSeries.sort_order.asc(), StickerSeries.id.asc()).all()
    if not series_list:
        return []

    filtered_series_list = []
    for s in series_list:
        col = col_map.get(s.collection_id) if s.collection_id is not None else None
        col_active = True if s.collection_id is None else bool(col and col.is_active and not col.is_deleted)
        if only_active and owned_sticker_ids is None and not col_active:
            continue
        _attach_collection_meta(s, col)
        filtered_series_list.append(s)

    if not filtered_series_list:
        return []

    series_map = {s.id: s for s in filtered_series_list}
    series_ids = list(series_map.keys())
    sticker_query = db.query(StickerConfig).filter(
        StickerConfig.series_id.in_(series_ids),
        StickerConfig.is_deleted == False,
    )
    if only_active and owned_sticker_ids is None:
        sticker_query = sticker_query.filter(StickerConfig.is_active == True)

    all_stickers = sticker_query.order_by(StickerConfig.sort_order.asc()).all()

    filtered_stickers = []
    for st in all_stickers:
        parent_series = series_map.get(st.series_id)
        col_active = parent_series.collection_is_active if parent_series else True
        effective_active = bool(col_active and parent_series and parent_series.is_active and st.is_active)
        if only_active:
            if not effective_active and not (owned_sticker_ids and st.id in owned_sticker_ids):
                continue
        filtered_stickers.append(st)

    sticker_ids = [st.id for st in filtered_stickers]
    shop_item_map = get_shop_item_map(db, "STICKER", sticker_ids)

    stickers_by_series = defaultdict(list)
    for st in filtered_stickers:
        parent_series = series_map.get(st.series_id)
        col_id = parent_series.collection_id if parent_series else None
        shop_item = shop_item_map.get(st.id)
        orig = (
            shop_item.original_price
            if shop_item
            else (st.exchange_price if st.exchange_price is not None else 20)
        )
        item_id = shop_item.id if shop_item else 7000 + st.id
        price, is_sale = calculate_item_price(
            original_price=orig,
            item_type="STICKER",
            shop_item_id=item_id,
            series_id=st.series_id,
            active_targets=active_targets,
            collection_id=col_id,
        )
        st.original_price = orig
        st.is_on_sale = is_sale
        st.exchange_price = price if apply_promo else orig
        stickers_by_series[st.series_id].append(st)

    result_series = []
    for s in filtered_series_list:
        s.stickers = stickers_by_series.get(s.id, [])
        if only_active and not s.stickers:
            continue
        result_series.append(s)

    result_series.sort(key=lambda s: (s.collection_sort_order, s.sort_order, s.id))
    return result_series


def get_stickers_render_map(db: Session):
    """
    获取全量贴纸渲染元数据（含已停用、已软删除贴纸），专供存量日记渲染与编辑托盘回显，不用于商城售卖。
    """
    return db.query(StickerConfig).order_by(StickerConfig.id.asc()).all()


def reorder_stickers_in_series(
    db: Session,
    series_id: int,
    current_sticker_id: int,
    desired_sort_order: int,
):
    """顺位插入重排贴纸。"""
    reorder_item_in_series(
        db=db,
        model_cls=StickerConfig,
        target_series_id=series_id,
        current_item_id=current_sticker_id,
        desired_sort_order=desired_sort_order,
    )


def sort_stickers(db: Session, sticker_ids: list):
    """批量更新一系列贴纸的 sort_order 顺序 (1..N)。"""
    batch_update_sort_order(db, StickerConfig, sticker_ids, commit=True)


def create_sticker_record(
    db: Session,
    series_id: int,
    name: str,
    image_url: str,
    description: Optional[str],
    sort_order: int,
    exchange_price: int,
) -> StickerConfig:
    """将新建贴纸入库、重排系列序号并按系列有效状态联动 ShopItem。"""
    series = (
        db.query(StickerSeries)
        .filter(StickerSeries.id == series_id, StickerSeries.is_deleted == False)
        .first()
    )
    if not series:
        raise ValueError("指定的贴纸系列不存在")

    sticker_cfg = StickerConfig(
        series_id=series_id,
        name=name,
        image_url=image_url,
        description=description,
        sort_order=sort_order,
        exchange_price=exchange_price,
        is_active=True,
    )
    db.add(sticker_cfg)
    db.flush()
    reorder_stickers_in_series(db, series_id, sticker_cfg.id, sort_order)

    col = _get_series_collection(db, series)
    effective_active = compute_effective_asset_active(
        series_active=bool(series.is_active),
        series_deleted=bool(series.is_deleted),
        asset_active=bool(sticker_cfg.is_active),
        asset_deleted=False,
        collection_active=bool(col.is_active) if col else True,
        collection_deleted=bool(col.is_deleted) if col else False,
    )
    sync_asset_shop_item(
        db=db,
        item_type="STICKER",
        target_id=sticker_cfg.id,
        original_price=exchange_price,
        sort_order=sort_order,
        is_active=effective_active,
    )
    db.commit()
    db.refresh(sticker_cfg)
    return sticker_cfg


def toggle_sticker_active(
    db: Session,
    sticker_id: int,
    is_active: Optional[bool] = None,
) -> StickerConfig:
    """切换单张贴纸的启用/停用状态，并结合所属系列启用态联动 ShopItem.is_active。"""
    sticker = (
        db.query(StickerConfig)
        .filter(StickerConfig.id == sticker_id, StickerConfig.is_deleted == False)
        .first()
    )
    if not sticker:
        raise ValueError("指定贴纸不存在或已被删除")

    next_active = (not sticker.is_active) if is_active is None else bool(is_active)
    sticker.is_active = next_active

    series = db.query(StickerSeries).filter(StickerSeries.id == sticker.series_id).first()
    col = _get_series_collection(db, series)
    effective_active = compute_effective_asset_active(
        series_active=bool(series.is_active) if series else True,
        series_deleted=bool(series.is_deleted) if series else False,
        asset_active=bool(sticker.is_active),
        asset_deleted=bool(sticker.is_deleted),
        collection_active=bool(col.is_active) if col else True,
        collection_deleted=bool(col.is_deleted) if col else False,
    )
    sync_asset_shop_item(
        db=db,
        item_type="STICKER",
        target_id=sticker.id,
        original_price=sticker.exchange_price if sticker.exchange_price is not None else 20,
        sort_order=sticker.sort_order,
        is_active=effective_active,
    )
    db.commit()
    db.refresh(sticker)
    return sticker


def soft_delete_sticker(db: Session, sticker_id: int):
    """逻辑软删除指定贴纸，联动软删关联 ShopItem 并紧凑重排该系列剩余贴纸。"""
    sticker = (
        db.query(StickerConfig)
        .filter(StickerConfig.id == sticker_id, StickerConfig.is_deleted == False)
        .first()
    )
    if not sticker:
        raise ValueError("指定贴纸不存在或已被删除")

    series = db.query(StickerSeries).filter(StickerSeries.id == sticker.series_id).first()
    if series and (series.name == "3D恐龙" or series.id == 1):
        raise ValueError("系统内置贴纸不允许删除，但可以停用")

    sticker.is_deleted = True
    soft_delete_asset_shop_items(db, "STICKER", [sticker_id])
    compact_series_sort_order(db, StickerConfig, sticker.series_id, exclude_id=sticker_id)
    db.commit()
    return sticker


def update_sticker(
    db: Session,
    sticker_id: int,
    name: str,
    exchange_price: int,
    sort_order: int,
    description: str = None,
    image_url: str = None,
):
    """修改单个贴纸的配置参数与图片（支持顺位插入重排）。"""
    sticker = (
        db.query(StickerConfig)
        .filter(StickerConfig.id == sticker_id, StickerConfig.is_deleted == False)
        .first()
    )
    if not sticker:
        raise ValueError("指定贴纸配置不存在或已被删除")
    sticker.name = name
    sticker.exchange_price = exchange_price
    if description is not None:
        sticker.description = description
    if image_url:
        sticker.image_url = image_url

    reorder_stickers_in_series(db, sticker.series_id, sticker.id, sort_order)

    series = db.query(StickerSeries).filter(StickerSeries.id == sticker.series_id).first()
    col = _get_series_collection(db, series)
    effective_active = compute_effective_asset_active(
        series_active=bool(series.is_active) if series else True,
        series_deleted=bool(series.is_deleted) if series else False,
        asset_active=bool(sticker.is_active),
        asset_deleted=bool(sticker.is_deleted),
        collection_active=bool(col.is_active) if col else True,
        collection_deleted=bool(col.is_deleted) if col else False,
    )
    sync_asset_shop_item(
        db=db,
        item_type="STICKER",
        target_id=sticker.id,
        original_price=exchange_price,
        sort_order=sort_order,
        is_active=effective_active,
    )
    db.commit()
    db.refresh(sticker)
    return sticker


def batch_delete_stickers(db: Session, sticker_ids: list) -> int:
    """批量软删除贴纸项、同步下架关联 ShopItem，并紧凑重排涉及系列的剩余贴纸。"""
    stickers = (
        db.query(StickerConfig)
        .filter(StickerConfig.id.in_(sticker_ids), StickerConfig.is_deleted == False)
        .all()
    )
    if not stickers:
        return 0

    series_ids = {st.series_id for st in stickers if st.series_id is not None}
    series_map = {
        s.id: s
        for s in db.query(StickerSeries).filter(StickerSeries.id.in_(series_ids)).all()
    } if series_ids else {}

    deletable_stickers = []
    has_builtin = False
    for st in stickers:
        s = series_map.get(st.series_id)
        if s and (s.name == "3D恐龙" or s.id == 1):
            has_builtin = True
            continue
        deletable_stickers.append(st)

    if not deletable_stickers:
        if has_builtin:
            raise ValueError("选中的贴纸均为系统内置贴纸，不允许删除，但可以停用")
        return 0

    affected_series_ids = set()
    deleted_ids = []
    for st in deletable_stickers:
        st.is_deleted = True
        affected_series_ids.add(st.series_id)
        deleted_ids.append(st.id)

    soft_delete_asset_shop_items(db, "STICKER", deleted_ids)
    db.flush()

    for s_id in affected_series_ids:
        compact_series_sort_order(db, StickerConfig, s_id)

    db.commit()
    return len(deleted_ids)
