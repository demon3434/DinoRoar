"""
层 2 单图看图互动独立异步队列核心服务（20001+ 号段）：
- 入队幂等防重 + 按账号 DISTINCT log_uuid 限流（默认 5 篇，撞限带解堵摘要）；
- 三级幂等取消（单花样 / 整张图 / 整篇日记）+ running 协程取消 + 写库前二次校验；
- 单步推理执行与 photo_play 通知写入（主机离线/503 转 sleeping 不扣重试，unreadable 不弹打扰通知）。
"""

import datetime
import logging
from typing import Dict, List, Optional

from sqlalchemy.orm import Session

from ...models_ai import AiNotification, AiPhotoPlay, AiPhotoPlayTask, AiServiceConfig
from ...schemas.ai_photo import (
    AiPhotoPlayCancelResponse,
    AiPhotoPlayResponse,
    AiPhotoPlaysListResponse,
    AiPhotoPlayTaskStatusDto,
    PhotoPlayMode,
)
from .config_service import get_companion_name, get_or_init_config, is_user_ai_enabled
from .metrics_recorder import append_failed_template_id, parse_failed_template_ids
from .photo_play_helpers import load_owned_image_attachment, serialize_photo_play
from .photo_play_queue_helpers import (
    PHOTO_PLAY_ACTIVE_STATUSES,
    PHOTO_PLAY_COOLDOWN_MAX_SECONDS,
    PHOTO_PRIO_CHILD_MANUAL,
    build_queued_logs_summary,
    compute_worker_idle_wait_seconds,
    count_user_active_queued_logs,
    get_max_queued_logs_limit,
    has_due_photo_play_task,
    has_due_task_above_priority,
    mark_due_diary_tasks_sleeping,
    mark_due_photo_play_tasks_sleeping,
    recover_interrupted_photo_play_tasks,
    select_next_due_diary_task,
    select_next_due_photo_play_task,
    select_next_worker_candidate,
    serialize_task_status,
)
from .photo_play_service import generate_or_get_photo_play, resolve_photo_play_preference
from .photo_prompts import PLAY_MODE_LABELS

logger = logging.getLogger("DinoRoar.ai_photo_queue")


