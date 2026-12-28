"""
写作伙伴（AI 专属库）领域 Pydantic Schema 定义。
包含 Admin 管理端配置/脱敏看板模型与孩子端伙伴建议卡/素材淘金/好词好句/通知模型。
"""

from typing import Any, Dict, List, Literal, Optional
from pydantic import BaseModel, Field

from .ai_model_profiles import AiPendingModelSwitchDto, JsonOutputMode, ThinkingMode
from .ai_photo import AiPhotoPlayMetricsDto, PhotoPlayMode

StyleLevel = Literal["L1_ENLIGHTEN", "L2_GUIDED", "L3_TEEN", "L4_MATURE"]
BackfillScope = Literal[
    "all", "recent_days", "outdated_index", "unanalyzed_photos", "all_photos", "force_all"
]
BackfillTemplateMode = Literal["preserve", "random", "fixed"]
MaterialSearchMode = Literal["auto", "local", "ai"]
MaterialSearchKind = Literal["tags", "keyword", "prompt"]
MaterialSourceType = Literal["analyzed", "raw_diary"]

from .ai_prompts import (
    AiChildTemplateOptionDto,
    StylePreferenceSource,
    TemplateMode,
)


# ==================== Admin 侧模型 ====================


class AiStylePresetDto(BaseModel):
    code: StyleLevel
    name: str
    target_grade: str
    tone_summary: str
    sample_preview: str


class AiUserPolicyItemDto(BaseModel):
    user_id: int
    username: str
    nickname: Optional[str] = None
    is_enabled: bool = False
    style_level_override: Optional[StyleLevel] = None
    effective_style_level: StyleLevel = "L2_GUIDED"
    template_mode_override: Optional[TemplateMode] = None
    template_id_override: Optional[int] = None
    # 孩子自选记忆层（仅管理端只读展示，与家长覆盖层严格隔离）
    child_last_template_mode: Optional[TemplateMode] = None
    child_last_template_id: Optional[int] = None
    child_last_template_badge: str = ""


class AiServiceConfigResponse(BaseModel):
    enabled: bool
    companion_name: str
    base_url: str
    has_api_key: bool
    api_key_masked: str
    model_name: str
    image_analysis_enabled: bool
    max_vision_images: int = 4
    default_style_level: StyleLevel
    default_template_mode: TemplateMode = "random"
    default_template_id: Optional[int] = None
    allow_child_template_switch: bool = True
    read_reward_energy: int
    read_min_seconds: int
    read_daily_limit: int
    max_concurrency: int
    normal_cooldown_seconds: int
    backfill_cooldown_seconds: int
    offline_probe_interval_seconds: int
    max_tokens: int
    request_timeout_seconds: int
    max_queued_photo_play_logs: int = 5
    backfill_paused: bool
    auto_photo_play_on_diary: bool = True
    auto_photo_play_modes: List[PhotoPlayMode] = Field(
        default_factory=lambda: ["voice", "detective", "encyclopedia", "mini_story"]
    )
    auto_photo_play_skip_comfort: bool = True
    photo_backfill_paused: bool = False
    active_profile_key: str = ""
    thinking_mode: ThinkingMode = "default"
    use_json_format: bool = False
    json_output_mode: JsonOutputMode = "off"
    temperature_min: Optional[float] = None
    extra_body: Dict[str, Any] = Field(default_factory=dict)
    updated_at: Optional[str] = None
    style_presets: List[AiStylePresetDto] = Field(default_factory=list)
    user_policies: List[AiUserPolicyItemDto] = Field(default_factory=list)


