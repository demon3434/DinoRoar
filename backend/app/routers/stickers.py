"""
C 端贴纸配置查询、用户背包同步与蛋能量兑换接口。
"""

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session
from typing import List, Optional

from ..database import get_db
from ..models import User, StickerConfig
from ..schemas import (
    StickerSyncPayload,
    StickerInventoryResponse,
    StickerSeriesResponse,
    StickerExchangeRequest,
    StickerRenderItemResponse,
)
from ..auth import get_current_user, get_optional_current_user
from ..services import stickers as stickers_service
from ..services.shop.items import (
    sync_asset_shop_item,
    exchange_shop_items,
    is_sticker_purchasable,
)

router = APIRouter(prefix="/api/stickers", tags=["Stickers"])


@router.get("/config", response_model=List[StickerSeriesResponse])
def get_stickers_config(
    for_admin: bool = False,
    include_owned_inactive: bool = False,
    collection_id: Optional[int] = None,
    current_user: Optional[User] = Depends(get_optional_current_user),
    db: Session = Depends(get_db)
):
    """
    获取系统中贴纸系列及嵌套贴纸配置：
    - for_admin=True: 返回管理端全量视图（含已停用、空系列）
    - include_owned_inactive=True 且已登录: 策略 B 模式，启用贴纸 + 用户已拥有库存(>0)的已停用贴纸
    - collection_id: 可选按主题合集过滤，不传保持全量向后兼容
    - 默认 C 端商城模式: 仅返回系列与贴纸均启用且非空的系列
    """
    if for_admin:
        return stickers_service.get_nested_stickers_config(
            db,
            only_active=False,
            apply_promo=False,
            owned_sticker_ids=None,
            collection_id=collection_id,
        )

    owned_ids = None
    if include_owned_inactive and current_user is not None:
        owned_ids = stickers_service.parse_owned_sticker_ids(current_user.sticker_inventory)

    return stickers_service.get_nested_stickers_config(
        db,
        only_active=True,
        apply_promo=True,
        owned_sticker_ids=owned_ids,
        collection_id=collection_id,
    )


@router.get("/render-map", response_model=List[StickerRenderItemResponse])
def get_stickers_render_map(db: Session = Depends(get_db)):
    """
    获取全量贴纸渲染元数据（含已停用/已软删贴纸），供存量日记与编辑回显解析图片路径。
    """
    return stickers_service.get_stickers_render_map(db)


@router.get("/inventory", response_model=StickerInventoryResponse)
def get_sticker_inventory(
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
def sync_sticker_inventory(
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
def exchange_sticker(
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

    if not is_sticker_purchasable(db, sticker):
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="该贴纸或所属系列已停用，暂不可兑换",
        )

    shop_item = sync_asset_shop_item(
        db=db,
        item_type="STICKER",
        target_id=sticker.id,
        original_price=sticker.exchange_price if sticker.exchange_price is not None else 20,
        sort_order=sticker.sort_order,
        is_active=True,
    )

    exchange_shop_items(db, user_id=current_user.id, shop_item_ids=[shop_item.id])
    db.refresh(current_user)
    return {
        "sticker_inventory": current_user.sticker_inventory,
        "egg_energy": current_user.egg_energy
    }