def enqueue_or_get_photo_play(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    attachment_uuid: str,
    play_mode: PhotoPlayMode,
    force_refresh: bool = False,
    template_mode: str = "default",
    template_id: Optional[int] = None,
) -> AiPhotoPlayResponse:
    """异步看图互动入队入口：缓存命中直接秒返，否则校验配额并高优入队。"""
    from .worker import notify_ai_worker

    att, log = load_owned_image_attachment(main_db, user_id, attachment_uuid)
    cfg = get_or_init_config(ai_db)
    companion_name = get_companion_name(ai_db)
    max_logs = get_max_queued_logs_limit(cfg)
    allow_switch = bool(getattr(cfg, "allow_child_template_switch", True))
    req_mode = template_mode if (allow_switch and template_mode in ("default", "fixed", "random", "follow_default")) else "default"

    existing = (
        ai_db.query(AiPhotoPlay)
        .filter(
            AiPhotoPlay.user_id == user_id,
            AiPhotoPlay.attachment_uuid == attachment_uuid,
            AiPhotoPlay.play_mode == play_mode,
        )
        .first()
    )
    existing_dto = serialize_photo_play(existing) if existing is not None else None
    active_task = (
        ai_db.query(AiPhotoPlayTask)
        .filter(
            AiPhotoPlayTask.user_id == user_id,
            AiPhotoPlayTask.attachment_uuid == attachment_uuid,
            AiPhotoPlayTask.play_mode == play_mode,
            AiPhotoPlayTask.status.in_(PHOTO_PLAY_ACTIVE_STATUSES),
        )
        .order_by(AiPhotoPlayTask.id.desc())
        .first()
    )
    active_logs = count_user_active_queued_logs(ai_db, user_id)

    if active_task is None and existing is not None and not force_refresh and req_mode == "default":
        return AiPhotoPlayResponse(
            ok=True, cached=True, companion_name=existing.companion_name_snapshot or companion_name,
            item=existing_dto, active_queued_log_count=len(active_logs), max_queued_photo_play_logs=max_logs,
        )
    if not cfg.enabled or not is_user_ai_enabled(ai_db, user_id):
        return AiPhotoPlayResponse(
            ok=False, host_unavailable=True, companion_name=companion_name,
            message=f"{companion_name}当前正在休息，暂时不能生成新花样哦",
            item=existing_dto, active_queued_log_count=len(active_logs), max_queued_photo_play_logs=max_logs,
        )
    if not cfg.image_analysis_enabled:
        return AiPhotoPlayResponse(
            ok=False, host_unavailable=True, companion_name=companion_name,
            message=f"{companion_name}的看图小放大镜还没打开呢",
            item=existing_dto, active_queued_log_count=len(active_logs), max_queued_photo_play_logs=max_logs,
        )
    if active_task is not None:
        if getattr(active_task, "source", "child_manual") != "child_manual":
            now = datetime.datetime.now()
            active_task.source = "child_manual"
            active_task.priority = PHOTO_PRIO_CHILD_MANUAL
            if active_task.status != "running":
                active_task.next_run_at = now
                if force_refresh:
                    active_task.force_refresh = True
                if req_mode != "default":
                    eff_mode, eff_tid = resolve_photo_play_preference(
                        ai_db, existing, req_mode, template_id, allow_switch
                    )
                    active_task.requested_template_mode = eff_mode
                    active_task.requested_template_id = eff_tid if eff_mode == "fixed" else None
            ai_db.add(active_task)
            ai_db.commit()
            ai_db.refresh(active_task)
            notify_ai_worker()
            return AiPhotoPlayResponse(
                ok=True, queued=True, task_id=int(active_task.id), task_status=active_task.status,
                companion_name=companion_name,
                message=f"已把「{PLAY_MODE_LABELS.get(play_mode, '看图互动')}」提到最前面加速生成啦！",
                item=existing_dto, active_queued_log_count=len(active_logs | {log.uuid}),
                max_queued_photo_play_logs=max_logs,
            )
        return AiPhotoPlayResponse(
            ok=True, queued=True, task_id=int(active_task.id), task_status=active_task.status,
            companion_name=companion_name,
            message=f"「{PLAY_MODE_LABELS.get(play_mode, '看图互动')}」已经在排队中啦",
            item=existing_dto, active_queued_log_count=len(active_logs), max_queued_photo_play_logs=max_logs,
        )
    if log.uuid not in active_logs and len(active_logs) >= max_logs:
        summary = build_queued_logs_summary(main_db, ai_db, user_id)
        return AiPhotoPlayResponse(
            ok=False, queued=False, quota_exceeded=True, companion_name=companion_name,
            message=f"{companion_name}手里同时排着 {max_logs} 篇日记的照片啦，先停掉 1 篇或等它写完再来吧",
            item=existing_dto, active_queued_log_count=len(active_logs),
            max_queued_photo_play_logs=max_logs, queued_logs=summary,
        )

    eff_mode, eff_tid = resolve_photo_play_preference(ai_db, existing, req_mode, template_id, allow_switch)
    now = datetime.datetime.now()
    task = AiPhotoPlayTask(
        user_id=user_id, log_uuid=log.uuid, attachment_uuid=att.uuid, play_mode=play_mode,
        source="child_manual", priority=PHOTO_PRIO_CHILD_MANUAL,
        force_refresh=bool(force_refresh), requested_template_mode=eff_mode,
        requested_template_id=eff_tid if eff_mode == "fixed" else None,
        status="pending", retry_count=0, max_retries=2, next_run_at=now, created_at=now,
    )
    ai_db.add(task)
    ai_db.commit()
    ai_db.refresh(task)
    notify_ai_worker()
    return AiPhotoPlayResponse(
        ok=True, queued=True, task_id=int(task.id), task_status="pending", companion_name=companion_name,
        message=f"已帮「{PLAY_MODE_LABELS.get(play_mode, '新花样')}」排上队啦，可以继续逛或先关图哦！",
        item=existing_dto, active_queued_log_count=len(active_logs | {log.uuid}), max_queued_photo_play_logs=max_logs,
    )


