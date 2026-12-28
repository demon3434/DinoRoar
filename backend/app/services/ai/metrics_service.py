"""
纯脱敏 AI 运维简易看板聚合服务。
严禁查询或返回任何日记正文、标题、own_thoughts、伙伴建议文案或好词好句内容。
"""

import datetime
import math
from typing import Dict, List

from sqlalchemy import func
from sqlalchemy.orm import Session

from ...models import Attachment, Log, User
from ...models_ai import AiDiaryFeedback, AiEssayMaterial, AiRunMetric, AiTask
from ...schemas.ai import (
    AiMetricsDashboardResponse,
    AiRecentDurationPointDto,
    AiTemplateHealth7dItemDto,
)
from .config_service import get_enabled_user_ids, get_or_init_config
from .gateway import probe_health
from .photo_play_backfill_service import collect_photo_play_metrics


def _percentile_95(values: List[int]) -> int:
    if not values:
        return 0
    sorted_vals = sorted(values)
    idx = min(len(sorted_vals) - 1, max(0, math.ceil(0.95 * len(sorted_vals)) - 1))
    return int(sorted_vals[idx])


def _collect_unresolved_failed_stats(ai_db: Session) -> tuple[int, Dict[str, int], int]:
    """
    仅统计每篇日记最新一条任务仍处于 failed 状态的“真正未解决异常”。
    自动重试成功或后续重跑/补跑已覆盖成功的旧 failed 记录不再计入，同时保留底层流水供排障。
    """
    latest_task_subq = (
        ai_db.query(
            AiTask.log_uuid.label("log_uuid"),
            func.max(AiTask.id).label("max_id"),
        )
        .group_by(AiTask.log_uuid)
        .subquery()
    )
    unresolved_failed_tasks = (
        ai_db.query(AiTask.id)
        .join(latest_task_subq, AiTask.id == latest_task_subq.c.max_id)
        .filter(AiTask.status == "failed")
        .all()
    )
    failed_task_ids = [int(row.id) for row in unresolved_failed_tasks]
    if not failed_task_ids:
        return 0, {}, 0

    latest_metric_subq = (
        ai_db.query(
            AiRunMetric.task_id.label("task_id"),
            func.max(AiRunMetric.id).label("max_id"),
        )
        .filter(AiRunMetric.task_id.in_(failed_task_ids))
        .group_by(AiRunMetric.task_id)
        .subquery()
    )
    latest_metrics = (
        ai_db.query(
            AiRunMetric.task_id,
            AiRunMetric.error_category,
            AiRunMetric.is_truncated,
        )
        .join(latest_metric_subq, AiRunMetric.id == latest_metric_subq.c.max_id)
        .all()
    )
    metric_by_task = {int(row.task_id): row for row in latest_metrics}

    error_counts: Dict[str, int] = {}
    truncated_alert_count = 0
    for task_id in failed_task_ids:
        metric = metric_by_task.get(task_id)
        err_cat = (metric.error_category if metric and metric.error_category else None) or "unknown_error"
        error_counts[err_cat] = error_counts.get(err_cat, 0) + 1
        if (metric and bool(metric.is_truncated)) or err_cat in ("truncated", "truncated_json"):
            truncated_alert_count += 1

    return len(failed_task_ids), error_counts, truncated_alert_count


def _build_retry_wave_stats(ai_db: Session, now: datetime.datetime) -> tuple[int, int, int]:
    """统计近 1h 截断/超时次数与近 24h 异常重试总计（含自动重试已恢复记录）。"""
    dt_1h = now - datetime.timedelta(hours=1)
    dt_24h = now - datetime.timedelta(hours=24)
    rows = (
        ai_db.query(AiRunMetric.is_truncated, AiRunMetric.error_category, AiRunMetric.created_at)
        .filter(
            AiRunMetric.task_type.in_(("diary_analysis", "material_search", "photo_play")),
            AiRunMetric.created_at >= dt_24h,
        )
        .all()
    )
    trunc_1h = 0
    timeout_1h = 0
    retry_24h = 0
    for is_trunc, err_cat, created_at in rows:
        cat = str(err_cat or "")
        is_trunc_hit = bool(is_trunc) or cat in ("truncated", "truncated_json")
        is_timeout_hit = cat == "timeout"
        if not (is_trunc_hit or is_timeout_hit):
            continue
        retry_24h += 1
        if created_at and created_at >= dt_1h:
            if is_trunc_hit:
                trunc_1h += 1
            if is_timeout_hit:
                timeout_1h += 1
    return trunc_1h, timeout_1h, retry_24h


