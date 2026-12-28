"""
层 2「逗一逗小恐龙」自动触发、Admin 批量低优补跑控制与脱敏覆盖指标服务。
职责：
- 写完/改图完成层 1 日记分析后，按配置为该日记全部有效图片静默入队缺失花样（T3 优先级=60）；
- 管理员跨浏览器互斥批量补跑控制（启动/暂停/恢复/终止，T5 优先级=5）；
- 脱敏全库图×花样覆盖进度与分来源队列指标聚合（零 N+1 查询）。
"""

import datetime
import json
import threading
from typing import Any, Dict, List, Optional, Sequence, Set, Tuple

from fastapi import HTTPException
from sqlalchemy import func
from sqlalchemy.orm import Session

from ...models import Attachment, Log, User
from ...models_ai import (
    AiDiaryFeedback,
    AiPhotoPlay,
    AiPhotoPlayTask,
    AiPromptTemplate,
    AiServiceConfig,
)
from .config_service import get_enabled_user_ids, get_or_init_config, is_user_ai_enabled
from .gateway import prepare_vision_image
from .photo_play_metrics import ALL_PHOTO_PLAY_MODES, _ACTIVE_STATUSES, collect_photo_play_metrics
from .photo_prompts import PLAY_MODE_LABELS
from .prompt_template_service import RANDOM_MODE_BADGE, format_template_badge

_VALID_MODE_SET = frozenset(ALL_PHOTO_PLAY_MODES)
_AUTO_TRIGGER_DIARY_SOURCES = frozenset({"new_log", "edited_log", "edited_media"})

PHOTO_PRIO_CHILD_MANUAL = 200
PHOTO_PRIO_AUTO_DIARY = 60
PHOTO_PRIO_ADMIN_BACKFILL = 5

_ADMIN_PHOTO_BACKFILL_LOCK = threading.Lock()


class AdminPhotoPlayBackfillAlreadyRunningError(Exception):
    """已有管理员发起的看图批量补跑批次尚未结束，拒绝跨浏览器重复入队。"""

    def __init__(self, active_count: int, paused: bool, message: str) -> None:
        super().__init__(message)
        self.active_count = active_count
        self.paused = paused
        self.message = message


def parse_auto_photo_play_modes(raw: Any) -> List[str]:
    """解析自动看图花样列表；合法空数组返回 []，解析异常才回退全部 4 花样。"""
    parsed: Any = None
    if isinstance(raw, (list, tuple)):
        parsed = list(raw)
    elif isinstance(raw, str):
        stripped = raw.strip()
        if not stripped:
            return list(ALL_PHOTO_PLAY_MODES)
        try:
            parsed = json.loads(stripped)
        except Exception:
            return list(ALL_PHOTO_PLAY_MODES)
    else:
        return list(ALL_PHOTO_PLAY_MODES)

    if not isinstance(parsed, list):
        return list(ALL_PHOTO_PLAY_MODES)

    result: List[str] = []
    seen: Set[str] = set()
    for item in parsed:
        mode = str(item or "").strip()
        if mode in _VALID_MODE_SET and mode not in seen:
            seen.add(mode)
            result.append(mode)
    return result


def dump_auto_photo_play_modes(modes: Sequence[str]) -> str:
    """将花样列表规范化为保序去重 JSON 字符串。"""
    return json.dumps(parse_auto_photo_play_modes(list(modes)), ensure_ascii=False)


def _fetch_existing_play_templates(
    ai_db: Session,
    att_uuids: Sequence[str],
) -> Dict[Tuple[str, str], Optional[int]]:
    existing: Dict[Tuple[str, str], Optional[int]] = {}
    for idx in range(0, len(att_uuids), 400):
        chunk = list(att_uuids[idx : idx + 400])
        for att_u, pmode, tid in (
            ai_db.query(AiPhotoPlay.attachment_uuid, AiPhotoPlay.play_mode, AiPhotoPlay.template_id)
            .filter(AiPhotoPlay.attachment_uuid.in_(chunk))
            .all()
        ):
            if att_u and pmode:
                existing[(str(att_u), str(pmode))] = int(tid) if tid else None
    return existing