class AiServiceConfigUpdateRequest(BaseModel):
    enabled: Optional[bool] = None
    companion_name: Optional[str] = Field(default=None, min_length=1, max_length=20)
    base_url: Optional[str] = Field(default=None, max_length=255)
    api_key: Optional[str] = Field(default=None, max_length=255)
    clear_api_key: bool = False
    model_name: Optional[str] = Field(default=None, max_length=128)
    image_analysis_enabled: Optional[bool] = None
    max_vision_images: Optional[int] = Field(default=None, ge=1, le=6)
    default_style_level: Optional[StyleLevel] = None
    default_template_mode: Optional[TemplateMode] = None
    default_template_id: Optional[int] = None
    allow_child_template_switch: Optional[bool] = None
    read_reward_energy: Optional[int] = Field(default=None, ge=0, le=500)
    read_min_seconds: Optional[int] = Field(default=None, ge=0, le=600)
    read_daily_limit: Optional[int] = Field(default=None, ge=0, le=50)
    max_concurrency: Optional[int] = Field(default=None, ge=1, le=4)
    normal_cooldown_seconds: Optional[int] = Field(default=None, ge=0, le=300)
    backfill_cooldown_seconds: Optional[int] = Field(default=None, ge=0, le=600)
    offline_probe_interval_seconds: Optional[int] = Field(default=None, ge=15, le=3600)
    max_tokens: Optional[int] = Field(default=None, ge=512, le=16384)
    request_timeout_seconds: Optional[int] = Field(default=None, ge=10, le=600)
    max_queued_photo_play_logs: Optional[int] = Field(default=None, ge=1, le=50)
    auto_photo_play_on_diary: Optional[bool] = None
    auto_photo_play_modes: Optional[List[PhotoPlayMode]] = None
    auto_photo_play_skip_comfort: Optional[bool] = None
    thinking_mode: Optional[ThinkingMode] = None
    use_json_format: Optional[bool] = None
    json_output_mode: Optional[JsonOutputMode] = None
    temperature_min: Optional[float] = Field(default=None, ge=0.0, le=1.5)
    extra_body: Optional[Dict[str, Any]] = None


class AiModelProfileActivateResponse(BaseModel):
    profile_key: str
    profile_name: str
    message: str
    switch_status: Literal["applied", "queued"] = "applied"
    pending_switch: Optional[AiPendingModelSwitchDto] = None
    config: AiServiceConfigResponse


class AiUserPolicyUpdateItem(BaseModel):
    user_id: int
    is_enabled: bool
    style_level_override: Optional[StyleLevel] = None
    template_mode_override: Optional[TemplateMode] = None
    template_id_override: Optional[int] = None


class AiUserPoliciesUpdateRequest(BaseModel):
    policies: List[AiUserPolicyUpdateItem] = Field(default_factory=list)


class AiConnectionTestRequest(BaseModel):
    base_url: Optional[str] = None
    api_key: Optional[str] = None
    model_name: Optional[str] = None
    timeout_seconds: int = Field(default=30, ge=5, le=120)
    thinking_mode: Optional[ThinkingMode] = None
    use_json_format: Optional[bool] = None
    json_output_mode: Optional[JsonOutputMode] = None
    temperature_min: Optional[float] = Field(default=None, ge=0.0, le=1.5)
    extra_body: Optional[Dict[str, Any]] = None


class AiConnectionTestResponse(BaseModel):
    health_online: bool
    model_loaded: bool
    detected_model: Optional[str] = None
    supports_images: Optional[bool] = None
    api_key_required: Optional[bool] = None
    chat_ok: bool
    latency_ms: int = 0
    is_truncated: bool = False
    message: str
    error_category: Optional[str] = None


class AiBackfillStartRequest(BaseModel):
    scope: BackfillScope = "all"
    days: Optional[int] = Field(default=None, ge=1, le=3650)
    user_ids: Optional[List[int]] = None
    template_mode: Optional[BackfillTemplateMode] = None
    template_id: Optional[int] = None
    clear_photo_plays: bool = False


class AiBackfillActionResponse(BaseModel):
    enqueued_count: int = 0
    skipped_count: int = 0
    backfill_paused: bool = False
    cleared_photo_plays_count: int = 0
    cancelled_count: int = 0
    message: str


class AiRecentDurationPointDto(BaseModel):
    created_at: str
    duration_ms: int
    success: bool
    task_type: str
    is_truncated: bool = False
    error_category: Optional[str] = None


class AiTemplateHealth7dItemDto(BaseModel):
    template_id: int
    template_name: str
    total_calls: int
    failed_count: int
    truncated_count: int
    timeout_count: int
    failure_rate: float
    avg_completion_tokens: int
    avg_duration_ms: int


