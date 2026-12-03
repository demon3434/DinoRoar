"""
核心业务域 Pydantic 模型：认证令牌、用户、附件、关系人与分类、心情恐龙、日记记录。
"""

import datetime
from typing import Optional, List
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

