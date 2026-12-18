"""
活动统一生命周期共享服务：
同时服务于「商城优惠活动（Promotion）」与「蛋能量加倍活动（EnergyBoostCampaign）」，
负责时间归一化、逾期自动落库停用、四态筛选口径、编辑改期自动联动启停与逾期启用拦截。
"""

import datetime
from typing import Optional, Tuple, Type
from fastapi import HTTPException
from sqlalchemy.exc import OperationalError
from sqlalchemy.orm import Session


def normalize_to_local_naive(dt: Optional[datetime.datetime]) -> Optional[datetime.datetime]:
    """将任意时间标准化为服务器本地 Naive datetime，确保活动与交易时间戳口径一致。"""
    if dt is None:
        return None
    if dt.tzinfo is not None:
        return dt.astimezone().replace(tzinfo=None)
    return dt


def validate_time_range(start_time: datetime.datetime, end_time: datetime.datetime) -> None:
    """校验活动起止时间合法性。"""
    if end_time <= start_time:
        raise HTTPException(status_code=400, detail="活动结束时间必须晚于开始时间")


def auto_expire_campaigns(
    db: Session,
    model_cls: Type,
    now: Optional[datetime.datetime] = None,
    mark_auto_expired: bool = False,
    commit: bool = True,
) -> int:
    """
    惰性批量将已过结束时间但库内仍为启用状态的活动落库置为停用。
    先执行纯只读存在性检查，仅当确实存在逾期记录时才发起 UPDATE 写锁，避免 C 端并发只读查询在 SQLite WAL 下锁库。
    """
    cur_now = normalize_to_local_naive(now) or datetime.datetime.now()
    pending_expired = (
        db.query(model_cls.id)
        .filter(
            model_cls.is_deleted == False,
            model_cls.is_active == True,
            model_cls.end_time < cur_now,
        )
        .first()
    )
    if pending_expired is None:
        return 0

    values: dict = {model_cls.is_active: False}
    if mark_auto_expired and hasattr(model_cls, "auto_expired"):
        values[model_cls.auto_expired] = True

    try:
        updated = (
            db.query(model_cls)
            .filter(
                model_cls.is_deleted == False,
                model_cls.is_active == True,
                model_cls.end_time < cur_now,
            )
            .update(values, synchronize_session="fetch")
        )
        if updated:
            db.flush()
            if commit:
                db.commit()
        return int(updated or 0)
    except OperationalError:
        if commit:
            db.rollback()
            return 0
        raise


def apply_campaign_status_filter(
    query,
    model_cls: Type,
    status: Optional[str],
    now: Optional[datetime.datetime] = None,
):
    """
    应用四态筛选条件（以 end_time < now 最高优先级归口「已结束」，彻底与「人工停用」解耦）：
    - active: is_active=True 且处于 [start_time, end_time]
    - upcoming: is_active=True 且 start_time > now
    - ended: end_time < now（无论是否已自动停用）
    - disabled: is_active=False 且 end_time >= now
    """
    cur_now = normalize_to_local_naive(now) or datetime.datetime.now()
    if status == "active":
        return query.filter(
            model_cls.is_active == True,
            model_cls.start_time <= cur_now,
            model_cls.end_time >= cur_now,
        )
    if status == "upcoming":
        return query.filter(
            model_cls.is_active == True,
            model_cls.start_time > cur_now,
        )
    if status == "ended":
        return query.filter(model_cls.end_time < cur_now)
    if status == "disabled":
        return query.filter(
            model_cls.is_active == False,
            model_cls.end_time >= cur_now,
        )
    return query


def _is_time_changed(old_dt: datetime.datetime, new_dt: datetime.datetime) -> bool:
    """判定时间点是否实质变更（兼容前端 datetime-local 截断秒与微秒的回传）。"""
    old_clean = old_dt.replace(microsecond=0)
    new_clean = new_dt.replace(microsecond=0)
    if old_clean == new_clean:
        return False
    if new_clean.second == 0 and new_clean == old_clean.replace(second=0):
        return False
    return True


def resolve_active_state_on_save(
    old_start: Optional[datetime.datetime],
    old_end: Optional[datetime.datetime],
    old_active: bool,
    old_auto_expired: bool,
    new_start: datetime.datetime,
    new_end: datetime.datetime,
    requested_is_active: Optional[bool],
    is_create: bool,
    now: Optional[datetime.datetime] = None,
) -> Tuple[bool, bool, str]:
    """
    新建或编辑保存时解析最终 (is_active, auto_expired, action_tag)：
    1. 若新结束时间已逾期（<= now），强制停用并标记 auto_expired=True；
    2. 新建且未逾期：采用 requested_is_active（默认 True）；
    3. 编辑且修改了开始或结束时间段且未逾期：自动启用（auto_enabled）并重置 auto_expired=False；
    4. 编辑未修改时间段：保留原人工停用状态或按明确传入的 requested_is_active 更新。
    """
    cur_now = normalize_to_local_naive(now) or datetime.datetime.now()
    if new_end <= cur_now:
        return False, True, "auto_expired"

    if is_create:
        active_val = True if requested_is_active is None else bool(requested_is_active)
        return active_val, False, "created"

    time_changed = (
        old_start is not None
        and old_end is not None
        and (_is_time_changed(old_start, new_start) or _is_time_changed(old_end, new_end))
    )
    if time_changed:
        return True, False, "auto_enabled"

    final_active = bool(old_active) if requested_is_active is None else bool(requested_is_active)
    final_auto_expired = False if final_active else bool(old_auto_expired)
    return final_active, final_auto_expired, "unchanged"


def assert_can_manual_enable(
    end_time: datetime.datetime,
    now: Optional[datetime.datetime] = None,
) -> None:
    """校验是否允许通过快捷开关手动启用，已逾期活动禁止直接启用。"""
    cur_now = normalize_to_local_naive(now) or datetime.datetime.now()
    norm_end = normalize_to_local_naive(end_time)
    if norm_end is not None and norm_end <= cur_now:
        raise HTTPException(
            status_code=400,
            detail="该活动已过结束时间，请先点击「编辑」延长有效时间段",
        )

