"""
管理端首页看板聚合服务：零日记正文/标题/情绪泄露、无 N+1 聚合统计。
运维健康舱、存储缓存与促销汇总由 admin_dashboard_ops 提供，趋势统计由 admin_dashboard_trend 提供。
"""

import datetime
from typing import Any, Dict, List, Tuple

from sqlalchemy import and_, case, func, or_
from sqlalchemy.orm import Session

from ..models import (
    Attachment,
    CanvasInstance,
    CanvasSeries,
    CanvasSet,
    CheckInRecord,
    EggEnergyTransaction,
    Log,
    StickerConfig,
    StickerSeries,
    User,
)
from .admin_dashboard_ops import (
    build_promotions_and_checkin,
    build_system_health,
    invalidate_dashboard_storage_cache,
)
from .admin_dashboard_trend import build_dashboard_period_trend, get_period_bounds
from .energy_boost import build_dashboard_boost_overview
from .energy_display import serialize_energy_transaction
from .stt_service import invalidate_server_stt_cache


def _count_owned_stickers(raw: str) -> int:
    count = 0
    for part in (raw or "").split(","):
        item = part.strip()
        if not item:
            continue
        if ":" in item:
            _, qty_str = item.split(":", 1)
            try:
                if int(qty_str.strip()) > 0:
                    count += 1
            except ValueError:
                continue
        else:
            count += 1
    return count


def _count_owned_canvases(raw: str) -> int:
    owned = {x.strip() for x in (raw or "").split(",") if x.strip()}
    return len(owned)


def _build_children_overview(db: Session, today: datetime.date) -> Tuple[List[Dict[str, Any]], int]:
    """聚合全部普通孩子账号的守护状态、本周日记、今日签到及资产持有概览。"""
    today_str = today.strftime("%Y-%m-%d")
    week_start, week_end, _, _, _ = get_period_bounds("week", today)
    week_start_dt = datetime.datetime.combine(week_start, datetime.time.min)
    week_end_excl = datetime.datetime.combine(week_end + datetime.timedelta(days=1), datetime.time.min)

    children = (
        db.query(User)
        .filter(User.is_admin == False)
        .order_by(User.id.asc())
        .all()
    )
    if not children:
        return [], 0

    child_ids = [c.id for c in children]

    log_totals = {
        uid: (int(cnt or 0), str(last_dt)[:10] if last_dt else None)
        for uid, cnt, last_dt in db.query(
            Log.user_id,
            func.count(Log.id),
            func.max(Log.incident_date),
        )
        .filter(Log.user_id.in_(child_ids), Log.is_deleted == False)
        .group_by(Log.user_id)
        .all()
    }

    week_log_totals = {
        uid: int(cnt or 0)
        for uid, cnt in db.query(Log.user_id, func.count(Log.id))
        .filter(
            Log.user_id.in_(child_ids),
            Log.is_deleted == False,
            Log.incident_date >= week_start_dt,
            Log.incident_date < week_end_excl,
        )
        .group_by(Log.user_id)
        .all()
    }

    today_checkins = {
        row.user_id: row.streak_days
        for row in db.query(CheckInRecord)
        .filter(CheckInRecord.user_id.in_(child_ids), CheckInRecord.check_in_date == today_str)
        .all()
    }

    latest_streak_rows = (
        db.query(CheckInRecord.user_id, func.max(CheckInRecord.id))
        .filter(CheckInRecord.user_id.in_(child_ids))
        .group_by(CheckInRecord.user_id)
        .all()
    )
    latest_ids = [row[1] for row in latest_streak_rows if row[1] is not None]
    latest_streaks: Dict[int, int] = {}
    yesterday_str = (today - datetime.timedelta(days=1)).strftime("%Y-%m-%d")
    if latest_ids:
        for rec in db.query(CheckInRecord).filter(CheckInRecord.id.in_(latest_ids)).all():
            if rec.check_in_date in (today_str, yesterday_str):
                latest_streaks[rec.user_id] = rec.streak_days

    cards: List[Dict[str, Any]] = []
    for child in children:
        total_cnt, last_active = log_totals.get(child.id, (0, None))
        checked_today = child.id in today_checkins
        streak = today_checkins.get(child.id, latest_streaks.get(child.id, 0))
        cards.append({
            "id": child.id,
            "username": child.username,
            "nickname": child.nickname,
            "is_active": bool(child.is_active),
            "egg_energy": int(child.egg_energy or 0),
            "diary_count": total_cnt,
            "week_diary_count": week_log_totals.get(child.id, 0),
            "checked_in_today": checked_today,
            "streak_days": int(streak or 0),
            "sticker_owned_count": _count_owned_stickers(child.sticker_inventory),
            "canvas_owned_count": _count_owned_canvases(child.canvas_inventory),
            "lock_reset_flag": child.lock_reset_flag or "none",
            "last_active_date": last_active,
        })

    return cards, len(today_checkins)


