"""
层 2 单图看图互动异步队列辅助查询模块（从 photo_play_queue.py 拆出，严守单文件 ≤ 500 行）。
负责启动自愈、按账号去重计数、撞限日记摘要、调度选择器与睡眠时间计算。
"""

import datetime
from typing import Dict, List, Optional, Set, Tuple

from sqlalchemy import func, or_
from sqlalchemy.orm import Session

from ...models import Log
from ...models_ai import AiPhotoPlayTask, AiRunMetric, AiServiceConfig, AiTask
from ...schemas.ai_photo import AiPhotoPlayQueuedLogSummaryDto, AiPhotoPlayTaskStatusDto
from .config_service import get_enabled_user_ids, get_or_init_config

PHOTO_PLAY_ACTIVE_STATUSES = ("pending", "running", "sleeping")
PHOTO_PLAY_COOLDOWN_MAX_SECONDS = 1
PHOTO_PRIO_CHILD_MANUAL = 200
PHOTO_PRIO_AUTO_DIARY = 60
PHOTO_PRIO_ADMIN_BACKFILL = 5


def get_max_queued_logs_limit(cfg: AiServiceConfig) -> int:
    raw = getattr(cfg, "max_queued_photo_play_logs", 5)
    return max(1, min(50, int(raw if raw is not None else 5)))


def recover_interrupted_photo_play_tasks(ai_db: Session) -> int:
    """容器重启自愈：将遗留 running 态看图互动任务复位为 pending，不扣重试次数。"""
    count = (
        ai_db.query(AiPhotoPlayTask)
        .filter(AiPhotoPlayTask.status == "running")
        .update(
            {
                AiPhotoPlayTask.status: "pending",
                AiPhotoPlayTask.started_at: None,
                AiPhotoPlayTask.next_run_at: None,
                AiPhotoPlayTask.result_message: "服务重启自动恢复排队",
            },
            synchronize_session=False,
        )
    )
    if count > 0:
        ai_db.commit()
    return int(count or 0)


def count_user_active_queued_logs(ai_db: Session, user_id: int) -> Set[str]:
    """返回指定账号当前拥有活跃手动看图排队任务的去重 log_uuid 集合（排除自动/批跑）。"""
    rows = (
        ai_db.query(AiPhotoPlayTask.log_uuid)
        .filter(
            AiPhotoPlayTask.user_id == user_id,
            AiPhotoPlayTask.source == "child_manual",
            AiPhotoPlayTask.status.in_(PHOTO_PLAY_ACTIVE_STATUSES),
        )
        .distinct()
        .all()
    )
    return {str(r[0]) for r in rows if r and r[0]}


def build_queued_logs_summary(
    main_db: Session,
    ai_db: Session,
    user_id: int,
) -> List[AiPhotoPlayQueuedLogSummaryDto]:
    """一次批量查询组装本账号所有手动在队看图日记摘要（零 N+1），供撞限一键解堵。"""
    rows = (
        ai_db.query(
            AiPhotoPlayTask.log_uuid,
            AiPhotoPlayTask.status,
            func.count(AiPhotoPlayTask.id),
        )
        .filter(
            AiPhotoPlayTask.user_id == user_id,
            AiPhotoPlayTask.source == "child_manual",
            AiPhotoPlayTask.status.in_(PHOTO_PLAY_ACTIVE_STATUSES),
        )
        .group_by(AiPhotoPlayTask.log_uuid, AiPhotoPlayTask.status)
        .all()
    )
    if not rows:
        return []

    buckets: Dict[str, Dict[str, int]] = {}
    for log_uuid, status, cnt in rows:
        b = buckets.setdefault(str(log_uuid), {"pending": 0, "running": 0, "sleeping": 0})
        if status in b:
            b[status] += int(cnt or 0)

    log_meta: Dict[str, tuple[str, str]] = {}
    for lu, title, inc_dt in main_db.query(Log.uuid, Log.title, Log.incident_date).filter(
        Log.uuid.in_(list(buckets.keys())), Log.user_id == user_id
    ).all():
        log_meta[str(lu)] = ((title or "").strip()[:18] or "无标题日记", inc_dt.strftime("%Y-%m-%d") if inc_dt else "")

    result = [
        AiPhotoPlayQueuedLogSummaryDto(
            log_uuid=lu,
            log_title=log_meta.get(lu, ("日记", ""))[0],
            incident_date=log_meta.get(lu, ("日记", ""))[1],
            pending_count=b["pending"],
            running_count=b["running"],
            sleeping_count=b["sleeping"],
            total_active_count=b["pending"] + b["running"] + b["sleeping"],
        )
        for lu, b in buckets.items()
    ]
    result.sort(key=lambda x: (-x.running_count, -x.total_active_count, x.log_uuid))
    return result


