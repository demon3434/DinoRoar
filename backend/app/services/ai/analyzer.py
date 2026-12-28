"""
单次调用双档案分析引擎：
- 只读拉取日记完整上下文（含私密悄悄话、心情恐龙情绪参考信号、关联人物、照片备注）；
- 支持 EXIF 摆正、768px 缩略、清晰度预检、槽位编号映射（防手抄 UUID）、单篇送图上限保护；
- 写库前执行 CAS 指纹校验：若推理期间图文发生变更则丢弃过期旧结果并返回 superseded 交由接力任务执行；
- 情绪熔断 comfort 模式下产出暖心回信并抑制搞笑彩蛋，常规模式下精选 1~2 张高光拍立得彩蛋并并入 visual_tags；
- 绝对不修改 dinoroar.db 中的任何日记或附件数据。
"""

import datetime
import json
import logging
from dataclasses import dataclass
from typing import Any, Dict, List, Optional, Tuple

from sqlalchemy.orm import Session, selectinload

from ...ai_database import upsert_material_fts
from ...models import Log
from ...models_ai import (
    AiDiaryFeedback,
    AiEssayMaterial,
    AiNotification,
    AiServiceConfig,
    AiTask,
)
from ..energy_boost.calculator import strip_sticker_tags
from .analyzer_normalizer import (
    collect_builtin_mood_terms,
    filter_fluff_issues_for_photo_share,
    is_short_photo_diary,
    normalize_deep_discussion,
    normalize_diary_photo_plays,
    normalize_dimension_scores,
    normalize_golden_phrases,
    normalize_issues,
    normalize_response_mode,
    normalize_split_str_list,
    normalize_str_list,
)
from .comfort_context import find_related_healing_memories, has_low_mood_signal
from .config_service import resolve_user_style_level
from .gateway import call_chat_completion, prepare_vision_image
from .gateway_options import build_desanitized_parse_diag, build_inference_options_from_config
from .json_repair import parse_json_object
from .material_taxonomy import normalize_emotion_arcs, normalize_keyword_list, normalize_themes
from .metrics_recorder import append_failed_template_id, parse_failed_template_ids, record_ai_run_metric
from .output_schemas import build_diary_analysis_schema
from .persona_guard import (
    build_persona_leak_correction_note,
    clean_generated_text_artifact,
    collect_diary_output_texts,
    detect_author_persona_leak,
)
from .phrase_service import refresh_diary_golden_phrases
from .prompt_template_service import (
    resolve_effective_template,
    resolve_user_style_preference,
    snapshot_from_template,
)
from .prompts import build_dual_archive_messages
from .task_queue import cleanup_deleted_logs_ai_data, compute_log_composite_hash

logger = logging.getLogger("DinoRoar.ai_analyzer")

DEFAULT_MAX_VISION_IMAGES = 4


@dataclass
class AnalyzeOutcome:
    """单篇日记分析结果摘要。"""

    ok: bool
    superseded: bool = False
    error_category: Optional[str] = None
    error_message: str = ""


