"""
管理端首页看板运维健康舱与商城促销策略聚合子模块。
包含：存储空间 60 秒缓存统计、STT 状态探活、促销规则无 N+1 预加载与签到策略汇总。
"""

import asyncio
import datetime
import os
import threading
import time
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from sqlalchemy.orm import Session, selectinload

from ..config import settings
from ..models import (
    CanvasSeries,
    CanvasSet,
    Promotion,
    ShopItem,
    StickerConfig,
    StickerSeries,
)
from .campaign_lifecycle import auto_expire_campaigns
from .checkin_service import CheckInService
from .mdns_discovery import broadcaster
from .server_identity import get_server_id
from .stt_model_bootstrap import get_bootstrap_runtime_states
from .stt_model_catalog import build_model_catalog_items
from .stt_service import get_stt_full_status

_STORAGE_CACHE_TTL_SEC = 60.0
_STORAGE_LOCK = threading.Lock()
_STORAGE_CACHE: Dict[str, Any] = {
    "expires_at": 0.0,
    "uploads_bytes": 0,
    "db_bytes": 0,
}


def invalidate_dashboard_storage_cache() -> None:
    """清空看板存储空间占用缓存（供测试或清理/强制刷新完成后调用）。"""
    with _STORAGE_LOCK:
        _STORAGE_CACHE["expires_at"] = 0.0
        _STORAGE_CACHE["uploads_bytes"] = 0
        _STORAGE_CACHE["db_bytes"] = 0


def _calc_dir_bytes(root_path: Path) -> int:
    total = 0
    if not root_path.exists():
        return 0
    stack = [root_path]
    while stack:
        current = stack.pop()
        try:
            with os.scandir(current) as entries:
                for entry in entries:
                    if entry.is_dir(follow_symlinks=False):
                        stack.append(Path(entry.path))
                    elif entry.is_file(follow_symlinks=False):
                        total += entry.stat(follow_symlinks=False).st_size
        except OSError:
            continue
    return total


def _resolve_sqlite_db_bytes() -> int:
    db_url = (settings.database_url or "").strip()
    if not db_url.startswith("sqlite:///"):
        return 0
    raw_path = db_url[len("sqlite:///"):]
    if raw_path == ":memory:" or not raw_path:
        return 0
    db_file = Path(raw_path)
    total = 0
    for suffix in ("", "-wal", "-shm"):
        candidate = Path(f"{db_file}{suffix}")
        try:
            if candidate.is_file():
                total += candidate.stat().st_size
        except OSError:
            continue
    return total


def _get_storage_usage_cached() -> Tuple[int, int]:
    now = time.monotonic()
    with _STORAGE_LOCK:
        if now < float(_STORAGE_CACHE["expires_at"]):
            return int(_STORAGE_CACHE["uploads_bytes"]), int(_STORAGE_CACHE["db_bytes"])

    uploads_bytes = _calc_dir_bytes(Path(settings.upload_dir))
    db_bytes = _resolve_sqlite_db_bytes()
    with _STORAGE_LOCK:
        _STORAGE_CACHE["uploads_bytes"] = uploads_bytes
        _STORAGE_CACHE["db_bytes"] = db_bytes
        _STORAGE_CACHE["expires_at"] = time.monotonic() + _STORAGE_CACHE_TTL_SEC
    return uploads_bytes, db_bytes