def list_attachment_photo_plays_with_tasks(
    main_db: Session, ai_db: Session, user_id: int, attachment_uuid: str
) -> AiPhotoPlaysListResponse:
    """只读查询指定照片缓存条目及各花样最新任务状态（策略 B 放行）。"""
    load_owned_image_attachment(main_db, user_id, attachment_uuid)
    cfg = get_or_init_config(ai_db)
    play_rows = (
        ai_db.query(AiPhotoPlay)
        .filter(AiPhotoPlay.user_id == user_id, AiPhotoPlay.attachment_uuid == attachment_uuid)
        .order_by(AiPhotoPlay.id.asc())
        .all()
    )
    play_by_mode = {r.play_mode: r for r in play_rows}
    task_rows = (
        ai_db.query(AiPhotoPlayTask)
        .filter(AiPhotoPlayTask.user_id == user_id, AiPhotoPlayTask.attachment_uuid == attachment_uuid)
        .order_by(AiPhotoPlayTask.id.desc())
        .all()
    )
    unread_nid_by_mode: Dict[str, int] = {}
    for nid, pmode in (
        ai_db.query(AiNotification.id, AiNotification.play_mode)
        .filter(
            AiNotification.user_id == user_id,
            AiNotification.attachment_uuid == attachment_uuid,
            AiNotification.notif_type == "photo_play",
            AiNotification.is_read == False,
        )
        .order_by(AiNotification.id.desc())
        .all()
    ):
        if pmode and str(pmode) not in unread_nid_by_mode:
            unread_nid_by_mode[str(pmode)] = int(nid)

    latest_by_mode: Dict[str, AiPhotoPlayTask] = {}
    for tr in task_rows:
        if tr.play_mode not in latest_by_mode:
            latest_by_mode[tr.play_mode] = tr

    task_dtos: List[AiPhotoPlayTaskStatusDto] = []
    for pmode, tr in latest_by_mode.items():
        if tr.status in PHOTO_PLAY_ACTIVE_STATUSES:
            task_dtos.append(serialize_task_status(tr, unread_nid_by_mode.get(pmode)))
        elif tr.status in ("unreadable", "failed"):
            cached = play_by_mode.get(pmode)
            t_done = tr.finished_at or tr.created_at
            if cached is None or (t_done and cached.updated_at and t_done >= cached.updated_at):
                task_dtos.append(serialize_task_status(tr, None))
        elif tr.status == "completed" and pmode in unread_nid_by_mode:
            task_dtos.append(serialize_task_status(tr, unread_nid_by_mode[pmode]))

    return AiPhotoPlaysListResponse(
        companion_name=get_companion_name(ai_db),
        attachment_uuid=attachment_uuid,
        items=[serialize_photo_play(r) for r in play_rows],
        tasks=task_dtos,
        active_queued_log_count=len(count_user_active_queued_logs(ai_db, user_id)),
        max_queued_photo_play_logs=get_max_queued_logs_limit(cfg),
    )


def _cancel_matching_tasks(ai_db: Session, user_id: int, query_filter, label_msg: str) -> AiPhotoPlayCancelResponse:
    from .worker import cancel_running_photo_play_tasks

    cfg = get_or_init_config(ai_db)
    rows = ai_db.query(AiPhotoPlayTask).filter(
        AiPhotoPlayTask.user_id == user_id,
        AiPhotoPlayTask.status.in_(PHOTO_PLAY_ACTIVE_STATUSES),
        query_filter,
    ).all()
    if not rows:
        return AiPhotoPlayCancelResponse(
            cancelled_count=0,
            active_queued_log_count=len(count_user_active_queued_logs(ai_db, user_id)),
            max_queued_photo_play_logs=get_max_queued_logs_limit(cfg),
            message="当前没有待停止的排队任务",
        )
    now = datetime.datetime.now()
    running_ids: List[int] = []
    for row in rows:
        if row.status == "running":
            running_ids.append(int(row.id))
        row.status, row.result_message, row.finished_at = "cancelled", "已由你主动停止", now
        ai_db.add(row)
    ai_db.commit()
    if running_ids:
        cancel_running_photo_play_tasks(running_ids)
    return AiPhotoPlayCancelResponse(
        cancelled_count=len(rows),
        active_queued_log_count=len(count_user_active_queued_logs(ai_db, user_id)),
        max_queued_photo_play_logs=get_max_queued_logs_limit(cfg),
        message=label_msg.format(count=len(rows)),
    )


