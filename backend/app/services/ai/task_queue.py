"""
持久化异步任务队列管理服务。
负责：
1. 动态内容指纹计算（关闭图片分析仅算纯文字，开启后并入全部未删除 image/* 的有序 (uuid, md5, title)）；
2. 30 秒滑动防抖合并、running 期间挂接力任务（配合 analyzer 写库前 CAS 校验实现 superseded 丢弃）；
3. 单篇手动补跑（支持携带风格模式/模板并同步持久化孩子记忆）与跨库删日记同步清理（含 ai_photo_plays）。
批量历史补跑已拆分至 backfill_service.py（此处向后兼容 re-export）。
"""

import datetime
import hashlib
import logging
from typing import Iterable, List, Optional, Tuple

from sqlalchemy.orm import Session

from ...ai_database import delete_material_fts
from ...models import Attachment, Log
from ...models_ai import (
    AiDiaryFeedback,
    AiEssayMaterial,
    AiGoldenPhrase,
    AiNotification,
    AiPhotoPlay,
    AiPhotoPlayTask,
    AiTask,
)
from ..energy_boost.calculator import strip_sticker_tags
from .backfill_service import (
    ACTIVE_TASK_STATUSES,
    PRIORITY_LOW,
    AdminBackfillAlreadyRunningError,
    cancel_admin_backfill,
    pause_admin_backfill,
    resume_admin_backfill,
    start_admin_backfill,
)
from .config_service import get_companion_name, get_or_init_config, is_user_ai_enabled
from .prompt_template_service import save_child_style_memory

logger = logging.getLogger("DinoRoar.ai_queue")

PRIORITY_HIGH = 100
IMAGE_DEBOUNCE_SECONDS = 30
QUEUED_TASK_STATUSES = ("pending", "sleeping")


def compute_log_text_hash(
    title: Optional[str],
    content: Optional[str],
    own_thoughts: Optional[str],
) -> str:
    """计算日记纯文字核心内容的 SHA-256 指纹（先剥离 [sticker:...] 占位标记）。"""
    norm_title = (title or "").strip()
    norm_content = strip_sticker_tags(content)
    norm_thoughts = (own_thoughts or "").strip()
    raw = f"{norm_title}\n---\n{norm_content}\n---\n{norm_thoughts}"
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def _compute_composite_hash_from_rows(
    log: Log,
    img_rows: List[Tuple[str, Optional[str], Optional[str]]],
) -> str:
    """根据已预查的有序图片附件元数据计算综合指纹（供单篇与批量补跑复用，杜绝 N+1）。"""
    text_hash = compute_log_text_hash(log.title, log.content, log.own_thoughts)
    img_parts = [f"{uuid_val}:{md5_val or ''}:{(title_val or '').strip()}" for uuid_val, md5_val, title_val in img_rows]
    combined = f"{text_hash}\n===IMG===\n" + "\n".join(img_parts)
    return hashlib.sha256(combined.encode("utf-8")).hexdigest()


def compute_log_composite_hash(
    main_db: Session,
    log: Log,
    include_images: bool,
) -> str:
    """计算动态综合内容指纹（开启图片分析时并入全部未删除 image/* 附件）。"""
    if not include_images:
        return compute_log_text_hash(log.title, log.content, log.own_thoughts)

    img_rows = (
        main_db.query(Attachment.uuid, Attachment.md5, Attachment.title)
        .filter(
            Attachment.log_uuid == log.uuid,
            Attachment.mime_type.like("image/%"),
        )
        .order_by(Attachment.uuid.asc())
        .all()
    )
    return _compute_composite_hash_from_rows(log, [(r.uuid, r.md5, r.title) for r in img_rows])


