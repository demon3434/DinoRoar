"""
管理端资产（贴纸 / 背景画布）三层按需查询与整合集导出展开服务。
- 系列摘要使用 SQL GROUP BY 统计子项数，并通过窗口函数（SQLite >= 3.25，旧版本自动降级）仅取前 4 个预览项；
- 穿透搜索使用转义 LIKE 匹配合集名 / 系列名 / 子项名并限制最大返回 200 个系列；
- 单系列详情返回与既有 /config?for_admin=true 单元素完全同构的嵌套数据。
"""

import sqlite3
from collections import defaultdict
from typing import Dict, List, Optional, Sequence, Set
from sqlalchemy import func, or_
from sqlalchemy.orm import Session

from ..models import (
    AssetCollection,
    StickerConfig,
    StickerSeries,
)
from .shop.items import get_shop_item_map
from .stickers.series_crud import _attach_collection_meta

RATIO_ORDER = {"16:9": 0, "4:3": 1, "1:1": 2, "2:1": 3}
MAX_SEARCH_RESULTS = 200
PREVIEW_LIMIT = 4


def _escape_like(keyword: str) -> str:
    """转义 LIKE 通配符，防止 % / _ / \\ 造成意外宽匹配。"""
    return keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")


def _supports_window_functions(db: Session) -> bool:
    """检测当前数据库方言是否支持 SQL 窗口函数（SQLite >= 3.25 完整支持）。"""
    bind = db.get_bind()
    if bind is None or bind.dialect.name != "sqlite":
        return True
    try:
        ver_tuple = tuple(int(p) for p in sqlite3.sqlite_version.split(".")[:3])
        return ver_tuple >= (3, 25, 0)
    except Exception:
        return False


def _load_collection_map(db: Session) -> Dict[int, AssetCollection]:
    return {
        c.id: c
        for c in db.query(AssetCollection).filter(AssetCollection.is_deleted == False).all()
    }


def _fetch_sticker_previews(
    db: Session, series_ids: List[int]
) -> Dict[int, List[dict]]:
    """批量取每个贴纸系列按 (sort_order, id) 排序的前 4 张未删除贴纸预览。"""
    if not series_ids:
        return {}
    previews_by_series: Dict[int, List[dict]] = defaultdict(list)

    if _supports_window_functions(db):
        ranked = (
            db.query(
                StickerConfig.id.label("id"),
                StickerConfig.series_id.label("series_id"),
                StickerConfig.name.label("name"),
                StickerConfig.image_url.label("image_url"),
                StickerConfig.is_active.label("is_active"),
                func.row_number()
                .over(
                    partition_by=StickerConfig.series_id,
                    order_by=(StickerConfig.sort_order.asc(), StickerConfig.id.asc()),
                )
                .label("rn"),
            )
            .filter(
                StickerConfig.series_id.in_(series_ids),
                StickerConfig.is_deleted == False,
            )
            .subquery()
        )
        rows = (
            db.query(ranked.c.series_id, ranked.c.id, ranked.c.name, ranked.c.image_url, ranked.c.is_active)
            .filter(ranked.c.rn <= PREVIEW_LIMIT)
            .order_by(ranked.c.series_id.asc(), ranked.c.rn.asc())
            .all()
        )
        for ser_id, st_id, name, img_url, is_active in rows:
            previews_by_series[int(ser_id)].append({
                "id": st_id,
                "name": name,
                "image_url": img_url,
                "is_active": bool(is_active),
            })
        return previews_by_series

    # 降级路径：老版本 SQLite 逐系列 LIMIT 4
    for ser_id in series_ids:
        rows = (
            db.query(StickerConfig.id, StickerConfig.name, StickerConfig.image_url, StickerConfig.is_active)
            .filter(StickerConfig.series_id == ser_id, StickerConfig.is_deleted == False)
            .order_by(StickerConfig.sort_order.asc(), StickerConfig.id.asc())
            .limit(PREVIEW_LIMIT)
            .all()
        )
        for st_id, name, img_url, is_active in rows:
            previews_by_series[ser_id].append({
                "id": st_id,
                "name": name,
                "image_url": img_url,
                "is_active": bool(is_active),
            })
    return previews_by_series


