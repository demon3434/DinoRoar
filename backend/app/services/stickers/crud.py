"""
贴纸系列与贴纸配置 CRUD、排序及统一商城联动服务。
"""

from collections import defaultdict
from sqlalchemy.orm import Session
from ...models import StickerSeries, StickerConfig
from ..sort_utils import (
    batch_update_sort_order,
    compact_series_sort_order,
    reorder_item_in_series,
)
from ..shop.items import get_shop_item_map, soft_delete_asset_shop_items
from ..shop.pricing import calculate_item_price
from ..shop.promotions import get_active_promotion_targets


def get_nested_stickers_config(db: Session, apply_promo: bool = True):
    """
    拉取按系列分类的嵌套贴纸列表（批量预取贴纸与 ShopItem，消除 N+1 查询）。
    apply_promo: True 则 exchange_price 为当前促销实付价；False 则为基础原价（供 Admin 端使用）
    """
    active_targets = get_active_promotion_targets(db) if apply_promo else []

    series_list = (
        db.query(StickerSeries)
        .filter(StickerSeries.is_deleted == False)
        .order_by(StickerSeries.sort_order.asc())
        .all()
    )
    if not series_list:
        return []

    series_ids = [s.id for s in series_list]
    all_stickers = (
        db.query(StickerConfig)
        .filter(
            StickerConfig.series_id.in_(series_ids),
            StickerConfig.is_deleted == False,
        )
        .order_by(StickerConfig.sort_order.asc())
        .all()
    )

    sticker_ids = [st.id for st in all_stickers]
    shop_item_map = get_shop_item_map(db, "STICKER", sticker_ids)

    stickers_by_series = defaultdict(list)
    for st in all_stickers:
        shop_item = shop_item_map.get(st.id)
        orig = shop_item.original_price if shop_item else (st.exchange_price or 20)
        item_id = shop_item.id if shop_item else 7000 + st.id
        price, is_sale = calculate_item_price(
            original_price=orig,
            item_type="STICKER",
            shop_item_id=item_id,
            series_id=st.series_id,
            active_targets=active_targets,
        )
        st.original_price = orig
        st.is_on_sale = is_sale
        st.exchange_price = price if apply_promo else orig
        stickers_by_series[st.series_id].append(st)

    for s in series_list:
        s.stickers = stickers_by_series.get(s.id, [])
    return series_list


def reorder_stickers_in_series(
    db: Session,
    series_id: int,
    current_sticker_id: int,
    desired_sort_order: int,
):
    """顺位插入重排贴纸"""
    reorder_item_in_series(
        db=db,
        model_cls=StickerConfig,
        target_series_id=series_id,
        current_item_id=current_sticker_id,
        desired_sort_order=desired_sort_order,
    )


def sort_stickers(db: Session, sticker_ids: list):
    """批量更新一系列贴纸的 sort_order 顺序 (1..N)"""
    batch_update_sort_order(db, StickerConfig, sticker_ids, commit=True)


def rename_sticker_series(db: Session, series_id: int, new_name: str):
    """重命名分类系列"""
    series = (
        db.query(StickerSeries)
        .filter(StickerSeries.id == series_id, StickerSeries.is_deleted == False)
        .first()
    )
    if not series:
        raise ValueError("指定分类系列不存在")
    series.name = new_name
    db.commit()
    return series


def toggle_sticker_series_active(db: Session, series_id: int, is_active: bool):
    """切换分类系列的停启用状态"""
    series = (
        db.query(StickerSeries)
        .filter(StickerSeries.id == series_id, StickerSeries.is_deleted == False)
        .first()
    )
    if not series:
        raise ValueError("指定分类系列不存在")
    series.is_active = is_active
    db.commit()
    return series


def soft_delete_sticker(db: Session, sticker_id: int):
    """逻辑软删除指定贴纸，联动软删关联 ShopItem 并紧凑重排该系列剩余贴纸"""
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


def soft_delete_sticker_series(db: Session, series_id: int):
    """逻辑软删除分类系列，若有未删除贴纸则强拦截抛异常"""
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
    """批量更新系列分类文件夹之间的 sort_order 顺序 (1..N)"""
    batch_update_sort_order(db, StickerSeries, series_ids, commit=True)


def update_sticker(
    db: Session,
    sticker_id: int,
    name: str,
    exchange_price: int,
    sort_order: int,
    description: str = None,
    image_url: str = None,
):
    """修改单个贴纸的配置参数与图片（支持顺位插入重排）"""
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
    db.commit()
    db.refresh(sticker)
    return sticker


def cascade_delete_series(db: Session, series_id: int) -> bool:
    """级联软删除贴纸系列、下属所有贴纸并同步下架关联 ShopItem"""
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


def batch_delete_stickers(db: Session, sticker_ids: list) -> int:
    """批量软删除贴纸项、同步下架关联 ShopItem，并紧凑重排涉及系列的剩余贴纸"""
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