class AiMetricsDashboardResponse(BaseModel):
    host_online: bool
    host_loaded: bool
    host_model: Optional[str] = None
    host_error: Optional[str] = None
    analyzed_diary_count: int
    enabled_child_diary_count: int
    coverage_rate: float
    queue_pending: int
    queue_running: int
    queue_sleeping: int
    queue_paused: int
    queue_failed: int
    backfill_paused: bool
    daily_avg_7d: float
    daily_avg_30d: float
    avg_duration_ms: int
    p95_duration_ms: int
    recent_durations: List[AiRecentDurationPointDto] = Field(default_factory=list)
    avg_prompt_tokens: int
    avg_completion_tokens: int
    avg_reasoning_tokens: int
    truncated_alert_count: int
    offline_sleep_count: int
    request_success_rate: float
    error_category_counts: Dict[str, int] = Field(default_factory=dict)
    read_feedback_count: int
    total_feedback_count: int
    read_rate: float
    material_search_count: int
    material_search_7d_count: int
    photo_play_count: int = 0
    photo_play_7d_count: int = 0
    comfort_letter_count: int = 0
    photo_diary_count: int = 0
    photo_analyzed_diary_count: int = 0
    admin_backfill_active_count: int = 0
    admin_backfill_running_count: int = 0
    # 新版检索词库升级进度、定稿/重跑统计与当前运行中任务脱敏摘要
    upgraded_index_count: int = 0
    outdated_index_count: int = 0
    finalized_diary_count: int = 0
    reanalyzed_diary_count: int = 0
    in_queue_diary_count: int = 0
    running_task_source: Optional[str] = None
    running_elapsed_seconds: int = 0
    # 近期隐性重试波动（含已自动重试恢复）与近 7 天按文学模板失败/截断统计
    recent_1h_truncated_count: int = 0
    recent_1h_timeout_count: int = 0
    recent_24h_retry_error_count: int = 0
    template_health_7d: List[AiTemplateHealth7dItemDto] = Field(default_factory=list)
    photo_play_metrics: Optional[AiPhotoPlayMetricsDto] = None


# ==================== 孩子端模型 ====================


class AiChildStatusResponse(BaseModel):
    enabled: bool
    companion_name: str
    style_level: StyleLevel
    read_reward_energy: int
    read_min_seconds: int
    read_daily_limit: int
    today_reward_count: int
    unread_notification_count: int
    # 是否存在历史分析档案/好词好句/提醒（停用白名单后据此保留只读查阅与历史同步）
    has_history_data: bool = False
    # 深度素材淘金线路即时状态（复用后端短期健康缓存，前端据此点亮或置灰右侧机器人查询按钮）
    ai_search_available: bool = False
    host_online: bool = False
    host_loaded: bool = False
    ai_unavailable_hint: Optional[str] = None
    # 文学风格模式与跨端记忆偏好（绝不下发内部提示词正文）
    allow_child_template_switch: bool = True
    active_template_mode: TemplateMode = "fixed"
    active_template_id: Optional[int] = None
    active_template_badge: str = ""
    style_preference_source: StylePreferenceSource = "global_default"
    default_template_badge: str = ""
    available_templates: List[AiChildTemplateOptionDto] = Field(default_factory=list)


class AiCorrectionIssueDto(BaseModel):
    category: str = "表达优化"
    original: str = ""
    issue: str = ""
    suggestion: str = ""


class AiDeepDiscussionDto(BaseModel):
    highlight: str = ""
    questions: List[str] = Field(default_factory=list)


from .ai_photo import AiDiaryPhotoPlayDto


class AiDiaryFeedbackResponse(BaseModel):
    has_feedback: bool
    log_uuid: str
    companion_name: str
    task_status: Optional[str] = None
    feedback_id: Optional[int] = None
    style_level: Optional[str] = None
    template_id: Optional[int] = None
    template_name: str = ""
    template_badge: str = ""
    template_intro: str = ""
    summary: str = ""
    issues: List[AiCorrectionIssueDto] = Field(default_factory=list)
    prompts: List[str] = Field(default_factory=list)
    deep_discussion: Optional[AiDeepDiscussionDto] = None
    badges: List[str] = Field(default_factory=list)
    response_mode: str = "normal"
    comfort_letter: str = ""
    photo_plays: List[AiDiaryPhotoPlayDto] = Field(default_factory=list)
    analyzed_image_count: int = 0
    event_summary: Optional[str] = None
    richness_grade: Optional[str] = None
    emotion_arcs: List[str] = Field(default_factory=list)
    themes: List[str] = Field(default_factory=list)
    is_read: bool = False
    reward_claimed: bool = False
    reward_amount: int = 0
    read_reward_energy: int = 0
    read_min_seconds: int = 15
    updated_at: Optional[str] = None


class AiFeedbackSyncResponse(BaseModel):
    companion_name: str
    items: List[AiDiaryFeedbackResponse] = Field(default_factory=list)


class AiManualRerunResponse(BaseModel):
    enqueued: bool
    task_id: Optional[int] = None
    task_status: str
    message: str
    active_template_mode: TemplateMode = "fixed"
    active_template_id: Optional[int] = None
    active_template_badge: str = ""
    style_preference_source: StylePreferenceSource = "global_default"
    default_template_badge: str = ""


class AiClaimReadRewardRequest(BaseModel):
    read_seconds: int = Field(..., ge=0, le=36000)
    scrolled_to_bottom: bool = False


