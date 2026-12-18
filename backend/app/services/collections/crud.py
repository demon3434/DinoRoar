"""
主题合集 CRUD、多品类计数与促销汇总、防误删保护及跨合集系列迁移服务。
"""

from collections import defaultdict
from typing import Optional, List, Dict, Set
from sqlalchemy import func
from sqlalchemy.orm import Session

from ...models import (
    AssetCollection,
    StickerSeries,
    StickerConfig,
    CanvasSeries,
    CanvasSet,
    CanvasInstance,
    ShopItem,
    User,
)
from ..sort_utils import (
    batch_update_sort_order,
    compact_collection_series_sort_order,
    compact_global_sort_order,
    get_next_collection_series_sort_order,
    reorder_global_item,
)
from ..shop.items import sync_collection_shop_items_active, sync_series_shop_items_active
from ..shop.promotions import get_active_promotion_targets
from ..shop.pricing import calculate_item_price
from .storage import save_collection_cover_bytes

COLLECTION_START_ID = 8001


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


def _has_active_promo_for_assets(
    active_targets: list,
    col_id: int,
    sticker_pairs: List[tuple],
    canvas_pairs: List[tuple],
    shop_item_map: Dict[tuple, ShopItem],
    asset_type: Optional[str],
) -> bool:
    """判定合集在指定（或全部）品类下是否存在至少 1 件正在打折的在售商品。"""
    if not active_targets:
        return False

    if asset_type in (None, "STICKER"):
        for st, ser_id in sticker_pairs:
            shop_item = shop_item_map.get(("STICKER", st.id))
            orig = shop_item.original_price if shop_item else (st.exchange_price or 20)
            item_id = shop_item.id if shop_item else (7000 + st.id)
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
        for cs, ser_id in canvas_pairs:
            shop_item = shop_item_map.get(("CANVAS_SET", cs.id))
            orig = shop_item.original_price if shop_item else (cs.exchange_price or 50)
            item_id = shop_item.id if shop_item else (7000 + cs.id)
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


def list_collections(
    db: Session,
    asset_type: Optional[str] = None,
    for_admin: bool = False,
    include_owned_inactive: bool = False,
    user: Optional[User] = None,
) -> List[dict]:
    """
    批量预取并返回主题合集列表及下属贴纸/画布统计、促销标志：
    - for_admin=True: 返回全部未删除合集（含 0 系列空合集与停用合集）
    - include_owned_inactive=False: 商城模式，严格按三层有效启用态过滤并排除目标品类为 0 项的合集
    - include_owned_inactive=True: 选择器策略 B 模式，额外保留用户持有的停用合集
    """
    collections = (
        db.query(AssetCollection)
        .filter(AssetCollection.is_deleted == False)
        .order_by(AssetCollection.sort_order.asc(), AssetCollection.id.asc())
        .all()
    )
    if not collections:
        return []

    owned_sticker_ids = _parse_owned_sticker_ids(user.sticker_inventory) if (include_owned_inactive and user) else set()
    owned_canvas_ids = _parse_owned_canvas_ids(user.canvas_inventory) if (include_owned_inactive and user) else set()

    sticker_series_all = db.query(StickerSeries).filter(StickerSeries.is_deleted == False).all()
    canvas_series_all = db.query(CanvasSeries).filter(CanvasSeries.is_deleted == False).all()
    stickers_all = db.query(StickerConfig).filter(StickerConfig.is_deleted == False).all()
    canvas_sets_all = db.query(CanvasSet).filter(CanvasSet.is_deleted == False).all()
    active_instance_set_ids = {
        row[0]
        for row in db.query(CanvasInstance.canvas_set_id).filter(
            CanvasInstance.is_deleted == False,
            CanvasInstance.is_active == True,
        ).distinct().all()
    }

    st_series_by_col = defaultdict(list)
    for s in sticker_series_all:
        if s.collection_id is not None:
            st_series_by_col[s.collection_id].append(s)

    cv_series_by_col = defaultdict(list)
    for s in canvas_series_all:
        if s.collection_id is not None:
            cv_series_by_col[s.collection_id].append(s)

    stickers_by_series = defaultdict(list)
    for st in stickers_all:
        stickers_by_series[st.series_id].append(st)

    sets_by_series = defaultdict(list)
    for cs in canvas_sets_all:
        sets_by_series[cs.series_id].append(cs)

    active_targets = [] if for_admin else get_active_promotion_targets(db)
    shop_item_map: Dict[tuple, ShopItem] = {}
    if active_targets:
        for item in db.query(ShopItem).filter(ShopItem.is_deleted == False).all():
            shop_item_map[(item.item_type, item.target_id)] = item

    results = []
    for col in collections:
        if not for_admin and not include_owned_inactive and not col.is_active:
            continue

        col_st_series = st_series_by_col.get(col.id, [])
        col_cv_series = cv_series_by_col.get(col.id, [])

        visible_st_series_cnt = 0
        visible_st_cnt = 0
        active_sticker_pairs = []

        for ser in col_st_series:
            ser_stickers = stickers_by_series.get(ser.id, [])
            if for_admin:
                visible_st_series_cnt += 1
                visible_st_cnt += len(ser_stickers)
            else:
                kept = []
                for st in ser_stickers:
                    effective = bool(col.is_active and ser.is_active and st.is_active)
                    if effective:
                        kept.append(st)
                        active_sticker_pairs.append((st, ser.id))
                    elif include_owned_inactive and st.id in owned_sticker_ids:
                        kept.append(st)
                if kept:
                    visible_st_series_cnt += 1
                    visible_st_cnt += len(kept)

        visible_cv_series_cnt = 0
        visible_cv_cnt = 0
        active_canvas_pairs = []

        for ser in col_cv_series:
            ser_sets = sets_by_series.get(ser.id, [])
            if for_admin:
                visible_cv_series_cnt += 1
                visible_cv_cnt += len(ser_sets)
            else:
                kept = []
                for cs in ser_sets:
                    if cs.id not in active_instance_set_ids:
                        continue
                    effective = bool(col.is_active and ser.is_active and cs.is_active)
                    if effective:
                        kept.append(cs)
                        active_canvas_pairs.append((cs, ser.id))
                    elif include_owned_inactive and cs.id in owned_canvas_ids:
                        kept.append(cs)
                if kept:
                    visible_cv_series_cnt += 1
                    visible_cv_cnt += len(kept)

        if not for_admin:
            if asset_type == "STICKER" and visible_st_cnt == 0:
                continue
            if asset_type == "CANVAS_SET" and visible_cv_cnt == 0:
                continue
            if asset_type is None and (visible_st_cnt == 0 and visible_cv_cnt == 0):
                continue

        has_promo = False
        if not for_admin and active_targets:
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
            "has_active_promo": has_promo,
        })

    return results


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