def _build_template_health_7d(ai_db: Session, dt_7d: datetime.datetime) -> List[AiTemplateHealth7dItemDto]:
    """聚合近 7 天按文学模板维度的脱敏调用健康统计（仅统计 template_id 非空记录）。"""
    rows = (
        ai_db.query(
            AiRunMetric.template_id,
            AiRunMetric.template_name,
            AiRunMetric.success,
            AiRunMetric.is_truncated,
            AiRunMetric.error_category,
            AiRunMetric.completion_tokens,
            AiRunMetric.duration_ms,
        )
        .filter(
            AiRunMetric.task_type.in_(("diary_analysis", "photo_play")),
            AiRunMetric.template_id.isnot(None),
            AiRunMetric.created_at >= dt_7d,
        )
        .all()
    )
    buckets: Dict[int, Dict[str, object]] = {}
    for tpl_id, tpl_name, ok, is_trunc, err_cat, comp_tok, dur_ms in rows:
        tid = int(tpl_id)
        b = buckets.get(tid)
        if b is None:
            b = {
                "name": str(tpl_name or f"模板#{tid}").strip() or f"模板#{tid}",
                "total": 0, "failed": 0, "truncated": 0, "timeout": 0,
                "comp_sum": 0, "comp_cnt": 0, "dur_sum": 0, "dur_cnt": 0,
            }
            buckets[tid] = b
        elif tpl_name and str(tpl_name).strip():
            b["name"] = str(tpl_name).strip()
        b["total"] = int(b["total"]) + 1
        cat = str(err_cat or "")
        if not bool(ok):
            b["failed"] = int(b["failed"]) + 1
        if bool(is_trunc) or cat in ("truncated", "truncated_json"):
            b["truncated"] = int(b["truncated"]) + 1
        if cat == "timeout":
            b["timeout"] = int(b["timeout"]) + 1
        if comp_tok:
            b["comp_sum"] = int(b["comp_sum"]) + int(comp_tok)
            b["comp_cnt"] = int(b["comp_cnt"]) + 1
        if dur_ms:
            b["dur_sum"] = int(b["dur_sum"]) + int(dur_ms)
            b["dur_cnt"] = int(b["dur_cnt"]) + 1

    items: List[AiTemplateHealth7dItemDto] = []
    for tid, b in buckets.items():
        total = int(b["total"])
        failed = int(b["failed"])
        comp_cnt = int(b["comp_cnt"])
        dur_cnt = int(b["dur_cnt"])
        items.append(
            AiTemplateHealth7dItemDto(
                template_id=tid,
                template_name=str(b["name"]),
                total_calls=total,
                failed_count=failed,
                truncated_count=int(b["truncated"]),
                timeout_count=int(b["timeout"]),
                failure_rate=round((failed / total) * 100.0, 1) if total > 0 else 0.0,
                avg_completion_tokens=int(int(b["comp_sum"]) / comp_cnt) if comp_cnt > 0 else 0,
                avg_duration_ms=int(int(b["dur_sum"]) / dur_cnt) if dur_cnt > 0 else 0,
            )
        )
    items.sort(
        key=lambda x: (-x.truncated_count, -x.failed_count, -x.failure_rate, -x.total_calls, x.template_id)
    )
    return items


