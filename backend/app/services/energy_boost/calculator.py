"""
蛋能量加倍活动核心计算与防刷校验引擎：
1. Decimal + ROUND_CEILING 精确向上取整；
2. 多活动重叠取最高倍率（不叠加）；
3. 双时间交叉判定（实时生效 + 48 小时离线宽限窗 + 10 分钟防时钟穿越 + 区分 auto_expired）；
4. 星期掩码、剥离贴纸标签后的字数门槛、基于不可篡改流水表的每日去重限额；
5. 两阶段日记/附件同步数学恒等闭环（DIARY_ALL 继承锁定，DIARY_MEDIA_ONLY 差额补齐且防老日记套利）。
"""

import datetime
import re
from decimal import Decimal, ROUND_CEILING
from typing import Optional, Tuple
from sqlalchemy import and_, func, or_
from sqlalchemy.orm import Session, selectinload

from ...models import EggEnergyTransaction, Log
from ...models_boost import EnergyBoostCampaign
from ..campaign_lifecycle import auto_expire_campaigns, normalize_to_local_naive

STICKER_TAG_RE = re.compile(r"\[sticker:[^\]]*\]")
OFFLINE_GRACE_HOURS = 48
FUTURE_SKEW_MINUTES = 10


def strip_sticker_tags(content: Optional[str]) -> str:
    """剔除正文中的贴纸标记并去除首尾空白，防止贴纸占位凑字数。"""
    if not content:
        return ""
    return STICKER_TAG_RE.sub("", content).strip()


def calc_effective_content_length(content: Optional[str]) -> int:
    """计算剔除贴纸标记后的纯文本有效长度。"""
    return len(strip_sticker_tags(content))


def calc_boosted_amount(base_amount: int, multiplier: float) -> int:
    """使用 Decimal 执行精确倍率乘法并向上取整（ROUND_CEILING）。"""
    if base_amount <= 0:
        return 0
    if multiplier <= 1.0:
        return int(base_amount)
    res = (Decimal(str(base_amount)) * Decimal(str(multiplier))).to_integral_value(
        rounding=ROUND_CEILING
    )
    return max(int(base_amount), int(res))


def match_weekday(dt: datetime.datetime, weekdays_mask: Optional[str]) -> bool:
    """判断日期是否符合星期掩码（1=周一 .. 7=周日）；空值代表全周生效。"""
    if not weekdays_mask or not weekdays_mask.strip():
        return True
    allowed = {int(x.strip()) for x in weekdays_mask.split(",") if x.strip().isdigit()}
    if not allowed:
        return True
    return (dt.weekday() + 1) in allowed


def count_user_boosted_diaries_on_date(
    db: Session,
    user_id: int,
    campaign_id: int,
    target_date: datetime.date,
) -> int:
    """
    基于不可篡改的蛋能量流水表统计用户在指定日期已享受某活动的去重日记篇数。
    优先取关联日记的 incident_date（保障周末离线日记归入对应日期），若日记已删除则回退流水创建时间。
    """
    day_start = datetime.datetime.combine(target_date, datetime.time.min)
    day_end = day_start + datetime.timedelta(days=1)
    eff_dt = func.coalesce(Log.incident_date, EggEnergyTransaction.created_at)

    cnt = (
        db.query(func.count(func.distinct(EggEnergyTransaction.target_id)))
        .outerjoin(
            Log,
            and_(
                EggEnergyTransaction.target_type_id == 3,
                EggEnergyTransaction.target_id == Log.id,
            ),
        )
        .filter(
            EggEnergyTransaction.user_id == user_id,
            EggEnergyTransaction.boost_campaign_id == campaign_id,
            EggEnergyTransaction.target_type_id == 3,
            eff_dt >= day_start,
            eff_dt < day_end,
        )
        .scalar()
    )
    return int(cnt or 0)


def _is_campaign_targeted_to_user(campaign: EnergyBoostCampaign, user_id: int) -> bool:
    if campaign.target_user_scope != "SPECIFIC":
        return True
    return any(tu.user_id == user_id for tu in (campaign.target_users or []))


def _resolve_match_quota_date(
    campaign: EnergyBoostCampaign,
    server_now: datetime.datetime,
    incident_date: Optional[datetime.datetime],
    allow_offline_grace: bool = True,
) -> Optional[datetime.date]:
    """
    交叉判定活动是否命中（实时命中优先；其次检查 48 小时离线宽限窗并严防未来穿越）。
    同时保证：若某活动在有效期内被管理员人工停用（is_active=False 且 auto_expired=False），不触发任何命中。
    """
    if (
        campaign.is_active
        and campaign.start_time <= server_now <= campaign.end_time
        and match_weekday(server_now, campaign.weekdays_mask)
    ):
        return server_now.date()

    if not allow_offline_grace:
        return None

    # 仅启用态或“自然逾期自动停用态（auto_expired=True）”可进入离线宽限窗
    if not (campaign.is_active or campaign.auto_expired):
        return None
    if incident_date is None:
        return None

    norm_inc = normalize_to_local_naive(incident_date)
    if norm_inc is None:
        return None

    grace_deadline = campaign.end_time + datetime.timedelta(hours=OFFLINE_GRACE_HOURS)
    max_allowed_client_dt = server_now + datetime.timedelta(minutes=FUTURE_SKEW_MINUTES)

    if (
        campaign.start_time <= norm_inc <= campaign.end_time
        and match_weekday(norm_inc, campaign.weekdays_mask)
        and server_now <= grace_deadline
        and norm_inc <= max_allowed_client_dt
    ):
        return norm_inc.date()

    return None


