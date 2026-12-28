"""
主题合集列表查询与统计聚合服务：
- 管理端（for_admin=True）使用纯 SQL GROUP BY 聚合，零全表 ORM 实例化、零无用实例表扫描；
- C 端（for_admin=False）按品类剪枝无关表、采用标量元组列读取，并在已登录态直接计算已拥有在售款式数。
"""

from collections import defaultdict
from typing import Dict, List, Optional, Set, Tuple
from sqlalchemy import and_, func
from sqlalchemy.orm import Session

from ...models import (
    AssetCollection,
    CanvasInstance,
    CanvasSeries,
    CanvasSet,
    ShopItem,
    StickerConfig,
    StickerSeries,
    User,
)
from ..shop.pricing import calculate_item_price
from ..shop.promotions import get_active_promotion_targets


def _parse_owned_sticker_ids(raw_inventory: Optional[str]) -> Set[int]:
    if not raw_inventory:
        return set()
    owned: Set[int] = set()
    for seg in str(raw_inventory).split(","):
        if ":" in seg:
            sid_str, cnt_str = seg.split(":", 1)
            try:
                if int(cnt_str.strip()) > 0:
                    owned.add(int(sid_str.strip()))
            except ValueError:
                pass
    return owned


def _parse_owned_canvas_ids(raw_inventory: Optional[str]) -> Set[int]:
    if not raw_inventory:
        return set()
    owned: Set[int] = set()
    for seg in str(raw_inventory).split(","):
        cleaned = seg.strip()
        if cleaned.isdigit():
            owned.add(int(cleaned))
    return owned


def _has_active_promo_for_assets(
    active_targets: list,
    col_id: int,
    sticker_pairs: List[Tuple[int, int, Optional[int]]],
    canvas_pairs: List[Tuple[int, int, Optional[int]]],
    shop_item_map: Dict[Tuple[str, int], Tuple[int, int]],
    asset_type: Optional[str],
) -> bool:
    """判定合集在指定（或全部）品类下是否存在至少 1 件正在打折的在售商品。"""
    if not active_targets:
        return False

    if asset_type in (None, "STICKER"):
        for st_id, ser_id, exchange_price in sticker_pairs:
            shop_meta = shop_item_map.get(("STICKER", st_id))
            if shop_meta is not None:
                item_id, orig = shop_meta
            else:
                item_id = 7000 + st_id
                orig = exchange_price if exchange_price is not None else 20
            _, is_sale = calculate_item_price(
                original_price=orig,
                item_type="STICKER",
                shop_item_id=item_id,
                series_id=ser_id,
                active_targets=active_targets,
                collection_id=col_id,
            )
            if is_sale:
                return True

    if asset_type in (None, "CANVAS_SET"):
        for cs_id, ser_id, exchange_price in canvas_pairs:
            shop_meta = shop_item_map.get(("CANVAS_SET", cs_id))
            if shop_meta is not None:
                item_id, orig = shop_meta
            else:
                item_id = 7000 + cs_id
                orig = exchange_price if exchange_price is not None else 50
            _, is_sale = calculate_item_price(
                original_price=orig,
                item_type="CANVAS_SET",
                shop_item_id=item_id,
                series_id=ser_id,
                active_targets=active_targets,
                collection_id=col_id,
            )
            if is_sale:
                return True

    return False


