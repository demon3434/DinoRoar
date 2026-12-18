"""
蛋能量加倍活动 C 端活跃摘要与管理端首页看板聚合模块。
"""

import datetime
from typing import Any, Dict, List, Optional, Tuple
from sqlalchemy.orm import Session, selectinload

from ...models_boost import EnergyBoostCampaign
from ..campaign_lifecycle import auto_expire_campaigns
from .calculator import (
    calc_boosted_amount,
    count_user_boosted_diaries_on_date,
    match_weekday,
)


def _format_scope_text(reward_scope: str) -> str:
    return "仅图文/音视频日记" if reward_scope == "DIARY_MEDIA_ONLY" else "全部写日记（文字+图文）"


def _format_multiplier_label(multiplier: float) -> str:
    val = round(float(multiplier), 1)
    return f"{int(val)}×" if val.is_integer() else f"{val}×"


def _build_boost_item_dto(
    db: Session,
    campaign: EnergyBoostCampaign,
    user_id: int,
    today: datetime.date,
) -> Dict[str, Any]:
    limit = int(campaign.daily_limit_per_user or 0)
    used_today = count_user_boosted_diaries_on_date(db, user_id, campaign.id, today) if limit > 0 else 0
    remaining = max(0, limit - used_today) if limit > 0 else None

    text_preview = (
        10
        if campaign.reward_scope == "DIARY_MEDIA_ONLY"
        else calc_boosted_amount(10, campaign.multiplier)
    )
    media_preview = calc_boosted_amount(30, campaign.multiplier)

    return {
        "id": campaign.id,
        "name": campaign.name,
        "description": campaign.description,
        "multiplier": float(campaign.multiplier),
        "reward_scope": campaign.reward_scope,
        "start_time": campaign.start_time.isoformat(),
        "end_time": campaign.end_time.isoformat(),
        "weekdays_mask": campaign.weekdays_mask,
        "daily_limit_per_user": limit,
        "used_count_today": used_today,
        "remaining_count_today": remaining,
        "min_content_length": int(campaign.min_content_length or 0),
        "text_preview_energy": text_preview,
        "media_preview_energy": media_preview,
    }


def get_user_active_boost_summary(db: Session, user_id: int) -> Dict[str, Any]:
    """
    获取当前对指定用户生效及即将开始的蛋能量加倍活动摘要（含当日剩余次数与收益换算）。
    """
    now = datetime.datetime.now()
    today = now.date()
    auto_expire_campaigns(db, EnergyBoostCampaign, now=now, mark_auto_expired=True, commit=True)

    campaigns = (
        db.query(EnergyBoostCampaign)
        .options(selectinload(EnergyBoostCampaign.target_users))
        .filter(
            EnergyBoostCampaign.is_deleted == False,
            EnergyBoostCampaign.is_active == True,
            EnergyBoostCampaign.end_time >= now,
        )
        .order_by(EnergyBoostCampaign.multiplier.desc(), EnergyBoostCampaign.id.desc())
        .all()
    )

    active_items: List[Dict[str, Any]] = []
    upcoming_items: List[Dict[str, Any]] = []

    for c in campaigns:
        if c.target_user_scope == "SPECIFIC" and not any(tu.user_id == user_id for tu in (c.target_users or [])):
            continue
        if c.start_time <= now <= c.end_time and match_weekday(now, c.weekdays_mask):
            active_items.append(_build_boost_item_dto(db, c, user_id, today))
        elif c.start_time > now:
            upcoming_items.append(_build_boost_item_dto(db, c, user_id, today))

    primary = active_items[0] if active_items else None
    return {
        "has_active": primary is not None,
        "primary_campaign": primary,
        "active_campaigns": active_items,
        "upcoming_campaigns": upcoming_items[:3],
    }


def build_dashboard_boost_overview(
    db: Session,
    now: datetime.datetime,
) -> Tuple[List[Dict[str, Any]], int, int]:
    """为管理端首页看板构建蛋能量加倍活动摘要列表及统计计数。"""
    auto_expire_campaigns(db, EnergyBoostCampaign, now=now, mark_auto_expired=True, commit=True)

    campaigns = (
        db.query(EnergyBoostCampaign)
        .filter(
            EnergyBoostCampaign.is_deleted == False,
            EnergyBoostCampaign.is_active == True,
            EnergyBoostCampaign.end_time >= now,
        )
        .order_by(EnergyBoostCampaign.start_time.asc(), EnergyBoostCampaign.multiplier.desc())
        .all()
    )

    ongoing: List[Dict[str, Any]] = []
    upcoming: List[Dict[str, Any]] = []

    for c in campaigns:
        is_ongoing = c.start_time <= now <= c.end_time
        mult_str = _format_multiplier_label(c.multiplier)
        scope_str = _format_scope_text(c.reward_scope)
        text_val = 10 if c.reward_scope == "DIARY_MEDIA_ONLY" else calc_boosted_amount(10, c.multiplier)
        media_val = calc_boosted_amount(30, c.multiplier)
        highlight = f"{mult_str} · {scope_str}（图文 {media_val}⚡ / 文字 {text_val}⚡）"

        dto = {
            "id": c.id,
            "name": c.name,
            "status": "active" if is_ongoing else "upcoming",
            "multiplier": float(c.multiplier),
            "reward_scope": c.reward_scope,
            "start_time": c.start_time.isoformat(),
            "end_time": c.end_time.isoformat(),
            "weekdays_mask": c.weekdays_mask,
            "highlight_text": highlight,
        }
        if is_ongoing:
            ongoing.append(dto)
        else:
            upcoming.append(dto)

    ongoing.sort(key=lambda x: (-x["multiplier"], x["end_time"]))
    return (ongoing + upcoming)[:4], len(ongoing), len(upcoming)

