"""
蛋能量加倍活动 Admin CRUD 与批量战报统计服务（无 N+1 查询，分配 9001 起步主键）。
"""

import datetime
from typing import Any, Dict, List, Optional
from sqlalchemy import func
from sqlalchemy.orm import Session, selectinload

from ...models import EggEnergyTransaction
from ...models_boost import EnergyBoostCampaign, EnergyBoostTargetUser
from ..campaign_lifecycle import (
    apply_campaign_status_filter,
    assert_can_manual_enable,
    auto_expire_campaigns,
    normalize_to_local_naive,
    resolve_active_state_on_save,
    validate_time_range,
)

ENERGY_BOOST_START_ID = 9001


def get_next_energy_boost_id(db: Session) -> int:
    """获取下一个蛋能量加倍活动 ID（9001 起步）。"""
    max_id = db.query(func.max(EnergyBoostCampaign.id)).scalar()
    if max_id is None or max_id < ENERGY_BOOST_START_ID - 1:
        return ENERGY_BOOST_START_ID
    return int(max_id) + 1


def _preload_boost_stats(db: Session, campaign_ids: List[int]) -> Dict[int, Dict[str, int]]:
    """单次 SQL 批量聚合每场加倍活动的触发日记篇数与累计额外加赠能量（彻底杜绝 N+1）。"""
    if not campaign_ids:
        return {}
    rows = (
        db.query(
            EggEnergyTransaction.boost_campaign_id,
            func.count(func.distinct(EggEnergyTransaction.target_id)),
            func.coalesce(
                func.sum(
                    EggEnergyTransaction.change_amount
                    - func.coalesce(EggEnergyTransaction.base_amount, EggEnergyTransaction.change_amount)
                ),
                0,
            ),
        )
        .filter(
            EggEnergyTransaction.boost_campaign_id.in_(campaign_ids),
            EggEnergyTransaction.target_type_id == 3,
        )
        .group_by(EggEnergyTransaction.boost_campaign_id)
        .all()
    )
    stats_map: Dict[int, Dict[str, int]] = {}
    for cid, diary_cnt, bonus_sum in rows:
        if cid is None:
            continue
        stats_map[int(cid)] = {
            "triggered_diary_count": int(diary_cnt or 0),
            "bonus_energy_granted": max(0, int(bonus_sum or 0)),
        }
    return stats_map


def serialize_energy_boost(
    campaign: EnergyBoostCampaign,
    stats_map: Optional[Dict[int, Dict[str, int]]] = None,
) -> Dict[str, Any]:
    """将活动 ORM 对象及预加载战报组装为响应字典。"""
    stat = (stats_map or {}).get(campaign.id, {})
    return {
        "id": campaign.id,
        "name": campaign.name,
        "description": campaign.description,
        "multiplier": float(campaign.multiplier),
        "reward_scope": campaign.reward_scope,
        "start_time": campaign.start_time,
        "end_time": campaign.end_time,
        "weekdays_mask": campaign.weekdays_mask,
        "daily_limit_per_user": int(campaign.daily_limit_per_user or 0),
        "min_content_length": int(campaign.min_content_length or 0),
        "target_user_scope": campaign.target_user_scope or "ALL",
        "target_user_ids": [tu.user_id for tu in (campaign.target_users or [])],
        "is_active": bool(campaign.is_active),
        "auto_expired": bool(campaign.auto_expired),
        "is_deleted": bool(campaign.is_deleted),
        "created_at": campaign.created_at,
        "updated_at": campaign.updated_at,
        "triggered_diary_count": stat.get("triggered_diary_count", 0),
        "bonus_energy_granted": stat.get("bonus_energy_granted", 0),
    }