def _build_admin_collections(db: Session, collections: List[AssetCollection]) -> List[dict]:
    """管理端纯 SQL GROUP BY 聚合各合集系列数与子项数，不实例化任何资产表 ORM 对象。"""
    st_rows = (
        db.query(
            StickerSeries.collection_id,
            func.count(func.distinct(StickerSeries.id)),
            func.count(StickerConfig.id),
        )
        .outerjoin(
            StickerConfig,
            and_(
                StickerConfig.series_id == StickerSeries.id,
                StickerConfig.is_deleted == False,
            ),
        )
        .filter(
            StickerSeries.is_deleted == False,
            StickerSeries.collection_id.isnot(None),
        )
        .group_by(StickerSeries.collection_id)
        .all()
    )
    st_counts = {int(cid): (int(s_cnt), int(a_cnt)) for cid, s_cnt, a_cnt in st_rows}

    cv_rows = (
        db.query(
            CanvasSeries.collection_id,
            func.count(func.distinct(CanvasSeries.id)),
            func.count(CanvasSet.id),
        )
        .outerjoin(
            CanvasSet,
            and_(
                CanvasSet.series_id == CanvasSeries.id,
                CanvasSet.is_deleted == False,
            ),
        )
        .filter(
            CanvasSeries.is_deleted == False,
            CanvasSeries.collection_id.isnot(None),
        )
        .group_by(CanvasSeries.collection_id)
        .all()
    )
    cv_counts = {int(cid): (int(s_cnt), int(a_cnt)) for cid, s_cnt, a_cnt in cv_rows}

    results = []
    for col in collections:
        st_ser_cnt, st_cnt = st_counts.get(col.id, (0, 0))
        cv_ser_cnt, cv_cnt = cv_counts.get(col.id, (0, 0))
        results.append({
            "id": col.id,
            "name": col.name,
            "description": col.description,
            "cover_image_url": col.cover_image_url,
            "sort_order": col.sort_order,
            "is_active": col.is_active,
            "is_deleted": col.is_deleted,
            "created_at": col.created_at,
            "sticker_series_count": st_ser_cnt,
            "sticker_count": st_cnt,
            "canvas_series_count": cv_ser_cnt,
            "canvas_set_count": cv_cnt,
            "owned_sticker_count": 0,
            "owned_canvas_set_count": 0,
            "has_active_promo": False,
        })
    return results


