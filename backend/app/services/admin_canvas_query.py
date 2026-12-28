"""
管理端背景画布三层按需查询服务（自 admin_asset_query.py 拆出以满足 500 行规范）。
"""

from collections import defaultdict
from typing import Dict, List, Optional, Tuple
from sqlalchemy import case, func, or_
from sqlalchemy.orm import Session

from ..models import AssetCollection, CanvasInstance, CanvasSeries, CanvasSet
from .admin_asset_query import (
    MAX_SEARCH_RESULTS,
    PREVIEW_LIMIT,
    RATIO_ORDER,
    _escape_like,
    _load_collection_map,
    _supports_window_functions,
)
from .shop.items import get_shop_item_map


def _fetch_canvas_previews(
    db: Session, series_ids: List[int]
) -> Dict[int, List[dict]]:
    """批量取每个画布系列前 4 套未删除套件，并按 16:9→4:3→1:1→2:1 选出每套首选预览实例。"""
    if not series_ids:
        return {}

    top_sets: List[Tuple[int, int, str]] = []
    if _supports_window_functions(db):
        ranked = (
            db.query(
                CanvasSet.id.label("id"),
                CanvasSet.series_id.label("series_id"),
                CanvasSet.name.label("name"),
                func.row_number()
                .over(
                    partition_by=CanvasSet.series_id,
                    order_by=(CanvasSet.sort_order.asc(), CanvasSet.id.asc()),
                )
                .label("rn"),
            )
            .filter(CanvasSet.series_id.in_(series_ids), CanvasSet.is_deleted == False)
            .subquery()
        )
        top_sets = [
            (int(ser_id), int(set_id), name)
            for ser_id, set_id, name in (
                db.query(ranked.c.series_id, ranked.c.id, ranked.c.name)
                .filter(ranked.c.rn <= PREVIEW_LIMIT)
                .order_by(ranked.c.series_id.asc(), ranked.c.rn.asc())
                .all()
            )
        ]
    else:
        for ser_id in series_ids:
            rows = (
                db.query(CanvasSet.id, CanvasSet.name)
                .filter(CanvasSet.series_id == ser_id, CanvasSet.is_deleted == False)
                .order_by(CanvasSet.sort_order.asc(), CanvasSet.id.asc())
                .limit(PREVIEW_LIMIT)
                .all()
            )
            for set_id, name in rows:
                top_sets.append((ser_id, int(set_id), name))

    if not top_sets:
        return {}

    top_set_ids = [set_id for _, set_id, _ in top_sets]
    inst_by_set: Dict[int, List[Tuple[int, str, str]]] = defaultdict(list)
    for inst_id, set_id, ratio, img_url in (
        db.query(
            CanvasInstance.id,
            CanvasInstance.canvas_set_id,
            CanvasInstance.aspect_ratio,
            CanvasInstance.image_url,
        )
        .filter(CanvasInstance.canvas_set_id.in_(top_set_ids), CanvasInstance.is_deleted == False)
        .all()
    ):
        if img_url:
            inst_by_set[int(set_id)].append((int(inst_id), ratio, img_url))

    previews_by_series: Dict[int, List[dict]] = defaultdict(list)
    for ser_id, set_id, name in top_sets:
        candidates = inst_by_set.get(set_id, [])
        if not candidates:
            continue
        candidates.sort(key=lambda item: (RATIO_ORDER.get(item[1], 99), item[0]))
        best_id, best_ratio, best_url = candidates[0]
        previews_by_series[ser_id].append({
            "set_id": set_id,
            "name": name,
            "instance_id": best_id,
            "aspect_ratio": best_ratio,
            "image_url": best_url,
        })
    return previews_by_series


