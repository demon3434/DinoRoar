"""
管理端历史老日记低优先级静默补跑服务（从 task_queue.py 拆出控制单文件 ≤ 500 行）。
支持 scope：all | recent_days | outdated_index | unanalyzed_photos | all_photos | force_all。
具备跨浏览器全局互斥锁，避免多管理员重复入队。
"""

import datetime
import threading
from typing import Dict, List, Optional, Tuple

from fastapi import HTTPException
from sqlalchemy import func
from sqlalchemy.orm import Session

from ...models import Attachment, Log, User
from ...models_ai import (
    AiDiaryFeedback,
    AiEssayMaterial,
    AiPhotoPlay,
    AiPromptTemplate,
    AiTask,
)
from .config_service import get_enabled_user_ids, get_or_init_config
from .prompt_template_service import RANDOM_MODE_BADGE, format_template_badge

PRIORITY_LOW = 10
ACTIVE_TASK_STATUSES = ("pending", "running", "sleeping")

_ADMIN_BACKFILL_LOCK = threading.Lock()


class AdminBackfillAlreadyRunningError(Exception):
    """已有管理员发起的批量补跑批次尚未结束，拒绝跨浏览器重复入队。"""

    def __init__(self, active_count: int, paused: bool, message: str) -> None:
        super().__init__(message)
        self.active_count = active_count
        self.paused = paused
        self.message = message