def _fetch_active_task_keys(
    ai_db: Session,
    att_uuids: Sequence[str],
) -> Set[Tuple[str, str]]:
    active_keys: Set[Tuple[str, str]] = set()
    for idx in range(0, len(att_uuids), 400):
        chunk = list(att_uuids[idx : idx + 400])
        for att_u, pmode in (
            ai_db.query(AiPhotoPlayTask.attachment_uuid, AiPhotoPlayTask.play_mode)
            .filter(
                AiPhotoPlayTask.attachment_uuid.in_(chunk),
                AiPhotoPlayTask.status.in_(_ACTIVE_STATUSES),
            )
            .all()
        ):
            if att_u and pmode:
                active_keys.add((str(att_u), str(pmode)))
    return active_keys


def enqueue_auto_photo_plays_for_log(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    log_uuid: str,
    response_mode: str,
    source_task_source: str,
) -> int:
    """写完/改图完成层 1 日记分析后，为该日记全部有效图片静默入队缺失的层 2 花样。"""
    if source_task_source not in _AUTO_TRIGGER_DIARY_SOURCES:
        return 0
    cfg = get_or_init_config(ai_db)
    if not cfg.enabled or not cfg.image_analysis_enabled or not bool(getattr(cfg, "auto_photo_play_on_diary", True)):
        return 0
    if not is_user_ai_enabled(ai_db, user_id):
        return 0
    if bool(getattr(cfg, "auto_photo_play_skip_comfort", True)) and response_mode == "comfort":
        return 0
    modes = parse_auto_photo_play_modes(getattr(cfg, "auto_photo_play_modes_json", None))
    if not modes:
        return 0

    att_rows = (
        main_db.query(Attachment.uuid, Attachment.file_path)
        .filter(
            Attachment.log_uuid == log_uuid,
            Attachment.mime_type.like("image/%"),
        )
        .order_by(Attachment.id.asc())
        .all()
    )
    if not att_rows:
        return 0

    att_uuids = [str(r.uuid) for r in att_rows if r.uuid]
    existing_map = _fetch_existing_play_templates(ai_db, att_uuids)
    active_keys = _fetch_active_task_keys(ai_db, att_uuids)

    now = datetime.datetime.now()
    new_tasks: List[AiPhotoPlayTask] = []
    for att_uuid, file_path in att_rows:
        au = str(att_uuid or "")
        if not au:
            continue
        missing_modes = [
            m for m in modes
            if (au, m) not in existing_map and (au, m) not in active_keys
        ]
        if not missing_modes:
            continue
        # 仅在存在缺项时做一次本地毫秒级废片预检，跳过黑屏/坏图避免无谓占用队列
        encoded = prepare_vision_image(file_path, 768, 80)
        if encoded.clarity_level == "unreadable" or not encoded.data_url:
            continue
        for mode in missing_modes:
            new_tasks.append(
                AiPhotoPlayTask(
                    user_id=user_id,
                    log_uuid=log_uuid,
                    attachment_uuid=au,
                    play_mode=mode,
                    source="auto_diary",
                    priority=PHOTO_PRIO_AUTO_DIARY,
                    force_refresh=False,
                    requested_template_mode="random",
                    requested_template_id=None,
                    status="pending",
                    retry_count=0,
                    max_retries=2,
                    next_run_at=now,
                    created_at=now,
                )
            )
            active_keys.add((au, mode))

    if new_tasks:
        ai_db.add_all(new_tasks)
        ai_db.commit()
    return len(new_tasks)