def _sanitize_dashboard_transaction(dto: Dict[str, Any]) -> Dict[str, Any]:
    """脱敏处理最近流水：移除关联日记的标题与恐龙心情字段，严防看板泄露任何日记信息。"""
    if dto.get("target_type_id") != 3:
        return dto

    req_uuid = str(dto.get("request_uuid") or "")
    is_media = req_uuid.startswith("log_media_reward_")
    safe_sub = "🖼️ 日记配图/多媒体加成奖励" if is_media else "📖 记录生活手账获得蛋能量"

    dto["subtitle"] = safe_sub
    dto["image_url"] = None
    asset = dto.get("asset_display")
    if isinstance(asset, dict):
        asset["subtitle"] = safe_sub
        asset["image_url"] = None
        detail = asset.get("detail_info")
        if isinstance(detail, dict):
            detail.pop("title", None)
            detail.pop("mood_id", None)
            detail.pop("mood_name", None)
    top_detail = dto.get("detail_info")
    if isinstance(top_detail, dict):
        top_detail.pop("title", None)
        top_detail.pop("mood_id", None)
        top_detail.pop("mood_name", None)
    return dto


def _build_recent_transactions(db: Session) -> List[Dict[str, Any]]:
    rows = (
        db.query(EggEnergyTransaction)
        .order_by(EggEnergyTransaction.id.desc())
        .limit(8)
        .all()
    )
    if not rows:
        return []
    user_ids = {tx.user_id for tx in rows}
    users = db.query(User).filter(User.id.in_(user_ids)).all()
    user_map = {u.id: u for u in users}
    items: List[Dict[str, Any]] = []
    for tx in rows:
        u = user_map.get(tx.user_id)
        dto = serialize_energy_transaction(
            db,
            tx,
            extra_fields={
                "user_id": tx.user_id,
                "username": u.username if u else f"用户#{tx.user_id}",
                "nickname": u.nickname if u else None,
            },
        )
        items.append(_sanitize_dashboard_transaction(dto))
    return items


def _query_attachment_counts(db: Session) -> Tuple[int, int, int]:
    """单条 SQL 统计普通孩子未删日记下的图片/语音/视频 3 类附件数量（兼容 log_uuid 延迟关联）。"""
    row = (
        db.query(
            func.count(func.distinct(case((Attachment.mime_type.like("image/%"), Attachment.id), else_=None))),
            func.count(func.distinct(case((Attachment.mime_type.like("audio/%"), Attachment.id), else_=None))),
            func.count(func.distinct(case((Attachment.mime_type.like("video/%"), Attachment.id), else_=None))),
        )
        .join(
            Log,
            or_(
                Attachment.log_id == Log.id,
                and_(Attachment.log_id.is_(None), Attachment.log_uuid == Log.uuid),
            ),
        )
        .join(User, Log.user_id == User.id)
        .filter(User.is_admin == False, Log.is_deleted == False)
        .first()
    )
    if not row:
        return 0, 0, 0
    return int(row[0] or 0), int(row[1] or 0), int(row[2] or 0)