def start_admin_backfill(
    main_db: Session,
    ai_db: Session,
    scope: str = "all",
    days: Optional[int] = None,
    user_ids: Optional[List[int]] = None,
    template_mode: Optional[str] = None,
    template_id: Optional[int] = None,
    clear_photo_plays: bool = False,
) -> Dict[str, object]:
    """将白名单内符合条件的历史老日记（含存量带图日记与 force_all 全量重跑）低优先级静默入队。"""
    from .task_queue import _compute_composite_hash_from_rows, compute_log_text_hash

    explicit_mode: Optional[str] = None
    explicit_tpl_id: Optional[int] = None
    if template_mode == "random":
        explicit_mode = "random"
        style_label = RANDOM_MODE_BADGE
    elif template_mode == "fixed":
        tpl = (
            ai_db.query(AiPromptTemplate)
            .filter(AiPromptTemplate.id == int(template_id or 0), AiPromptTemplate.is_enabled == True)
            .first()
        )
        if tpl is None:
            raise HTTPException(status_code=400, detail="所选文学风格模板不存在或已停用")
        explicit_mode = "fixed"
        explicit_tpl_id = int(tpl.id)
        style_label = format_template_badge(tpl) or tpl.name
    else:
        # preserve 或未传：按每篇日记/图片上次分析模板沿用，首次分析则随机抽取
        style_label = "沿用各篇上次风格（首次分析随机）"

    with _ADMIN_BACKFILL_LOCK:
        cfg = get_or_init_config(ai_db)
        active_backfill_cnt = int(
            ai_db.query(func.count(AiTask.id))
            .filter(
                AiTask.source == "admin_backfill",
                AiTask.status.in_(ACTIVE_TASK_STATUSES),
            )
            .scalar()
            or 0
        )
        if active_backfill_cnt > 0:
            is_paused = bool(cfg.backfill_paused)
            if is_paused:
                msg = f"当前已有 {active_backfill_cnt} 篇管理员发起的历史补跑任务处于暂停状态，请先点击「恢复补跑」或「终止批次」后再发起新补跑"
            else:
                msg = f"当前已有 {active_backfill_cnt} 篇管理员发起的历史补跑任务正在运行或排队中，请等待本批完成或先终止后再发起新补跑"
            raise AdminBackfillAlreadyRunningError(
                active_count=active_backfill_cnt,
                paused=is_paused,
                message=msg,
            )

        # 实时写/改日记与手动补跑未清空前，也阻止发起批量补跑避免并发争槽
        active_other_cnt = int(
            ai_db.query(func.count(AiTask.id))
            .filter(
                AiTask.source != "admin_backfill",
                AiTask.status.in_(ACTIVE_TASK_STATUSES),
            )
            .scalar()
            or 0
        )
        if active_other_cnt > 0:
            raise AdminBackfillAlreadyRunningError(
                active_count=active_other_cnt,
                paused=False,
                message=f"当前队列中有 {active_other_cnt} 篇实时日记分析任务正在运行或排队中，请等待完成后再发起批量补跑",
            )

        is_photo_scope = scope in ("unanalyzed_photos", "all_photos")
        if is_photo_scope and not cfg.image_analysis_enabled:
            return {
                "enqueued_count": 0,
                "skipped_count": 0,
                "backfill_paused": bool(cfg.backfill_paused),
                "cleared_photo_plays_count": 0,
                "cancelled_count": 0,
                "message": "请先在「🔌 模型连接」中开启「允许 AI 分析图片附件」开关，再批量分析存量图片",
            }

        enabled_ids = get_enabled_user_ids(ai_db)
        target_ids = [uid for uid in user_ids if uid in enabled_ids] if user_ids else enabled_ids

        if not target_ids:
            return {
                "enqueued_count": 0,
                "skipped_count": 0,
                "backfill_paused": bool(cfg.backfill_paused),
                "cleared_photo_plays_count": 0,
                "cancelled_count": 0,
                "message": "当前没有已启用的孩子账号",
            }

        query = (
            main_db.query(Log)
            .join(User, Log.user_id == User.id)
            .filter(User.is_admin == False, Log.user_id.in_(target_ids), Log.is_deleted == False)
        )
        effective_days = 180 if (scope == "recent_days" and days is None) else days
        if scope in ("recent_days", "unanalyzed_photos", "all_photos", "force_all") and effective_days and int(effective_days) > 0:
            cutoff = datetime.datetime.now() - datetime.timedelta(days=int(effective_days))
            query = query.filter(Log.incident_date >= cutoff)
        # 严格按日记撰写日期（incident_date，而非修改日期 updated_at）从新往旧排队
        logs = query.order_by(
            Log.incident_date.desc(),
            Log.created_at.desc(),
            Log.id.desc(),
        ).all()

        include_imgs = bool(cfg.image_analysis_enabled)
        log_uuids = [log.uuid for log in logs if log.uuid]
        img_by_log_uuid: Dict[str, List[Tuple[str, Optional[str], Optional[str]]]] = {}
        if include_imgs and log_uuids:
            att_rows = (
                main_db.query(Attachment.log_uuid, Attachment.uuid, Attachment.md5, Attachment.title)
                .filter(
                    Attachment.log_uuid.in_(log_uuids),
                    Attachment.mime_type.like("image/%"),
                )
                .order_by(Attachment.uuid.asc())
                .all()
            )
            for row in att_rows:
                img_by_log_uuid.setdefault(row.log_uuid, []).append((row.uuid, row.md5, row.title))

        existing_fb_by_uuid: Dict[str, Tuple[int, Optional[str], Optional[int]]] = {
            r[0]: (int(r[1] or 0), r[2], (int(r[3]) if r[3] is not None else None))
            for r in ai_db.query(
                AiDiaryFeedback.log_uuid,
                AiDiaryFeedback.analyzed_image_count,
                AiDiaryFeedback.content_hash,
                AiDiaryFeedback.template_id,
            ).all()
        }
        enabled_tpl_ids: set[int] = set()
        latest_photo_tpl_by_log: Dict[str, int] = {}
        if explicit_mode is None:
            enabled_tpl_ids = {
                int(r[0])
                for r in ai_db.query(AiPromptTemplate.id)
                .filter(AiPromptTemplate.is_enabled == True)
                .all()
            }
            if enabled_tpl_ids:
                photo_tpl_rows = (
                    ai_db.query(AiPhotoPlay.log_uuid, AiPhotoPlay.template_id)
                    .filter(
                        AiPhotoPlay.user_id.in_(target_ids),
                        AiPhotoPlay.template_id.isnot(None),
                    )
                    .order_by(AiPhotoPlay.updated_at.desc(), AiPhotoPlay.id.desc())
                    .all()
                )
                for p_log_uuid, p_tpl_id in photo_tpl_rows:
                    if p_log_uuid in latest_photo_tpl_by_log:
                        continue
                    tid = int(p_tpl_id)
                    if tid in enabled_tpl_ids:
                        latest_photo_tpl_by_log[p_log_uuid] = tid
        upgraded_mat_uuids = {
            r[0]
            for r in ai_db.query(AiEssayMaterial.log_uuid)
            .filter(AiEssayMaterial.index_version >= 2)
            .all()
        }
        outdated_v1_uuids = {
            r[0]
            for r in ai_db.query(AiEssayMaterial.log_uuid)
            .filter(AiEssayMaterial.index_version < 2)
            .all()
        }
        active_task_uuids = {
            r[0] for r in ai_db.query(AiTask.log_uuid).filter(AiTask.status.in_(ACTIVE_TASK_STATUSES)).all()
        }

        enqueued = 0
        skipped = 0
        new_tasks: List[AiTask] = []
        now = datetime.datetime.now()
        for log in logs:
            if log.uuid in active_task_uuids:
                skipped += 1
                continue

            img_rows = img_by_log_uuid.get(log.uuid, [])
            if is_photo_scope and not img_rows:
                continue

            composite_hash = (
                _compute_composite_hash_from_rows(log, img_rows)
                if include_imgs
                else compute_log_text_hash(log.title, log.content, log.own_thoughts)
            )
            fb_info = existing_fb_by_uuid.get(log.uuid)

            if scope == "outdated_index":
                if fb_info is None or log.uuid in upgraded_mat_uuids:
                    skipped += 1
                    continue
            elif scope == "unanalyzed_photos":
                if fb_info is not None and (fb_info[0] > 0 or fb_info[1] == composite_hash):
                    skipped += 1
                    continue
            elif scope in ("all_photos", "force_all"):
                pass
            elif fb_info is not None and log.uuid not in outdated_v1_uuids:
                skipped += 1
                continue

            if explicit_mode is not None:
                task_tpl_mode: Optional[str] = explicit_mode
                task_tpl_id: Optional[int] = explicit_tpl_id
            else:
                prev_tpl_id = fb_info[2] if fb_info is not None else None
                photo_tpl_id = latest_photo_tpl_by_log.get(log.uuid)
                if prev_tpl_id and prev_tpl_id in enabled_tpl_ids:
                    task_tpl_mode, task_tpl_id = "fixed", prev_tpl_id
                elif photo_tpl_id and photo_tpl_id in enabled_tpl_ids:
                    task_tpl_mode, task_tpl_id = "fixed", photo_tpl_id
                else:
                    task_tpl_mode, task_tpl_id = "random", None

            new_tasks.append(
                AiTask(
                    log_uuid=log.uuid,
                    user_id=log.user_id,
                    priority=PRIORITY_LOW,
                    source="admin_backfill",
                    content_hash=composite_hash,
                    status="pending",
                    requested_template_mode=task_tpl_mode,
                    requested_template_id=task_tpl_id,
                    retry_count=0,
                    max_retries=3,
                    next_run_at=now,
                )
            )
            enqueued += 1

        # 顺序批量写入，确保越新的撰写日期分配越小的自增 id，供 Worker 按 priority DESC, id ASC 消费
        if new_tasks:
            ai_db.add_all(new_tasks)

        # 仅全量重跑或重分析全部带图日记时允许同步清空大图「逗一逗」缓存，防止其他补跑范围误清
        cleared_photo_plays = 0
        if clear_photo_plays and scope in ("force_all", "all_photos") and log_uuids:
            for idx in range(0, len(log_uuids), 400):
                chunk = log_uuids[idx : idx + 400]
                deleted = (
                    ai_db.query(AiPhotoPlay)
                    .filter(
                        AiPhotoPlay.user_id.in_(target_ids),
                        AiPhotoPlay.log_uuid.in_(chunk),
                    )
                    .delete(synchronize_session=False)
                )
                cleared_photo_plays += int(deleted or 0)

        cfg.backfill_paused = False
        ai_db.add(cfg)
        ai_db.commit()
        if scope == "outdated_index":
            msg = f"已静默入队 {enqueued} 篇旧版素材索引日记进行词库升级（跳过已是新版或排队中 {skipped} 篇）"
        elif scope == "unanalyzed_photos":
            msg = f"已静默入队 {enqueued} 篇待分析图片的带图日记（跳过已分析图片、无变动废片或排队中 {skipped} 篇）"
        elif scope == "all_photos":
            msg = f"已静默入队 {enqueued} 篇带图日记进行重新图片分析（跳过排队中 {skipped} 篇）"
        elif scope == "force_all":
            style_hint = f"「{style_label}」" if style_label else "当前默认风格"
            msg = f"已静默入队 {enqueued} 篇日记按{style_hint}全量重新分析（跳过排队中 {skipped} 篇）"
        else:
            msg = f"已静默入队 {enqueued} 篇历史日记（跳过已分析或排队中 {skipped} 篇）"
        if cleared_photo_plays > 0:
            msg = f"{msg}；同时已清空 {cleared_photo_plays} 条大图「逗一逗」缓存（下次点开按新模型实时重生成）"
        return {
            "enqueued_count": enqueued,
            "skipped_count": skipped,
            "backfill_paused": False,
            "cleared_photo_plays_count": cleared_photo_plays,
            "cancelled_count": 0,
            "message": msg,
        }