def list_all_energy_boosts(
    db: Session,
    page: int = 1,
    page_size: int = 10,
    keyword: Optional[str] = None,
    status: Optional[str] = None,
    start_date: Optional[str] = None,
    end_date: Optional[str] = None,
) -> Dict[str, Any]:
    """分页查询全部未软删除的蛋能量加倍活动（先同步逾期活动，再应用四态筛选与批量战报）。"""
    now = datetime.datetime.now()
    auto_expire_campaigns(db, EnergyBoostCampaign, now=now, mark_auto_expired=True, commit=True)

    query = (
        db.query(EnergyBoostCampaign)
        .options(selectinload(EnergyBoostCampaign.target_users))
        .filter(EnergyBoostCampaign.is_deleted == False)
    )

    if keyword and keyword.strip():
        kw = f"%{keyword.strip()}%"
        query = query.filter(
            (EnergyBoostCampaign.name.ilike(kw)) | (EnergyBoostCampaign.description.ilike(kw))
        )

    query = apply_campaign_status_filter(query, EnergyBoostCampaign, status, now=now)

    if start_date and start_date.strip():
        try:
            s_dt = datetime.datetime.strptime(f"{start_date.strip()} 00:00:00", "%Y-%m-%d %H:%M:%S")
            query = query.filter(EnergyBoostCampaign.end_time >= s_dt)
        except Exception:
            pass

    if end_date and end_date.strip():
        try:
            e_dt = datetime.datetime.strptime(f"{end_date.strip()} 23:59:59", "%Y-%m-%d %H:%M:%S")
            query = query.filter(EnergyBoostCampaign.start_time <= e_dt)
        except Exception:
            pass

    query = query.order_by(EnergyBoostCampaign.id.desc())
    total = query.count()
    total_pages = (total + page_size - 1) // page_size if total > 0 else 1
    rows = query.offset((page - 1) * page_size).limit(page_size).all()

    stats_map = _preload_boost_stats(db, [c.id for c in rows])
    items = [serialize_energy_boost(c, stats_map) for c in rows]
    return {
        "items": items,
        "total": total,
        "page": page,
        "page_size": page_size,
        "total_pages": total_pages,
    }


def get_energy_boost_by_id(db: Session, campaign_id: int) -> Optional[EnergyBoostCampaign]:
    return (
        db.query(EnergyBoostCampaign)
        .options(selectinload(EnergyBoostCampaign.target_users))
        .filter(EnergyBoostCampaign.id == campaign_id, EnergyBoostCampaign.is_deleted == False)
        .first()
    )


def _sync_target_users(db: Session, campaign_id: int, scope: str, user_ids: List[int]) -> None:
    db.query(EnergyBoostTargetUser).filter(EnergyBoostTargetUser.campaign_id == campaign_id).delete()
    if scope == "SPECIFIC" and user_ids:
        for uid in sorted(set(int(u) for u in user_ids)):
            db.add(EnergyBoostTargetUser(campaign_id=campaign_id, user_id=uid))


def create_energy_boost(db: Session, data: Dict[str, Any]) -> Dict[str, Any]:
    """创建新的蛋能量加倍活动（支持 9001 起步号段与创建即逾期防呆）。"""
    now = datetime.datetime.now()
    start_dt = normalize_to_local_naive(data["start_time"])
    end_dt = normalize_to_local_naive(data["end_time"])
    validate_time_range(start_dt, end_dt)

    final_active, final_auto_exp, _ = resolve_active_state_on_save(
        old_start=None,
        old_end=None,
        old_active=True,
        old_auto_expired=False,
        new_start=start_dt,
        new_end=end_dt,
        requested_is_active=data.get("is_active", True),
        is_create=True,
        now=now,
    )

    cid = get_next_energy_boost_id(db)
    scope = data.get("target_user_scope", "ALL")
    campaign = EnergyBoostCampaign(
        id=cid,
        name=data["name"].strip(),
        description=(data.get("description") or "").strip() or None,
        multiplier=float(data["multiplier"]),
        reward_scope=data.get("reward_scope", "DIARY_ALL"),
        start_time=start_dt,
        end_time=end_dt,
        weekdays_mask=data.get("weekdays_mask"),
        daily_limit_per_user=int(data.get("daily_limit_per_user", 0)),
        min_content_length=int(data.get("min_content_length", 0)),
        target_user_scope=scope,
        is_active=final_active,
        auto_expired=final_auto_exp,
        is_deleted=False,
        created_at=now,
        updated_at=now,
    )
    db.add(campaign)
    db.flush()
    _sync_target_users(db, campaign.id, scope, data.get("target_user_ids") or [])
    db.commit()
    db.refresh(campaign)
    return serialize_energy_boost(get_energy_boost_by_id(db, campaign.id) or campaign)


