"""
商城促销与签到蛋能量账本域 Pydantic 模型。
"""

import datetime
from typing import Optional, List
from pydantic import BaseModel, ConfigDict, Field


# ==========================================
# 统一手账商城与促销活动 (Shop & Promotions)
# ==========================================

class ShopItemResponse(BaseModel):
    shop_item_id: int
    item_type: str
    target_id: int
    original_price: int
    current_price: int
    is_on_sale: bool
    is_active: bool
    sort_order: int
    is_owned: bool = False
    owned_count: int = 0
    asset: dict = {}

    model_config = ConfigDict(from_attributes=True)


class ShopExchangeRequest(BaseModel):
    shop_item_ids: List[int] = Field(..., min_length=1, description="待兑换的统一商品 ID 列表")


class PromotionTargetCreate(BaseModel):
    target_scope: str = Field("ALL", description="作用范围: ALL | ITEM_TYPE | COLLECTION | SERIES | SHOP_ITEM")
    target_type: Optional[str] = Field(None, description="ALL | STICKER | CANVAS_SET")
    target_id: Optional[int] = Field(None, description="主题合集 ID、系列 ID 或 shop_item_id")
    discount_rate: Optional[float] = Field(None, ge=0.01, le=1.0, description="折扣率，如 0.8 表示 8 折")
    fixed_price: Optional[int] = Field(None, ge=1, description="单品指定特惠一口价蛋能量")


class PromotionCreateRequest(BaseModel):
    name: str = Field(..., min_length=1, max_length=100, description="活动名称")
    description: Optional[str] = Field(None, description="活动说明")
    start_time: datetime.datetime = Field(..., description="生效开始时间")
    end_time: datetime.datetime = Field(..., description="生效结束时间")
    is_active: bool = Field(True, description="是否启用")
    targets: List[PromotionTargetCreate] = Field(default_factory=list, description="优惠规则列表")


class PromotionUpdateRequest(BaseModel):
    name: Optional[str] = None
    description: Optional[str] = None
    start_time: Optional[datetime.datetime] = None
    end_time: Optional[datetime.datetime] = None
    is_active: Optional[bool] = None
    targets: Optional[List[PromotionTargetCreate]] = None


class PromotionToggleActiveRequest(BaseModel):
    is_active: bool


class PromotionTargetResponse(BaseModel):
    id: int
    promotion_id: int
    target_scope: str
    target_type: Optional[str] = None
    target_id: Optional[int] = None
    discount_rate: Optional[float] = None
    fixed_price: Optional[int] = None
    created_at: datetime.datetime

    model_config = ConfigDict(from_attributes=True)


class PromotionResponse(BaseModel):
    id: int
    name: str
    description: Optional[str] = None
    start_time: datetime.datetime
    end_time: datetime.datetime
    is_active: bool
    is_deleted: bool
    created_at: datetime.datetime
    targets: List[PromotionTargetResponse] = []

    model_config = ConfigDict(from_attributes=True)


class PromotionPaginationResponse(BaseModel):
    items: List[PromotionResponse]
    total: int
    page: int
    page_size: int
    total_pages: int


# ===================================================================
# 签到与蛋能量变动账本模型 (Check-in & Egg Energy Ledger Schemas)
# ===================================================================

class CheckInRequest(BaseModel):
    request_uuid: str


class CheckInRecordDto(BaseModel):
    id: int
    energy_reward: int
    streak_bonus: int
    is_crit: bool
    streak_days: int
    created_at: str


class WeeklyCheckInDayDto(BaseModel):
    date: str
    day_of_week: int
    checked_in: bool
    energy_reward: int
    streak_bonus: int
    is_crit: bool


class CheckInStatusResponse(BaseModel):
    has_checked_in_today: bool
    today_date: str
    streak_days: int
    current_egg_energy: int
    today_record: Optional[CheckInRecordDto] = None
    weekly_history: List[WeeklyCheckInDayDto] = []


class CheckInResultResponse(BaseModel):
    success: bool
    already_checked_in: bool
    checkin_id: int
    total_reward: int
    base_reward: int
    streak_bonus: int
    is_crit: bool
    streak_days: int
    total_egg_energy: int
    message: str


class CheckInConfigDto(BaseModel):
    base_min: int
    base_max: int
    crit_rate: float
    crit_min: int
    crit_max: int
    streak_enabled: bool
    streak_rules_json: str


class EnergyAssetDisplayDto(BaseModel):
    title: str
    subtitle: Optional[str] = ""
    badge_label: str
    type_icon: Optional[str] = "default"
    image_url: Optional[str] = None
    theme_color: str = "#10B981"
    direction: Optional[str] = "EARN"
    detail_info: Optional[dict] = None


class EnergyTransactionDto(BaseModel):
    id: int
    event_type_id: int
    event_name: str
    change_amount: int
    balance_after: int
    target_type_id: int
    target_id: int
    request_uuid: Optional[str] = None
    transaction_uuid: Optional[str] = None
    created_at: str
    month_group: str = ""
    title: Optional[str] = None
    subtitle: Optional[str] = ""
    badge_label: Optional[str] = None
    type_icon: Optional[str] = "default"
    image_url: Optional[str] = None
    theme_color: Optional[str] = "#10B981"
    direction: Optional[str] = "EARN"
    detail_info: Optional[dict] = None
    asset_display: Optional[EnergyAssetDisplayDto] = None
    base_amount: Optional[int] = None
    boost_campaign_id: Optional[int] = None
    boost_multiplier: Optional[float] = None
    boost_campaign_name: Optional[str] = None
    bonus_amount: int = 0


class EnergySummaryDto(BaseModel):
    current_balance: int = 0
    today_income: int = 0
    today_expense: int = 0
    week_income: int = 0
    week_expense: int = 0
    last_week_income: int = 0
    last_week_expense: int = 0
    month_total_income: int = 0
    month_total_expense: int = 0
    month_net: int = 0
    last_month_income: int = 0
    last_month_expense: int = 0
    year_income: int = 0
    year_expense: int = 0


class EnergyTransactionPageResponse(BaseModel):
    total: int
    page: int
    page_size: int
    summary: Optional[EnergySummaryDto] = None
    items: List[EnergyTransactionDto]


class AdminEnergyTransactionDto(EnergyTransactionDto):
    user_id: int
    username: str
    nickname: Optional[str] = None


class AdminEnergyTransactionPageResponse(BaseModel):
    total: int
    page: int
    page_size: int
    total_granted: int = 0
    total_consumed: int = 0
    net_circulation: int = 0
    items: List[AdminEnergyTransactionDto]