def pause_admin_backfill(ai_db: Session) -> Dict[str, object]:
    """暂停低优先级历史补跑任务（不影响新日记与孩子手动补跑）。"""
    cfg = get_or_init_config(ai_db)
    cfg.backfill_paused = True
    ai_db.add(cfg)
    ai_db.commit()
    return {
        "enqueued_count": 0,
        "skipped_count": 0,
        "backfill_paused": True,
        "cleared_photo_plays_count": 0,
        "cancelled_count": 0,
        "message": "已暂停历史日记静默补跑",
    }


def resume_admin_backfill(ai_db: Session) -> Dict[str, object]:
    """恢复低优先级历史补跑任务。"""
    cfg = get_or_init_config(ai_db)
    cfg.backfill_paused = False
    ai_db.add(cfg)
    ai_db.commit()
    return {
        "enqueued_count": 0,
        "skipped_count": 0,
        "backfill_paused": False,
        "cleared_photo_plays_count": 0,
        "cancelled_count": 0,
        "message": "已恢复历史日记静默补跑",
    }


def cancel_admin_backfill(ai_db: Session) -> Dict[str, object]:
    """彻底终止所有未完成的管理员批量补跑任务，并立即取消在途协程（绝不影响实时日记）。"""
    from .worker import cancel_running_backfill_tasks

    with _ADMIN_BACKFILL_LOCK:
        active_rows = (
            ai_db.query(AiTask.id, AiTask.status)
            .filter(
                AiTask.source == "admin_backfill",
                AiTask.status.in_(ACTIVE_TASK_STATUSES),
            )
            .all()
        )
        all_ids = [int(r.id) for r in active_rows]
        running_ids = [int(r.id) for r in active_rows if r.status == "running"]
        now = datetime.datetime.now()
        if all_ids:
            ai_db.query(AiTask).filter(AiTask.id.in_(all_ids)).update(
                {
                    AiTask.status: "cancelled",
                    AiTask.finished_at: now,
                    AiTask.last_error: "管理员手动终止批量补跑",
                },
                synchronize_session=False,
            )
        cfg = get_or_init_config(ai_db)
        cfg.backfill_paused = False
        ai_db.add(cfg)
        ai_db.commit()

    if running_ids:
        cancel_running_backfill_tasks(running_ids)
    cnt = len(all_ids)
    msg = (
        f"已终止 {cnt} 篇批量补跑任务（已完成的分析结果予以保留，实时日记不受影响）"
        if cnt > 0
        else "当前没有可终止的批量补跑任务"
    )
    return {
        "enqueued_count": 0,
        "skipped_count": 0,
        "backfill_paused": False,
        "cleared_photo_plays_count": 0,
        "cancelled_count": cnt,
        "message": msg,
    }

