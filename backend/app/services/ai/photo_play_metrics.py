"""
层 2「逗一逗小恐龙」脱敏全库覆盖进度与按来源拆分的活跃队列统计辅助模块。
（从 photo_play_backfill_service.py 拆出，严守单文件 ≤ 500 行。）
"""

import datetime
from typing import List, Optional, Sequence, Tuple

from sqlalchemy import func
from sqlalchemy.orm import Session

from ...models import Attachment, Log, User
from ...models_ai import AiPhotoPlay, AiPhotoPlayTask, AiServiceConfig
from ...schemas.ai_photo import AiPhotoPlayMetricsDto

ALL_PHOTO_PLAY_MODES: tuple[str, ...] = ("voice", "detective", "encyclopedia", "mini_story")
_ACTIVE_STATUSES = ("pending", "running", "sleeping")


def collect_photo_play_metrics(
    main_db: Session,
    ai_db: Session,
    cfg: AiServiceConfig,
    enabled_ids: Sequence[int],
) -> Tuple[AiPhotoPlayMetricsDto, Optional[str], int]:
    """聚合脱敏层 2 全库图×花样覆盖进度及按来源拆分的活跃队列统计。"""
    att_uuids: List[str] = []
    if enabled_ids:
        att_uuids = [
            str(r[0])
            for r in main_db.query(Attachment.uuid)
            .join(Log, Attachment.log_uuid == Log.uuid)
            .join(User, Log.user_id == User.id)
            .filter(
                User.is_admin == False,
                Log.user_id.in_(list(enabled_ids)),
                Log.is_deleted == False,
                Attachment.mime_type.like("image/%"),
            )
            .distinct()
            .all()
            if r[0]
        ]

    total_photo = len(att_uuids)
    total_slots = total_photo * len(ALL_PHOTO_PLAY_MODES)
    cached_slots = 0
    for idx in range(0, len(att_uuids), 400):
        chunk = att_uuids[idx : idx + 400]
        cached_slots += int(
            ai_db.query(func.count(AiPhotoPlay.id))
            .filter(
                AiPhotoPlay.attachment_uuid.in_(chunk),
                AiPhotoPlay.play_mode.in_(ALL_PHOTO_PLAY_MODES),
            )
            .scalar()
            or 0
        )
    coverage_rate = round(min(100.0, (cached_slots / total_slots) * 100.0) if total_slots > 0 else 0.0, 1)

    status_cnt = {"pending": 0, "running": 0, "sleeping": 0}
    source_cnt = {"child_manual": 0, "auto_diary": 0, "admin_backfill": 0}
    admin_running = 0
    for status, source, cnt in (
        ai_db.query(AiPhotoPlayTask.status, AiPhotoPlayTask.source, func.count(AiPhotoPlayTask.id))
        .filter(AiPhotoPlayTask.status.in_(_ACTIVE_STATUSES))
        .group_by(AiPhotoPlayTask.status, AiPhotoPlayTask.source)
        .all()
    ):
        st = str(status or "")
        src = str(source or "child_manual")
        n = int(cnt or 0)
        if st in status_cnt:
            status_cnt[st] += n
        if src in source_cnt:
            source_cnt[src] += n
        else:
            source_cnt["child_manual"] += n
        if src == "admin_backfill" and st == "running":
            admin_running += n

    running_row = (
        ai_db.query(AiPhotoPlayTask.source, AiPhotoPlayTask.started_at)
        .filter(AiPhotoPlayTask.status == "running")
        .order_by(AiPhotoPlayTask.started_at.desc(), AiPhotoPlayTask.id.desc())
        .first()
    )
    run_source: Optional[str] = None
    run_elapsed = 0
    if running_row is not None:
        run_source = f"photo_{str(running_row.source or 'child_manual')}"
        if running_row.started_at:
            run_elapsed = max(0, int((datetime.datetime.now() - running_row.started_at).total_seconds()))

    dto = AiPhotoPlayMetricsDto(
        total_photo_count=total_photo,
        total_slot_count=total_slots,
        cached_slot_count=cached_slots,
        coverage_rate=coverage_rate,
        queue_pending=status_cnt["pending"],
        queue_running=status_cnt["running"],
        queue_sleeping=status_cnt["sleeping"],
        child_manual_active=source_cnt["child_manual"],
        auto_diary_active=source_cnt["auto_diary"],
        admin_backfill_active=source_cnt["admin_backfill"],
        admin_backfill_running=admin_running,
        photo_backfill_paused=bool(getattr(cfg, "photo_backfill_paused", False)),
    )
    return dto, run_source, run_elapsed