def select_best_diary_boost(
    db: Session,
    user_id: int,
    content: Optional[str],
    has_media: bool,
    incident_date: Optional[datetime.datetime],
    server_now: Optional[datetime.datetime] = None,
    require_media_only: bool = False,
    strict_incident_window: bool = False,
) -> Optional[EnergyBoostCampaign]:
    """
    为用户本次日记选取最优（最高倍率）的蛋能量加倍活动；无符合条件活动返回 None。
    - require_media_only: 为 True 时仅匹配 DIARY_MEDIA_ONLY 活动（用于两阶段补图）。
    - strict_incident_window: 为 True 时要求日记本身提交时间也落在该活动有效窗口内（封堵老日记补图套利）。
    """
    cur_now = normalize_to_local_naive(server_now) or datetime.datetime.now()
    auto_expire_campaigns(db, EnergyBoostCampaign, now=cur_now, mark_auto_expired=True, commit=False)

    candidates = (
        db.query(EnergyBoostCampaign)
        .options(selectinload(EnergyBoostCampaign.target_users))
        .filter(
            EnergyBoostCampaign.is_deleted == False,
            or_(EnergyBoostCampaign.is_active == True, EnergyBoostCampaign.auto_expired == True),
        )
        .order_by(EnergyBoostCampaign.multiplier.desc(), EnergyBoostCampaign.id.desc())
        .all()
    )
    if not candidates:
        return None

    content_len = calc_effective_content_length(content)
    norm_inc = normalize_to_local_naive(incident_date)

    for campaign in candidates:
        if require_media_only and campaign.reward_scope != "DIARY_MEDIA_ONLY":
            continue
        if campaign.reward_scope == "DIARY_MEDIA_ONLY" and not has_media:
            continue
        if not _is_campaign_targeted_to_user(campaign, user_id):
            continue
        if campaign.min_content_length > 0 and content_len < campaign.min_content_length:
            continue

        if strict_incident_window:
            if norm_inc is None:
                continue
            if not (campaign.start_time <= norm_inc <= campaign.end_time and match_weekday(norm_inc, campaign.weekdays_mask)):
                continue

        quota_date = _resolve_match_quota_date(
            campaign=campaign,
            server_now=cur_now,
            incident_date=norm_inc,
            allow_offline_grace=True,
        )
        if quota_date is None:
            continue

        if campaign.daily_limit_per_user > 0:
            used = count_user_boosted_diaries_on_date(db, user_id, campaign.id, quota_date)
            if used >= campaign.daily_limit_per_user:
                continue

        return campaign

    return None


def resolve_log_reward_with_boost(
    db: Session,
    user_id: int,
    content: Optional[str],
    has_media: bool,
    incident_date: Optional[datetime.datetime],
    server_now: Optional[datetime.datetime] = None,
) -> Tuple[int, int, Optional[int], Optional[float]]:
    """
    计算新建日记入账时的 (final_amount, base_amount, boost_campaign_id, boost_multiplier)。
    """
    base_amount = 30 if has_media else 10
    campaign = select_best_diary_boost(
        db=db,
        user_id=user_id,
        content=content,
        has_media=has_media,
        incident_date=incident_date,
        server_now=server_now,
    )
    if not campaign:
        return base_amount, base_amount, None, None

    final_amount = calc_boosted_amount(base_amount, campaign.multiplier)
    return final_amount, base_amount, campaign.id, float(campaign.multiplier)


def resolve_log_media_boost_reward(
    db: Session,
    log: Log,
    user_id: int,
    server_now: Optional[datetime.datetime] = None,
) -> Tuple[int, int, Optional[int], Optional[float]]:
    """
    两阶段同步首次上传/关联附件补发奖励时的数学闭环计算：
    1. 若阶段 2（log_reward_{uuid}）已锁定加倍活动，无条件继承该倍率补足 ceil(30*M) - base_tx.change_amount；
    2. 若阶段 2 未锁定活动，仅当该日记自身提交时间命中有效 DIARY_MEDIA_ONLY 活动且满足护栏时，补足 ceil(30*M) - 10；
    3. 其余情况（含历史老日记补传照片）仅发基础 +20，绝不套利。
    返回 (change_amount, base_amount, boost_campaign_id, boost_multiplier)。
    """
    base_tx = (
        db.query(EggEnergyTransaction)
        .filter(
            EggEnergyTransaction.user_id == user_id,
            EggEnergyTransaction.target_type_id == 3,
            EggEnergyTransaction.target_id == log.id,
            EggEnergyTransaction.request_uuid == f"log_reward_{log.uuid}",
        )
        .first()
    )

    if base_tx and base_tx.boost_campaign_id and base_tx.boost_multiplier and base_tx.boost_multiplier > 1.0:
        total_target = calc_boosted_amount(30, base_tx.boost_multiplier)
        delta = max(20, total_target - int(base_tx.change_amount))
        return delta, 20, base_tx.boost_campaign_id, float(base_tx.boost_multiplier)

    # 检查是否符合 DIARY_MEDIA_ONLY（严格要求日记本身创建/提交时间处于活动窗口内）
    cur_now = normalize_to_local_naive(server_now) or datetime.datetime.now()
    log_submit_dt = log.incident_date or log.created_at
    media_campaign = select_best_diary_boost(
        db=db,
        user_id=user_id,
        content=log.content,
        has_media=True,
        incident_date=log_submit_dt,
        server_now=cur_now,
        require_media_only=True,
        strict_incident_window=True,
    )
    if media_campaign:
        total_target = calc_boosted_amount(30, media_campaign.multiplier)
        base_paid = int(base_tx.change_amount) if base_tx else 10
        delta = max(20, total_target - base_paid)
        return delta, 20, media_campaign.id, float(media_campaign.multiplier)

    return 20, 20, None, None