def _build_diary_context(
    log: Log,
    include_images: bool,
    max_vision_images: int = DEFAULT_MAX_VISION_IMAGES,
) -> Tuple[Dict[str, Any], List[str], List[Dict[str, Any]], Dict[int, str]]:
    """
    只读提取日记完整上下文（含私密悄悄话、心情恐龙参考信号、关联人物与带槽位图片）。
    严禁附加视频/音频附件；本地预检判为 unreadable 的废片直接跳过不送入模型。
    """
    persons = [
        f"{p.name}（{p.relationship}）" if p.relationship else p.name
        for p in (log.persons or [])
        if not p.is_deleted
    ]
    dino = getattr(log, "dino_config", None)
    ctx = {
        "incident_date": log.incident_date.strftime("%Y-%m-%d") if log.incident_date else "",
        "title": (log.title or "").strip(),
        "persons": persons,
        "mood_score": int(dino.mood_score) if (dino and dino.mood_score is not None) else None,
        "mood_label": str(dino.mood_label).strip() if (dino and dino.mood_label) else "",
        "content": strip_sticker_tags(log.content),
        "own_thoughts": (log.own_thoughts or "").strip(),
    }

    image_urls: List[str] = []
    photo_slots: List[Dict[str, Any]] = []
    slot_to_uuid: Dict[int, str] = {}
    if include_images and log.attachments:
        sorted_imgs = sorted(
            [att for att in log.attachments if att.mime_type and att.mime_type.startswith("image/")],
            key=lambda a: (a.id or 0, a.uuid or ""),
        )
        limit = max(1, min(6, int(max_vision_images or DEFAULT_MAX_VISION_IMAGES)))
        for att in sorted_imgs[:limit]:
            encoded = prepare_vision_image(att.file_path, max_side=768, quality=80)
            if encoded.clarity_level == "unreadable" or not encoded.data_url:
                logger.info(f"层 1 清晰度预检跳过废片 (att={att.uuid}): {encoded.reason}")
                continue
            slot_idx = len(image_urls) + 1
            image_urls.append(encoded.data_url)
            slot_to_uuid[slot_idx] = att.uuid
            photo_slots.append(
                {
                    "photo_index": slot_idx,
                    "attachment_uuid": att.uuid,
                    "title": (att.title or "").strip(),
                    "clarity_warn": encoded.clarity_level == "low_clarity_warn",
                }
            )
    return ctx, image_urls, photo_slots, slot_to_uuid


def _merge_keywords_with_visual_tags(
    search_keywords: List[str],
    visual_tags: List[str],
    max_total: int = 28,
) -> List[str]:
    merged: List[str] = []
    seen: set[str] = set()
    for word in (*search_keywords, *visual_tags):
        clean = str(word).strip()
        if not clean or clean.lower() in seen:
            continue
        seen.add(clean.lower())
        merged.append(clean)
        if len(merged) >= max_total:
            break
    return merged