def serialize_task_status(
    task: AiPhotoPlayTask,
    notif_id: Optional[int] = None,
) -> AiPhotoPlayTaskStatusDto:
    req_mode = "fixed" if (task.requested_template_mode == "fixed" and task.requested_template_id) else "random"
    ts = task.finished_at or task.started_at or task.created_at
    return AiPhotoPlayTaskStatusDto(
        task_id=int(task.id),
        attachment_uuid=task.attachment_uuid,
        play_mode=task.play_mode,  # type: ignore[arg-type]
        status=task.status,
        source=str(getattr(task, "source", None) or "child_manual"),
        requested_template_mode=req_mode,  # type: ignore[arg-type]
        requested_template_id=int(task.requested_template_id) if req_mode == "fixed" else None,
        result_message=str(task.result_message or ""),
        notification_id=notif_id,
        created_at=task.created_at.strftime("%Y-%m-%d %H:%M:%S") if task.created_at else "",
        started_at=task.started_at.strftime("%Y-%m-%d %H:%M:%S") if task.started_at else "",
        updated_at=ts.strftime("%Y-%m-%d %H:%M:%S") if ts else "",
    )


def select_next_due_photo_play_task(
    ai_db: Session,
    now: datetime.datetime,
    cfg: Optional[AiServiceConfig] = None,
) -> Optional[AiPhotoPlayTask]:
    enabled_ids = get_enabled_user_ids(ai_db)
    if not enabled_ids:
        return None
    eff_cfg = cfg if cfg is not None else get_or_init_config(ai_db)
    query = ai_db.query(AiPhotoPlayTask).filter(
        AiPhotoPlayTask.user_id.in_(enabled_ids),
        AiPhotoPlayTask.status.in_(("pending", "sleeping")),
        or_(AiPhotoPlayTask.next_run_at.is_(None), AiPhotoPlayTask.next_run_at <= now),
    )
    if bool(getattr(eff_cfg, "photo_backfill_paused", False)):
        query = query.filter(AiPhotoPlayTask.source != "admin_backfill")
    return query.order_by(AiPhotoPlayTask.priority.desc(), AiPhotoPlayTask.id.asc()).first()


def has_due_photo_play_task(
    ai_db: Session,
    now: datetime.datetime,
    cfg: Optional[AiServiceConfig] = None,
    min_priority: int = 0,
) -> bool:
    task = select_next_due_photo_play_task(ai_db, now, cfg=cfg)
    return task is not None and int(getattr(task, "priority", 200) or 0) >= int(min_priority)


def select_next_due_diary_task(
    ai_db: Session,
    cfg: AiServiceConfig,
    now: datetime.datetime,
) -> Optional[AiTask]:
    """按优先级 DESC、入队时间 ASC 挑选下一条可执行日记任务（仅调度白名单内账号）。"""
    enabled_ids = get_enabled_user_ids(ai_db)
    if not enabled_ids:
        return None
    query = ai_db.query(AiTask).filter(
        AiTask.user_id.in_(enabled_ids),
        AiTask.status.in_(("pending", "sleeping")),
        or_(AiTask.next_run_at.is_(None), AiTask.next_run_at <= now),
    )
    if cfg.backfill_paused:
        query = query.filter(AiTask.source != "admin_backfill")
    return query.order_by(AiTask.priority.desc(), AiTask.id.asc()).first()


def mark_due_diary_tasks_sleeping(
    ai_db: Session,
    cfg: AiServiceConfig,
    now: datetime.datetime,
    reason: str,
) -> int:
    """主机关机或加载中时，将到期日记任务静默置为 sleeping 且绝不递增 retry_count。"""
    enabled_ids = get_enabled_user_ids(ai_db)
    if not enabled_ids:
        return 0
    wake_at = now + datetime.timedelta(seconds=max(15, int(cfg.offline_probe_interval_seconds)))
    query = ai_db.query(AiTask).filter(
        AiTask.user_id.in_(enabled_ids),
        AiTask.status.in_(("pending", "sleeping")),
        or_(AiTask.next_run_at.is_(None), AiTask.next_run_at <= now),
    )
    if cfg.backfill_paused:
        query = query.filter(AiTask.source != "admin_backfill")
    count = query.update(
        {AiTask.status: "sleeping", AiTask.next_run_at: wake_at, AiTask.last_error: reason},
        synchronize_session=False,
    )
    if count > 0:
        ai_db.add(AiRunMetric(task_id=None, user_id=None, task_type="offline_sleep", duration_ms=0, success=False, error_category="offline"))
    ai_db.commit()
    return int(count or 0)