def _preload_promo_lookup_maps(
    db: Session, promos: List[Promotion]
) -> Dict[str, Dict[int, str]]:
    """批量预查促销关联系列与单品名称映射，彻底消除 N+1 查询。"""
    sticker_series_ids: set[int] = set()
    canvas_series_ids: set[int] = set()
    shop_item_ids: set[int] = set()

    for promo in promos:
        for target in (promo.targets or []):
            if not target.target_id:
                continue
            if target.target_scope == "SERIES":
                if target.target_type == "STICKER":
                    sticker_series_ids.add(target.target_id)
                elif target.target_type == "CANVAS_SET":
                    canvas_series_ids.add(target.target_id)
            elif target.target_scope == "SHOP_ITEM":
                shop_item_ids.add(target.target_id)

    sticker_series_map: Dict[int, str] = {}
    if sticker_series_ids:
        rows = (
            db.query(StickerSeries.id, StickerSeries.name)
            .filter(
                StickerSeries.id.in_(sticker_series_ids),
                StickerSeries.is_deleted == False,
                StickerSeries.is_active == True,
            )
            .all()
        )
        sticker_series_map = {int(sid): str(name) for sid, name in rows}

    canvas_series_map: Dict[int, str] = {}
    if canvas_series_ids:
        rows = (
            db.query(CanvasSeries.id, CanvasSeries.name)
            .filter(
                CanvasSeries.id.in_(canvas_series_ids),
                CanvasSeries.is_deleted == False,
                CanvasSeries.is_active == True,
            )
            .all()
        )
        canvas_series_map = {int(sid): str(name) for sid, name in rows}

    shop_item_name_map: Dict[int, str] = {}
    if shop_item_ids:
        items = (
            db.query(ShopItem)
            .filter(
                ShopItem.id.in_(shop_item_ids),
                ShopItem.is_deleted == False,
                ShopItem.is_active == True,
            )
            .all()
        )
        st_ids = {it.target_id for it in items if it.item_type == "STICKER"}
        cs_ids = {it.target_id for it in items if it.item_type == "CANVAS_SET"}

        st_names: Dict[int, str] = {}
        if st_ids:
            st_rows = (
                db.query(StickerConfig.id, StickerConfig.name)
                .filter(StickerConfig.id.in_(st_ids), StickerConfig.is_deleted == False)
                .all()
            )
            st_names = {int(i): str(n) for i, n in st_rows}

        cs_names: Dict[int, str] = {}
        if cs_ids:
            cs_rows = (
                db.query(CanvasSet.id, CanvasSet.name)
                .filter(CanvasSet.id.in_(cs_ids), CanvasSet.is_deleted == False)
                .all()
            )
            cs_names = {int(i): str(n) for i, n in cs_rows}

        for it in items:
            if it.item_type == "STICKER" and it.target_id in st_names:
                shop_item_name_map[int(it.id)] = f"贴纸·{st_names[it.target_id]}"
            elif it.item_type == "CANVAS_SET" and it.target_id in cs_names:
                shop_item_name_map[int(it.id)] = f"画布·{cs_names[it.target_id]}"

    return {
        "sticker_series": sticker_series_map,
        "canvas_series": canvas_series_map,
        "shop_items": shop_item_name_map,
    }


def _format_promo_rules(
    promo: Promotion, lookup: Dict[str, Dict[int, str]]
) -> Tuple[List[str], str]:
    """根据预加载字典格式化单条促销活动规则，自动过滤已停用/软删目标。"""
    rules: List[str] = []
    highlights: List[str] = []

    for target in (promo.targets or []):
        scope_name: Optional[str] = "全场商品"
        if target.target_scope == "ITEM_TYPE":
            scope_name = "手账贴纸" if target.target_type == "STICKER" else "背景画布"
        elif target.target_scope == "SERIES":
            if target.target_type == "STICKER":
                s_name = lookup["sticker_series"].get(int(target.target_id or 0))
                scope_name = f"{s_name}贴纸" if s_name else None
            elif target.target_type == "CANVAS_SET":
                s_name = lookup["canvas_series"].get(int(target.target_id or 0))
                scope_name = f"{s_name}画布" if s_name else None
            else:
                scope_name = None
        elif target.target_scope == "SHOP_ITEM":
            scope_name = lookup["shop_items"].get(int(target.target_id or 0))

        if not scope_name:
            continue

        if target.fixed_price is not None:
            rules.append(f"{scope_name} 一口价 {target.fixed_price} 能量")
            highlights.append(f"{scope_name}{target.fixed_price}能量")
        elif target.discount_rate is not None:
            rate_val = round(target.discount_rate * 10, 1)
            rate_str = str(int(rate_val)) if rate_val.is_integer() else str(rate_val)
            rules.append(f"{scope_name} {rate_str} 折")
            highlights.append(f"{scope_name}{rate_str}折")

    return rules, (" · ".join(highlights) if highlights else "限时特惠")