async def analyze_diary_task(
    main_db: Session,
    ai_db: Session,
    task: AiTask,
    cfg: AiServiceConfig,
) -> AnalyzeOutcome:
    """执行单篇日记的双档案与看图彩蛋推理，落盘前执行 CAS 指纹防脏写校验。"""
    log = (
        main_db.query(Log)
        .options(selectinload(Log.attachments), selectinload(Log.persons), selectinload(Log.dino_config))
        .filter(Log.uuid == task.log_uuid, Log.is_deleted == False)
        .first()
    )
    if log is None:
        cleanup_deleted_logs_ai_data(ai_db, [task.log_uuid])
        return AnalyzeOutcome(ok=True)

    include_images = bool(cfg.image_analysis_enabled)
    snapshot_hash = compute_log_composite_hash(main_db, log, include_images=include_images)
    max_imgs = int(getattr(cfg, "max_vision_images", DEFAULT_MAX_VISION_IMAGES) or DEFAULT_MAX_VISION_IMAGES)

    companion_name = (cfg.companion_name or "小恐龙").strip() or "小恐龙"
    style_level = resolve_user_style_level(ai_db, task.user_id)

    # 智能防连抽基准：优先排除本篇日记上一次使用的模板 ID，否则排除该孩子最近一篇已完成反馈的模板 ID
    prev_fb_tpl = (
        ai_db.query(AiDiaryFeedback.template_id)
        .filter(AiDiaryFeedback.log_uuid == task.log_uuid)
        .first()
    )
    exclude_tpl_id = int(prev_fb_tpl[0]) if (prev_fb_tpl and prev_fb_tpl[0]) else None
    if exclude_tpl_id is None:
        recent_fb_tpl = (
            ai_db.query(AiDiaryFeedback.template_id)
            .filter(AiDiaryFeedback.user_id == task.user_id, AiDiaryFeedback.template_id.isnot(None))
            .order_by(AiDiaryFeedback.updated_at.desc(), AiDiaryFeedback.id.desc())
            .first()
        )
        exclude_tpl_id = int(recent_fb_tpl[0]) if (recent_fb_tpl and recent_fb_tpl[0]) else None

    req_tpl_mode = (getattr(task, "requested_template_mode", None) or "").strip()
    failed_tpl_ids = parse_failed_template_ids(getattr(task, "failed_template_ids", None))
    effective_template = resolve_effective_template(
        ai_db=ai_db,
        user_id=task.user_id,
        requested_mode=req_tpl_mode or None,
        requested_template_id=getattr(task, "requested_template_id", None),
        exclude_template_id=exclude_tpl_id,
        force_requested=(task.source == "admin_backfill"),
        exclude_template_ids=failed_tpl_ids,
    )
    diary_temp = float(effective_template.temp_diary) if effective_template is not None else 0.35
    tpl_id = int(effective_template.id) if effective_template is not None else None
    tpl_name = effective_template.name if effective_template is not None else None
    is_random_run = (req_tpl_mode == "random") or (
        req_tpl_mode != "fixed" and resolve_user_style_preference(ai_db, task.user_id).active_template_mode == "random"
    )

    diary_ctx, image_data_urls, photo_slots, slot_to_uuid = _build_diary_context(
        log=log,
        include_images=include_images,
        max_vision_images=max_imgs,
    )

    merged_text = f"{diary_ctx['title']}\n{diary_ctx['content']}\n{diary_ctx['own_thoughts']}"
    healing_memories: List[str] = []
    if has_low_mood_signal(diary_ctx["mood_score"], diary_ctx["mood_label"], merged_text):
        healing_memories = find_related_healing_memories(
            ai_db=ai_db,
            user_id=task.user_id,
            current_log_uuid=task.log_uuid,
            text=merged_text,
            persons=diary_ctx["persons"],
            limit=2,
        )

    short_photo_share = is_short_photo_diary(
        clean_content=diary_ctx["content"],
        own_thoughts=diary_ctx["own_thoughts"],
        valid_image_count=len(image_data_urls),
        response_mode="normal",
    )

    messages = build_dual_archive_messages(
        companion_name=companion_name,
        style_level=style_level,
        diary_context=diary_ctx,
        image_data_urls=image_data_urls if image_data_urls else None,
        photo_slots=photo_slots if photo_slots else None,
        healing_memories=healing_memories if healing_memories else None,
        is_short_photo_share=short_photo_share,
        ai_db=ai_db,
        template=effective_template,
    )

    builtin_mood_terms = collect_builtin_mood_terms(main_db)
    child_raw_text = f"{diary_ctx['title']}\n{diary_ctx['content']}\n{diary_ctx['own_thoughts']}"
    parsed = None
    metric_meta: Dict[str, Any] = {}
    summary = comfort_letter = response_mode = event_summary = ""
    issues: List[Dict[str, str]] = []
    prompts: List[str] = []
    deep_disc: Optional[Dict[str, Any]] = None
    badges: List[str] = []
    photo_plays: List[Dict[str, Any]] = []
    visual_tags: List[str] = []
    golden_phrases: List[Dict[str, str]] = []
    mat_raw: Dict[str, Any] = {}

    for _attempt in range(2):
        res = await call_chat_completion(
            base_url=cfg.base_url, api_key=cfg.api_key, model_name=cfg.model_name, messages=messages,
            max_tokens=int(cfg.max_tokens or 6144), timeout_seconds=int(cfg.request_timeout_seconds or 180),
            temperature=diary_temp, inference_options=build_inference_options_from_config(cfg),
            expect_json=True, response_schema=build_diary_analysis_schema(has_images=bool(image_data_urls)),
        )
        metric_meta = dict(
            task_type="diary_analysis", task_id=task.id, user_id=task.user_id,
            duration_ms=res.duration_ms, prompt_tokens=res.prompt_tokens,
            completion_tokens=res.completion_tokens, reasoning_tokens=res.reasoning_tokens,
            http_status=res.http_status, template_id=tpl_id, template_name=tpl_name,
            model_name=cfg.model_name, finish_reason=res.finish_reason,
            temperature=(res.effective_temperature if res.effective_temperature is not None else diary_temp),
            content_len=len(res.content or ""),
        )
        if not res.success:
            if is_random_run and tpl_id is not None and res.error_category not in ("offline", "loading"):
                task.failed_template_ids = append_failed_template_id(task.failed_template_ids, tpl_id)
                ai_db.add(task)
            record_ai_run_metric(ai_db, **metric_meta, is_truncated=res.is_truncated, success=False, error_category=res.error_category, commit=True)
            return AnalyzeOutcome(ok=False, error_category=res.error_category or "gateway_error", error_message=res.error_message)

        # 管理员终止批量补跑与 CAS 防脏写校验
        if ai_db.query(AiTask.status).filter(AiTask.id == task.id).scalar() == "cancelled":
            return AnalyzeOutcome(ok=False, superseded=True, error_category="cancelled", error_message="管理员已终止该批量补跑任务，丢弃过期结果")
        main_db.expire_all()
        latest_log = main_db.query(Log).filter(Log.uuid == task.log_uuid, Log.is_deleted == False).first()
        if latest_log is None:
            cleanup_deleted_logs_ai_data(ai_db, [task.log_uuid])
            return AnalyzeOutcome(ok=False, superseded=True, error_message="日记已删除，丢弃过期结果")
        if compute_log_composite_hash(main_db, latest_log, include_images=include_images) != snapshot_hash:
            record_ai_run_metric(ai_db, **metric_meta, is_truncated=False, success=True, error_category="superseded", commit=True)
            return AnalyzeOutcome(ok=False, superseded=True, error_category="superseded", error_message="推理期间图文已更新，已丢弃过期旧结果并等待接力")

        parsed = parse_json_object(res.content)
        if parsed is None:
            logger.warning(f"日记分析 JSON 解析失败 ({build_desanitized_parse_diag(res)})")
            is_trunc = bool(res.is_truncated)
            err_cat = "truncated_json" if is_trunc else "json_parse_error"
            err_msg = "模型输出触及 max_tokens 上限导致 JSON 未闭合（可能为生成退化或输出超长），任务将自动重试" if is_trunc else "模型返回格式非合法 JSON"
            if is_random_run and tpl_id is not None:
                task.failed_template_ids = append_failed_template_id(task.failed_template_ids, tpl_id)
                ai_db.add(task)
            record_ai_run_metric(ai_db, **metric_meta, is_truncated=is_trunc, success=False, error_category=err_cat, commit=True)
            return AnalyzeOutcome(ok=False, error_category=err_cat, error_message=err_msg)

        fb_raw = parsed.get("feedback") if isinstance(parsed.get("feedback"), dict) else {}
        mat_raw = parsed.get("material") if isinstance(parsed.get("material"), dict) else {}
        response_mode, comfort_letter = normalize_response_mode(fb_raw.get("response_mode"), fb_raw.get("comfort_letter"))
        comfort_letter = clean_generated_text_artifact(comfort_letter)
        summary = clean_generated_text_artifact(fb_raw.get("summary") or f"{companion_name}认真读完了你的日记，真是一次珍贵的记录！")
        issues = [{**it, "issue": clean_generated_text_artifact(it["issue"]), "suggestion": clean_generated_text_artifact(it["suggestion"])} for it in normalize_issues(fb_raw.get("issues"))]
        if is_short_photo_diary(diary_ctx["content"], diary_ctx["own_thoughts"], len(image_data_urls), response_mode):
            issues = filter_fluff_issues_for_photo_share(issues)
        prompts = [clean_generated_text_artifact(p) for p in normalize_str_list(fb_raw.get("prompts"), 3)]
        deep_disc = normalize_deep_discussion(fb_raw.get("deep_discussion"))
        badges = normalize_split_str_list(fb_raw.get("badges"), 3)
        photo_plays, visual_tags = normalize_diary_photo_plays(raw=parsed.get("photo_plays"), slot_to_uuid=slot_to_uuid, is_comfort_mode=(response_mode == "comfort"), max_highlights=2)
        event_summary = clean_generated_text_artifact(mat_raw.get("event_summary") or "")
        golden_phrases = normalize_golden_phrases(parsed.get("golden_phrases"), banned_terms=builtin_mood_terms, child_raw_text=child_raw_text)

        leaked = detect_author_persona_leak(effective_template, collect_diary_output_texts(summary, comfort_letter, issues, prompts, deep_disc, photo_plays, golden_phrases), child_raw_text)
        if not leaked:
            break
        logger.warning(f"日记分析检测到作家名号穿帮 (log={task.log_uuid}, tpl={tpl_name}, leaked={leaked}, attempt={_attempt + 1})")
        record_ai_run_metric(ai_db, **metric_meta, is_truncated=False, success=False, error_category="persona_leak", commit=True)
        if _attempt == 0:
            messages[0]["content"] = str(messages[0]["content"]) + build_persona_leak_correction_note(leaked, companion_name)
            continue
        if is_random_run and tpl_id is not None:
            task.failed_template_ids = append_failed_template_id(task.failed_template_ids, tpl_id)
            ai_db.add(task)
        return AnalyzeOutcome(ok=False, error_category="persona_leak", error_message="模型输出触发风格名号穿帮，任务将自动重试")

    dim_scores, richness_score, richness_grade = normalize_dimension_scores(mat_raw.get("dimension_scores"))
    emotion_arcs = normalize_emotion_arcs(mat_raw.get("emotion_arcs"), max_items=4)
    themes = normalize_themes(mat_raw.get("themes"), max_items=5)
    search_keywords = _merge_keywords_with_visual_tags(
        normalize_keyword_list(mat_raw.get("search_keywords"), max_items=20),
        visual_tags,
    )
    scenes = normalize_keyword_list(mat_raw.get("scenes"), max_items=6)
    characters = normalize_keyword_list(mat_raw.get("characters"), max_items=8)
    writing_points = normalize_keyword_list(mat_raw.get("writing_points"), max_items=8)
    key_details = normalize_str_list(mat_raw.get("key_details"), 5)
    skip_fluff = normalize_str_list(mat_raw.get("skip_fluff_hints"), 4)

    now = datetime.datetime.now()

    # 1. Upsert 伙伴建议卡/暖心回信（保留既有已读与领奖状态，以及存活图片的层 2 ai_photo_plays 缓存）
    feedback = ai_db.query(AiDiaryFeedback).filter(AiDiaryFeedback.log_uuid == task.log_uuid).first()
    if feedback is None:
        feedback = AiDiaryFeedback(log_uuid=task.log_uuid, user_id=task.user_id, created_at=now)
    tpl_snap = snapshot_from_template(effective_template)
    feedback.style_level = style_level
    feedback.companion_name_snapshot = companion_name
    feedback.template_id = tpl_snap["template_id"]
    feedback.template_name_snapshot = str(tpl_snap["template_name_snapshot"])
    feedback.template_badge_snapshot = str(tpl_snap["template_badge_snapshot"])
    feedback.template_intro_snapshot = str(tpl_snap["template_intro_snapshot"])
    feedback.content_hash = snapshot_hash
    feedback.summary = summary
    feedback.issues_json = json.dumps(issues, ensure_ascii=False)
    feedback.prompts_json = json.dumps(prompts, ensure_ascii=False)
    feedback.deep_discussion_json = json.dumps(deep_disc, ensure_ascii=False) if deep_disc else None
    feedback.badges_json = json.dumps(badges, ensure_ascii=False)
    feedback.response_mode = response_mode
    feedback.comfort_letter = comfort_letter if comfort_letter else None
    feedback.photo_plays_json = json.dumps(photo_plays, ensure_ascii=False)
    feedback.analyzed_image_count = len(image_data_urls)
    feedback.updated_at = now
    ai_db.add(feedback)
    ai_db.flush()

    # 2. Upsert 十维作文素材档案并同步 FTS5（含 visual_tags）
    material = ai_db.query(AiEssayMaterial).filter(AiEssayMaterial.log_uuid == task.log_uuid).first()
    if material is None:
        material = AiEssayMaterial(log_uuid=task.log_uuid, user_id=task.user_id, created_at=now)
    material.event_summary = event_summary
    material.richness_score = richness_score
    material.richness_grade = richness_grade
    material.dimension_scores_json = json.dumps(dim_scores, ensure_ascii=False)
    material.emotion_arcs_json = json.dumps(emotion_arcs, ensure_ascii=False)
    material.themes_json = json.dumps(themes, ensure_ascii=False)
    material.key_details_json = json.dumps(key_details, ensure_ascii=False)
    material.skip_fluff_hints_json = json.dumps(skip_fluff, ensure_ascii=False)
    material.search_keywords_json = json.dumps(search_keywords, ensure_ascii=False)
    material.scenes_json = json.dumps(scenes, ensure_ascii=False)
    material.characters_json = json.dumps(characters, ensure_ascii=False)
    material.writing_points_json = json.dumps(writing_points, ensure_ascii=False)
    material.index_version = 2
    material.updated_at = now
    ai_db.add(material)

    upsert_material_fts(
        ai_db=ai_db,
        log_uuid=task.log_uuid,
        user_id=task.user_id,
        event_summary=event_summary,
        emotion_arcs_text=" ".join(emotion_arcs),
        themes_text=" ".join(themes),
        key_details_text=" ".join(key_details),
        extra_keywords_text=" ".join([*search_keywords, *scenes, *characters, *writing_points]),
    )

    # 3. 防重跑智能合并刷新好词好句
    refresh_diary_golden_phrases(
        ai_db=ai_db,
        user_id=task.user_id,
        log_uuid=task.log_uuid,
        golden_phrases=golden_phrases,
        now=now,
    )

    # 4. 通知策略：历史静默补跑不发通知；已推过通知的老日记后续换图重跑（edited_media）默认静默刷新不扰民
    already_notified = (
        ai_db.query(AiNotification.id)
        .filter(AiNotification.log_uuid == task.log_uuid)
        .first()
        is not None
    )
    should_notify = task.source != "admin_backfill" and not (task.source == "edited_media" and already_notified)
    if should_notify:
        if response_mode == "comfort":
            notif_title = f"{companion_name}给你写了封暖心回信"
            preview = comfort_letter[:100] + ("..." if len(comfort_letter) > 100 else "")
        else:
            notif_title = f"{companion_name}给你写来新建议啦"
            preview = summary[:100] + ("..." if len(summary) > 100 else "")
        ai_db.add(
            AiNotification(
                user_id=task.user_id,
                log_uuid=task.log_uuid,
                feedback_id=feedback.id,
                title=notif_title,
                preview_text=preview,
                is_read=False,
                is_pushed=False,
                created_at=now,
            )
        )

    # 5. 记录脱敏运维指标
    record_ai_run_metric(
        ai_db, **metric_meta, is_truncated=False, success=True, error_category=None, commit=True,
    )
    # 6. 实时写/改/补图完成后，自动按配置静默入队该日记全部有效图片的层 2 看图互动（T3 优先级）
    if task.source in ("new_log", "edited_log", "edited_media"):
        try:
            from .photo_play_backfill_service import enqueue_auto_photo_plays_for_log
            auto_cnt = enqueue_auto_photo_plays_for_log(
                main_db=main_db,
                ai_db=ai_db,
                user_id=task.user_id,
                log_uuid=task.log_uuid,
                response_mode=response_mode,
                source_task_source=task.source,
            )
            if auto_cnt > 0:
                from .worker import notify_ai_worker
                notify_ai_worker()
        except Exception as auto_err:
            logger.warning(f"自动入队层 2 看图互动失败（已忽略，不影响日记分析）: {auto_err}")
    return AnalyzeOutcome(ok=True)