class AiClaimReadRewardResponse(BaseModel):
    claimed: bool
    already_claimed: bool = False
    reward_amount: int = 0
    new_balance: Optional[int] = None
    today_reward_count: int = 0
    read_daily_limit: int = 3
    message: str


class AiNotificationItemDto(BaseModel):
    id: int
    log_uuid: str
    feedback_id: int
    notif_type: str = "diary_feedback"
    attachment_uuid: Optional[str] = None
    play_mode: Optional[str] = None
    title: str
    preview_text: str
    is_read: bool
    is_pushed: bool
    created_at: str


class AiNotificationListResponse(BaseModel):
    companion_name: str
    unread_count: int
    items: List[AiNotificationItemDto] = Field(default_factory=list)


class AiNotificationAckRequest(BaseModel):
    notification_ids: List[int] = Field(default_factory=list)
    mark_read: bool = False
    mark_pushed: bool = False


from .ai_phrases import (
    AiGoldenPhraseDeleteResponse,
    AiGoldenPhraseFacetItemDto,
    AiGoldenPhraseFacetsDto,
    AiGoldenPhraseFavoriteRequest,
    AiGoldenPhraseItemDto,
    AiGoldenPhrasePageResponse,
    AiGoldenPhraseSyncResponse,
    PhraseKind,
    PhraseSortBy,
)


class AiMaterialFacetItemDto(BaseModel):
    tag: str
    count: int = 0
    matched_count: int = 0
    selected: bool = False


class AiMaterialFacetsRequest(BaseModel):
    selected_emotion_arcs: List[str] = Field(default_factory=list)
    selected_themes: List[str] = Field(default_factory=list)
    selected_scenes: List[str] = Field(default_factory=list)
    selected_characters: List[str] = Field(default_factory=list)
    selected_keywords: List[str] = Field(default_factory=list)
    tag_query: str = Field(default="", max_length=60)
    max_keywords: int = Field(default=300, ge=1, le=500)


class AiMaterialFacetsResponse(BaseModel):
    total_materials: int = 0
    filtered_count: int = 0
    total_tag_count: int = 0
    total_keywords_count: int = 0
    emotion_arcs: List[AiMaterialFacetItemDto] = Field(default_factory=list)
    themes: List[AiMaterialFacetItemDto] = Field(default_factory=list)
    scenes: List[AiMaterialFacetItemDto] = Field(default_factory=list)
    characters: List[AiMaterialFacetItemDto] = Field(default_factory=list)
    keywords: List[AiMaterialFacetItemDto] = Field(default_factory=list)


class AiMaterialSearchRequest(BaseModel):
    query: str = Field(default="", max_length=600)
    theme: Optional[str] = None
    emotion_arc: Optional[str] = None
    limit: int = Field(default=12, ge=1, le=50)
    mode: MaterialSearchMode = "auto"
    search_kind: Optional[MaterialSearchKind] = None
    emotion_arcs: List[str] = Field(default_factory=list)
    themes: List[str] = Field(default_factory=list)
    scenes: List[str] = Field(default_factory=list)
    characters: List[str] = Field(default_factory=list)
    keywords: List[str] = Field(default_factory=list)
    include_facets: bool = False
    include_raw_logs: bool = True


class AiMaterialMatchItemDto(BaseModel):
    log_uuid: str
    title: str
    incident_date: str
    event_summary: str
    richness_score: float
    richness_grade: str
    source_type: MaterialSourceType = "analyzed"
    excerpt: str = ""
    emotion_arcs: List[str] = Field(default_factory=list)
    themes: List[str] = Field(default_factory=list)
    key_details: List[str] = Field(default_factory=list)
    matched_terms: List[str] = Field(default_factory=list)
    reason: str = ""
    suggested_section: str = ""
    skip_fluff: str = ""


class AiMaterialSearchResponse(BaseModel):
    companion_name: str
    search_kind: MaterialSearchKind = "keyword"
    search_mode: Literal["local", "ai"] = "local"
    degraded: bool = False
    degraded_message: Optional[str] = None
    ai_search_available: bool = False
    host_online: Optional[bool] = None
    host_loaded: Optional[bool] = None
    raw_match_count: int = 0
    facets: Optional[AiMaterialFacetsResponse] = None
    matches: List[AiMaterialMatchItemDto] = Field(default_factory=list)
    outline: List[str] = Field(default_factory=list)
    writing_tips: str = ""
    related_phrases: List[AiGoldenPhraseItemDto] = Field(default_factory=list)