def build_promotions_and_checkin(db: Session, now: datetime.datetime) -> Tuple[Dict[str, Any], int, int]:
    """批量加载促销与签到策略摘要，优先展示进行中活动并排除全失效规则。"""
    auto_expire_campaigns(db, Promotion, now=now, mark_auto_expired=False, commit=True)
    promos = (
        db.query(Promotion)
        .options(selectinload(Promotion.targets))
        .filter(Promotion.is_deleted == False, Promotion.is_active == True, Promotion.end_time >= now)
        .order_by(Promotion.start_time.asc())
        .all()
    )
    lookup = _preload_promo_lookup_maps(db, promos)

    active_count = 0
    upcoming_count = 0
    ongoing_items: List[Dict[str, Any]] = []
    upcoming_items: List[Dict[str, Any]] = []

    for promo in promos:
        rules, highlight = _format_promo_rules(promo, lookup)
        if promo.targets and not rules:
            continue

        is_ongoing = promo.start_time <= now <= promo.end_time
        status_str = "active" if is_ongoing else "upcoming"
        item = {
            "id": promo.id,
            "name": promo.name,
            "status": status_str,
            "start_time": promo.start_time.isoformat(),
            "end_time": promo.end_time.isoformat(),
            "rules_summary": rules,
            "highlight_text": highlight,
        }
        if is_ongoing:
            active_count += 1
            ongoing_items.append(item)
        else:
            upcoming_count += 1
            upcoming_items.append(item)

    ongoing_items.sort(key=lambda x: x["end_time"])
    promo_items = (ongoing_items + upcoming_items)[:4]

    cfg = CheckInService.get_config(db)
    return {
        "items": promo_items,
        "checkin_policy": {
            "base_min": cfg.base_min,
            "base_max": cfg.base_max,
            "crit_rate": cfg.crit_rate,
            "crit_min": cfg.crit_min,
            "crit_max": cfg.crit_max,
            "streak_enabled": bool(cfg.streak_enabled),
        },
    }, active_count, upcoming_count


async def build_system_health(force_refresh: bool = False) -> Dict[str, Any]:
    """收集服务器实例指纹、mDNS 广播、语音服务可用性与磁盘体积信息。"""
    server_id_short = get_server_id()[:8]
    mdns_active = broadcaster.zc is not None
    advertised_addr = f"{broadcaster.active_host}:{broadcaster.active_port}" if broadcaster.active_host else None

    try:
        stt_full = await asyncio.wait_for(get_stt_full_status(force_refresh=force_refresh), timeout=1.5)
        server_stt = stt_full.get("server_stt", {})
        models = stt_full.get("models", [])
    except Exception:
        server_stt = {
            "enabled": bool(settings.stt_enabled),
            "online": False,
            "message": "语音服务探测超时或暂不可达",
        }
        models = build_model_catalog_items(runtime_states=get_bootstrap_runtime_states())

    ready_models = sum(1 for m in models if m.get("available_on_server"))
    uploads_bytes, db_bytes = await asyncio.to_thread(_get_storage_usage_cached)

    return {
        "server_id_short": server_id_short,
        "mdns_active": mdns_active,
        "advertised_address": advertised_addr,
        "stt_enabled": bool(server_stt.get("enabled", False)),
        "stt_online": bool(server_stt.get("online", False)),
        "stt_message": str(server_stt.get("message", "未知")),
        "stt_ready_models": ready_models,
        "stt_total_models": len(models),
        "storage_uploads_bytes": uploads_bytes,
        "storage_db_bytes": db_bytes,
    }