def cancel_photo_play_mode_task(
    ai_db: Session, user_id: int, attachment_uuid: str, play_mode: PhotoPlayMode
) -> AiPhotoPlayCancelResponse:
    return _cancel_matching_tasks(
        ai_db, user_id,
        (AiPhotoPlayTask.attachment_uuid == attachment_uuid) & (AiPhotoPlayTask.play_mode == play_mode),
        f"已停止「{PLAY_MODE_LABELS.get(play_mode, '看图互动')}」",
    )


def cancel_attachment_photo_play_tasks(
    ai_db: Session, user_id: int, attachment_uuid: str
) -> AiPhotoPlayCancelResponse:
    return _cancel_matching_tasks(
        ai_db, user_id, AiPhotoPlayTask.attachment_uuid == attachment_uuid,
        "已停止这张照片的 {count} 个排队花样",
    )


def cancel_log_photo_play_tasks(
    ai_db: Session, user_id: int, log_uuid: str
) -> AiPhotoPlayCancelResponse:
    return _cancel_matching_tasks(
        ai_db, user_id, AiPhotoPlayTask.log_uuid == log_uuid,
        "已停止这篇日记的 {count} 个看图排队任务",
    )


async def execute_single_photo_play_task(
    main_db: Session, ai_db: Session, task: AiPhotoPlayTask, cfg: AiServiceConfig
) -> str:
    """执行单条看图互动任务并写回终态/通知；严格遵守取消二次校验防脏写。"""
    def _is_cancelled() -> bool:
        ai_db.refresh(task)
        return task.status == "cancelled"

    task_source = str(getattr(task, "source", None) or "child_manual")
    if task_source in ("auto_diary", "admin_backfill") and not bool(task.force_refresh):
        cached_hit = (
            ai_db.query(AiPhotoPlay.id)
            .filter(
                AiPhotoPlay.user_id == int(task.user_id),
                AiPhotoPlay.attachment_uuid == task.attachment_uuid,
                AiPhotoPlay.play_mode == task.play_mode,
            )
            .first()
        )
        if cached_hit is not None:
            task.status = "completed"
            task.finished_at = datetime.datetime.now()
            task.result_message = "已有缓存自动跳过"
            ai_db.add(task)
            ai_db.commit()
            return "photo_completed"

    failed_ids = parse_failed_template_ids(getattr(task, "failed_template_ids", None))
    picked_tpl_id: List[Optional[int]] = [None]
    outcome_reason: List[str] = [""]
    resp = await generate_or_get_photo_play(
        main_db=main_db, ai_db=ai_db, user_id=int(task.user_id),
        attachment_uuid=task.attachment_uuid, play_mode=task.play_mode,  # type: ignore[arg-type]
        force_refresh=bool(task.force_refresh), template_mode=task.requested_template_mode or "random",
        template_id=task.requested_template_id, bypass_user_lock=True,
        exclude_failed_template_ids=failed_ids, is_cancelled_fn=_is_cancelled,
        on_template_picked=lambda tid: picked_tpl_id.__setitem__(0, tid),
        on_outcome_reason=lambda reason: outcome_reason.__setitem__(0, reason),
        task_id=int(task.id),
        force_requested=(task_source == "admin_backfill"),
        is_interactive=(task_source == "child_manual"),
    )
    finish_now = datetime.datetime.now()
    ai_db.refresh(task)
    if task.status == "cancelled":
        return "photo_cancelled"
    if resp.ok and resp.unreadable:
        if outcome_reason[0] == "model_abstain" and (int(task.retry_count or 0) + 1) < int(task.max_retries or 2):
            task.retry_count = int(task.retry_count or 0) + 1
            task.result_message = "刚才走神没看仔细，正在换个角度重新端详…"
            if picked_tpl_id[0] and (task.requested_template_mode or "random") == "random":
                task.failed_template_ids = append_failed_template_id(task.failed_template_ids, picked_tpl_id[0])
            task.status = "pending"
            task.next_run_at = finish_now + datetime.timedelta(seconds=2)
            ai_db.add(task)
            ai_db.commit()
            return "photo_retried"
        task.status, task.finished_at, task.result_message = "unreadable", finish_now, resp.message
        ai_db.add(task)
        ai_db.commit()
        return "photo_completed"
    if resp.ok and resp.item is not None:
        task.status, task.finished_at, task.result_message = "completed", finish_now, ""
        ai_db.add(task)
        # 仅孩子手动点选任务完成后发通知；自动与管理员批量静默完成零打扰
        if str(getattr(task, "source", None) or "child_manual") == "child_manual":
            cname = resp.companion_name or get_companion_name(ai_db)
            mode_lbl = PLAY_MODE_LABELS.get(task.play_mode, "看图互动")
            ai_db.add(
                AiNotification(
                    user_id=int(task.user_id), log_uuid=task.log_uuid, feedback_id=int(resp.item.id),
                    notif_type="photo_play", attachment_uuid=task.attachment_uuid, play_mode=task.play_mode,
                    title=f"✨ {cname}写好「{mode_lbl}」啦",
                    preview_text=f"「{resp.item.headline}」已经准备就绪，点开照片看看吧～"[:240],
                    is_read=False, is_pushed=False, created_at=finish_now,
                )
            )
        ai_db.commit()
        return "photo_completed"
    if resp.host_unavailable or resp.busy:
        task.status = "sleeping"
        wait_s = 10 if resp.busy else max(15, int(cfg.offline_probe_interval_seconds))
        task.next_run_at = finish_now + datetime.timedelta(seconds=wait_s)
        task.result_message = resp.message
        ai_db.add(task)
        ai_db.commit()
        return "photo_sleeping"
    task.retry_count = int(task.retry_count or 0) + 1
    task.result_message = resp.message
    if picked_tpl_id[0] and (task.requested_template_mode or "random") == "random":
        task.failed_template_ids = append_failed_template_id(task.failed_template_ids, picked_tpl_id[0])
    if task.retry_count < int(task.max_retries or 2):
        task.status = "pending"
        task.next_run_at = finish_now + datetime.timedelta(seconds=10)
        res_code = "photo_retried"
    else:
        task.status, task.finished_at, res_code = "failed", finish_now, "photo_failed"
    ai_db.add(task)
    ai_db.commit()
    return res_code


__all__ = [
    "PHOTO_PLAY_ACTIVE_STATUSES",
    "PHOTO_PLAY_COOLDOWN_MAX_SECONDS",
    "PHOTO_PRIO_CHILD_MANUAL",
    "get_max_queued_logs_limit",
    "recover_interrupted_photo_play_tasks",
    "count_user_active_queued_logs",
    "build_queued_logs_summary",
    "enqueue_or_get_photo_play",
    "list_attachment_photo_plays_with_tasks",
    "cancel_photo_play_mode_task",
    "cancel_attachment_photo_play_tasks",
    "cancel_log_photo_play_tasks",
    "select_next_due_photo_play_task",
    "select_next_due_diary_task",
    "select_next_worker_candidate",
    "has_due_photo_play_task",
    "has_due_task_above_priority",
    "mark_due_diary_tasks_sleeping",
    "mark_due_photo_play_tasks_sleeping",
    "compute_worker_idle_wait_seconds",
    "execute_single_photo_play_task",
]
