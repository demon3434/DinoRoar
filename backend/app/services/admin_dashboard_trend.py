"""
管理端首页看板自然周期成长与蛋能量趋势聚合服务。
统一对齐 Android 端自然周期（本周/本月/上月/本年），直查权威事实表并严格过滤管理员数据。
"""

import calendar
import datetime
from typing import Any, Dict, List, Optional, Tuple

from fastapi import HTTPException, status
from sqlalchemy import case, func
from sqlalchemy.orm import Session

from ..models import CheckInRecord, EggEnergyTransaction, Log, User

VALID_TREND_PERIODS = ("week", "month", "last_month", "year")


def get_period_bounds(
    period: str,
    today: Optional[datetime.date] = None,
) -> Tuple[datetime.date, datetime.date, datetime.date, datetime.date, str]:
    """
    计算指定自然周期的起止日期、上期对比窗口起止日期及聚合粒度（day | month）。
    周期边界严格与 Android 端 NaturalPeriodReviewPanel / energy_service 对齐。
    """
    ref_today = today or datetime.date.today()

    if period == "week":
        start_date = ref_today - datetime.timedelta(days=ref_today.weekday())
        end_date = start_date + datetime.timedelta(days=6)
        prev_start = start_date - datetime.timedelta(days=7)
        prev_end = start_date - datetime.timedelta(days=1)
        return start_date, end_date, prev_start, prev_end, "day"

    if period == "month":
        start_date = ref_today.replace(day=1)
        _, days_in_month = calendar.monthrange(ref_today.year, ref_today.month)
        end_date = ref_today.replace(day=days_in_month)
        prev_end = start_date - datetime.timedelta(days=1)
        prev_start = prev_end.replace(day=1)
        return start_date, end_date, prev_start, prev_end, "day"

    if period == "last_month":
        first_this_month = ref_today.replace(day=1)
        end_date = first_this_month - datetime.timedelta(days=1)
        start_date = end_date.replace(day=1)
        prev_end = start_date - datetime.timedelta(days=1)
        prev_start = prev_end.replace(day=1)
        return start_date, end_date, prev_start, prev_end, "day"

    if period == "year":
        start_date = ref_today.replace(month=1, day=1)
        end_date = ref_today.replace(month=12, day=31)
        prev_start = start_date.replace(year=ref_today.year - 1)
        prev_end = start_date - datetime.timedelta(days=1)
        return start_date, end_date, prev_start, prev_end, "month"

    raise HTTPException(
        status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
        detail=f"不支持的统计周期: {period}",
    )


def _validate_child_filter(db: Session, user_id: Optional[int]) -> None:
    """当指定孩子 ID 时校验其存在且为非管理员账号。"""
    if user_id is None:
        return
    child = (
        db.query(User.id)
        .filter(User.id == user_id, User.is_admin == False)
        .first()
    )
    if not child:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="指定的孩子账号不存在",
        )


def _query_diary_buckets(
    db: Session,
    start_dt: datetime.datetime,
    end_exclusive_dt: datetime.datetime,
    granularity: str,
    user_id: Optional[int],
) -> Dict[str, int]:
    """按日或按月聚合孩子日记篇数（严禁查询正文、标题或情绪字段）。"""
    fmt = "%Y-%m" if granularity == "month" else "%Y-%m-%d"
    bucket_expr = func.strftime(fmt, Log.incident_date)
    query = (
        db.query(bucket_expr, func.count(Log.id))
        .join(User, Log.user_id == User.id)
        .filter(
            User.is_admin == False,
            Log.is_deleted == False,
            Log.incident_date >= start_dt,
            Log.incident_date < end_exclusive_dt,
        )
    )
    if user_id is not None:
        query = query.filter(Log.user_id == user_id)
    rows = query.group_by(bucket_expr).all()
    return {str(k): int(v or 0) for k, v in rows if k}


def _query_energy_buckets(
    db: Session,
    start_dt: datetime.datetime,
    end_exclusive_dt: datetime.datetime,
    granularity: str,
    user_id: Optional[int],
) -> Dict[str, Tuple[int, int]]:
    """按日或按月直查蛋能量流水表聚合发放与消耗总额。"""
    fmt = "%Y-%m" if granularity == "month" else "%Y-%m-%d"
    bucket_expr = func.strftime(fmt, EggEnergyTransaction.created_at)
    gained_expr = func.coalesce(
        func.sum(
            case(
                (EggEnergyTransaction.change_amount > 0, EggEnergyTransaction.change_amount),
                else_=0,
            )
        ),
        0,
    )
    spent_expr = func.coalesce(
        func.sum(
            case(
                (EggEnergyTransaction.change_amount < 0, func.abs(EggEnergyTransaction.change_amount)),
                else_=0,
            )
        ),
        0,
    )
    query = (
        db.query(bucket_expr, gained_expr, spent_expr)
        .join(User, EggEnergyTransaction.user_id == User.id)
        .filter(
            User.is_admin == False,
            EggEnergyTransaction.created_at >= start_dt,
            EggEnergyTransaction.created_at < end_exclusive_dt,
        )
    )
    if user_id is not None:
        query = query.filter(EggEnergyTransaction.user_id == user_id)
    rows = query.group_by(bucket_expr).all()
    return {str(k): (int(g or 0), int(s or 0)) for k, g, s in rows if k}