def _query_mall_asset_counts(db: Session) -> Dict[str, int]:
    """联表排除已软删除父系列下的子资产残留，统计贴纸与画布双资产及系列启用数量。"""
    sticker_series_cnt = db.query(func.count(StickerSeries.id)).filter(StickerSeries.is_deleted == False).scalar() or 0
    sticker_active_series_cnt = (
        db.query(func.count(StickerSeries.id))
        .filter(StickerSeries.is_deleted == False, StickerSeries.is_active == True)
        .scalar()
        or 0
    )
    sticker_total_cnt = (
        db.query(func.count(StickerConfig.id))
        .join(StickerSeries, StickerConfig.series_id == StickerSeries.id)
        .filter(StickerSeries.is_deleted == False, StickerConfig.is_deleted == False)
        .scalar()
        or 0
    )
    sticker_active_cnt = (
        db.query(func.count(StickerConfig.id))
        .join(StickerSeries, StickerConfig.series_id == StickerSeries.id)
        .filter(
            StickerSeries.is_deleted == False,
            StickerSeries.is_active == True,
            StickerConfig.is_deleted == False,
            StickerConfig.is_active == True,
        )
        .scalar()
        or 0
    )
    canvas_series_cnt = db.query(func.count(CanvasSeries.id)).filter(CanvasSeries.is_deleted == False).scalar() or 0
    canvas_active_series_cnt = (
        db.query(func.count(CanvasSeries.id))
        .filter(CanvasSeries.is_deleted == False, CanvasSeries.is_active == True)
        .scalar()
        or 0
    )
    canvas_set_cnt = (
        db.query(func.count(CanvasSet.id))
        .join(CanvasSeries, CanvasSet.series_id == CanvasSeries.id)
        .filter(CanvasSeries.is_deleted == False, CanvasSet.is_deleted == False)
        .scalar()
        or 0
    )
    canvas_active_cnt = (
        db.query(func.count(CanvasSet.id))
        .join(CanvasSeries, CanvasSet.series_id == CanvasSeries.id)
        .filter(
            CanvasSeries.is_deleted == False,
            CanvasSeries.is_active == True,
            CanvasSet.is_deleted == False,
            CanvasSet.is_active == True,
        )
        .scalar()
        or 0
    )
    canvas_inst_cnt = (
        db.query(func.count(CanvasInstance.id))
        .join(CanvasSet, CanvasInstance.canvas_set_id == CanvasSet.id)
        .join(CanvasSeries, CanvasSet.series_id == CanvasSeries.id)
        .filter(
            CanvasSeries.is_deleted == False,
            CanvasSet.is_deleted == False,
            CanvasInstance.is_deleted == False,
        )
        .scalar()
        or 0
    )
    return {
        "sticker_series_count": int(sticker_series_cnt),
        "sticker_active_series_count": int(sticker_active_series_cnt),
        "sticker_total_count": int(sticker_total_cnt),
        "sticker_active_count": int(sticker_active_cnt),
        "canvas_series_count": int(canvas_series_cnt),
        "canvas_active_series_count": int(canvas_active_series_cnt),
        "canvas_set_count": int(canvas_set_cnt),
        "canvas_active_count": int(canvas_active_cnt),
        "canvas_instance_count": int(canvas_inst_cnt),
    }


async def build_admin_dashboard_overview(
    db: Session,
    force_refresh: bool = False,
) -> Dict[str, Any]:
    """聚合返回管理端首页看板所需的全量统计与状态信息（严禁泄露日记正文/标题/情绪）。"""
    if force_refresh:
        invalidate_dashboard_storage_cache()
        invalidate_server_stt_cache()

    now = datetime.datetime.now()
    today = now.date()
    today_str = today.strftime("%Y-%m-%d")

    period_trend = build_dashboard_period_trend(db, period="week", user_id=None, today=today)
    today_diaries = next(
        (int(p["diary_count"]) for p in period_trend["points"] if p["key"] == today_str),
        0,
    )
    week_diaries = int(period_trend["totals"]["diary_count"])

    children_cards, today_checkins = _build_children_overview(db, today)
    promotions_overview, active_promos, upcoming_promos = build_promotions_and_checkin(db, now)
    boost_items, active_boosts, upcoming_boosts = build_dashboard_boost_overview(db, now)
    promotions_overview["boost_items"] = boost_items
    recent_transactions = _build_recent_transactions(db)
    system_health = await build_system_health(force_refresh=force_refresh)

    total_diaries = (
        db.query(func.count(Log.id))
        .join(User, Log.user_id == User.id)
        .filter(User.is_admin == False, Log.is_deleted == False)
        .scalar()
        or 0
    )
    img_cnt, audio_cnt, video_cnt = _query_attachment_counts(db)
    mall_counts = _query_mall_asset_counts(db)

    summary = {
        "total_children": len(children_cards),
        "active_children": sum(1 for c in children_cards if c["is_active"]),
        "pending_lock_reset_count": sum(1 for c in children_cards if c["lock_reset_flag"] == "default_requested"),
        "total_diaries": int(total_diaries),
        "today_diaries": int(today_diaries),
        "week_diaries": int(week_diaries),
        "today_checkins": int(today_checkins),
        "total_egg_energy": sum(int(c["egg_energy"]) for c in children_cards),
        "redeemable_egg_energy": sum(int(c["egg_energy"]) for c in children_cards if c["is_active"]),
        "image_attachment_count": img_cnt,
        "audio_attachment_count": audio_cnt,
        "video_attachment_count": video_cnt,
        **mall_counts,
        "active_promotions_count": int(active_promos),
        "upcoming_promotions_count": int(upcoming_promos),
        "active_boosts_count": int(active_boosts),
        "upcoming_boosts_count": int(upcoming_boosts),
    }

    return {
        "generated_at": now.strftime("%Y-%m-%d %H:%M:%S"),
        "summary": summary,
        "period_trend": period_trend,
        "children_overview": children_cards,
        "promotions_overview": promotions_overview,
        "recent_transactions": recent_transactions,
        "system_health": system_health,
    }
