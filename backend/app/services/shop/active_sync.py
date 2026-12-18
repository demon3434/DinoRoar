"""
统一商城商品状态联动与可购买性校验服务（三层有效态：主题合集 × 系列 × 单品）。
"""

from typing import List, Optional
from sqlalchemy.orm import Session

from ...models import (
    ShopItem,
    AssetCollection,
    StickerSeries,
    StickerConfig,
    CanvasSeries,
    CanvasSet,
    CanvasInstance,
)


def is_collection_active(db: Session, collection_id: Optional[int]) -> bool:
    """校验主题合集启用态（兼容无 collection_id 的早期隔离单测夹具）。"""
    if collection_id is None:
        return True
    col = db.query(AssetCollection).filter(
        AssetCollection.id == collection_id,
        AssetCollection.is_deleted == False,
        AssetCollection.is_active == True,
    ).first()
    return col is not None


def set_asset_shop_items_active(
    db: Session,
    item_type: str,
    target_ids: List[int],
    is_active: bool,
) -> None:
    """批量同步上下架关联的统一商品条目（由调用方统一 commit）。"""
    if not target_ids:
        return
    db.query(ShopItem).filter(
        ShopItem.item_type == item_type,
        ShopItem.target_id.in_(target_ids),
    ).update({"is_active": is_active}, synchronize_session=False)


def sync_series_shop_items_active(
    db: Session,
    item_type: str,
    series_id: int,
    series_is_active: bool,
) -> None:
    """
    系列启停时按所属主题合集 + 系列 + 单个资产三层状态重算 ShopItem.is_active：
    确保重新启用系列或合集时，先前单独停用的子项仍保持停用而不被误复活。
    """
    if item_type == "STICKER":
        ser = db.query(StickerSeries).filter(StickerSeries.id == series_id).first()
        col_active = is_collection_active(db, ser.collection_id if ser else None)
        assets = db.query(StickerConfig.id, StickerConfig.is_active).filter(
            StickerConfig.series_id == series_id,
            StickerConfig.is_deleted == False,
        ).all()
    elif item_type == "CANVAS_SET":
        ser = db.query(CanvasSeries).filter(CanvasSeries.id == series_id).first()
        col_active = is_collection_active(db, ser.collection_id if ser else None)
        assets = db.query(CanvasSet.id, CanvasSet.is_active).filter(
            CanvasSet.series_id == series_id,
            CanvasSet.is_deleted == False,
        ).all()
    else:
        return

    parent_ok = bool(col_active and series_is_active)
    active_ids = [aid for aid, a_active in assets if parent_ok and a_active]
    inactive_ids = [aid for aid, a_active in assets if not (parent_ok and a_active)]
    set_asset_shop_items_active(db, item_type, active_ids, True)
    set_asset_shop_items_active(db, item_type, inactive_ids, False)


def sync_collection_shop_items_active(
    db: Session,
    collection_id: int,
    collection_is_active: bool,
) -> None:
    """
    主题合集启停时按三层有效态重算下属全部贴纸与画布套件对应的 ShopItem.is_active，
    绝不修改下属系列与单品自身的 is_active 原值。
    """
    st_series_list = db.query(StickerSeries).filter(
        StickerSeries.collection_id == collection_id,
        StickerSeries.is_deleted == False,
    ).all()
    if st_series_list:
        st_ser_active_map = {s.id: bool(s.is_active) for s in st_series_list}
        stickers = db.query(StickerConfig.id, StickerConfig.series_id, StickerConfig.is_active).filter(
            StickerConfig.series_id.in_(list(st_ser_active_map.keys())),
            StickerConfig.is_deleted == False,
        ).all()
        st_active_ids = [
            sid for sid, ser_id, a_active in stickers
            if collection_is_active and st_ser_active_map.get(ser_id, False) and a_active
        ]
        st_inactive_ids = [
            sid for sid, ser_id, a_active in stickers
            if not (collection_is_active and st_ser_active_map.get(ser_id, False) and a_active)
        ]
        set_asset_shop_items_active(db, "STICKER", st_active_ids, True)
        set_asset_shop_items_active(db, "STICKER", st_inactive_ids, False)

    cv_series_list = db.query(CanvasSeries).filter(
        CanvasSeries.collection_id == collection_id,
        CanvasSeries.is_deleted == False,
    ).all()
    if cv_series_list:
        cv_ser_active_map = {s.id: bool(s.is_active) for s in cv_series_list}
        csets = db.query(CanvasSet.id, CanvasSet.series_id, CanvasSet.is_active).filter(
            CanvasSet.series_id.in_(list(cv_ser_active_map.keys())),
            CanvasSet.is_deleted == False,
        ).all()
        cv_active_ids = [
            cid for cid, ser_id, a_active in csets
            if collection_is_active and cv_ser_active_map.get(ser_id, False) and a_active
        ]
        cv_inactive_ids = [
            cid for cid, ser_id, a_active in csets
            if not (collection_is_active and cv_ser_active_map.get(ser_id, False) and a_active)
        ]
        set_asset_shop_items_active(db, "CANVAS_SET", cv_active_ids, True)
        set_asset_shop_items_active(db, "CANVAS_SET", cv_inactive_ids, False)


def is_sticker_purchasable(db: Session, sticker: Optional[StickerConfig]) -> bool:
    """校验贴纸自身、所属系列及所属主题合集是否均处于有效在售状态。"""
    if not sticker or sticker.is_deleted or not sticker.is_active:
        return False
    if sticker.series_id is None:
        return True
    series = db.query(StickerSeries).filter(
        StickerSeries.id == sticker.series_id,
        StickerSeries.is_deleted == False,
        StickerSeries.is_active == True,
    ).first()
    if not series:
        return False
    return is_collection_active(db, series.collection_id)


def is_canvas_set_purchasable(db: Session, cset: Optional[CanvasSet]) -> bool:
    """校验画布套件、所属系列、所属主题合集及至少一个比例实例是否均处于有效在售状态。"""
    if not cset or cset.is_deleted or not cset.is_active:
        return False
    if cset.series_id is not None:
        series = db.query(CanvasSeries).filter(
            CanvasSeries.id == cset.series_id,
            CanvasSeries.is_deleted == False,
            CanvasSeries.is_active == True,
        ).first()
        if not series or not is_collection_active(db, series.collection_id):
            return False
    has_instance = db.query(CanvasInstance.id).filter(
        CanvasInstance.canvas_set_id == cset.id,
        CanvasInstance.is_deleted == False,
        CanvasInstance.is_active == True,
    ).first() is not None
    return has_instance


def soft_delete_asset_shop_items(
    db: Session,
    item_type: str,
    target_ids: List[int],
) -> None:
    """批量软删除并下架关联的统一商品条目（由调用方统一 commit）。"""
    if not target_ids:
        return
    db.query(ShopItem).filter(
        ShopItem.item_type == item_type,
        ShopItem.target_id.in_(target_ids),
    ).update({"is_deleted": True, "is_active": False}, synchronize_session=False)