def _resolve_backfill_style(
    ai_db: Session,
    template_mode: str,
    template_id: Optional[int],
) -> Tuple[str, Optional[int], str, Set[int]]:
    enabled_rows = (
        ai_db.query(AiPromptTemplate)
        .filter(AiPromptTemplate.is_enabled == True)
        .all()
    )
    enabled_ids = {int(t.id) for t in enabled_rows}
    if template_mode == "fixed":
        tpl = next((t for t in enabled_rows if int(t.id) == int(template_id or 0)), None)
        if tpl is None:
            raise HTTPException(status_code=400, detail="所选文学风格模板不存在或已停用")
        return "fixed", int(tpl.id), format_template_badge(tpl) or tpl.name, enabled_ids
    if template_mode == "preserve":
        return "preserve", None, "沿用各图上次风格（未生成则随机）", enabled_ids
    return "random", None, RANDOM_MODE_BADGE, enabled_ids


def start_admin_photo_play_backfill(
    main_db: Session,
    ai_db: Session,
    mode: str = "missing_only",
    play_modes: Optional[Sequence[str]] = None,
    days: Optional[int] = None,
    user_ids: Optional[List[int]] = None,
    log_uuid: Optional[str] = None,
    template_mode: str = "random",
    template_id: Optional[int] = None,
    skip_comfort: bool = True,
) -> Dict[str, object]:
    """按日记撰写日期从新往旧，批量低优静默入队层 2「逗一逗小恐龙」任务（跨浏览器互斥）。"""
    req_modes = parse_auto_photo_play_modes(list(play_modes) if play_modes is not None else list(ALL_PHOTO_PLAY_MODES))
    if not req_modes:
        raise HTTPException(status_code=400, detail="请至少勾选一种看图互动花样")
    if mode not in ("missing_only", "force_all"):
        raise HTTPException(status_code=400, detail="无效的补跑模式")

    eff_tpl_mode, eff_tpl_id, style_label, enabled_tpl_ids = _resolve_backfill_style(
        ai_db, template_mode, template_id
    )

    with _ADMIN_PHOTO_BACKFILL_LOCK:
        cfg = get_or_init_config(ai_db)
        active_cnt = int(
            ai_db.query(func.count(AiPhotoPlayTask.id))
            .filter(
                AiPhotoPlayTask.source == "admin_backfill",
                AiPhotoPlayTask.status.in_(_ACTIVE_STATUSES),
            )
            .scalar()
            or 0
        )
        if active_cnt > 0:
            is_paused = bool(getattr(cfg, "photo_backfill_paused", False))
            msg = (
                f"当前已有 {active_cnt} 条管理员看图补跑任务处于暂停状态，请先「恢复补跑」或「终止批次」后再发起"
                if is_paused
                else f"当前已有 {active_cnt} 条管理员看图补跑任务正在运行或排队中，请等待完成或先终止后再发起"
            )
            raise AdminPhotoPlayBackfillAlreadyRunningError(active_cnt, is_paused, msg)

        if not cfg.image_analysis_enabled:
            return {
                "enqueued_count": 0, "skipped_cached_count": 0, "skipped_active_count": 0,
                "skipped_comfort_count": 0, "photo_count": 0, "cancelled_count": 0,
                "photo_backfill_paused": bool(getattr(cfg, "photo_backfill_paused", False)),
                "message": "请先开启「允许 AI 分析图片附件」开关，再批量触发看图互动",
            }

        enabled_ids = get_enabled_user_ids(ai_db)
        target_ids = [uid for uid in user_ids if uid in enabled_ids] if user_ids else enabled_ids
        if not target_ids:
            return {
                "enqueued_count": 0, "skipped_cached_count": 0, "skipped_active_count": 0,
                "skipped_comfort_count": 0, "photo_count": 0, "cancelled_count": 0,
                "photo_backfill_paused": bool(getattr(cfg, "photo_backfill_paused", False)),
                "message": "当前没有已启用的孩子账号",
            }

        query = (
            main_db.query(Log.uuid, Log.user_id)
            .join(User, Log.user_id == User.id)
            .filter(User.is_admin == False, Log.user_id.in_(target_ids), Log.is_deleted == False)
        )
        clean_log_uuid = (log_uuid or "").strip()
        if clean_log_uuid:
            query = query.filter(Log.uuid == clean_log_uuid)
        elif days and int(days) > 0:
            cutoff = datetime.datetime.now() - datetime.timedelta(days=int(days))
            query = query.filter(Log.incident_date >= cutoff)
        logs = query.order_by(Log.incident_date.desc(), Log.created_at.desc(), Log.id.desc()).all()
        if not logs:
            return {
                "enqueued_count": 0, "skipped_cached_count": 0, "skipped_active_count": 0,
                "skipped_comfort_count": 0, "photo_count": 0, "cancelled_count": 0,
                "photo_backfill_paused": bool(getattr(cfg, "photo_backfill_paused", False)),
                "message": "筛选范围内没有匹配的日记",
            }

        log_uuids = [str(r.uuid) for r in logs if r.uuid]
        comfort_uuids: Set[str] = set()
        if skip_comfort:
            for idx in range(0, len(log_uuids), 400):
                chunk = log_uuids[idx : idx + 400]
                for row in (
                    ai_db.query(AiDiaryFeedback.log_uuid)
                    .filter(AiDiaryFeedback.log_uuid.in_(chunk), AiDiaryFeedback.response_mode == "comfort")
                    .all()
                ):
                    if row[0]:
                        comfort_uuids.add(str(row[0]))

        atts_by_log: Dict[str, List[str]] = {}
        all_att_uuids: List[str] = []
        for idx in range(0, len(log_uuids), 400):
            chunk = log_uuids[idx : idx + 400]
            for lu, au in (
                main_db.query(Attachment.log_uuid, Attachment.uuid)
                .filter(Attachment.log_uuid.in_(chunk), Attachment.mime_type.like("image/%"))
                .order_by(Attachment.id.asc())
                .all()
            ):
                if lu and au:
                    atts_by_log.setdefault(str(lu), []).append(str(au))
                    all_att_uuids.append(str(au))

        existing_map = _fetch_existing_play_templates(ai_db, all_att_uuids)
        active_keys = _fetch_active_task_keys(ai_db, all_att_uuids)

        now = datetime.datetime.now()
        new_tasks: List[AiPhotoPlayTask] = []
        skipped_cached = skipped_active = skipped_comfort = photo_count = 0
        for lu_raw, uid in logs:
            lu = str(lu_raw or "")
            att_list = atts_by_log.get(lu)
            if not att_list:
                continue
            if skip_comfort and lu in comfort_uuids:
                skipped_comfort += 1
                continue
            for au in att_list:
                photo_count += 1
                for pm in req_modes:
                    if (au, pm) in active_keys:
                        skipped_active += 1
                        continue
                    has_cached = (au, pm) in existing_map
                    if mode == "missing_only" and has_cached:
                        skipped_cached += 1
                        continue
                    if eff_tpl_mode == "fixed":
                        t_mode, t_id = "fixed", eff_tpl_id
                    elif eff_tpl_mode == "preserve":
                        prev_tid = existing_map.get((au, pm))
                        t_mode, t_id = ("fixed", prev_tid) if (prev_tid and prev_tid in enabled_tpl_ids) else ("random", None)
                    else:
                        t_mode, t_id = "random", None
                    new_tasks.append(
                        AiPhotoPlayTask(
                            user_id=int(uid),
                            log_uuid=lu,
                            attachment_uuid=au,
                            play_mode=pm,
                            source="admin_backfill",
                            priority=PHOTO_PRIO_ADMIN_BACKFILL,
                            force_refresh=(mode == "force_all"),
                            requested_template_mode=t_mode,
                            requested_template_id=t_id,
                            status="pending",
                            retry_count=0,
                            max_retries=2,
                            next_run_at=now,
                            created_at=now,
                        )
                    )
                    active_keys.add((au, pm))

        if new_tasks:
            ai_db.add_all(new_tasks)
        cfg.photo_backfill_paused = False
        ai_db.add(cfg)
        ai_db.commit()

    mode_names = "、".join(PLAY_MODE_LABELS.get(m, m) for m in req_modes)
    msg = (
        f"已低优静默入队 {len(new_tasks)} 条看图互动任务（覆盖 {photo_count} 张图 · 花样：{mode_names} · 风格：{style_label}；"
        f"跳过已有 {skipped_cached} 条、排队中 {skipped_active} 条、暖心日记 {skipped_comfort} 篇）"
    )
    return {
        "enqueued_count": len(new_tasks),
        "skipped_cached_count": skipped_cached,
        "skipped_active_count": skipped_active,
        "skipped_comfort_count": skipped_comfort,
        "photo_count": photo_count,
        "cancelled_count": 0,
        "photo_backfill_paused": False,
        "message": msg,
    }