async def build_ai_metrics_dashboard(
    main_db: Session,
    ai_db: Session,
) -> AiMetricsDashboardResponse:
    """聚合返回纯脱敏 AI 运维简易看板指标，助力后期逐步增减任务强度。"""
    cfg = get_or_init_config(ai_db)
    health = await probe_health(cfg.base_url, timeout=2.5)

    # 1. 队列各状态计数 + 管理员发起的活跃批次计数（供跨浏览器锁定启动按钮）
    status_rows = (
        ai_db.query(AiTask.status, func.count(AiTask.id))
        .group_by(AiTask.status)
        .all()
    )
    status_counts = {str(s): int(c or 0) for s, c in status_rows}
    admin_backfill_active_count = int(
        ai_db.query(func.count(AiTask.id))
        .filter(
            AiTask.source == "admin_backfill",
            AiTask.status.in_(("pending", "running", "sleeping")),
        )
        .scalar()
        or 0
    )
    admin_backfill_running_count = int(
        ai_db.query(func.count(AiTask.id))
        .filter(
            AiTask.source == "admin_backfill",
            AiTask.status == "running",
        )
        .scalar()
        or 0
    )

    # 2. 已分析覆盖率（仅统计启用白名单的普通孩子账号）
    enabled_ids = get_enabled_user_ids(ai_db)
    enabled_diary_count = 0
    photo_log_uuids: set[str] = set()
    if enabled_ids:
        enabled_diary_count = (
            main_db.query(func.count(Log.id))
            .join(User, Log.user_id == User.id)
            .filter(User.is_admin == False, Log.user_id.in_(enabled_ids), Log.is_deleted == False)
            .scalar()
            or 0
        )
        photo_log_uuids = {
            str(row[0])
            for row in main_db.query(Attachment.log_uuid)
            .join(Log, Attachment.log_uuid == Log.uuid)
            .join(User, Log.user_id == User.id)
            .filter(
                User.is_admin == False,
                Log.user_id.in_(enabled_ids),
                Log.is_deleted == False,
                Attachment.mime_type.like("image/%"),
            )
            .distinct()
            .all()
            if row[0]
        }
    total_feedback_count = int(ai_db.query(func.count(AiDiaryFeedback.id)).scalar() or 0)
    read_feedback_count = int(
        ai_db.query(func.count(AiDiaryFeedback.id))
        .filter(AiDiaryFeedback.is_read == True)
        .scalar()
        or 0
    )
    analyzed_diary_count = total_feedback_count
    feedback_uuids = {
        str(row[0]) for row in ai_db.query(AiDiaryFeedback.log_uuid).all() if row[0]
    }
    photo_analyzed_uuids = {
        str(row[0])
        for row in ai_db.query(AiDiaryFeedback.log_uuid)
        .filter(AiDiaryFeedback.analyzed_image_count > 0)
        .all()
        if row[0]
    }
    photo_diary_count = len(photo_log_uuids)
    photo_analyzed_diary_count = len(photo_log_uuids & photo_analyzed_uuids)
    active_queue_uuids = {
        str(row[0])
        for row in ai_db.query(AiTask.log_uuid)
        .filter(AiTask.status.in_(("pending", "running", "sleeping")))
        .all()
        if row[0]
    }
    completed_multi_uuids = {
        str(row[0])
        for row in ai_db.query(AiTask.log_uuid)
        .filter(AiTask.status == "completed")
        .group_by(AiTask.log_uuid)
        .having(func.count(AiTask.id) >= 2)
        .all()
        if row[0]
    }
    finalized_uuids = feedback_uuids - active_queue_uuids
    finalized_diary_count = len(finalized_uuids)
    reanalyzed_diary_count = len(finalized_uuids & completed_multi_uuids)
    in_queue_diary_count = len(active_queue_uuids)

    upgraded_index_count = int(
        ai_db.query(func.count(AiEssayMaterial.id))
        .filter(AiEssayMaterial.index_version >= 2)
        .scalar()
        or 0
    )
    outdated_index_count = max(0, analyzed_diary_count - upgraded_index_count)
    coverage_rate = round(
        min(100.0, (analyzed_diary_count / enabled_diary_count) * 100.0) if enabled_diary_count > 0 else 0.0,
        1,
    )
    read_rate = round(
        (read_feedback_count / total_feedback_count) * 100.0 if total_feedback_count > 0 else 0.0,
        1,
    )

    # 3. 吞吐与耗时（近 7 天 / 30 天日均与 P95）及当前运行中任务脱敏摘要
    now = datetime.datetime.now()
    dt_7d = now - datetime.timedelta(days=7)
    dt_30d = now - datetime.timedelta(days=30)

    running_row = (
        ai_db.query(AiTask.source, AiTask.started_at)
        .filter(AiTask.status == "running")
        .order_by(AiTask.started_at.desc(), AiTask.id.desc())
        .first()
    )
    running_task_source = str(running_row.source) if running_row and running_row.source else None
    running_elapsed_seconds = (
        max(0, int((now - running_row.started_at).total_seconds()))
        if running_row and running_row.started_at
        else 0
    )

    done_7d = int(
        ai_db.query(func.count(AiRunMetric.id))
        .filter(
            AiRunMetric.task_type == "diary_analysis",
            AiRunMetric.success == True,
            AiRunMetric.created_at >= dt_7d,
        )
        .scalar()
        or 0
    )
    done_30d = int(
        ai_db.query(func.count(AiRunMetric.id))
        .filter(
            AiRunMetric.task_type == "diary_analysis",
            AiRunMetric.success == True,
            AiRunMetric.created_at >= dt_30d,
        )
        .scalar()
        or 0
    )

    analysis_metrics = (
        ai_db.query(
            AiRunMetric.duration_ms,
            AiRunMetric.prompt_tokens,
            AiRunMetric.completion_tokens,
            AiRunMetric.reasoning_tokens,
            AiRunMetric.is_truncated,
            AiRunMetric.success,
            AiRunMetric.error_category,
            AiRunMetric.created_at,
            AiRunMetric.task_type,
        )
        .filter(AiRunMetric.task_type.in_(("diary_analysis", "material_search", "photo_play")))
        .order_by(AiRunMetric.id.desc())
        .limit(500)
        .all()
    )

    durations_ok: List[int] = []
    prompt_toks: List[int] = []
    comp_toks: List[int] = []
    reason_toks: List[int] = []
    ok_calls = 0
    total_calls = len(analysis_metrics)

    for row in analysis_metrics:
        if row.success:
            ok_calls += 1
            if row.task_type == "diary_analysis":
                durations_ok.append(int(row.duration_ms or 0))
            if row.prompt_tokens:
                prompt_toks.append(int(row.prompt_tokens))
            if row.completion_tokens:
                comp_toks.append(int(row.completion_tokens))
            if row.reasoning_tokens:
                reason_toks.append(int(row.reasoning_tokens))

    unresolved_failed_count, error_counts, truncated_alert_count = _collect_unresolved_failed_stats(ai_db)

    avg_duration_ms = int(sum(durations_ok) / len(durations_ok)) if durations_ok else 0
    p95_duration_ms = _percentile_95(durations_ok)
    avg_prompt = int(sum(prompt_toks) / len(prompt_toks)) if prompt_toks else 0
    avg_comp = int(sum(comp_toks) / len(comp_toks)) if comp_toks else 0
    avg_reason = int(sum(reason_toks) / len(reason_toks)) if reason_toks else 0
    success_rate = round((ok_calls / total_calls) * 100.0 if total_calls > 0 else 100.0, 1)

    recent_points = [
        AiRecentDurationPointDto(
            created_at=row.created_at.strftime("%m-%d %H:%M") if row.created_at else "",
            duration_ms=int(row.duration_ms or 0),
            success=bool(row.success),
            task_type=row.task_type,
            is_truncated=bool(row.is_truncated),
            error_category=row.error_category,
        )
        for row in reversed(analysis_metrics[:10])
    ]
    recent_1h_trunc, recent_1h_timeout, recent_24h_retry = _build_retry_wave_stats(ai_db, now)
    template_health_7d = _build_template_health_7d(ai_db, dt_7d)

    def _count_metric(task_type: str, since: datetime.datetime | None = None) -> int:
        q = ai_db.query(func.count(AiRunMetric.id)).filter(AiRunMetric.task_type == task_type)
        if since is not None:
            q = q.filter(AiRunMetric.created_at >= since)
        return int(q.scalar() or 0)

    offline_sleep_count = _count_metric("offline_sleep")
    material_search_count = _count_metric("material_search")
    material_search_7d_count = _count_metric("material_search", dt_7d)
    photo_play_count = _count_metric("photo_play")
    photo_play_7d_count = _count_metric("photo_play", dt_7d)
    comfort_letter_count = int(
        ai_db.query(func.count(AiDiaryFeedback.id))
        .filter(AiDiaryFeedback.response_mode == "comfort")
        .scalar()
        or 0
    )
    photo_metrics, running_photo_src, running_photo_elapsed = collect_photo_play_metrics(
        main_db, ai_db, cfg, enabled_ids
    )
    if running_task_source is None and running_photo_src is not None:
        running_task_source = running_photo_src
        running_elapsed_seconds = running_photo_elapsed

    return AiMetricsDashboardResponse(
        host_online=bool(health.get("online")),
        host_loaded=bool(health.get("loaded")),
        host_model=health.get("model"),
        host_error=health.get("error"),
        analyzed_diary_count=analyzed_diary_count,
        enabled_child_diary_count=int(enabled_diary_count),
        coverage_rate=coverage_rate,
        queue_pending=status_counts.get("pending", 0),
        queue_running=status_counts.get("running", 0),
        queue_sleeping=status_counts.get("sleeping", 0),
        queue_paused=status_counts.get("paused", 0),
        queue_failed=unresolved_failed_count,
        backfill_paused=bool(cfg.backfill_paused),
        daily_avg_7d=round(done_7d / 7.0, 2),
        daily_avg_30d=round(done_30d / 30.0, 2),
        avg_duration_ms=avg_duration_ms,
        p95_duration_ms=p95_duration_ms,
        recent_durations=recent_points,
        avg_prompt_tokens=avg_prompt,
        avg_completion_tokens=avg_comp,
        avg_reasoning_tokens=avg_reason,
        truncated_alert_count=truncated_alert_count,
        offline_sleep_count=offline_sleep_count,
        request_success_rate=success_rate,
        error_category_counts=error_counts,
        read_feedback_count=read_feedback_count,
        total_feedback_count=total_feedback_count,
        read_rate=read_rate,
        material_search_count=material_search_count,
        material_search_7d_count=material_search_7d_count,
        photo_play_count=photo_play_count,
        photo_play_7d_count=photo_play_7d_count,
        comfort_letter_count=comfort_letter_count,
        photo_diary_count=photo_diary_count,
        photo_analyzed_diary_count=photo_analyzed_diary_count,
        admin_backfill_active_count=admin_backfill_active_count,
        admin_backfill_running_count=admin_backfill_running_count,
        upgraded_index_count=upgraded_index_count,
        outdated_index_count=outdated_index_count,
        finalized_diary_count=finalized_diary_count,
        reanalyzed_diary_count=reanalyzed_diary_count,
        in_queue_diary_count=in_queue_diary_count,
        running_task_source=running_task_source,
        running_elapsed_seconds=running_elapsed_seconds,
        recent_1h_truncated_count=recent_1h_trunc,
        recent_1h_timeout_count=recent_1h_timeout,
        recent_24h_retry_error_count=recent_24h_retry,
        template_health_7d=template_health_7d,
        photo_play_metrics=photo_metrics,
    )

