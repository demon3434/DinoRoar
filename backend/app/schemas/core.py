"""
核心业务域 Pydantic 模型：认证令牌、用户、附件、关系人与分类、心情恐龙、日记记录。
"""

import datetime
from typing import Optional, List, Any, Dict
from pydantic import BaseModel, ConfigDict, model_validator


# 令牌模型
class Token(BaseModel):
    access_token: str
    token_type: str


class TokenData(BaseModel):
    username: Optional[str] = None
    is_admin: bool = False


# 用户模型
class UserBase(BaseModel):
    username: str
    nickname: Optional[str] = None


class UserCreate(UserBase):
    password: Optional[str] = None


class UserUpdateLock(BaseModel):
    lock_pattern: str


class UserResetLock(BaseModel):
    lock_pattern: str


class UserResponse(UserBase):
    id: int
    is_admin: bool
    lock_pattern: str
    lock_reset_flag: str
    theme: Optional[str] = "dark-neon"
    egg_energy: int = 0
    is_active: bool = True
    created_at: datetime.datetime

    model_config = ConfigDict(from_attributes=True)


# 附件模型
class AttachmentResponse(BaseModel):
    uuid: str
    file_name: str
    mime_type: str
    file_size: int
    md5: Optional[str] = None
    title: Optional[str] = None
    created_at: datetime.datetime

    model_config = ConfigDict(from_attributes=True)


# 关系人分类模型
class PersonCategoryBase(BaseModel):
    uuid: str
    name: str
    sort_order: int = 0
    is_deleted: bool = False
    created_at: Optional[datetime.datetime] = None


class PersonCategoryCreate(PersonCategoryBase):
    pass


class PersonCategoryResponse(PersonCategoryBase):
    id: int
    user_id: int
    is_deleted: bool

    model_config = ConfigDict(from_attributes=True)


class PersonCategorySyncPayload(BaseModel):
    categories: List[PersonCategoryCreate]
    deleted_uuids: List[str] = []


# 关系人模型
class PersonBase(BaseModel):
    uuid: str
    name: str
    abbreviation: str
    relationship: str
    category_uuid: Optional[str] = None
    sort_order: int = 0
    color_tag: Optional[str] = "red"
    is_temporary: bool = False
    is_deleted: bool = False

    @model_validator(mode="after")
    def check_category(self) -> "PersonBase":
        if not self.is_deleted and not self.category_uuid:
            raise ValueError("All active persons must belong to a category")
        return self


class PersonCreate(PersonBase):
    pass


class PersonResponse(PersonBase):
    id: int
    user_id: int
    created_at: datetime.datetime
    is_deleted: bool

    model_config = ConfigDict(from_attributes=True)


class PersonSyncPayload(BaseModel):
    persons: List[PersonCreate]
    deleted_uuids: List[str] = []


# 恐龙配置模型
class DinoConfigResponse(BaseModel):
    id: int
    legacy_key: str
    name: str
    mood_label: str
    mood_tip: Optional[str] = None
    image_url: str
    mood_score: int
    sort_order: int
    is_active: bool

    model_config = ConfigDict(from_attributes=True)


# 日记记录模型
class LogBase(BaseModel):
    uuid: str
    title: Optional[str] = None
    incident_date: datetime.datetime
    mood_dino_id: int
    content: Optional[str] = ""
    own_thoughts: Optional[str] = None
    updated_at: Optional[datetime.datetime] = None
    version: int = 1
    person_uuids: List[str] = []
    canvas_instance_id: Optional[int] = None
    canvas_aspect_ratio: str = "2:1"


class LogCreate(LogBase):
    pass


class LogResponse(LogBase):
    id: int
    user_id: int
    created_at: datetime.datetime
    is_deleted: bool
    attachments: List[AttachmentResponse] = []
    person_uuids: List[str] = []
    canvas_image_url: Optional[str] = None

    model_config = ConfigDict(from_attributes=True)


class LogSyncPayload(BaseModel):
    logs: List[LogCreate]
    deleted_uuids: List[str] = []