def enqueue_diary_task(
    ai_db: Session,
    user_id: int,
    log_uuid: str,
    content_hash: str,
    source: str = "new_log",
    priority: int = PRIORITY_HIGH,
    force: bool = False,
    debounce_seconds: int = 0,
    requested_template_mode: Optional[str] = None,
    requested_template_id: Optional[int] = None,
) -> Optional[AiTask]:
    """将单篇日记幂等加入持久化任务队列，支持显式指定本次文学风格模式。"""
    if not force and not is_user_ai_enabled(ai_db, user_id):
        return None

    req_mode = requested_template_mode if requested_template_mode in ("fixed", "random", "follow_default") else None
    req_tpl_id = int(requested_template_id) if (req_mode == "fixed" and requested_template_id) else None

    now = datetime.datetime.now()
    due_at = now + datetime.timedelta(seconds=max(0, int(debounce_seconds)))

    queued_task = (
        ai_db.query(AiTask)
        .filter(AiTask.log_uuid == log_uuid, AiTask.status.in_(QUEUED_TASK_STATUSES))
        .order_by(AiTask.id.desc())
        .first()
    )
    if queued_task is not None:
        changed = False
        if priority > queued_task.priority:
            queued_task.priority = priority
            queued_task.source = source
            changed = True
        elif source == "edited_media" and queued_task.source not in ("new_log", "edited_log", "child_manual_rerun"):
            queued_task.source = source
            changed = True
        if content_hash and queued_task.content_hash != content_hash:
            queued_task.content_hash = content_hash
            changed = True
        if req_mode is not None:
            queued_task.requested_template_mode = req_mode
            queued_task.requested_template_id = req_tpl_id
            changed = True
        if debounce_seconds > 0:
            queued_task.next_run_at = due_at
            queued_task.status = "pending"
            changed = True
        if changed:
            ai_db.add(queued_task)
            ai_db.commit()
            ai_db.refresh(queued_task)
        return queued_task

    running_task = (
        ai_db.query(AiTask)
        .filter(AiTask.log_uuid == log_uuid, AiTask.status == "running")
        .order_by(AiTask.id.desc())
        .first()
    )
    if running_task is not None:
        if not force and running_task.content_hash == content_hash:
            return running_task
        relay = AiTask(
            log_uuid=log_uuid,
            user_id=user_id,
            priority=max(priority, PRIORITY_HIGH),
            source=source,
            content_hash=content_hash,
            status="pending",
            requested_template_mode=req_mode,
            requested_template_id=req_tpl_id,
            retry_count=0,
            max_retries=3,
            next_run_at=due_at,
        )
        ai_db.add(relay)
        ai_db.commit()
        ai_db.refresh(relay)
        return relay

    if not force:
        existing_fb = (
            ai_db.query(AiDiaryFeedback)
            .filter(AiDiaryFeedback.log_uuid == log_uuid)
            .first()
        )
        if existing_fb and existing_fb.content_hash == content_hash:
            return None

    task = AiTask(
        log_uuid=log_uuid,
        user_id=user_id,
        priority=priority,
        source=source,
        content_hash=content_hash,
        status="pending",
        requested_template_mode=req_mode,
        requested_template_id=req_tpl_id,
        retry_count=0,
        max_retries=3,
        next_run_at=due_at,
    )
    ai_db.add(task)
    ai_db.commit()
    ai_db.refresh(task)
    return task


def enqueue_media_change_task(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    log_uuid: Optional[str],
    debounce_seconds: int = IMAGE_DEBOUNCE_SECONDS,
) -> Optional[AiTask]:
    """图片附件增、删、换图或备注变动时，按全图片综合指纹触发 30 秒滑动防抖重跑。"""
    if not log_uuid:
        return None
    cfg = get_or_init_config(ai_db)
    if not cfg.enabled or not cfg.image_analysis_enabled:
        return None
    if not is_user_ai_enabled(ai_db, user_id):
        return None

    log = (
        main_db.query(Log)
        .filter(Log.uuid == log_uuid, Log.user_id == user_id, Log.is_deleted == False)
        .first()
    )
    if log is None:
        return None

    composite_hash = compute_log_composite_hash(main_db, log, include_images=True)
    return enqueue_diary_task(
        ai_db=ai_db,
        user_id=user_id,
        log_uuid=log_uuid,
        content_hash=composite_hash,
        source="edited_media",
        priority=PRIORITY_HIGH,
        force=False,
        debounce_seconds=debounce_seconds,
    )


