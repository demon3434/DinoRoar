"""
孩子端写作伙伴 API 路由（全路由严格按 current_user.id 数据隔离）。
面向孩子返回的全部文案均动态使用服务端 companion_name（默认“小恐龙”），严禁出现生硬“AI”字样。
"""

import datetime
from typing import Optional

from fastapi import APIRouter, Body, Depends, HTTPException, Query
from sqlalchemy import func
from sqlalchemy.orm import Session

from ..ai_database import get_ai_db
from ..auth import get_current_user
from ..database import get_db
from ..models import Log, User
from ..models_ai import (
    AiDiaryFeedback,
    AiEssayMaterial,
    AiNotification,
    AiTask,
)
from ..schemas.ai import (
    AiChildStatusResponse,
    AiClaimReadRewardRequest,
    AiClaimReadRewardResponse,
    AiDiaryFeedbackResponse,
    AiFeedbackSyncResponse,
    AiManualRerunResponse,
    AiMaterialFacetsRequest,
    AiMaterialFacetsResponse,
    AiMaterialSearchRequest,
    AiMaterialSearchResponse,
    AiNotificationAckRequest,
    AiNotificationItemDto,
    AiNotificationListResponse,
)
from ..schemas.ai_prompts import AiChildTemplateOptionDto, AiManualRerunRequest
from ..services.ai.config_service import (
    get_companion_name,
    get_or_init_config,
    has_user_ai_history,
    is_user_in_whitelist,
    resolve_user_style_level,
)
from ..services.ai.feedback_serializer import serialize_feedback
from ..services.ai.gateway import probe_health_cached
from ..services.ai.material_facets import build_material_facets
from ..services.ai.material_search import search_essay_materials
from ..services.ai.prompt_registry import get_category_icon
from ..services.ai.prompt_template_service import (
    format_template_badge,
    list_enabled_templates,
    resolve_user_style_preference,
)
from ..services.ai.reward_service import claim_feedback_read_reward, count_today_read_rewards
from ..services.ai.task_queue import ACTIVE_TASK_STATUSES, enqueue_manual_rerun
from ..services.ai.worker import notify_ai_worker
from . import ai_photo_play, ai_phrases

router = APIRouter(prefix="/api/ai", tags=["Companion"])


