"""
写作伙伴（AI 专属库）分域核心服务包。
"""

from .config_service import (
    STYLE_PRESETS,
    get_or_init_config,
    is_user_ai_enabled,
    mask_api_key,
    resolve_user_style_level,
)
from .task_queue import (
    cleanup_deleted_logs_ai_data,
    compute_log_text_hash,
    enqueue_diary_task,
)
from .worker import ai_worker, notify_ai_worker

__all__ = [
    "STYLE_PRESETS",
    "get_or_init_config",
    "is_user_ai_enabled",
    "mask_api_key",
    "resolve_user_style_level",
    "cleanup_deleted_logs_ai_data",
    "compute_log_text_hash",
    "enqueue_diary_task",
    "ai_worker",
    "notify_ai_worker",
]

