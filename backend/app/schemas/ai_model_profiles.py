"""
管理端服务器多模型配置模板库（JSON 独立文件）Pydantic Schema。
所有列表、编辑、差异与运行态查询响应均仅暴露脱敏 API Key 掩码，严禁下发明文密钥。
"""

from typing import Any, Dict, List, Literal, Optional
from pydantic import BaseModel, Field

ThinkingMode = Literal["default", "low", "off"]
JsonOutputMode = Literal["off", "json_object", "json_schema"]
SwitchMode = Literal["strict", "queue"]


class AiActiveModelCallDto(BaseModel):
    purpose: str
    label: str
    model_name: str = ""
    elapsed_seconds: int = 0


class AiPendingModelSwitchDto(BaseModel):
    target_profile_key: str
    target_profile_name: str
    target_filename: str
    requested_at: str
    wait_seconds: int = 0


class AiModelRuntimeStatusResponse(BaseModel):
    busy: bool = False
    active_call_count: int = 0
    running_task_count: int = 0
    active_calls: List[AiActiveModelCallDto] = Field(default_factory=list)
    pending_switch: Optional[AiPendingModelSwitchDto] = None
    active_profile_key: str = ""


class AiModelProfileActivateRequest(BaseModel):
    switch_mode: SwitchMode = "strict"


class AiPendingSwitchCancelResponse(BaseModel):
    cancelled: bool = False
    message: str
    runtime_status: AiModelRuntimeStatusResponse


class AiModelProfileDiffItem(BaseModel):
    field: str
    label: str
    profile_value: str
    runtime_value: str


class AiModelProfileDto(BaseModel):
    profile_key: str
    filename: str
    profile_name: str
    description: str = ""
    pinned: bool = False
    tags: List[str] = Field(default_factory=list)
    base_url: str = ""
    has_api_key: bool = False
    api_key_masked: str = ""
    model_name: str = ""
    image_analysis_enabled: bool = False
    max_vision_images: int = 4
    max_tokens: int = 6144
    request_timeout_seconds: int = 180
    max_concurrency: int = 1
    normal_cooldown_seconds: int = 5
    backfill_cooldown_seconds: int = 20
    offline_probe_interval_seconds: int = 180
    thinking_mode: ThinkingMode = "default"
    use_json_format: bool = False
    json_output_mode: JsonOutputMode = "off"
    temperature_min: Optional[float] = None
    extra_body: Dict[str, Any] = Field(default_factory=dict)
    updated_at: Optional[str] = None
    is_active: bool = False
    pending_switch_queued: bool = False
    corrupted: bool = False
    parse_error: Optional[str] = None


class AiModelProfileListResponse(BaseModel):
    storage_hint: str = "data/ai_model_profiles"
    active_profile_key: str = ""
    active_profile_modified: bool = False
    active_profile_diff: List[AiModelProfileDiffItem] = Field(default_factory=list)
    runtime_status: Optional[AiModelRuntimeStatusResponse] = None
    items: List[AiModelProfileDto] = Field(default_factory=list)


class AiModelProfileSaveRequest(BaseModel):
    profile_key: str = Field(..., min_length=1, max_length=100)
    profile_name: str = Field(..., min_length=1, max_length=60)
    description: str = Field(default="", max_length=240)
    pinned: bool = False
    tags: List[str] = Field(default_factory=list)
    overwrite: bool = False
    from_current_config: bool = False
    inherit_current_api_key: bool = True
    copy_api_key_from: Optional[str] = Field(default=None, max_length=100)
    apply_immediately: bool = False
    apply_mode: SwitchMode = "strict"

    base_url: Optional[str] = Field(default=None, max_length=255)
    api_key: Optional[str] = Field(default=None, max_length=255)
    clear_api_key: bool = False
    model_name: Optional[str] = Field(default=None, max_length=128)
    image_analysis_enabled: Optional[bool] = None
    max_vision_images: Optional[int] = Field(default=None, ge=1, le=6)
    max_tokens: Optional[int] = Field(default=None, ge=512, le=16384)
    request_timeout_seconds: Optional[int] = Field(default=None, ge=10, le=600)
    max_concurrency: Optional[int] = Field(default=None, ge=1, le=4)
    normal_cooldown_seconds: Optional[int] = Field(default=None, ge=0, le=300)
    backfill_cooldown_seconds: Optional[int] = Field(default=None, ge=0, le=600)
    offline_probe_interval_seconds: Optional[int] = Field(default=None, ge=15, le=3600)
    thinking_mode: Optional[ThinkingMode] = None
    use_json_format: Optional[bool] = None
    json_output_mode: Optional[JsonOutputMode] = None
    temperature_min: Optional[float] = Field(default=None, ge=0.0, le=1.5)
    extra_body: Optional[Dict[str, Any]] = None


class AiModelProfileUpdateRequest(BaseModel):
    new_profile_key: Optional[str] = Field(default=None, max_length=100)
    profile_name: Optional[str] = Field(default=None, min_length=1, max_length=60)
    description: Optional[str] = Field(default=None, max_length=240)
    pinned: Optional[bool] = None
    tags: Optional[List[str]] = None
    apply_immediately: bool = False
    apply_mode: SwitchMode = "strict"

    base_url: Optional[str] = Field(default=None, max_length=255)
    api_key: Optional[str] = Field(default=None, max_length=255)
    clear_api_key: bool = False
    model_name: Optional[str] = Field(default=None, max_length=128)
    image_analysis_enabled: Optional[bool] = None
    max_vision_images: Optional[int] = Field(default=None, ge=1, le=6)
    max_tokens: Optional[int] = Field(default=None, ge=512, le=16384)
    request_timeout_seconds: Optional[int] = Field(default=None, ge=10, le=600)
    max_concurrency: Optional[int] = Field(default=None, ge=1, le=4)
    normal_cooldown_seconds: Optional[int] = Field(default=None, ge=0, le=300)
    backfill_cooldown_seconds: Optional[int] = Field(default=None, ge=0, le=600)
    offline_probe_interval_seconds: Optional[int] = Field(default=None, ge=15, le=3600)
    thinking_mode: Optional[ThinkingMode] = None
    use_json_format: Optional[bool] = None
    json_output_mode: Optional[JsonOutputMode] = None
    temperature_min: Optional[float] = Field(default=None, ge=0.0, le=1.5)
    extra_body: Optional[Dict[str, Any]] = None


class AiModelProfilePinRequest(BaseModel):
    pinned: bool


class AiModelProfileDraftTestRequest(BaseModel):
    base_url: str = Field(default="", max_length=255)
    model_name: str = Field(default="", max_length=128)
    api_key: Optional[str] = Field(default=None, max_length=255)
    clear_api_key: bool = False
    source_profile_key: Optional[str] = Field(default=None, max_length=100)
    timeout_seconds: int = Field(default=30, ge=5, le=120)
    thinking_mode: ThinkingMode = "default"
    use_json_format: bool = False
    json_output_mode: Optional[JsonOutputMode] = None
    temperature_min: Optional[float] = Field(default=None, ge=0.0, le=1.5)
    extra_body: Dict[str, Any] = Field(default_factory=dict)


class AiModelProfileTestRequest(BaseModel):
    timeout_seconds: int = Field(default=30, ge=5, le=120)


class AiModelProfileDeleteResponse(BaseModel):
    deleted: bool
    profile_key: str
    filename: str
    cleared_active: bool = False