def list_collections(
    db: Session,
    asset_type: Optional[str] = None,
    for_admin: bool = False,
    include_owned_inactive: bool = False,
    user: Optional[User] = None,
) -> List[dict]:
    """
    返回主题合集列表及下属贴纸/画布统计、已拥有款式数与促销标志：
    - for_admin=True: 返回全部未删除合集（含 0 系列空合集与停用合集），采用纯 SQL 聚合；
    - include_owned_inactive=False: 商城模式，按三层有效启用态过滤并排除目标品类为 0 项的合集；
    - include_owned_inactive=True: 选择器策略 B 模式，额外保留用户持有的停用合集。
    """
    collections = (
        db.query(AssetCollection)
        .filter(AssetCollection.is_deleted == False)
        .order_by(AssetCollection.sort_order.asc(), AssetCollection.id.asc())
        .all()
    )
    if not collections:
        return []

    if for_admin:
        return _build_admin_collections(db, collections)

    need_stickers = asset_type in (None, "STICKER")
    need_canvases = asset_type in (None, "CANVAS_SET")

    owned_sticker_ids = (
        _parse_owned_sticker_ids(user.sticker_inventory)
        if (user is not None and need_stickers)
        else set()
    )
    owned_canvas_ids = (
        _parse_owned_canvas_ids(user.canvas_inventory)
        if (user is not None and need_canvases)
        else set()
    )

    st_series_by_col: Dict[int, List[Tuple[int, bool]]] = defaultdict(list)
    stickers_by_series: Dict[int, List[Tuple[int, bool, Optional[int]]]] = defaultdict(list)
    if need_stickers:
        for ser_id, col_id, ser_active in (
            db.query(StickerSeries.id, StickerSeries.collection_id, StickerSeries.is_active)
            .filter(StickerSeries.is_deleted == False, StickerSeries.collection_id.isnot(None))
            .all()
        ):
            st_series_by_col[col_id].append((ser_id, bool(ser_active)))

        for st_id, ser_id, st_active, price in (
            db.query(
                StickerConfig.id,
                StickerConfig.series_id,
                StickerConfig.is_active,
                StickerConfig.exchange_price,
            )
            .filter(StickerConfig.is_deleted == False, StickerConfig.series_id.isnot(None))
            .all()
        ):
            stickers_by_series[ser_id].append((st_id, bool(st_active), price))

    cv_series_by_col: Dict[int, List[Tuple[int, bool]]] = defaultdict(list)
    sets_by_series: Dict[int, List[Tuple[int, bool, Optional[int]]]] = defaultdict(list)
    active_instance_set_ids: Set[int] = set()
    if need_canvases:
        for ser_id, col_id, ser_active in (
            db.query(CanvasSeries.id, CanvasSeries.collection_id, CanvasSeries.is_active)
            .filter(CanvasSeries.is_deleted == False, CanvasSeries.collection_id.isnot(None))
            .all()
        ):
            cv_series_by_col[col_id].append((ser_id, bool(ser_active)))

        for cs_id, ser_id, cs_active, price in (
            db.query(
                CanvasSet.id,
                CanvasSet.series_id,
                CanvasSet.is_active,
                CanvasSet.exchange_price,
            )
            .filter(CanvasSet.is_deleted == False, CanvasSet.series_id.isnot(None))
            .all()
        ):
            sets_by_series[ser_id].append((cs_id, bool(cs_active), price))

        active_instance_set_ids = {
            row[0]
            for row in db.query(CanvasInstance.canvas_set_id)
            .filter(CanvasInstance.is_deleted == False, CanvasInstance.is_active == True)
            .distinct()
            .all()
        }

    active_targets = get_active_promotion_targets(db)
    shop_item_map: Dict[Tuple[str, int], Tuple[int, int]] = {}
    if active_targets:
        shop_q = db.query(
            ShopItem.item_type, ShopItem.target_id, ShopItem.id, ShopItem.original_price
        ).filter(ShopItem.is_deleted == False)
        if asset_type in ("STICKER", "CANVAS_SET"):
            shop_q = shop_q.filter(ShopItem.item_type == asset_type)
        for itype, tid, item_id, orig in shop_q.all():
            shop_item_map[(itype, tid)] = (item_id, orig)

    results = []
    for col in collections:
        if not include_owned_inactive and not col.is_active:
            continue

        visible_st_series_cnt = 0
        visible_st_cnt = 0
        owned_st_cnt = 0
        active_sticker_pairs: List[Tuple[int, int, Optional[int]]] = []

        if need_stickers:
            for ser_id, ser_active in st_series_by_col.get(col.id, []):
                kept_cnt = 0
                for st_id, st_active, price in stickers_by_series.get(ser_id, []):
                    effective = bool(col.is_active and ser_active and st_active)
                    if effective:
                        kept_cnt += 1
                        active_sticker_pairs.append((st_id, ser_id, price))
                        if st_id in owned_sticker_ids:
                            owned_st_cnt += 1
                    elif include_owned_inactive and st_id in owned_sticker_ids:
                        kept_cnt += 1
                if kept_cnt > 0:
                    visible_st_series_cnt += 1
                    visible_st_cnt += kept_cnt

        visible_cv_series_cnt = 0
        visible_cv_cnt = 0
        owned_cv_cnt = 0
        active_canvas_pairs: List[Tuple[int, int, Optional[int]]] = []

        if need_canvases:
            for ser_id, ser_active in cv_series_by_col.get(col.id, []):
                kept_cnt = 0
                for cs_id, cs_active, price in sets_by_series.get(ser_id, []):
                    if cs_id not in active_instance_set_ids:
                        continue
                    effective = bool(col.is_active and ser_active and cs_active)
                    if effective:
                        kept_cnt += 1
                        active_canvas_pairs.append((cs_id, ser_id, price))
                        if cs_id in owned_canvas_ids:
                            owned_cv_cnt += 1
                    elif include_owned_inactive and cs_id in owned_canvas_ids:
                        kept_cnt += 1
                if kept_cnt > 0:
                    visible_cv_series_cnt += 1
                    visible_cv_cnt += kept_cnt

        if asset_type == "STICKER" and visible_st_cnt == 0:
            continue
        if asset_type == "CANVAS_SET" and visible_cv_cnt == 0:
            continue
        if asset_type is None and (visible_st_cnt == 0 and visible_cv_cnt == 0):
            continue

        has_promo = False
        if active_targets:
            has_promo = _has_active_promo_for_assets(
                active_targets=active_targets,
                col_id=col.id,
                sticker_pairs=active_sticker_pairs,
                canvas_pairs=active_canvas_pairs,
                shop_item_map=shop_item_map,
                asset_type=asset_type,
            )

        results.append({
            "id": col.id,
            "name": col.name,
            "description": col.description,
            "cover_image_url": col.cover_image_url,
            "sort_order": col.sort_order,
            "is_active": col.is_active,
            "is_deleted": col.is_deleted,
            "created_at": col.created_at,
            "sticker_series_count": visible_st_series_cnt,
            "sticker_count": visible_st_cnt,
            "canvas_series_count": visible_cv_series_cnt,
            "canvas_set_count": visible_cv_cnt,
            "owned_sticker_count": owned_st_cnt,
            "owned_canvas_set_count": owned_cv_cnt,
            "has_active_promo": has_promo,
        })

    return results