@router.get("/status", response_model=AiChildStatusResponse)
async def get_child_companion_status(
    refresh_host: bool = Query(False),
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """获取当前孩子账号的写作伙伴开关、动态名称、奖励参数、未读提醒数、风格偏好与精简作家列表。"""
    cfg = get_or_init_config(ai_db)
    companion_name = get_companion_name(ai_db)
    in_whitelist = is_user_in_whitelist(ai_db, current_user.id)
    enabled = bool(cfg.enabled) and in_whitelist
    has_history = has_user_ai_history(ai_db, current_user.id)
    unread_cnt = (
        ai_db.query(func.count(AiNotification.id))
        .filter(AiNotification.user_id == current_user.id, AiNotification.is_read == False)
        .scalar()
        or 0
    )

    ai_search_available = False
    host_online = False
    host_loaded = False
    ai_unavailable_hint: Optional[str] = None
    if not cfg.enabled:
        ai_unavailable_hint = f"{companion_name}暂未开启新分析，可用左侧词库速查已保存素材"
    elif not in_whitelist:
        ai_unavailable_hint = "当前账号暂未开启深度分析，可用左侧词库速查已保存素材"
    elif not (cfg.base_url or "").strip() or not (cfg.model_name or "").strip():
        ai_unavailable_hint = f"{companion_name}还没准备好深度思考，当前可用左侧词库速查"
    else:
        health = await probe_health_cached(
            cfg.base_url,
            ttl_seconds=15.0,
            timeout=1.2,
            force_refresh=refresh_host,
        )
        host_online = bool(health.get("online"))
        host_loaded = bool(health.get("loaded"))
        if host_online and host_loaded:
            ai_search_available = True
        elif host_online and not host_loaded:
            ai_unavailable_hint = f"{companion_name}正在揉眼睛醒来，稍等片刻或先用左侧词库速查"
        else:
            ai_unavailable_hint = f"{companion_name}正在打盹（主机未开），当前可用左侧词库速查"

    pref = resolve_user_style_preference(ai_db, current_user.id)
    available_templates = [
        AiChildTemplateOptionDto(
            id=int(t.id),
            name=t.name,
            badge_emoji=t.badge_emoji,
            badge_label=t.badge_label,
            badge_display=format_template_badge(t),
            category=t.category,
            category_icon=get_category_icon(t.category),
            author_intro=t.author_intro or "",
            sample_preview=t.sample_preview or "",
        )
        for t in list_enabled_templates(ai_db)
    ]

    return AiChildStatusResponse(
        enabled=enabled,
        companion_name=companion_name,
        style_level=resolve_user_style_level(ai_db, current_user.id),
        read_reward_energy=int(cfg.read_reward_energy or 0),
        read_min_seconds=int(cfg.read_min_seconds or 15),
        read_daily_limit=int(cfg.read_daily_limit or 3),
        today_reward_count=count_today_read_rewards(main_db, current_user.id),
        unread_notification_count=int(unread_cnt),
        has_history_data=has_history,
        ai_search_available=ai_search_available,
        host_online=host_online,
        host_loaded=host_loaded,
        ai_unavailable_hint=ai_unavailable_hint,
        allow_child_template_switch=pref.allow_child_template_switch,
        active_template_mode=pref.active_template_mode,  # type: ignore[arg-type]
        active_template_id=pref.active_template_id,
        active_template_badge=pref.active_template_badge,
        style_preference_source=pref.style_preference_source,  # type: ignore[arg-type]
        default_template_badge=pref.default_template_badge,
        available_templates=available_templates,
    )


@router.get("/feedback/{log_uuid}", response_model=AiDiaryFeedbackResponse)
def get_child_diary_feedback(
    log_uuid: str,
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """获取单篇日记对应的伙伴建议卡与素材摘要（仅本人可读）。"""
    log = (
        main_db.query(Log)
        .filter(Log.uuid == log_uuid, Log.user_id == current_user.id, Log.is_deleted == False)
        .first()
    )
    if not log:
        raise HTTPException(status_code=404, detail="没有找到这篇日记")

    cfg = get_or_init_config(ai_db)
    companion_name = get_companion_name(ai_db)
    fb = (
        ai_db.query(AiDiaryFeedback)
        .filter(AiDiaryFeedback.log_uuid == log_uuid, AiDiaryFeedback.user_id == current_user.id)
        .first()
    )
    mat = (
        ai_db.query(AiEssayMaterial)
        .filter(AiEssayMaterial.log_uuid == log_uuid, AiEssayMaterial.user_id == current_user.id)
        .first()
    )
    latest_task = (
        ai_db.query(AiTask)
        .filter(AiTask.log_uuid == log_uuid, AiTask.user_id == current_user.id)
        .order_by(AiTask.id.desc())
        .first()
    )
    return serialize_feedback(
        log_uuid=log_uuid,
        companion_name=companion_name,
        read_reward_energy=int(cfg.read_reward_energy or 0),
        read_min_seconds=int(cfg.read_min_seconds or 15),
        fb=fb,
        mat=mat,
        task_status=latest_task.status if latest_task else None,
    )


@router.get("/feedbacks/sync", response_model=AiFeedbackSyncResponse)
def sync_child_feedbacks(
    current_user: User = Depends(get_current_user),
    ai_db: Session = Depends(get_ai_db),
):
    """供 Android L3 Room 离线缓存增量/全量同步当前孩子账号的伙伴建议卡。"""
    cfg = get_or_init_config(ai_db)
    companion_name = get_companion_name(ai_db)
    feedbacks = (
        ai_db.query(AiDiaryFeedback)
        .filter(AiDiaryFeedback.user_id == current_user.id)
        .order_by(AiDiaryFeedback.updated_at.desc())
        .all()
    )
    materials = {
        m.log_uuid: m
        for m in ai_db.query(AiEssayMaterial)
        .filter(AiEssayMaterial.user_id == current_user.id)
        .all()
    }
    active_tasks = {
        t.log_uuid: t.status
        for t in ai_db.query(AiTask)
        .filter(AiTask.user_id == current_user.id, AiTask.status.in_(ACTIVE_TASK_STATUSES))
        .all()
    }
    items = [
        serialize_feedback(
            log_uuid=fb.log_uuid,
            companion_name=companion_name,
            read_reward_energy=int(cfg.read_reward_energy or 0),
            read_min_seconds=int(cfg.read_min_seconds or 15),
            fb=fb,
            mat=materials.get(fb.log_uuid),
            task_status=active_tasks.get(fb.log_uuid),
        )
        for fb in feedbacks
    ]
    return AiFeedbackSyncResponse(companion_name=companion_name, items=items)


@router.post("/feedback/{log_uuid}/rerun", response_model=AiManualRerunResponse)
def post_child_manual_rerun(
    log_uuid: str,
    payload: Optional[AiManualRerunRequest] = Body(default=None),
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """孩子端单篇手动触发「请小恐龙看看」补跑/重新分析（可选指定作家或随机风格并记忆）。"""
    req = payload or AiManualRerunRequest()
    enqueued, task_id, status_str, msg = enqueue_manual_rerun(
        main_db=main_db,
        ai_db=ai_db,
        user_id=current_user.id,
        log_uuid=log_uuid,
        template_mode=req.template_mode,
        template_id=req.template_id,
    )
    if status_str == "not_found":
        raise HTTPException(status_code=404, detail=msg)
    if enqueued:
        notify_ai_worker()
    pref = resolve_user_style_preference(ai_db, current_user.id)
    return AiManualRerunResponse(
        enqueued=enqueued,
        task_id=task_id,
        task_status=status_str,
        message=msg,
        active_template_mode=pref.active_template_mode,  # type: ignore[arg-type]
        active_template_id=pref.active_template_id,
        active_template_badge=pref.active_template_badge,
        style_preference_source=pref.style_preference_source,  # type: ignore[arg-type]
        default_template_badge=pref.default_template_badge,
    )


@router.post("/feedback/{log_uuid}/claim-read-reward", response_model=AiClaimReadRewardResponse)
def post_child_claim_read_reward(
    log_uuid: str,
    payload: AiClaimReadRewardRequest,
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """提交仔细阅读时长与触底状态，幂等领取蛋能量小奖励。"""
    return claim_feedback_read_reward(
        main_db=main_db,
        ai_db=ai_db,
        user_id=current_user.id,
        log_uuid=log_uuid,
        read_seconds=payload.read_seconds,
        scrolled_to_bottom=payload.scrolled_to_bottom,
    )


@router.get("/notifications", response_model=AiNotificationListResponse)
def get_child_notifications(
    only_unread: bool = Query(False),
    limit: int = Query(30, ge=1, le=100),
    current_user: User = Depends(get_current_user),
    ai_db: Session = Depends(get_ai_db),
):
    """获取当前孩子的 APP 内部伙伴通知列表与未读计数。"""
    query = ai_db.query(AiNotification).filter(AiNotification.user_id == current_user.id)
    if only_unread:
        query = query.filter(AiNotification.is_read == False)
    rows = query.order_by(AiNotification.id.desc()).limit(limit).all()
    unread_cnt = (
        ai_db.query(func.count(AiNotification.id))
        .filter(AiNotification.user_id == current_user.id, AiNotification.is_read == False)
        .scalar()
        or 0
    )
    items = [
        AiNotificationItemDto(
            id=r.id,
            log_uuid=r.log_uuid,
            feedback_id=r.feedback_id,
            notif_type=(getattr(r, "notif_type", None) or "diary_feedback"),
            attachment_uuid=getattr(r, "attachment_uuid", None),
            play_mode=getattr(r, "play_mode", None),
            title=r.title,
            preview_text=r.preview_text,
            is_read=bool(r.is_read),
            is_pushed=bool(r.is_pushed),
            created_at=r.created_at.strftime("%Y-%m-%d %H:%M:%S") if r.created_at else "",
        )
        for r in rows
    ]
    return AiNotificationListResponse(
        companion_name=get_companion_name(ai_db),
        unread_count=int(unread_cnt),
        items=items,
    )


@router.post("/notifications/ack")
def post_child_notifications_ack(
    payload: AiNotificationAckRequest,
    current_user: User = Depends(get_current_user),
    ai_db: Session = Depends(get_ai_db),
):
    """批量标记通知已读或已弹本地系统通知（严格校验 user_id）。"""
    if not payload.notification_ids:
        return {"updated": 0}
    updates = {}
    if payload.mark_read:
        updates[AiNotification.is_read] = True
        updates[AiNotification.read_at] = datetime.datetime.now()
    if payload.mark_pushed:
        updates[AiNotification.is_pushed] = True
    if not updates:
        return {"updated": 0}
    updated = (
        ai_db.query(AiNotification)
        .filter(
            AiNotification.user_id == current_user.id,
            AiNotification.id.in_(payload.notification_ids),
        )
        .update(updates, synchronize_session=False)
    )
    ai_db.commit()
    return {"updated": int(updated)}


@router.post("/materials/facets", response_model=AiMaterialFacetsResponse)
def post_child_material_facets(
    payload: AiMaterialFacetsRequest,
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """获取当前孩子真实命中的 5 维动态标签分布与多选交集联动计数（停用账号亦可查历史）。"""
    return build_material_facets(
        main_db=main_db,
        ai_db=ai_db,
        user_id=current_user.id,
        selected_emotion_arcs=payload.selected_emotion_arcs,
        selected_themes=payload.selected_themes,
        selected_scenes=payload.selected_scenes,
        selected_characters=payload.selected_characters,
        selected_keywords=payload.selected_keywords,
        tag_query=payload.tag_query,
        max_keywords=payload.max_keywords,
    )


@router.post("/materials/search", response_model=AiMaterialSearchResponse)
async def post_child_material_search(
    payload: AiMaterialSearchRequest,
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """三模式素材淘金检索（按标签找 / 搜关键词含原文兜底 / 600 字长段作文要求）。"""
    return await search_essay_materials(
        main_db=main_db,
        ai_db=ai_db,
        user_id=current_user.id,
        query=payload.query,
        theme=payload.theme,
        emotion_arc=payload.emotion_arc,
        limit=payload.limit,
        mode=payload.mode,
        search_kind=payload.search_kind,
        emotion_arcs=payload.emotion_arcs,
        themes=payload.themes,
        scenes=payload.scenes,
        characters=payload.characters,
        keywords=payload.keywords,
        include_facets=payload.include_facets,
        include_raw_logs=payload.include_raw_logs,
    )


router.include_router(ai_phrases.router)
router.include_router(ai_photo_play.router)
