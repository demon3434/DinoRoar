"""
蛋能量加倍活动域 Pydantic 模型定义。
"""

import datetime
from typing import List, Optional, Literal
from pydantic import BaseModel, ConfigDict, Field, field_validator


def _normalize_multiplier(val: float) -> float:
    if val < 1.1 or val > 10.0:
        raise ValueError("蛋能量倍率必须在 1.1 到 10.0 之间")
    scaled = val * 10
    if abs(scaled - round(scaled)) > 1e-6:
        raise ValueError("蛋能量倍率最多支持 1 位小数（如 1.5、2.0、3.0）")
    return round(val, 1)


def _normalize_weekdays_mask(mask: Optional[str]) -> Optional[str]:
    if mask is None:
        return None
    raw_items = [x.strip() for x in mask.split(",") if x.strip()]
    if not raw_items:
        return None
    valid_days = []
    seen = set()
    for item in raw_items:
        if item not in {"1", "2", "3", "4", "5", "6", "7"}:
            raise ValueError("星期掩码仅允许包含 1~7（1=周一 至 7=周日）")
        if item not in seen:
            seen.add(item)
            valid_days.append(item)
    valid_days.sort(key=int)
    return ",".join(valid_days)


class EnergyBoostCreateRequest(BaseModel):
    name: str = Field(..., min_length=1, max_length=60, description="活动名称")
    description: Optional[str] = Field(None, max_length=120, description="活动说明")
    multiplier: float = Field(..., description="能量倍率 1.1~10.0")
    reward_scope: Literal["DIARY_ALL", "DIARY_MEDIA_ONLY"] = Field(
        "DIARY_ALL", description="激励范围: DIARY_ALL | DIARY_MEDIA_ONLY"
    )
    start_time: datetime.datetime = Field(..., description="开始时间")
    end_time: datetime.datetime = Field(..., description="结束时间")
    weekdays_mask: Optional[str] = Field(None, description="星期掩码，如 6,7")
    daily_limit_per_user: int = Field(0, ge=0, le=100, description="每人每日加倍篇数上限，0=不限")
    min_content_length: int = Field(0, ge=0, le=2000, description="纯文本最低字数门槛，0=不限")
    target_user_scope: Literal["ALL", "SPECIFIC"] = Field("ALL", description="作用对象范围")
    target_user_ids: List[int] = Field(default_factory=list, description="指定孩子 user_id 列表")
    is_active: bool = Field(True, description="是否启用")

    @field_validator("multiplier")
    @classmethod
    def check_multiplier(cls, v: float) -> float:
        return _normalize_multiplier(v)

    @field_validator("weekdays_mask")
    @classmethod
    def check_weekdays_mask(cls, v: Optional[str]) -> Optional[str]:
        return _normalize_weekdays_mask(v)


class EnergyBoostUpdateRequest(BaseModel):
    name: Optional[str] = Field(None, min_length=1, max_length=60)
    description: Optional[str] = Field(None, max_length=120)
    multiplier: Optional[float] = None
    reward_scope: Optional[Literal["DIARY_ALL", "DIARY_MEDIA_ONLY"]] = None
    start_time: Optional[datetime.datetime] = None
    end_time: Optional[datetime.datetime] = None
    weekdays_mask: Optional[str] = None
    daily_limit_per_user: Optional[int] = Field(None, ge=0, le=100)
    min_content_length: Optional[int] = Field(None, ge=0, le=2000)
    target_user_scope: Optional[Literal["ALL", "SPECIFIC"]] = None
    target_user_ids: Optional[List[int]] = None
    is_active: Optional[bool] = None

    @field_validator("multiplier")
    @classmethod
    def check_multiplier(cls, v: Optional[float]) -> Optional[float]:
        return _normalize_multiplier(v) if v is not None else None

    @field_validator("weekdays_mask")
    @classmethod
    def check_weekdays_mask(cls, v: Optional[str]) -> Optional[str]:
        return _normalize_weekdays_mask(v)


class EnergyBoostToggleActiveRequest(BaseModel):
    is_active: bool


class EnergyBoostResponse(BaseModel):
    id: int
    name: str
    description: Optional[str] = None
    multiplier: float
    reward_scope: str
    start_time: datetime.datetime
    end_time: datetime.datetime
    weekdays_mask: Optional[str] = None
    daily_limit_per_user: int = 0
    min_content_length: int = 0
    target_user_scope: str = "ALL"
    target_user_ids: List[int] = []
    is_active: bool
    auto_expired: bool = False
    is_deleted: bool = False
    created_at: datetime.datetime
    updated_at: datetime.datetime
    triggered_diary_count: int = 0
    bonus_energy_granted: int = 0

    model_config = ConfigDict(from_attributes=True)


class EnergyBoostPaginationResponse(BaseModel):
    items: List[EnergyBoostResponse]
    total: int
    page: int
    page_size: int
    total_pages: int


class ActiveEnergyBoostItemDto(BaseModel):
    id: int
    name: str
    description: Optional[str] = None
    multiplier: float
    reward_scope: str
    start_time: str
    end_time: str
    weekdays_mask: Optional[str] = None
    daily_limit_per_user: int = 0
    used_count_today: int = 0
    remaining_count_today: Optional[int] = None
    min_content_length: int = 0
    text_preview_energy: int
    media_preview_energy: int


class ActiveEnergyBoostSummaryResponse(BaseModel):
    has_active: bool = False
    primary_campaign: Optional[ActiveEnergyBoostItemDto] = None
    active_campaigns: List[ActiveEnergyBoostItemDto] = []
    upcoming_campaigns: List[ActiveEnergyBoostItemDto] = []

