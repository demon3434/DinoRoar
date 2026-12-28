"""
提示词工坊与文学风格模板相关 Pydantic Schema 定义（Admin 与 Child 精简版分离）。
孩子端 DTO 严禁包含内部提示词正文（core_persona / diary_style_rule / photo_style_rule / comfort_guardrail）。
"""

from typing import List, Literal, Optional
from pydantic import BaseModel, Field

TemplateMode = Literal["fixed", "random"]
TemplateRequestMode = Literal["default", "fixed", "random", "follow_default"]
StylePreferenceSource = Literal["child_memory", "user_override", "global_default"]
PromptSource = Literal["builtin", "file", "db"]


class AiBasePromptItemDto(BaseModel):
    prompt_key: str
    title: str
    used_in: str
    required_placeholders: List[str] = Field(default_factory=list)
    editable: bool = True
    source: PromptSource = "builtin"
    content: str
    default_content: str
    default_temperature: Optional[float] = None
    temperature: Optional[float] = None


class AiBasePromptListResponse(BaseModel):
    items: List[AiBasePromptItemDto] = Field(default_factory=list)


class AiBasePromptUpdateRequest(BaseModel):
    content: str = Field(..., min_length=1, max_length=6000)
    temperature_override: Optional[float] = Field(default=None, ge=0.0, le=1.2)


class AiPromptTemplateDto(BaseModel):
    id: int
    template_key: str
    name: str
    badge_emoji: str
    badge_label: str
    badge_display: str
    category: str
    category_icon: str = "🏷️"
    category_desc: str = ""
    author_intro: str
    core_persona: str
    diary_style_rule: str
    photo_style_rule: str
    comfort_guardrail: str
    sample_preview: str
    avoid_words: str
    temp_diary: float
    temp_photo: float
    temp_photo_refresh: float
    is_builtin: bool
    is_enabled: bool
    sort_order: int
    created_at: str = ""
    updated_at: str = ""


class AiPromptTemplateCreateRequest(BaseModel):
    template_key: Optional[str] = Field(default=None, max_length=48)
    name: str = Field(..., min_length=1, max_length=48)
    badge_emoji: str = Field(default="✍️", min_length=1, max_length=16)
    badge_label: str = Field(..., min_length=1, max_length=24)
    category: str = Field(default="自定义", max_length=24)
    author_intro: str = Field(default="", max_length=160)
    core_persona: str = Field(..., min_length=1, max_length=2000)
    diary_style_rule: str = Field(default="", max_length=1500)
    photo_style_rule: str = Field(default="", max_length=1500)
    comfort_guardrail: str = Field(..., min_length=1, max_length=1000)
    sample_preview: str = Field(default="", max_length=500)
    avoid_words: str = Field(default="", max_length=255)
    temp_diary: float = Field(default=0.35, ge=0.0, le=1.2)
    temp_photo: float = Field(default=0.35, ge=0.0, le=1.2)
    temp_photo_refresh: float = Field(default=0.50, ge=0.0, le=1.2)
    is_enabled: bool = True
    sort_order: int = Field(default=200, ge=0, le=9999)


class AiPromptTemplateUpdateRequest(BaseModel):
    name: Optional[str] = Field(default=None, min_length=1, max_length=48)
    badge_emoji: Optional[str] = Field(default=None, min_length=1, max_length=16)
    badge_label: Optional[str] = Field(default=None, min_length=1, max_length=24)
    category: Optional[str] = Field(default=None, max_length=24)
    author_intro: Optional[str] = Field(default=None, max_length=160)
    core_persona: Optional[str] = Field(default=None, min_length=1, max_length=2000)
    diary_style_rule: Optional[str] = Field(default=None, max_length=1500)
    photo_style_rule: Optional[str] = Field(default=None, max_length=1500)
    comfort_guardrail: Optional[str] = Field(default=None, min_length=1, max_length=1000)
    sample_preview: Optional[str] = Field(default=None, max_length=500)
    avoid_words: Optional[str] = Field(default=None, max_length=255)
    temp_diary: Optional[float] = Field(default=None, ge=0.0, le=1.2)
    temp_photo: Optional[float] = Field(default=None, ge=0.0, le=1.2)
    temp_photo_refresh: Optional[float] = Field(default=None, ge=0.0, le=1.2)
    is_enabled: Optional[bool] = None
    sort_order: Optional[int] = Field(default=None, ge=0, le=9999)


class AiPromptTemplateCloneRequest(BaseModel):
    new_name: Optional[str] = Field(default=None, max_length=48)


class AiPromptTemplateDeleteResponse(BaseModel):
    deleted: bool = True
    id: int
    name: str = ""


class AiChildTemplateOptionDto(BaseModel):
    """下发至孩子端的轻量文学风格选项（绝不暴露内部提示词正文）。"""

    id: int
    name: str
    badge_emoji: str
    badge_label: str
    badge_display: str
    category: str
    category_icon: str = "🏷️"
    author_intro: str
    sample_preview: str = ""


class AiManualRerunRequest(BaseModel):
    template_mode: TemplateRequestMode = "default"
    template_id: Optional[int] = None