def update_energy_boost(
    db: Session,
    campaign_id: int,
    data: Dict[str, Any],
) -> Optional[Dict[str, Any]]:
    """更新加倍活动；若修改了时间段则自动联动更新启停态与 auto_expired。"""
    campaign = get_energy_boost_by_id(db, campaign_id)
    if not campaign:
        return None

    now = datetime.datetime.now()
    old_start = campaign.start_time
    old_end = campaign.end_time
    new_start = normalize_to_local_naive(data["start_time"]) if data.get("start_time") is not None else old_start
    new_end = normalize_to_local_naive(data["end_time"]) if data.get("end_time") is not None else old_end
    validate_time_range(new_start, new_end)

    final_active, final_auto_exp, _ = resolve_active_state_on_save(
        old_start=old_start,
        old_end=old_end,
        old_active=bool(campaign.is_active),
        old_auto_expired=bool(campaign.auto_expired),
        new_start=new_start,
        new_end=new_end,
        requested_is_active=data.get("is_active"),
        is_create=False,
        now=now,
    )

    if data.get("name") is not None:
        campaign.name = data["name"].strip()
    if "description" in data and data["description"] is not None:
        campaign.description = data["description"].strip() or None
    if data.get("multiplier") is not None:
        campaign.multiplier = float(data["multiplier"])
    if data.get("reward_scope") is not None:
        campaign.reward_scope = data["reward_scope"]
    campaign.start_time = new_start
    campaign.end_time = new_end
    if "weekdays_mask" in data:
        campaign.weekdays_mask = data["weekdays_mask"]
    if data.get("daily_limit_per_user") is not None:
        campaign.daily_limit_per_user = int(data["daily_limit_per_user"])
    if data.get("min_content_length") is not None:
        campaign.min_content_length = int(data["min_content_length"])
    if data.get("target_user_scope") is not None:
        campaign.target_user_scope = data["target_user_scope"]
    if data.get("target_user_ids") is not None:
        _sync_target_users(db, campaign.id, campaign.target_user_scope, data["target_user_ids"])

    campaign.is_active = final_active
    campaign.auto_expired = final_auto_exp
    campaign.updated_at = now
    db.commit()

    refreshed = get_energy_boost_by_id(db, campaign.id) or campaign
    stats_map = _preload_boost_stats(db, [refreshed.id])
    return serialize_energy_boost(refreshed, stats_map)


def toggle_energy_boost_active(
    db: Session,
    campaign_id: int,
    is_active: bool,
) -> Optional[Dict[str, Any]]:
    """快捷启停加倍活动：手动停用时保持 auto_expired=False（阻断宽限窗）；逾期禁止直接启用。"""
    campaign = get_energy_boost_by_id(db, campaign_id)
    if not campaign:
        return None

    now = datetime.datetime.now()
    if is_active:
        assert_can_manual_enable(campaign.end_time, now=now)
        campaign.is_active = True
        campaign.auto_expired = False
    else:
        campaign.is_active = False
        campaign.auto_expired = False

    campaign.updated_at = now
    db.commit()
    stats_map = _preload_boost_stats(db, [campaign.id])
    return serialize_energy_boost(campaign, stats_map)


def delete_energy_boost(db: Session, campaign_id: int) -> bool:
    """软删除加倍活动（历史流水快照保留不破坏对账）。"""
    campaign = get_energy_boost_by_id(db, campaign_id)
    if not campaign:
        return False
    campaign.is_deleted = True
    campaign.is_active = False
    campaign.auto_expired = False
    campaign.updated_at = datetime.datetime.now()
    db.commit()
    return True