def _query_checkin_buckets(
    db: Session,
    start_date: datetime.date,
    end_date: datetime.date,
    granularity: str,
    user_id: Optional[int],
) -> Dict[str, int]:
    """按日或按月聚合孩子每日敲蛋签到人次。"""
    start_str = start_date.strftime("%Y-%m-%d")
    end_str = end_date.strftime("%Y-%m-%d")
    bucket_expr = (
        func.substr(CheckInRecord.check_in_date, 1, 7)
        if granularity == "month"
        else CheckInRecord.check_in_date
    )
    query = (
        db.query(bucket_expr, func.count(CheckInRecord.id))
        .join(User, CheckInRecord.user_id == User.id)
        .filter(
            User.is_admin == False,
            CheckInRecord.check_in_date >= start_str,
            CheckInRecord.check_in_date <= end_str,
        )
    )
    if user_id is not None:
        query = query.filter(CheckInRecord.user_id == user_id)
    rows = query.group_by(bucket_expr).all()
    return {str(k): int(v or 0) for k, v in rows if k}


def _query_prev_period_totals(
    db: Session,
    prev_start: datetime.date,
    prev_end: datetime.date,
    user_id: Optional[int],
) -> Tuple[int, int]:
    """查询上一对比周期的日记总篇数与发放蛋能量总量，用于计算环比增减。"""
    prev_start_dt = datetime.datetime.combine(prev_start, datetime.time.min)
    prev_end_excl = datetime.datetime.combine(prev_end + datetime.timedelta(days=1), datetime.time.min)

    diary_query = (
        db.query(func.count(Log.id))
        .join(User, Log.user_id == User.id)
        .filter(
            User.is_admin == False,
            Log.is_deleted == False,
            Log.incident_date >= prev_start_dt,
            Log.incident_date < prev_end_excl,
        )
    )
    energy_query = (
        db.query(
            func.coalesce(
                func.sum(
                    case(
                        (EggEnergyTransaction.change_amount > 0, EggEnergyTransaction.change_amount),
                        else_=0,
                    )
                ),
                0,
            )
        )
        .join(User, EggEnergyTransaction.user_id == User.id)
        .filter(
            User.is_admin == False,
            EggEnergyTransaction.created_at >= prev_start_dt,
            EggEnergyTransaction.created_at < prev_end_excl,
        )
    )
    if user_id is not None:
        diary_query = diary_query.filter(Log.user_id == user_id)
        energy_query = energy_query.filter(EggEnergyTransaction.user_id == user_id)

    prev_diaries = int(diary_query.scalar() or 0)
    prev_energy = int(energy_query.scalar() or 0)
    return prev_diaries, prev_energy


def build_dashboard_period_trend(
    db: Session,
    period: str = "week",
    user_id: Optional[int] = None,
    today: Optional[datetime.date] = None,
) -> Dict[str, Any]:
    """
    按自然周期（week / month / last_month / year）聚合管理端看板脱敏趋势与汇总指标。
    """
    _validate_child_filter(db, user_id)
    start_date, end_date, prev_start, prev_end, granularity = get_period_bounds(period, today)

    start_dt = datetime.datetime.combine(start_date, datetime.time.min)
    end_exclusive_dt = datetime.datetime.combine(end_date + datetime.timedelta(days=1), datetime.time.min)

    diary_map = _query_diary_buckets(db, start_dt, end_exclusive_dt, granularity, user_id)
    energy_map = _query_energy_buckets(db, start_dt, end_exclusive_dt, granularity, user_id)
    checkin_map = _query_checkin_buckets(db, start_date, end_date, granularity, user_id)
    prev_diaries, prev_energy_gained = _query_prev_period_totals(db, prev_start, prev_end, user_id)

    points: List[Dict[str, Any]] = []
    if granularity == "month":
        for month in range(1, 13):
            key = f"{start_date.year}-{month:02d}"
            gained, spent = energy_map.get(key, (0, 0))
            points.append({
                "key": key,
                "label": f"{month}月",
                "diary_count": diary_map.get(key, 0),
                "energy_gained": gained,
                "energy_spent": spent,
                "checkin_count": checkin_map.get(key, 0),
            })
    else:
        total_days = (end_date - start_date).days + 1
        for offset in range(total_days):
            cur = start_date + datetime.timedelta(days=offset)
            key = cur.strftime("%Y-%m-%d")
            label = cur.strftime("%m-%d") if period == "week" else f"{cur.day}日"
            gained, spent = energy_map.get(key, (0, 0))
            points.append({
                "key": key,
                "label": label,
                "diary_count": diary_map.get(key, 0),
                "energy_gained": gained,
                "energy_spent": spent,
                "checkin_count": checkin_map.get(key, 0),
            })

    total_diaries = sum(p["diary_count"] for p in points)
    total_gained = sum(p["energy_gained"] for p in points)
    total_spent = sum(p["energy_spent"] for p in points)
    total_checkins = sum(p["checkin_count"] for p in points)

    return {
        "period": period,
        "user_id": user_id,
        "date_range_str": f"{start_date.strftime('%Y-%m-%d')} ~ {end_date.strftime('%Y-%m-%d')}",
        "granularity": granularity,
        "totals": {
            "diary_count": total_diaries,
            "prev_diary_count": prev_diaries,
            "diary_diff": total_diaries - prev_diaries,
            "energy_gained": total_gained,
            "prev_energy_gained": prev_energy_gained,
            "energy_gained_diff": total_gained - prev_energy_gained,
            "energy_spent": total_spent,
            "checkin_count": total_checkins,
        },
        "points": points,
    }