def select_next_worker_candidate(
    ai_db: Session,
    cfg: AiServiceConfig,
    now: datetime.datetime,
) -> Tuple[Optional[AiPhotoPlayTask], Optional[AiTask]]:
    """
    严格五梯队单并发调度裁决：
    T1(200) child_manual 看图 > T2(100) 实时日记 > T3(60) auto_diary 看图
    > T4(10) admin_backfill 日记 > T5(5) admin_backfill 看图。
    """
    p_task = select_next_due_photo_play_task(ai_db, now, cfg=cfg)
    d_task = select_next_due_diary_task(ai_db, cfg, now)
    if p_task is None and d_task is None:
        return None, None
    if p_task is not None and d_task is None:
        return p_task, None
    if p_task is None and d_task is not None:
        return None, d_task
    p_prio = int(getattr(p_task, "priority", PHOTO_PRIO_CHILD_MANUAL) or 0)
    d_prio = int(getattr(d_task, "priority", 100) or 0)
    if p_prio >= d_prio:
        return p_task, None
    return None, d_task


def has_due_task_above_priority(
    ai_db: Session,
    cfg: AiServiceConfig,
    now: datetime.datetime,
    min_priority: int,
) -> bool:
    """冷却打断探测：判断是否存在优先级 >= min_priority 的到期看图或日记任务。"""
    p_task, d_task = select_next_worker_candidate(ai_db, cfg, now)
    if p_task is not None:
        return int(getattr(p_task, "priority", PHOTO_PRIO_CHILD_MANUAL) or 0) >= int(min_priority)
    if d_task is not None:
        return int(getattr(d_task, "priority", 100) or 0) >= int(min_priority)
    return False


def mark_due_photo_play_tasks_sleeping(
    ai_db: Session, cfg: AiServiceConfig, now: datetime.datetime, reason: str
) -> int:
    enabled_ids = get_enabled_user_ids(ai_db)
    if not enabled_ids:
        return 0
    wake_at = now + datetime.timedelta(seconds=max(15, int(cfg.offline_probe_interval_seconds)))
    query = ai_db.query(AiPhotoPlayTask).filter(
        AiPhotoPlayTask.user_id.in_(enabled_ids),
        AiPhotoPlayTask.status.in_(("pending", "sleeping")),
        or_(AiPhotoPlayTask.next_run_at.is_(None), AiPhotoPlayTask.next_run_at <= now),
    )
    if bool(getattr(cfg, "photo_backfill_paused", False)):
        query = query.filter(AiPhotoPlayTask.source != "admin_backfill")
    count = query.update(
        {
            AiPhotoPlayTask.status: "sleeping",
            AiPhotoPlayTask.next_run_at: wake_at,
            AiPhotoPlayTask.result_message: reason,
        },
        synchronize_session=False,
    )
    ai_db.commit()
    return int(count or 0)


def compute_worker_idle_wait_seconds(ai_db: Session) -> float:
    """联合感知看图互动与日记任务的最近到期时间，缩短防抖/重试空睡。"""
    cfg = get_or_init_config(ai_db)
    if not cfg.enabled:
        return 30.0
    enabled_ids = get_enabled_user_ids(ai_db)
    if not enabled_ids:
        return 30.0
    now_dt = datetime.datetime.now()
    candidates: List[datetime.datetime] = []
    pq = ai_db.query(AiPhotoPlayTask.next_run_at).filter(
        AiPhotoPlayTask.user_id.in_(enabled_ids),
        AiPhotoPlayTask.status.in_(("pending", "sleeping")),
        AiPhotoPlayTask.next_run_at.isnot(None),
        AiPhotoPlayTask.next_run_at > now_dt,
    )
    if bool(getattr(cfg, "photo_backfill_paused", False)):
        pq = pq.filter(AiPhotoPlayTask.source != "admin_backfill")
    photo_next = pq.order_by(AiPhotoPlayTask.next_run_at.asc()).first()
    if photo_next and photo_next[0]:
        candidates.append(photo_next[0])

    q = ai_db.query(AiTask.next_run_at).filter(
        AiTask.user_id.in_(enabled_ids),
        AiTask.status.in_(("pending", "sleeping")),
        AiTask.next_run_at.isnot(None),
        AiTask.next_run_at > now_dt,
    )
    if cfg.backfill_paused:
        q = q.filter(AiTask.source != "admin_backfill")
    diary_next = q.order_by(AiTask.next_run_at.asc()).first()
    if diary_next and diary_next[0]:
        candidates.append(diary_next[0])
    if not candidates:
        return 30.0
    return max(2.0, min(30.0, (min(candidates) - now_dt).total_seconds()))

