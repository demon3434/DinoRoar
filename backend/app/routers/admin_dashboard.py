"""
管理端首页运营与成长陪伴看板路由。
"""

from typing import Literal, Optional
from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from ..auth import get_current_admin
from ..database import get_db
from ..models import User
from ..schemas import AdminDashboardOverviewResponse, DashboardPeriodTrendDto
from ..services.admin_dashboard_service import build_admin_dashboard_overview
from ..services.admin_dashboard_trend import build_dashboard_period_trend

router = APIRouter(prefix="/api/admin/dashboard", tags=["Admin Dashboard"])


@router.get("/overview", response_model=AdminDashboardOverviewResponse)
async def get_admin_dashboard_overview(
    force_refresh: bool = Query(False, description="是否穿透服务端存储与语音状态缓存强制刷新"),
    current_admin: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """获取管理端首页看板单次聚合概览数据（仅限管理员，严禁包含日记正文/标题/情绪）。"""
    return await build_admin_dashboard_overview(db, force_refresh=force_refresh)


@router.get("/trend", response_model=DashboardPeriodTrendDto)
async def get_admin_dashboard_trend(
    period: Literal["week", "month", "last_month", "year"] = Query("week", description="自然周期枚举"),
    user_id: Optional[int] = Query(None, ge=1, description="可选孩子账号 ID"),
    current_admin: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """按自然周期与可选孩子维度获取成长与蛋能量脱敏统计趋势（仅限管理员）。"""
    return build_dashboard_period_trend(db, period=period, user_id=user_id)
