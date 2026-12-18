"""
C 端背景画布配置查询、用户背包同步与蛋能量兑换接口。
"""

from typing import List, Optional
from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from ..database import get_db
from ..models import User, CanvasSet
from ..schemas import (
    CanvasSeriesResponse,
    CanvasSyncPayload,
    CanvasExchangeRequest,
)
from ..auth import get_current_user, get_optional_current_user
from ..services import canvases_service
from ..services.shop.items import (
    sync_asset_shop_item,
    exchange_shop_items,
    is_canvas_set_purchasable,
)

router = APIRouter(prefix="/api/canvases", tags=["Canvases"])


@router.get("/config", response_model=List[CanvasSeriesResponse])
async def get_canvases_config(
    for_admin: bool = False,
    include_owned_inactive: bool = False,
    current_user: Optional[User] = Depends(get_optional_current_user),
    db: Session = Depends(get_db)
):
    """
    获取系统中可用的画布系列及嵌套套件、图片实例列表：
    - for_admin=True: 管理端全量视图（含已停用、空系列与空实例套件）
    - include_owned_inactive=True 且已登录: 策略 B 模式，返回启用中画布 + 用户已购停用画布
    - 默认 C 端商城模式: 仅返回系列/套件/实例均有效启用的画布
    """
    if for_admin:
        return canvases_service.get_canvases_config(
            db, only_active=False, apply_promo=False, owned_set_ids=None
        )

    owned_set_ids = None
    if include_owned_inactive and current_user is not None:
        owned_set_ids = canvases_service.parse_owned_canvas_set_ids(current_user.canvas_inventory)

    return canvases_service.get_canvases_config(
        db, only_active=True, apply_promo=True, owned_set_ids=owned_set_ids
    )


@router.get("/inventory", response_model=CanvasSyncPayload)
async def get_canvas_inventory(current_user: User = Depends(get_current_user)):
    """
    获取当前登录账户的背景画布资产（已购画布套件列表和蛋能量）
    """
    return {
        "canvas_inventory": current_user.canvas_inventory,
        "egg_energy": current_user.egg_energy
    }


@router.post("/inventory", response_model=CanvasSyncPayload)
async def sync_canvas_inventory(
    payload: CanvasSyncPayload,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
):
    """
    同步客户端上报的背景画布持有库
    """
    current_user.canvas_inventory = payload.canvas_inventory
    if payload.egg_energy > current_user.egg_energy:
        current_user.egg_energy = payload.egg_energy
    db.commit()
    db.refresh(current_user)
    return {
        "canvas_inventory": current_user.canvas_inventory,
        "egg_energy": current_user.egg_energy
    }


@router.post("/exchange", response_model=CanvasSyncPayload)
async def exchange_canvas(
    payload: CanvasExchangeRequest,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
):
    """
    自主消耗蛋能量购买兑换整套背景画布（向后兼容适配层，内部代理至统一 ShopService 计价与结算）
    """
    cset = db.query(CanvasSet).filter(
        CanvasSet.id == payload.canvas_set_id,
        CanvasSet.is_deleted == False
    ).first()
    if not cset:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="背景画布不存在或已被下架"
        )

    if not is_canvas_set_purchasable(db, cset):
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="该背景画布或所属系列已停用或未配置可用比例图片，暂不可兑换"
        )

    inventory_list = [x.strip() for x in (current_user.canvas_inventory or "").split(",") if x.strip()]
    if str(cset.id) in inventory_list:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="您已拥有该背景画布套件，无需重复兑换"
        )

    shop_item = sync_asset_shop_item(
        db=db,
        item_type="CANVAS_SET",
        target_id=cset.id,
        original_price=cset.exchange_price or 50,
        sort_order=cset.sort_order,
        is_active=True,
    )

    exchange_shop_items(db, user_id=current_user.id, shop_item_ids=[shop_item.id])
    db.refresh(current_user)
    return {
        "canvas_inventory": current_user.canvas_inventory,
        "egg_energy": current_user.egg_energy
    }