def list_admin_sticker_series_summary(
    db: Session,
    collection_id: Optional[int] = None,
    q: Optional[str] = None,
) -> List[dict]:
    """管理端贴纸系列轻量摘要列表，支持单合集筛选与跨合集穿透搜索。"""
    col_map = _load_collection_map(db)
    query = db.query(StickerSeries).filter(StickerSeries.is_deleted == False)
    if collection_id is not None:
        query = query.filter(StickerSeries.collection_id == collection_id)

    keyword = (q or "").strip()
    if keyword:
        pattern = f"%{_escape_like(keyword)}%"
        matched_col_ids = [
            cid for cid, col in col_map.items() if keyword.lower() in (col.name or "").lower()
        ]
        matched_child_series_ids = (
            db.query(StickerConfig.series_id)
            .filter(
                StickerConfig.is_deleted == False,
                StickerConfig.series_id.isnot(None),
                StickerConfig.name.ilike(pattern, escape="\\"),
            )
            .distinct()
            .subquery()
        )
        conds = [
            StickerSeries.name.ilike(pattern, escape="\\"),
            StickerSeries.id.in_(db.query(matched_child_series_ids.c.series_id)),
        ]
        if matched_col_ids:
            conds.append(StickerSeries.collection_id.in_(matched_col_ids))
        query = query.filter(or_(*conds))

    series_rows = query.order_by(StickerSeries.sort_order.asc(), StickerSeries.id.asc()).all()
    if not series_rows:
        return []

    # 按合集全局顺位 → 合集内系列顺位 → ID 排序，搜索场景限制上限 200 条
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
    count_rows = (
        db.query(StickerConfig.series_id, func.count(StickerConfig.id))
        .filter(StickerConfig.series_id.in_(series_ids), StickerConfig.is_deleted == False)
        .group_by(StickerConfig.series_id)
        .all()
    )
    counts = {int(sid): int(cnt) for sid, cnt in count_rows}
    previews_map = _fetch_sticker_previews(db, series_ids)

    results = []
    for s in series_rows:
        col = col_map.get(s.collection_id) if s.collection_id is not None else None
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
            "item_count": counts.get(s.id, 0),
            "previews": previews_map.get(s.id, []),
        })
    return results


def get_admin_sticker_series_detail(db: Session, series_id: int) -> Optional[StickerSeries]:
    """查询单个未删除贴纸系列完整详情（与 /api/stickers/config?for_admin=true 单项同构）。"""
    series = (
        db.query(StickerSeries)
        .filter(StickerSeries.id == series_id, StickerSeries.is_deleted == False)
        .first()
    )
    if not series:
        return None
    col = (
        db.query(AssetCollection).filter(AssetCollection.id == series.collection_id).first()
        if series.collection_id is not None
        else None
    )
    _attach_collection_meta(series, col)

    stickers = (
        db.query(StickerConfig)
        .filter(StickerConfig.series_id == series_id, StickerConfig.is_deleted == False)
        .order_by(StickerConfig.sort_order.asc(), StickerConfig.id.asc())
        .all()
    )
    shop_item_map = get_shop_item_map(db, "STICKER", [st.id for st in stickers])
    for st in stickers:
        shop_item = shop_item_map.get(st.id)
        orig = (
            shop_item.original_price
            if shop_item
            else (st.exchange_price if st.exchange_price is not None else 20)
        )
        st.original_price = orig
        st.is_on_sale = False
        st.exchange_price = orig
    series.stickers = stickers
    return series


from .admin_canvas_query import (  # noqa: E402,F401 向后兼容重导出
    get_admin_canvas_series_detail,
    list_admin_canvas_series_summary,
)


def resolve_export_series_ids(
    db: Session,
    model_cls,
    explicit_series_ids: Optional[Sequence[int]],
    collection_ids: Optional[Sequence[int]],
) -> List[int]:
    """
    展开导出请求的系列 ID 集合：
    - 若 explicit_series_ids 与 collection_ids 均未传/为空：返回全部未删除系列 ID（向后兼容）；
    - 否则将 collection_ids 展开为未删除系列 ID 并与 explicit_series_ids 保序去重合并。
    """
    has_explicit = bool(explicit_series_ids)
    has_cols = bool(collection_ids)
    if not has_explicit and not has_cols:
        return [
            int(row[0])
            for row in db.query(model_cls.id).filter(model_cls.is_deleted == False).all()
        ]

    merged: List[int] = []
    seen: Set[int] = set()

    if has_cols:
        col_rows = (
            db.query(model_cls.id)
            .filter(
                model_cls.collection_id.in_(list(collection_ids or [])),
                model_cls.is_deleted == False,
            )
            .order_by(model_cls.collection_id.asc(), model_cls.sort_order.asc(), model_cls.id.asc())
            .all()
        )
        for (sid,) in col_rows:
            if sid not in seen:
                seen.add(int(sid))
                merged.append(int(sid))

    if has_explicit:
        for sid in explicit_series_ids or []:
            int_sid = int(sid)
            if int_sid not in seen:
                seen.add(int_sid)
                merged.append(int_sid)

    if not merged:
        raise ValueError("所选主题合集或系列下暂无可导出数据")
    return merged
