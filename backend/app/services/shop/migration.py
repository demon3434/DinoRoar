"""
手账商城数据平滑迁移服务
负责在系统启动时自动检测并将贴纸、画布等领域资产的售价与上架状态
无损同步注册至统一商品销售表 (shop_items) 中，确保向后兼容与平滑演进。
"""

import logging
from sqlalchemy.orm import Session
from sqlalchemy import func
from ...models import AssetCollection, StickerConfig, StickerSeries, CanvasSet, CanvasSeries, ShopItem


logger = logging.getLogger(__name__)

SHOP_ITEM_START_ID = 7001


def compute_effective_asset_active(
    series_active: bool,
    series_deleted: bool,
    asset_active: bool,
    asset_deleted: bool,
    collection_active: bool = True,
    collection_deleted: bool = False,
) -> bool:
    """计算资产在统一商城中的真实有效在售状态（主题合集、父系列与子资产三层必须均启用且未软删除）。"""
    return bool(
        collection_active
        and not collection_deleted
        and series_active
        and not series_deleted
        and asset_active
        and not asset_deleted
    )


def get_next_shop_item_id(db: Session) -> int:
    """获取下一个可用的统一商品 ID（7001 起步）"""
    max_id = db.query(func.max(ShopItem.id)).scalar()
    if max_id is None or max_id < SHOP_ITEM_START_ID - 1:
        return SHOP_ITEM_START_ID
    return max_id + 1


def _sync_single_shop_item(
    db: Session,
    item_type: str,
    target_id: int,
    original_price: int,
    sort_order: int,
    effective_active: bool,
) -> bool:
    """补齐或校准单条资产对应的统一商品状态，若有变更返回 True。"""
    existing_item = db.query(ShopItem).filter(
        ShopItem.item_type == item_type,
        ShopItem.target_id == target_id,
    ).first()

    if not existing_item:
        db.add(ShopItem(
            id=get_next_shop_item_id(db),
            item_type=item_type,
            target_id=target_id,
            original_price=original_price,
            sort_order=sort_order,
            is_active=effective_active,
            is_deleted=False,
        ))
        db.flush()
        return True

    if existing_item.is_active != effective_active or existing_item.is_deleted:
        existing_item.is_active = effective_active
        existing_item.is_deleted = False
        db.flush()
        return True
    return False


def migrate_shop_items(db: Session) -> int:
    """
    无损平滑迁移并校准现有资产至统一商品表 shop_items（含父系列启停联动校准）
    返回新增或校准的商品数量
    """
    synced_count = 0

    collection_map = {
        c.id: (bool(c.is_active), bool(c.is_deleted))
        for c in db.query(AssetCollection).all()
    }
    sticker_series_map = {
        s.id: (bool(s.is_active), bool(s.is_deleted), s.collection_id)
        for s in db.query(StickerSeries).all()
    }
    canvas_series_map = {
        s.id: (bool(s.is_active), bool(s.is_deleted), s.collection_id)
        for s in db.query(CanvasSeries).all()
    }

    # 1. 迁移并校准贴纸资产 (STICKER)
    stickers = db.query(StickerConfig).filter(StickerConfig.is_deleted == False).all()
    for sticker in stickers:
        s_active, s_deleted, col_id = (
            sticker_series_map.get(sticker.series_id, (True, False, None))
            if sticker.series_id is not None
            else (True, False, None)
        )
        c_active, c_deleted = collection_map.get(col_id, (True, False)) if col_id is not None else (True, False)
        effective_active = compute_effective_asset_active(
            series_active=s_active,
            series_deleted=s_deleted,
            asset_active=bool(sticker.is_active if sticker.is_active is not None else True),
            asset_deleted=False,
            collection_active=c_active,
            collection_deleted=c_deleted,
        )
        raw_p = getattr(sticker, "exchange_price", None)
        price = raw_p if raw_p is not None else 20
        if _sync_single_shop_item(
            db=db,
            item_type="STICKER",
            target_id=sticker.id,
            original_price=price,
            sort_order=sticker.sort_order or 0,
            effective_active=effective_active,
        ):
            synced_count += 1

    # 2. 迁移并校准画布套件资产 (CANVAS_SET)
    canvases = db.query(CanvasSet).filter(CanvasSet.is_deleted == False).all()
    for canvas in canvases:
        s_active, s_deleted, col_id = (
            canvas_series_map.get(canvas.series_id, (True, False, None))
            if canvas.series_id is not None
            else (True, False, None)
        )
        c_active, c_deleted = collection_map.get(col_id, (True, False)) if col_id is not None else (True, False)
        effective_active = compute_effective_asset_active(
            series_active=s_active,
            series_deleted=s_deleted,
            asset_active=bool(canvas.is_active if canvas.is_active is not None else True),
            asset_deleted=False,
            collection_active=c_active,
            collection_deleted=c_deleted,
        )
        raw_cp = getattr(canvas, "exchange_price", None)
        price = raw_cp if raw_cp is not None else 50
        if _sync_single_shop_item(
            db=db,
            item_type="CANVAS_SET",
            target_id=canvas.id,
            original_price=price,
            sort_order=canvas.sort_order or 0,
            effective_active=effective_active,
        ):
            synced_count += 1

    if synced_count > 0:
        db.commit()
        logger.info(f"[ShopMigration] 成功自动无损同步并校准 {synced_count} 个存量资产到 shop_items 统一商品表")

    return synced_count