class PaginatedLogResponse(BaseModel):
    total: int
    page: int
    limit: int
    items: List[LogResponse]


# 管理端首页看板聚合响应模型（严禁包含日记正文内容、标题、情绪倾向及密码/手势序列）
class DashboardSummaryDto(BaseModel):
    total_children: int = 0
    active_children: int = 0
    pending_lock_reset_count: int = 0
    total_diaries: int = 0
    today_diaries: int = 0
    week_diaries: int = 0
    today_checkins: int = 0
    total_egg_energy: int = 0
    redeemable_egg_energy: int = 0
    image_attachment_count: int = 0
    audio_attachment_count: int = 0
    video_attachment_count: int = 0
    sticker_series_count: int = 0
    sticker_active_series_count: int = 0
    sticker_total_count: int = 0
    sticker_active_count: int = 0
    canvas_series_count: int = 0
    canvas_active_series_count: int = 0
    canvas_set_count: int = 0
    canvas_active_count: int = 0
    canvas_instance_count: int = 0
    active_promotions_count: int = 0
    upcoming_promotions_count: int = 0
    active_boosts_count: int = 0
    upcoming_boosts_count: int = 0


class DashboardTrendTotalsDto(BaseModel):
    diary_count: int = 0
    prev_diary_count: int = 0
    diary_diff: int = 0
    energy_gained: int = 0
    prev_energy_gained: int = 0
    energy_gained_diff: int = 0
    energy_spent: int = 0
    checkin_count: int = 0


class DashboardTrendPointDto(BaseModel):
    key: str
    label: str
    diary_count: int = 0
    energy_gained: int = 0
    energy_spent: int = 0
    checkin_count: int = 0


class DashboardPeriodTrendDto(BaseModel):
    period: str
    user_id: Optional[int] = None
    date_range_str: str
    granularity: str
    totals: DashboardTrendTotalsDto
    points: List[DashboardTrendPointDto] = []


class DashboardChildCardDto(BaseModel):
    id: int
    username: str
    nickname: Optional[str] = None
    is_active: bool = True
    egg_energy: int = 0
    diary_count: int = 0
    week_diary_count: int = 0
    checked_in_today: bool = False
    streak_days: int = 0
    sticker_owned_count: int = 0
    canvas_owned_count: int = 0
    lock_reset_flag: str = "none"
    last_active_date: Optional[str] = None


class DashboardPromoItemDto(BaseModel):
    id: int
    name: str
    status: str
    start_time: str
    end_time: str
    rules_summary: List[str] = []
    highlight_text: str = ""


class DashboardCheckinPolicyDto(BaseModel):
    base_min: int
    base_max: int
    crit_rate: float
    crit_min: int
    crit_max: int
    streak_enabled: bool


class DashboardBoostItemDto(BaseModel):
    id: int
    name: str
    status: str
    multiplier: float
    reward_scope: str
    start_time: str
    end_time: str
    weekdays_mask: Optional[str] = None
    highlight_text: str = ""


class DashboardPromotionsOverviewDto(BaseModel):
    items: List[DashboardPromoItemDto] = []
    boost_items: List[DashboardBoostItemDto] = []
    checkin_policy: DashboardCheckinPolicyDto


class DashboardSystemHealthDto(BaseModel):
    server_id_short: str
    mdns_active: bool
    advertised_address: Optional[str] = None
    stt_enabled: bool
    stt_online: bool
    stt_message: str
    stt_ready_models: int = 0
    stt_total_models: int = 0
    storage_uploads_bytes: int = 0
    storage_db_bytes: int = 0


class AdminDashboardOverviewResponse(BaseModel):
    generated_at: str
    summary: DashboardSummaryDto
    period_trend: DashboardPeriodTrendDto
    children_overview: List[DashboardChildCardDto] = []
    promotions_overview: DashboardPromotionsOverviewDto
    recent_transactions: List[Dict[str, Any]] = []
    system_health: DashboardSystemHealthDto


