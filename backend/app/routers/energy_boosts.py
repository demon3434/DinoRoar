"""
蛋能量加倍活动路由接口：
- C 端：/api/energy-boosts/active-summary
- Admin 端：/api/admin/energy-boosts CRUD 与快捷启停
"""

from typing import Optional
from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy.orm import Session

from ..auth import get_current_admin, get_current_user
from ..database import get_db
from ..models import User
from ..schemas import (
    ActiveEnergyBoostSummaryResponse,
    EnergyBoostCreateRequest,
    EnergyBoostPaginationResponse,
    EnergyBoostResponse,
    EnergyBoostToggleActiveRequest,
    EnergyBoostUpdateRequest,
)
from ..services.energy_boost import (
    create_energy_boost,
    delete_energy_boost,
    get_user_active_boost_summary,
    list_all_energy_boosts,
    toggle_energy_boost_active,
    update_energy_boost,
)

router = APIRouter(prefix="/api", tags=["Energy Boost Campaigns"])


@router.get("/energy-boosts/active-summary", response_model=ActiveEnergyBoostSummaryResponse)
def api_get_active_energy_boosts_summary(
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """获取对当前登录用户生效及即将开始的写日记蛋能量加倍活动摘要。"""
    return get_user_active_boost_summary(db, user_id=current_user.id)


@router.get("/admin/energy-boosts", response_model=EnergyBoostPaginationResponse)
def api_admin_list_energy_boosts(
    page: int = Query(1, ge=1, description="页码"),
    page_size: int = Query(10, ge=1, le=100, description="每页条数"),
    keyword: Optional[str] = Query(None, description="搜索关键字"),
    status: Optional[str] = Query(None, description="状态筛选: active | upcoming | ended | disabled"),
    start_date: Optional[str] = Query(None, description="起始日期 YYYY-MM-DD"),
    end_date: Optional[str] = Query(None, description="截止日期 YYYY-MM-DD"),
    current_admin: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """管理员分页获取蛋能量加倍活动及触发战报统计。"""
    return list_all_energy_boosts(
        db=db,
        page=page,
        page_size=page_size,
        keyword=keyword,
        status=status,
        start_date=start_date,
        end_date=end_date,
    )


@router.post("/admin/energy-boosts", response_model=EnergyBoostResponse, status_code=status.HTTP_201_CREATED)
def api_admin_create_energy_boost(
    payload: EnergyBoostCreateRequest,
    current_admin: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """管理员创建新的蛋能量加倍活动。"""
    return create_energy_boost(db=db, data=payload.model_dump())


@router.put("/admin/energy-boosts/{campaign_id}", response_model=EnergyBoostResponse)
def api_admin_update_energy_boost(
    campaign_id: int,
    payload: EnergyBoostUpdateRequest,
    current_admin: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """管理员更新蛋能量加倍活动，改期自动联动更新启停状态。"""
    updated = update_energy_boost(db=db, campaign_id=campaign_id, data=payload.model_dump(exclude_unset=True))
    if not updated:
        raise HTTPException(status_code=404, detail="蛋能量加倍活动不存在")
    return updated


@router.patch("/admin/energy-boosts/{campaign_id}/toggle-active", response_model=EnergyBoostResponse)
@router.post("/admin/energy-boosts/{campaign_id}/toggle-active", response_model=EnergyBoostResponse)
def api_admin_toggle_energy_boost_active(
    campaign_id: int,
    payload: EnergyBoostToggleActiveRequest,
    current_admin: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """管理员快捷启停加倍活动（已逾期活动拒绝直接启用）。"""
    updated = toggle_energy_boost_active(db=db, campaign_id=campaign_id, is_active=payload.is_active)
    if not updated:
        raise HTTPException(status_code=404, detail="蛋能量加倍活动不存在")
    return updated


@router.delete("/admin/energy-boosts/{campaign_id}")
def api_admin_delete_energy_boost(
    campaign_id: int,
    current_admin: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """管理员软删除蛋能量加倍活动。"""
    if not delete_energy_boost(db=db, campaign_id=campaign_id):
        raise HTTPException(status_code=404, detail="蛋能量加倍活动不存在")
    return {"success": True, "message": "蛋能量加倍活动已删除"}

