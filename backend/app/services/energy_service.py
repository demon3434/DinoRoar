"""
通用蛋能量核心领域服务与原子事务引擎。
所有蛋能量变动必须通过本服务执行，100% 服务端权威计算并入库。
"""

import logging
import datetime
from typing import Dict, Any, Optional
from sqlalchemy import func, case, and_
from sqlalchemy.orm import Session
from fastapi import HTTPException

from .. import models
from .energy_display import resolve_transaction_asset, serialize_energy_transaction

logger = logging.getLogger("DinoRoar.energy_service")


class InsufficientEnergyException(HTTPException):
    def __init__(self, current_energy: int, required_energy: int):
        super().__init__(
            status_code=400,
            detail=f"蛋能量不足！当前余额: {current_energy}，需要: {required_energy}"
        )


def _month_end(month_start: datetime.datetime) -> datetime.datetime:
    return (month_start.replace(day=28) + datetime.timedelta(days=4)).replace(day=1)


class EnergyEngineService:
    """通用蛋能量交易与多维度流水查询引擎"""

    @staticmethod
    def resolve_transaction_asset(db: Session, tx: models.EggEnergyTransaction) -> Dict[str, Any]:
        return resolve_transaction_asset(db, tx)

    @staticmethod
    def apply_transaction(
        db: Session,
        user_id: int,
        event_type_id: int,
        change_amount: int,
        target_type_id: int,
        target_id: int,
        request_uuid: str,
        created_at: Optional[datetime.datetime] = None,
        commit: bool = True,
        base_amount: Optional[int] = None,
        boost_campaign_id: Optional[int] = None,
        boost_multiplier: Optional[float] = None,
    ) -> models.EggEnergyTransaction:
        """
        原子执行一笔蛋能量变动事务（支持基于 request_uuid 的幂等拦截）
        """
        existing_tx = db.query(models.EggEnergyTransaction).filter(
            models.EggEnergyTransaction.request_uuid == request_uuid
        ).first()
        if existing_tx:
            logger.info(
                f"EnergyEngine: Duplicate request_uuid={request_uuid} intercepted. "
                f"Returning existing tx={existing_tx.id}."
            )
            return existing_tx

        user = db.query(models.User).filter(models.User.id == user_id).with_for_update().first()
        if not user:
            raise HTTPException(status_code=404, detail="用户不存在")

        current_energy = user.egg_energy or 0
        new_balance = current_energy + change_amount

        if change_amount < 0 and new_balance < 0:
            raise InsufficientEnergyException(
                current_energy=current_energy,
                required_energy=abs(change_amount)
            )

        event_type = db.query(models.EggEnergyEventType).filter(
            models.EggEnergyEventType.event_type_id == event_type_id
        ).first()
        if not event_type:
            raise HTTPException(status_code=400, detail=f"未知的能量事件类型ID: {event_type_id}")

        actual_created_at = created_at or datetime.datetime.now()
        tx = models.EggEnergyTransaction(
            user_id=user_id,
            event_type_id=event_type_id,
            change_amount=change_amount,
            balance_after=new_balance,
            target_type_id=target_type_id,
            target_id=target_id,
            request_uuid=request_uuid,
            created_at=actual_created_at,
            base_amount=base_amount,
            boost_campaign_id=boost_campaign_id,
            boost_multiplier=boost_multiplier,
        )
        db.add(tx)
        user.egg_energy = new_balance
        db.add(user)

        if commit:
            db.commit()
            db.refresh(tx)
            logger.info(
                f"EnergyEngine: Applied tx={tx.id} for user={user_id}, "
                f"amount={change_amount}, new_balance={new_balance}."
            )

        return tx

    @staticmethod
    def get_user_transactions(
        db: Session,
        user_id: int,
        page: int = 1,
        page_size: int = 20,
        filter_type: str = "all",
        month: Optional[str] = None,
        time_range: Optional[str] = "all"
    ) -> Dict[str, Any]:
        """分页查询用户的蛋能量变动账本，包含今日/本周/本月/上月/本年汇总与过滤"""
        now = datetime.datetime.now()
        today_start = datetime.datetime.combine(now.date(), datetime.time.min)
        week_start = datetime.datetime.combine(
            now.date() - datetime.timedelta(days=now.weekday()), datetime.time.min
        )
        last_week_start = week_start - datetime.timedelta(days=7)
        month_start = datetime.datetime.combine(now.date().replace(day=1), datetime.time.min)
        last_day_of_prev_month = now.date().replace(day=1) - datetime.timedelta(days=1)
        last_m_start = datetime.datetime.combine(
            last_day_of_prev_month.replace(day=1), datetime.time.min
        )
        year_start = datetime.datetime.combine(now.date().replace(month=1, day=1), datetime.time.min)

        target_m_start = month_start
        if month:
            try:
                target_m_start = datetime.datetime.strptime(f"{month}-01", "%Y-%m-%d")
            except Exception:
                target_m_start = month_start
        target_m_end = _month_end(target_m_start)

        user = db.query(models.User).filter(models.User.id == user_id).first()
        current_balance = user.egg_energy if user else 0

        tx_cls = models.EggEnergyTransaction
        stats = db.query(
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= today_start, tx_cls.change_amount > 0), tx_cls.change_amount), else_=0)), 0).label("today_income"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= today_start, tx_cls.change_amount < 0), func.abs(tx_cls.change_amount)), else_=0)), 0).label("today_expense"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= week_start, tx_cls.change_amount > 0), tx_cls.change_amount), else_=0)), 0).label("week_income"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= week_start, tx_cls.change_amount < 0), func.abs(tx_cls.change_amount)), else_=0)), 0).label("week_expense"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= last_week_start, tx_cls.created_at < week_start, tx_cls.change_amount > 0), tx_cls.change_amount), else_=0)), 0).label("last_week_income"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= last_week_start, tx_cls.created_at < week_start, tx_cls.change_amount < 0), func.abs(tx_cls.change_amount)), else_=0)), 0).label("last_week_expense"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= target_m_start, tx_cls.created_at < target_m_end, tx_cls.change_amount > 0), tx_cls.change_amount), else_=0)), 0).label("month_income"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= target_m_start, tx_cls.created_at < target_m_end, tx_cls.change_amount < 0), func.abs(tx_cls.change_amount)), else_=0)), 0).label("month_expense"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= last_m_start, tx_cls.created_at < month_start, tx_cls.change_amount > 0), tx_cls.change_amount), else_=0)), 0).label("last_month_income"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= last_m_start, tx_cls.created_at < month_start, tx_cls.change_amount < 0), func.abs(tx_cls.change_amount)), else_=0)), 0).label("last_month_expense"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= year_start, tx_cls.change_amount > 0), tx_cls.change_amount), else_=0)), 0).label("year_income"),
            func.coalesce(func.sum(case((and_(tx_cls.created_at >= year_start, tx_cls.change_amount < 0), func.abs(tx_cls.change_amount)), else_=0)), 0).label("year_expense"),
        ).filter(tx_cls.user_id == user_id).first()

        month_inc = int(stats.month_income) if stats else 0
        month_exp = int(stats.month_expense) if stats else 0
        summary = {
            "current_balance": current_balance,
            "today_income": int(stats.today_income) if stats else 0,
            "today_expense": int(stats.today_expense) if stats else 0,
            "week_income": int(stats.week_income) if stats else 0,
            "week_expense": int(stats.week_expense) if stats else 0,
            "last_week_income": int(stats.last_week_income) if stats else 0,
            "last_week_expense": int(stats.last_week_expense) if stats else 0,
            "month_total_income": month_inc,
            "month_total_expense": month_exp,
            "month_net": month_inc - month_exp,
            "last_month_income": int(stats.last_month_income) if stats else 0,
            "last_month_expense": int(stats.last_month_expense) if stats else 0,
            "year_income": int(stats.year_income) if stats else 0,
            "year_expense": int(stats.year_expense) if stats else 0,
        }

        query = db.query(tx_cls).filter(tx_cls.user_id == user_id)
        if filter_type == "income":
            query = query.filter(tx_cls.change_amount > 0)
        elif filter_type == "expense":
            query = query.filter(tx_cls.change_amount < 0)

        if month:
            query = query.filter(tx_cls.created_at >= target_m_start, tx_cls.created_at < target_m_end)
        elif time_range == "today":
            query = query.filter(
                tx_cls.created_at >= today_start,
                tx_cls.created_at < today_start + datetime.timedelta(days=1),
            )
        elif time_range == "week":
            query = query.filter(tx_cls.created_at >= week_start)
        elif time_range == "month":
            query = query.filter(tx_cls.created_at >= month_start, tx_cls.created_at < _month_end(month_start))
        elif time_range == "last_month":
            query = query.filter(tx_cls.created_at >= last_m_start, tx_cls.created_at < month_start)
        elif time_range == "year":
            next_year_start = datetime.datetime.combine(
                now.date().replace(year=now.year + 1, month=1, day=1), datetime.time.min
            )
            query = query.filter(tx_cls.created_at >= year_start, tx_cls.created_at < next_year_start)

        query = query.order_by(tx_cls.id.desc())
        total = query.count()
        records = query.offset((page - 1) * page_size).limit(page_size).all()
        items = [serialize_energy_transaction(db, tx) for tx in records]

        return {"total": total, "page": page, "page_size": page_size, "summary": summary, "items": items}

    @staticmethod
    def get_admin_transactions(
        db: Session,
        user_id: Optional[int] = None,
        event_type_id: Optional[int] = None,
        start_date: Optional[str] = None,
        end_date: Optional[str] = None,
        page: int = 1,
        page_size: int = 20
    ) -> Dict[str, Any]:
        """管理员全局对账审计流水查询"""
        tx_cls = models.EggEnergyTransaction
        query = db.query(tx_cls)

        if user_id:
            query = query.filter(tx_cls.user_id == user_id)
        if event_type_id:
            query = query.filter(tx_cls.event_type_id == event_type_id)
        if start_date:
            query = query.filter(tx_cls.created_at >= f"{start_date} 00:00:00")
        if end_date:
            query = query.filter(tx_cls.created_at <= f"{end_date} 23:59:59")

        agg = query.with_entities(
            func.coalesce(func.sum(case((tx_cls.change_amount > 0, tx_cls.change_amount), else_=0)), 0),
            func.coalesce(func.sum(case((tx_cls.change_amount < 0, func.abs(tx_cls.change_amount)), else_=0)), 0),
        ).first()
        total_granted = int(agg[0]) if agg else 0
        total_consumed = int(agg[1]) if agg else 0

        total = query.count()
        records = query.order_by(tx_cls.id.desc()).offset((page - 1) * page_size).limit(page_size).all()
        items = [
            serialize_energy_transaction(
                db,
                tx,
                extra_fields={
                    "user_id": tx.user_id,
                    "username": tx.user.username if tx.user else f"User#{tx.user_id}",
                    "nickname": tx.user.nickname if tx.user else None,
                },
            )
            for tx in records
        ]

        return {
            "total": total,
            "page": page,
            "page_size": page_size,
            "total_granted": total_granted,
            "total_consumed": total_consumed,
            "net_circulation": total_granted - total_consumed,
            "items": items,
        }
