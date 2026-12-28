"""
看图互动与情绪熔断相关 Pydantic Schema 定义。
保持与 Android/孩子端 Web 零转换直传对齐，不暴露任何内部提示词或敏感密钥。
"""

from typing import Any, Dict, List, Literal, Optional

from pydantic import BaseModel, Field

from .ai_prompts import StylePreferenceSource, TemplateMode, TemplateRequestMode

PhotoPlayMode = Literal["voice", "detective", "encyclopedia", "mini_story"]


class AiPhotoReactionDto(BaseModel):
    """拍立得彩蛋卡纯本地 0 延迟微互动按钮。"""

    label: str = ""
    reply: str = ""


class AiDiaryPhotoPlayDto(BaseModel):
    """层 1：随日记异步分析顺带产出的精选高光拍立得彩蛋。"""

    attachment_uuid: str
    lens: str = "brainstorm"
    lens_label: str = "3句日记小番外"
    headline: str = ""
    bubble: str = ""
    reactions: List[AiPhotoReactionDto] = Field(default_factory=list)
    visual_tags: List[str] = Field(default_factory=list)


class AiPhotoPlayRequest(BaseModel):
    """层 2：单图按需互动请求。"""

    play_mode: PhotoPlayMode = "voice"
    force_refresh: bool = False
    template_mode: TemplateRequestMode = "default"
    template_id: Optional[int] = None


class AiPhotoPlayItemDto(BaseModel):
    """层 2：单图多花样持久化缓存条目（主键沿用服务端 17001+ 自增 ID）。"""

    id: int
    log_uuid: str
    attachment_uuid: str
    play_mode: PhotoPlayMode
    lens_label: str = ""
    headline: str = ""
    content_text: str = ""
    extra: Dict[str, Any] = Field(default_factory=dict)
    companion_name: str = "小恐龙"
    template_id: Optional[int] = None
    template_name: str = ""
    template_badge: str = ""
    template_intro: str = ""
    preferred_template_mode: Literal["random", "fixed"] = "random"
    preferred_template_id: Optional[int] = None
    created_at: str = ""
    updated_at: str = ""


class AiPhotoPlayTaskStatusDto(BaseModel):
    """单图看图互动异步队列任务状态快照。"""

    task_id: int
    attachment_uuid: str
    play_mode: PhotoPlayMode
    status: str
    source: str = "child_manual"
    requested_template_mode: Literal["random", "fixed"] = "random"
    requested_template_id: Optional[int] = None
    result_message: str = ""
    notification_id: Optional[int] = None
    created_at: str = ""
    started_at: str = ""
    updated_at: str = ""


class AiPhotoPlayQueuedLogSummaryDto(BaseModel):
    """配额拦截时返回的在队日记摘要，供前端一键停止释放名额。"""

    log_uuid: str
    log_title: str = ""
    incident_date: str = ""
    pending_count: int = 0
    running_count: int = 0
    sleeping_count: int = 0
    total_active_count: int = 0


class AiPhotoPlayCancelResponse(BaseModel):
    """三级取消（单花样 / 整张图 / 整篇日记）响应。"""

    cancelled_count: int = 0
    active_queued_log_count: int = 0
    max_queued_photo_play_logs: int = 5
    message: str = ""


class AiPhotoPlayResponse(BaseModel):
    """层 2：单图互动触发响应（支持缓存秒返、异步入队、限流拦截与主机离线降级）。"""

    ok: bool = True
    cached: bool = False
    queued: bool = False
    task_id: Optional[int] = None
    task_status: Optional[str] = None
    quota_exceeded: bool = False
    active_queued_log_count: int = 0
    max_queued_photo_play_logs: int = 5
    queued_logs: List[AiPhotoPlayQueuedLogSummaryDto] = Field(default_factory=list)
    unreadable: bool = False
    host_unavailable: bool = False
    busy: bool = False
    companion_name: str = "小恐龙"
    message: str = ""
    item: Optional[AiPhotoPlayItemDto] = None
    active_template_mode: Optional[TemplateMode] = None
    active_template_id: Optional[int] = None
    active_template_badge: Optional[str] = None
    style_preference_source: Optional[StylePreferenceSource] = None
    default_template_badge: Optional[str] = None


class AiPhotoPlaysListResponse(BaseModel):
    """单张照片已缓存的全部互动花样列表与队列任务状态。"""

    companion_name: str = "小恐龙"
    attachment_uuid: str
    items: List[AiPhotoPlayItemDto] = Field(default_factory=list)
    tasks: List[AiPhotoPlayTaskStatusDto] = Field(default_factory=list)
    active_queued_log_count: int = 0
    max_queued_photo_play_logs: int = 5


class AiPhotoPlaysSyncResponse(BaseModel):
    """Android L3 Room 全量只读同步响应。"""

    companion_name: str = "小恐龙"
    items: List[AiPhotoPlayItemDto] = Field(default_factory=list)


PhotoPlayBackfillMode = Literal["missing_only", "force_all"]
PhotoPlayBackfillTemplateMode = Literal["preserve", "random", "fixed"]


class AiPhotoPlayBackfillStartRequest(BaseModel):
    """管理员批量触发层 2「逗一逗小恐龙」请求。"""

    mode: PhotoPlayBackfillMode = "missing_only"
    play_modes: List[PhotoPlayMode] = Field(
        default_factory=lambda: ["voice", "detective", "encyclopedia", "mini_story"]
    )
    days: Optional[int] = Field(default=None, ge=1, le=3650)
    user_ids: Optional[List[int]] = None
    log_uuid: Optional[str] = Field(default=None, max_length=64)
    template_mode: PhotoPlayBackfillTemplateMode = "random"
    template_id: Optional[int] = None
    skip_comfort: bool = True


class AiPhotoPlayBackfillActionResponse(BaseModel):
    """管理员层 2 看图互动批跑控制响应。"""

    enqueued_count: int = 0
    skipped_cached_count: int = 0
    skipped_active_count: int = 0
    skipped_comfort_count: int = 0
    photo_count: int = 0
    cancelled_count: int = 0
    photo_backfill_paused: bool = False
    message: str


class AiPhotoPlayMetricsDto(BaseModel):
    """脱敏层 2 看图互动全库覆盖进度与按来源拆分的队列指标。"""

    total_photo_count: int = 0
    total_slot_count: int = 0
    cached_slot_count: int = 0
    coverage_rate: float = 0.0
    queue_pending: int = 0
    queue_running: int = 0
    queue_sleeping: int = 0
    child_manual_active: int = 0
    auto_diary_active: int = 0
    admin_backfill_active: int = 0
    admin_backfill_running: int = 0
    photo_backfill_paused: bool = False