def list_admin_canvas_series_summary(
    db: Session,
    collection_id: Optional[int] = None,
    q: Optional[str] = None,
) -> List[dict]:
    """管理端画布系列轻量摘要列表，支持单合集筛选与跨合集穿透搜索。"""
    col_map = _load_collection_map(db)
    query = db.query(CanvasSeries).filter(CanvasSeries.is_deleted == False)
    if collection_id is not None:
        query = query.filter(CanvasSeries.collection_id == collection_id)

    keyword = (q or "").strip()
    if keyword:
        pattern = f"%{_escape_like(keyword)}%"
        matched_col_ids = [
            cid for cid, col in col_map.items() if keyword.lower() in (col.name or "").lower()
        ]
        matched_child_series_ids = (
            db.query(CanvasSet.series_id)
            .filter(
                CanvasSet.is_deleted == False,
                CanvasSet.series_id.isnot(None),
                CanvasSet.name.ilike(pattern, escape="\\"),
            )
            .distinct()
            .subquery()
        )
        conds = [
            CanvasSeries.name.ilike(pattern, escape="\\"),
            CanvasSeries.id.in_(db.query(matched_child_series_ids.c.series_id)),
        ]
        if matched_col_ids:
            conds.append(CanvasSeries.collection_id.in_(matched_col_ids))
        query = query.filter(or_(*conds))

    series_rows = query.order_by(CanvasSeries.sort_order.asc(), CanvasSeries.id.asc()).all()
    if not series_rows:
        return []

    series_rows.sort(
        key=lambda s: (
            col_map[s.collection_id].sort_order if s.collection_id in col_map else 0,
            s.sort_order,
            s.id,
        )
    )
    if keyword:
        series_rows = series_rows[:MAX_SEARCH_RESULTS]

    series_ids = [s.id for s in series_rows]
    agg_rows = (
        db.query(
            CanvasSet.series_id,
            func.count(CanvasSet.id),
            func.max(case((CanvasSet.id == 3001, 1), else_=0)),
        )
        .filter(CanvasSet.series_id.in_(series_ids), CanvasSet.is_deleted == False)
        .group_by(CanvasSet.series_id)
        .all()
    )
    counts = {int(sid): (int(cnt), bool(has_builtin)) for sid, cnt, has_builtin in agg_rows}
    previews_map = _fetch_canvas_previews(db, series_ids)

    results = []
    for s in series_rows:
        col = col_map.get(s.collection_id) if s.collection_id is not None else None
        item_cnt, has_builtin = counts.get(s.id, (0, False))
        results.append({
            "id": s.id,
            "collection_id": s.collection_id,
            "collection_name": col.name if col else None,
            "collection_sort_order": col.sort_order if col else 0,
            "collection_is_active": bool(col.is_active and not col.is_deleted) if col else True,
            "name": s.name,
            "sort_order": s.sort_order,
            "is_active": bool(s.is_active),
            "is_deleted": bool(s.is_deleted),
            "created_at": s.created_at,
            "item_count": item_cnt,
            "has_builtin_set": has_builtin,
            "previews": previews_map.get(s.id, []),
        })
    return results


def get_admin_canvas_series_detail(db: Session, series_id: int) -> Optional[dict]:
    """查询单个未删除画布系列完整详情（与 /api/canvases/config?for_admin=true 单项同构）。"""
    series = (
        db.query(CanvasSeries)
        .filter(CanvasSeries.id == series_id, CanvasSeries.is_deleted == False)
        .first()
    )
    if not series:
        return None
    col = (
        db.query(AssetCollection).filter(AssetCollection.id == series.collection_id).first()
        if series.collection_id is not None
        else None
    )

    csets = (
        db.query(CanvasSet)
        .filter(CanvasSet.series_id == series_id, CanvasSet.is_deleted == False)
        .order_by(CanvasSet.sort_order.asc(), CanvasSet.id.asc())
        .all()
    )
    set_ids = [cs.id for cs in csets]
    instances_by_set: Dict[int, list] = defaultdict(list)
    if set_ids:
        for inst in (
            db.query(CanvasInstance)
            .filter(CanvasInstance.canvas_set_id.in_(set_ids), CanvasInstance.is_deleted == False)
            .all()
        ):
            instances_by_set[inst.canvas_set_id].append(inst)

    shop_item_map = get_shop_item_map(db, "CANVAS_SET", set_ids)
    serialized_sets = []
    for cs in csets:
        sorted_insts = sorted(
            instances_by_set.get(cs.id, []),
            key=lambda inst: RATIO_ORDER.get(inst.aspect_ratio, 99),
        )
        shop_item = shop_item_map.get(cs.id)
        orig = (
            shop_item.original_price
            if shop_item
            else (cs.exchange_price if cs.exchange_price is not None else 50)
        )
        serialized_sets.append({
            "id": cs.id,
            "series_id": cs.series_id,
            "name": cs.name,
            "description": cs.description,
            "sort_order": cs.sort_order,
            "exchange_price": orig,
            "original_price": orig,
            "is_on_sale": False,
            "is_active": cs.is_active,
            "is_deleted": cs.is_deleted,
            "created_at": cs.created_at,
            "instances": sorted_insts,
        })

    return {
        "id": series.id,
        "collection_id": series.collection_id,
        "collection_name": col.name if col else None,
        "collection_sort_order": col.sort_order if col else 0,
        "collection_is_active": bool(col.is_active and not col.is_deleted) if col else True,
        "collection_cover_image_url": col.cover_image_url if col else None,
        "name": series.name,
        "sort_order": series.sort_order,
        "is_active": series.is_active,
        "is_deleted": series.is_deleted,
        "created_at": series.created_at,
        "sets": serialized_sets,
    }