def enqueue_manual_rerun(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    log_uuid: str,
    template_mode: str = "default",
    template_id: Optional[int] = None,
) -> Tuple[bool, Optional[int], str, str]:
    """孩子端单篇手动触发补跑/重新分析（高优先级入队，入队成功时持久化更新孩子风格记忆）。"""
    companion_name = get_companion_name(ai_db)
    if not is_user_ai_enabled(ai_db, user_id):
        return False, None, "disabled", f"{companion_name}目前正在休息，暂时无法发起分析哦"

    log = (
        main_db.query(Log)
        .filter(Log.uuid == log_uuid, Log.user_id == user_id, Log.is_deleted == False)
        .first()
    )
    if not log:
        return False, None, "not_found", "没有找到这篇日记"

    in_flight = (
        ai_db.query(AiTask)
        .filter(AiTask.log_uuid == log_uuid, AiTask.status.in_(ACTIVE_TASK_STATUSES))
        .order_by(AiTask.id.desc())
        .first()
    )
    if in_flight:
        if in_flight.priority < PRIORITY_HIGH:
            in_flight.priority = PRIORITY_HIGH
            in_flight.source = "child_manual_rerun"
            in_flight.next_run_at = datetime.datetime.now()
            ai_db.add(in_flight)
            ai_db.commit()
        return False, in_flight.id, in_flight.status, f"{companion_name}已经在排队认真读这篇日记啦，请稍等一会儿"

    cfg = get_or_init_config(ai_db)
    allow_switch = bool(getattr(cfg, "allow_child_template_switch", True))
    eff_req_mode = template_mode if (allow_switch and template_mode in ("fixed", "random", "follow_default")) else None
    eff_req_tpl_id = int(template_id) if (eff_req_mode == "fixed" and template_id) else None

    content_hash = compute_log_composite_hash(main_db, log, include_images=bool(cfg.image_analysis_enabled))
    task = enqueue_diary_task(
        ai_db=ai_db,
        user_id=user_id,
        log_uuid=log.uuid,
        content_hash=content_hash,
        source="child_manual_rerun",
        priority=PRIORITY_HIGH,
        force=True,
        debounce_seconds=0,
        requested_template_mode=eff_req_mode,
        requested_template_id=eff_req_tpl_id,
    )
    # 仅在入队成功后且开关开启时持久化孩子选择（随机/指定/恢复默认）
    if task is not None and eff_req_mode is not None:
        save_child_style_memory(ai_db, user_id, eff_req_mode, eff_req_tpl_id)
    return True, (task.id if task else None), "pending", f"已经叫{companion_name}排在前面读这篇日记啦！"


def cleanup_deleted_logs_ai_data(ai_db: Session, log_uuids: Iterable[str]) -> int:
    """日记删除时跨库同步清理 AI 专属库中对应的全部衍生记录（含 ai_photo_plays）与 FTS5 索引。"""
    uuids = list({u for u in log_uuids if u})
    if not uuids:
        return 0
    total = 0
    total += ai_db.query(AiTask).filter(AiTask.log_uuid.in_(uuids)).delete(synchronize_session=False)
    total += ai_db.query(AiDiaryFeedback).filter(AiDiaryFeedback.log_uuid.in_(uuids)).delete(synchronize_session=False)
    total += ai_db.query(AiEssayMaterial).filter(AiEssayMaterial.log_uuid.in_(uuids)).delete(synchronize_session=False)
    total += ai_db.query(AiGoldenPhrase).filter(AiGoldenPhrase.log_uuid.in_(uuids)).delete(synchronize_session=False)
    total += ai_db.query(AiNotification).filter(AiNotification.log_uuid.in_(uuids)).delete(synchronize_session=False)
    total += ai_db.query(AiPhotoPlay).filter(AiPhotoPlay.log_uuid.in_(uuids)).delete(synchronize_session=False)
    total += ai_db.query(AiPhotoPlayTask).filter(AiPhotoPlayTask.log_uuid.in_(uuids)).delete(synchronize_session=False)
    delete_material_fts(ai_db, uuids)
    ai_db.commit()
    return total


__all__ = [
    "PRIORITY_HIGH",
    "PRIORITY_LOW",
    "IMAGE_DEBOUNCE_SECONDS",
    "ACTIVE_TASK_STATUSES",
    "QUEUED_TASK_STATUSES",
    "AdminBackfillAlreadyRunningError",
    "compute_log_text_hash",
    "_compute_composite_hash_from_rows",
    "compute_log_composite_hash",
    "enqueue_diary_task",
    "enqueue_media_change_task",
    "enqueue_manual_rerun",
    "start_admin_backfill",
    "pause_admin_backfill",
    "resume_admin_backfill",
    "cancel_admin_backfill",
    "cleanup_deleted_logs_ai_data",
]
