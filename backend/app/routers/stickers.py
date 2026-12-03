"""
C 端贴纸配置查询、用户背包同步与蛋能量兑换接口。
"""

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session
from typing import List

from ..database import get_db
from ..models import User, StickerConfig
from ..schemas import (
    StickerSyncPayload,
    StickerInventoryResponse,
    StickerSeriesResponse,
    StickerExchangeRequest,
)
from ..auth import get_current_user
from ..services import stickers as stickers_service
from ..services.shop.items import sync_asset_shop_item, exchange_shop_items

router = APIRouter(prefix="/api/stickers", tags=["Stickers"])


@router.get("/config", response_model=List[StickerSeriesResponse])
async def get_stickers_config(
    for_admin: bool = False,
    db: Session = Depends(get_db)
):
    """
    获取系统中所有可用的贴纸系列及内部嵌套的贴纸基础配置清单
    """
    return stickers_service.get_nested_stickers_config(db, apply_promo=not for_admin)


@router.get("/inventory", response_model=StickerInventoryResponse)
async def get_sticker_inventory(
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
):
    """
    获取当前登录账户的游戏资产（贴纸库存和蛋能量）
    """
    try:
        user = stickers_service.get_user_inventory(db, user_id=current_user.id)
        return user
    except ValueError as e:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=str(e)
        )


@router.post("/inventory", response_model=StickerInventoryResponse)
async def sync_sticker_inventory(
    payload: StickerSyncPayload,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
):
    """
    同步客户端上报的贴纸进销存持有限量
    """
    try:
        user = stickers_service.update_user_sticker_inventory(
            db, user_id=current_user.id, new_inventory=payload.sticker_inventory
        )
        return user
    except ValueError as e:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=str(e)
        )


@router.post("/exchange", response_model=StickerInventoryResponse)
async def exchange_sticker(
    payload: StickerExchangeRequest,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
):
    """
    自主消耗蛋能量兑换贴纸（向后兼容适配层，内部代理至统一 ShopService 计价与结算）
    """
    sticker = db.query(StickerConfig).filter(
        StickerConfig.id == payload.sticker_id,
        StickerConfig.is_deleted == False
    ).first()
    if not sticker:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="贴纸未找到或已删除")

    shop_item = sync_asset_shop_item(
        db=db,
        item_type="STICKER",
        target_id=sticker.id,
        original_price=sticker.exchange_price or 20,
        sort_order=sticker.sort_order,
        is_active=sticker.is_active
    )

    exchange_shop_items(db, user_id=current_user.id, shop_item_ids=[shop_item.id])
    db.refresh(current_user)
    return {
        "sticker_inventory": current_user.sticker_inventory,
        "egg_energy": current_user.egg_energy
    }
