"""
C 端主题合集聚合查询路由接口。
"""

from typing import List, Optional
from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from ..auth import get_optional_current_user
from ..database import get_db
from ..models import User
from ..schemas import AssetCollectionResponse
from ..services.collections import list_collections

router = APIRouter(prefix="/api/collections", tags=["Collections"])


@router.get("", response_model=List[AssetCollectionResponse])
@router.get("/", response_model=List[AssetCollectionResponse], include_in_schema=False)
async def get_collections(
    asset_type: Optional[str] = Query(None, description="按品类过滤: STICKER | CANVAS_SET"),
    include_owned_inactive: bool = Query(False, description="是否按策略 B 包含用户已持有的停用合集"),
    current_user: Optional[User] = Depends(get_optional_current_user),
    db: Session = Depends(get_db),
):
    """
    获取主题合集列表及下属品类统计、促销标志：
    - 默认仅返回有效启用且包含对应品类在售资产的合集；
    - 传入 include_owned_inactive=true 且已登录时遵循策略 B 保留已持有资产所在合集。
    """
    return list_collections(
        db=db,
        asset_type=asset_type,
        for_admin=False,
        include_owned_inactive=bool(include_owned_inactive and current_user is not None),
        user=current_user,
    )