def pause_admin_photo_play_backfill(ai_db: Session) -> Dict[str, object]:
    """暂停管理员批量看图互动补跑（不影响孩子手动点选与自动触发）。"""
    cfg = get_or_init_config(ai_db)
    cfg.photo_backfill_paused = True
    ai_db.add(cfg)
    ai_db.commit()
    return {
        "photo_backfill_paused": True,
        "message": "已暂停管理员批量看图互动补跑",
    }


def resume_admin_photo_play_backfill(ai_db: Session) -> Dict[str, object]:
    """恢复管理员批量看图互动补跑。"""
    cfg = get_or_init_config(ai_db)
    cfg.photo_backfill_paused = False
    ai_db.add(cfg)
    ai_db.commit()
    return {
        "photo_backfill_paused": False,
        "message": "已恢复管理员批量看图互动补跑",
    }


def cancel_admin_photo_play_backfill(ai_db: Session) -> Dict[str, object]:
    """彻底终止所有未完成的管理员批量看图补跑，绝不影响孩子手动或自动看图任务。"""
    from .worker import cancel_running_photo_play_tasks

    with _ADMIN_PHOTO_BACKFILL_LOCK:
        active_rows = (
            ai_db.query(AiPhotoPlayTask.id, AiPhotoPlayTask.status)
            .filter(
                AiPhotoPlayTask.source == "admin_backfill",
                AiPhotoPlayTask.status.in_(_ACTIVE_STATUSES),
            )
            .all()
        )
        all_ids = [int(r.id) for r in active_rows]
        running_ids = [int(r.id) for r in active_rows if r.status == "running"]
        now = datetime.datetime.now()
        if all_ids:
            ai_db.query(AiPhotoPlayTask).filter(AiPhotoPlayTask.id.in_(all_ids)).update(
                {
                    AiPhotoPlayTask.status: "cancelled",
                    AiPhotoPlayTask.finished_at: now,
                    AiPhotoPlayTask.result_message: "管理员手动终止看图补跑",
                },
                synchronize_session=False,
            )
        cfg = get_or_init_config(ai_db)
        cfg.photo_backfill_paused = False
        ai_db.add(cfg)
        ai_db.commit()

    if running_ids:
        cancel_running_photo_play_tasks(running_ids, admin_backfill_only=True)
    cnt = len(all_ids)
    msg = (
        f"已终止 {cnt} 条批量看图互动任务（已完成文案保留，孩子手动点选与自动触发不受影响）"
        if cnt > 0
        else "当前没有可终止的批量看图互动任务"
    )
    return {
        "cancelled_count": cnt,
        "photo_backfill_paused": False,
        "message": msg,
    }


__all__ = [
    "ALL_PHOTO_PLAY_MODES",
    "PHOTO_PRIO_CHILD_MANUAL",
    "PHOTO_PRIO_AUTO_DIARY",
    "PHOTO_PRIO_ADMIN_BACKFILL",
    "AdminPhotoPlayBackfillAlreadyRunningError",
    "parse_auto_photo_play_modes",
    "dump_auto_photo_play_modes",
    "enqueue_auto_photo_plays_for_log",
    "start_admin_photo_play_backfill",
    "pause_admin_photo_play_backfill",
    "resume_admin_photo_play_backfill",
    "cancel_admin_photo_play_backfill",
    "collect_photo_play_metrics",
]

