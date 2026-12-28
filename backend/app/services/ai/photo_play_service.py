"""
层 2 单图按需多花样看图互动服务（单花样独立风格记忆、同图防连抽、稳妥提速、缓存保旧与取消二次校验）。
"""

import asyncio
import contextlib
import datetime
import json
from typing import Callable, Dict, Iterable, List, Optional, Tuple

from sqlalchemy.orm import Session, sessionmaker

from ...models_ai import AiPhotoPlay, AiPromptTemplate
from ...schemas.ai_photo import AiPhotoPlayResponse, PhotoPlayMode
from .config_service import (
    get_companion_name,
    get_or_init_config,
    is_user_ai_enabled,
    resolve_user_style_level,
)
from .gateway import call_chat_completion, prepare_vision_image, probe_health_cached
from .gateway_options import InferenceOptions, build_inference_options_from_config
from .json_repair import parse_json_object
from .metrics_recorder import record_ai_run_metric
from .output_schemas import build_photo_play_schema
from .persona_guard import (
    build_persona_leak_correction_note,
    clean_generated_text_artifact,
    collect_photo_play_output_texts,
    detect_author_persona_leak,
    find_duplicate_headline,
    is_copied_prompt_demo,
    strip_outer_book_quotes,
)
from .photo_play_helpers import (
    _VALID_ENCYCLOPEDIA_CARDS,
    _sanitize_photo_extra,
    build_diary_brief,
    cleanup_attachment_photo_plays,
    collect_avoid_repeat_texts,
    collect_other_mode_template_ids,
    collect_used_photo_headlines,
    list_attachment_photo_plays,
    load_owned_image_attachment,
    serialize_photo_play,
    sync_user_photo_plays,
    unreadable_message,
)
from .photo_prompts import PLAY_MODE_LABELS, build_single_photo_play_messages
from .prompt_template_service import (
    get_fallback_default_template,
    pick_random_template,
    snapshot_from_template,
)
from .runtime_guard import is_switch_draining, request_interactive_priority, track_model_call

_USER_LOCKS: Dict[int, asyncio.Lock] = {}
_GLOBAL_ACTIVE_COUNT = 0
PHOTO_PLAY_MAX_TOKENS_CAP = 1536


def _get_user_lock(user_id: int) -> asyncio.Lock:
    lock = _USER_LOCKS.get(user_id)
    if lock is None:
        lock = asyncio.Lock()
        _USER_LOCKS[user_id] = lock
    return lock


def _get_enabled_template(ai_db: Session, template_id: Optional[int]) -> Optional[AiPromptTemplate]:
    if not template_id:
        return None
    return (
        ai_db.query(AiPromptTemplate)
        .filter(AiPromptTemplate.id == int(template_id), AiPromptTemplate.is_enabled == True)
        .first()
    )


def resolve_photo_play_preference(
    ai_db: Session,
    existing: Optional[AiPhotoPlay],
    requested_mode: str,
    requested_template_id: Optional[int],
    allow_switch: bool,
) -> Tuple[str, Optional[int]]:
    """
    解析单图单花样独立风格偏好（彻底解耦日记级 child_last_template_*）：
    - 显式 fixed（且开关开启、模板启用）→ ('fixed', template_id)
    - 显式 random → ('random', None)
    - default / follow_default → 沿用该 (att, mode) 已存且仍启用的 fixed 偏好，否则一律 'random'。
    """
    if allow_switch:
        if requested_mode == "random":
            return "random", None
        if requested_mode == "fixed" and _get_enabled_template(ai_db, requested_template_id) is not None:
            return "fixed", int(requested_template_id)  # type: ignore[arg-type]
    if existing is not None:
        pref_mode = (getattr(existing, "preferred_template_mode", None) or "random").strip().lower()
        pref_tid = getattr(existing, "preferred_template_id", None)
        if pref_mode == "fixed" and _get_enabled_template(ai_db, pref_tid) is not None:
            return "fixed", int(pref_tid)
    return "random", None


def build_photo_play_inference_options(cfg) -> InferenceOptions:
    """构造看图互动推理参数：当全局为思考 default 时自动降档 low 压减隐藏思考耗时。"""
    opts = build_inference_options_from_config(cfg)
    if opts.thinking_mode == "default":
        return InferenceOptions(
            thinking_mode="low",
            use_json_format=opts.use_json_format,
            json_output_mode=opts.json_output_mode,
            temperature_min=opts.temperature_min,
            extra_body=opts.extra_body,
        )
    return opts


def _resolve_photo_template_instance(
    ai_db: Session,
    pref_mode: str,
    pref_tid: Optional[int],
    exclude_ids: Iterable[int],
) -> Optional[AiPromptTemplate]:
    if pref_mode == "fixed" and pref_tid:
        tpl = _get_enabled_template(ai_db, pref_tid)
        if tpl is not None:
            return tpl
    picked = pick_random_template(ai_db, exclude_template_ids=exclude_ids)
    return picked or get_fallback_default_template(ai_db)


def _pref_kwargs(item: Optional[AiPhotoPlay]) -> Dict[str, object]:
    if item is not None:
        pm = (getattr(item, "preferred_template_mode", None) or "random").strip().lower()
        pt = int(item.preferred_template_id) if (pm == "fixed" and item.preferred_template_id) else None
        return {
            "active_template_mode": "fixed" if pt else "random",
            "active_template_id": pt,
            "active_template_badge": item.template_badge_snapshot or "🎲 随机风格",
            "style_preference_source": "child_memory" if pt else "global_default",
            "default_template_badge": "🎲 随机风格",
        }
    return {
        "active_template_mode": "random",
        "active_template_id": None,
        "active_template_badge": "🎲 随机风格",
        "style_preference_source": "global_default",
        "default_template_badge": "🎲 随机风格",
    }


async def generate_or_get_photo_play(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    attachment_uuid: str,
    play_mode: PhotoPlayMode,
    force_refresh: bool = False,
    template_mode: str = "default",
    template_id: Optional[int] = None,
    *,
    bypass_user_lock: bool = False,
    exclude_failed_template_ids: Optional[Iterable[int]] = None,
    is_cancelled_fn: Optional[Callable[[], bool]] = None,
    on_template_picked: Optional[Callable[[Optional[int]], None]] = None,
    on_outcome_reason: Optional[Callable[[str], None]] = None,
    task_id: Optional[int] = None,
    force_requested: bool = False,
    is_interactive: bool = True,
) -> AiPhotoPlayResponse:
    """层 2 单图互动执行核心（同时服务队列 Worker 与兼容直调单元测试）。"""
    global _GLOBAL_ACTIVE_COUNT

    att, log = load_owned_image_attachment(main_db, user_id, attachment_uuid)
    cfg = get_or_init_config(ai_db)
    companion_name = get_companion_name(ai_db)
    allow_switch = bool(getattr(cfg, "allow_child_template_switch", True))
    effective_allow_switch = allow_switch or force_requested
    req_mode = template_mode if (effective_allow_switch and template_mode in ("default", "fixed", "random", "follow_default")) else "default"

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

    if existing is not None and not force_refresh and not bypass_user_lock:
        if req_mode == "default":
            return AiPhotoPlayResponse(
                ok=True, cached=True, companion_name=existing.companion_name_snapshot or companion_name,
                item=existing_dto, **_pref_kwargs(existing),  # type: ignore[arg-type]
            )
        if req_mode == "fixed" and template_id and existing.template_id == int(template_id):
            existing.preferred_template_mode = "fixed"
            existing.preferred_template_id = int(template_id)
            ai_db.add(existing)
            ai_db.commit()
            ai_db.refresh(existing)
            return AiPhotoPlayResponse(
                ok=True, cached=True, companion_name=existing.companion_name_snapshot or companion_name,
                item=serialize_photo_play(existing), **_pref_kwargs(existing),  # type: ignore[arg-type]
            )

    if not cfg.enabled or not is_user_ai_enabled(ai_db, user_id):
        return AiPhotoPlayResponse(
            ok=False, host_unavailable=True, companion_name=companion_name,
            message=f"{companion_name}当前正在休息，暂时不能生成新花样哦",
            item=existing_dto, **_pref_kwargs(existing),  # type: ignore[arg-type]
        )
    if not cfg.image_analysis_enabled:
        return AiPhotoPlayResponse(
            ok=False, host_unavailable=True, companion_name=companion_name,
            message=f"{companion_name}的看图小放大镜还没打开呢",
            item=existing_dto, **_pref_kwargs(existing),  # type: ignore[arg-type]
        )

    user_lock = _get_user_lock(user_id)
    if not bypass_user_lock and user_lock.locked():
        return AiPhotoPlayResponse(
            ok=False, busy=True, companion_name=companion_name,
            message=f"{companion_name}正在端详照片中，请稍等几秒再点哦",
            item=existing_dto, **_pref_kwargs(existing),  # type: ignore[arg-type]
        )

    async def _run_body() -> AiPhotoPlayResponse:
        global _GLOBAL_ACTIVE_COUNT
        if _GLOBAL_ACTIVE_COUNT >= max(1, int(cfg.max_concurrency or 1)):
            return AiPhotoPlayResponse(
                ok=False, busy=True, companion_name=companion_name,
                message=f"{companion_name}这会儿正在忙别的任务，稍后再来逗它吧",
                item=existing_dto, **_pref_kwargs(existing),  # type: ignore[arg-type]
            )

        encoded = await asyncio.to_thread(prepare_vision_image, att.file_path, 768, 80)
        if encoded.clarity_level == "unreadable" or not encoded.data_url:
            if on_outcome_reason is not None:
                on_outcome_reason("local_unreadable")
            return AiPhotoPlayResponse(
                ok=True, unreadable=True, companion_name=companion_name,
                message=unreadable_message(companion_name),
                item=existing_dto, **_pref_kwargs(existing),  # type: ignore[arg-type]
            )

        if is_switch_draining():
            return AiPhotoPlayResponse(
                ok=False, busy=True, companion_name=companion_name,
                message=f"{companion_name}正在切换新大脑，请几秒后再试吧",
                item=existing_dto, **_pref_kwargs(existing),  # type: ignore[arg-type]
            )

        health = await probe_health_cached(cfg.base_url, ttl_seconds=15.0, timeout=1.5)
        if not health.get("online") or not health.get("loaded"):
            return AiPhotoPlayResponse(
                ok=False, host_unavailable=True, companion_name=companion_name,
                message=f"{companion_name}正在打盹，醒来就能陪你玩啦",
                item=existing_dto, **_pref_kwargs(existing),  # type: ignore[arg-type]
            )
        if health.get("busy"):
            return AiPhotoPlayResponse(
                ok=False, busy=True, companion_name=companion_name,
                message=f"{companion_name}正在认真看别的东西，等一下再试吧",
                item=existing_dto, **_pref_kwargs(existing),  # type: ignore[arg-type]
            )

        eff_pref_mode, eff_pref_tid = resolve_photo_play_preference(
            ai_db, existing, req_mode, template_id, effective_allow_switch
        )
        other_tpl_ids = collect_other_mode_template_ids(ai_db, user_id, attachment_uuid, play_mode)
        exclude_ids: List[int] = list(other_tpl_ids)
        if existing is not None and existing.template_id:
            exclude_ids.append(int(existing.template_id))
        if exclude_failed_template_ids:
            exclude_ids.extend(int(x) for x in exclude_failed_template_ids if x)

        effective_template = _resolve_photo_template_instance(
            ai_db, eff_pref_mode, eff_pref_tid, exclude_ids
        )
        if on_template_picked is not None:
            on_template_picked(int(effective_template.id) if effective_template is not None else None)
        temperature = (
            float(effective_template.temp_photo_refresh if force_refresh else effective_template.temp_photo)
            if effective_template is not None
            else (0.5 if force_refresh else 0.35)
        )
        style_level = resolve_user_style_level(ai_db, user_id)
        diary_brief = build_diary_brief(ai_db, log)
        avoid_texts = collect_avoid_repeat_texts(
            ai_db, user_id, log.uuid, attachment_uuid, current_play_mode=play_mode
        )
        used_headlines = collect_used_photo_headlines(ai_db, user_id, log.uuid, attachment_uuid)
        messages = build_single_photo_play_messages(
            companion_name=companion_name,
            style_level=style_level,
            play_mode=play_mode,
            diary_brief=diary_brief,
            photo_title=(att.title or "").strip(),
            clarity_warn=(encoded.clarity_level == "low_clarity_warn"),
            clarity_reason=encoded.reason,
            avoid_repeat_texts=avoid_texts,
            image_data_url=encoded.data_url,
            ai_db=ai_db,
            template=effective_template,
        )

        photo_opts = build_photo_play_inference_options(cfg)
        max_tokens = min(PHOTO_PLAY_MAX_TOKENS_CAP, max(512, int(cfg.max_tokens or PHOTO_PLAY_MAX_TOKENS_CAP)))
        child_raw_text = (
            f"{diary_brief.get('title') or ''}\n{diary_brief.get('content_excerpt') or ''}\n"
            f"{diary_brief.get('own_thoughts') or ''}\n{att.title or ''}"
        )
        lens_label = PLAY_MODE_LABELS.get(play_mode, "万物开口说")
        headline = content_text = ""
        extra: Dict[str, object] = {}

        for _attempt in range(2):
            _GLOBAL_ACTIVE_COUNT += 1
            try:
                _sf = sessionmaker(autocommit=False, autoflush=False, bind=ai_db.get_bind())
                prio_cm = request_interactive_priority() if is_interactive else contextlib.nullcontext()
                with prio_cm, track_model_call("photo_play", str(cfg.model_name or ""), session_factory=_sf):
                    res = await call_chat_completion(
                        base_url=cfg.base_url, api_key=cfg.api_key, model_name=cfg.model_name,
                        messages=messages, max_tokens=max_tokens,
                        timeout_seconds=min(120, int(cfg.request_timeout_seconds or 120)),
                        temperature=temperature, inference_options=photo_opts,
                        expect_json=True, response_schema=build_photo_play_schema(play_mode),
                    )
            finally:
                _GLOBAL_ACTIVE_COUNT = max(0, _GLOBAL_ACTIVE_COUNT - 1)

            m_common = dict(
                task_id=(int(task_id) if task_id is not None else None),
                task_type="photo_play", user_id=user_id, duration_ms=res.duration_ms,
                prompt_tokens=res.prompt_tokens, completion_tokens=res.completion_tokens,
                reasoning_tokens=res.reasoning_tokens, http_status=res.http_status,
                template_id=(int(effective_template.id) if effective_template is not None else None),
                template_name=(effective_template.name if effective_template is not None else None),
                model_name=cfg.model_name, finish_reason=res.finish_reason,
                temperature=(res.effective_temperature if res.effective_temperature is not None else temperature),
                content_len=len(res.content or ""), commit=True,
            )
            if is_cancelled_fn is not None and is_cancelled_fn():
                return AiPhotoPlayResponse(ok=False, companion_name=companion_name, message="已停止本次生成", item=existing_dto, **_pref_kwargs(existing))  # type: ignore[arg-type]

            if not res.success:
                record_ai_run_metric(ai_db, **m_common, is_truncated=res.is_truncated, success=False, error_category=res.error_category)
                msg = f"{companion_name}正在打盹，醒来就能陪你玩啦" if res.error_category in ("offline", "timeout") else f"{companion_name}刚才走神了，待会儿再试试看吧"
                return AiPhotoPlayResponse(ok=False, host_unavailable=(res.error_category in ("offline", "loading")), companion_name=companion_name, message=msg, item=existing_dto, **_pref_kwargs(existing))  # type: ignore[arg-type]

            parsed = parse_json_object(res.content)
            if not parsed:
                record_ai_run_metric(ai_db, **m_common, is_truncated=res.is_truncated, success=False, error_category=("truncated_json" if res.is_truncated else "json_parse_error"))
                return AiPhotoPlayResponse(ok=False, companion_name=companion_name, message=f"{companion_name}组织语言卡壳了，再点一次试试吧", item=existing_dto, **_pref_kwargs(existing))  # type: ignore[arg-type]

            clarity = str(parsed.get("clarity") or "clear").strip().lower()
            content_text = clean_generated_text_artifact(parsed.get("content_text") or "")
            # 清晰度主导：只要本地预检通过且模型判 clear/partial 并给出有效正文，即便 skip_play 误置 true 亦采信
            if clarity == "unclear" or not content_text or is_copied_prompt_demo(content_text):
                record_ai_run_metric(ai_db, **m_common, is_truncated=res.is_truncated, success=False, error_category="model_abstain")
                if on_outcome_reason is not None:
                    on_outcome_reason("model_abstain")
                return AiPhotoPlayResponse(ok=True, unreadable=True, companion_name=companion_name, message=unreadable_message(companion_name), item=existing_dto, **_pref_kwargs(existing))  # type: ignore[arg-type]

            extra = _sanitize_photo_extra(parsed.get("extra"), play_mode=play_mode)
            raw_card_type = str(extra.get("card_type") or "").strip()
            if play_mode == "encyclopedia" and raw_card_type in _VALID_ENCYCLOPEDIA_CARDS:
                lens_label = raw_card_type
            else:
                lens_label = clean_generated_text_artifact(parsed.get("lens_label") or PLAY_MODE_LABELS.get(play_mode, "万物开口说"))[:32]
            headline = strip_outer_book_quotes(clean_generated_text_artifact(parsed.get("headline") or lens_label))[:64] or lens_label

            leaked = detect_author_persona_leak(effective_template, collect_photo_play_output_texts(headline, content_text, extra), child_raw_text)
            if leaked:
                record_ai_run_metric(ai_db, **m_common, is_truncated=False, success=False, error_category="persona_leak")
                if _attempt == 0:
                    messages[0]["content"] = str(messages[0]["content"]) + build_persona_leak_correction_note(leaked, companion_name)
                    continue
                if on_outcome_reason is not None:
                    on_outcome_reason("persona_leak")
                return AiPhotoPlayResponse(ok=False, companion_name=companion_name, message=f"{companion_name}刚才表达走了点神，马上换个角度重新写哦", item=existing_dto, **_pref_kwargs(existing))  # type: ignore[arg-type]

            if _attempt == 0 and used_headlines:
                dup_hl = find_duplicate_headline(headline, used_headlines)
                if dup_hl:
                    joined_hl = "、".join(f"《{h}》" for h in used_headlines[:6])
                    messages[0]["content"] = (
                        str(messages[0]["content"])
                        + f"\n【标题撞车纠偏】你刚才起的标题《{headline}》与同图旧标题《{dup_hl}》过于相似（已有标题：{joined_hl}）。"
                        "请彻底更换核心词，另拟一个视角新鲜、简短有趣的全新标题，并换一种全新的开头句式重写，仍须紧贴日记事实与合法 JSON。"
                    )
                    continue

            record_ai_run_metric(ai_db, **m_common, is_truncated=res.is_truncated, success=True, error_category=None)
            break

        tpl_snap = snapshot_from_template(effective_template)
        now = datetime.datetime.now()

        target_row = existing or AiPhotoPlay(
            user_id=user_id, log_uuid=log.uuid, attachment_uuid=attachment_uuid,
            play_mode=play_mode, created_at=now,
        )
        target_row.log_uuid = log.uuid
        target_row.lens_label = lens_label
        target_row.headline = headline
        target_row.content_text = content_text
        target_row.extra_json = json.dumps(extra, ensure_ascii=False)
        target_row.companion_name_snapshot = companion_name
        target_row.template_id = tpl_snap["template_id"]
        target_row.template_name_snapshot = str(tpl_snap["template_name_snapshot"])
        target_row.template_badge_snapshot = str(tpl_snap["template_badge_snapshot"])
        target_row.template_intro_snapshot = str(tpl_snap["template_intro_snapshot"])
        target_row.preferred_template_mode = eff_pref_mode
        target_row.preferred_template_id = eff_pref_tid if eff_pref_mode == "fixed" else None
        target_row.updated_at = now
        ai_db.add(target_row)
        ai_db.commit()
        ai_db.refresh(target_row)

        return AiPhotoPlayResponse(
            ok=True, cached=False, companion_name=companion_name,
            item=serialize_photo_play(target_row), **_pref_kwargs(target_row),  # type: ignore[arg-type]
        )

    if bypass_user_lock:
        return await _run_body()
    async with user_lock:
        return await _run_body()


_build_diary_brief = build_diary_brief
_collect_avoid_repeat_texts = collect_avoid_repeat_texts

__all__ = [
    "PHOTO_PLAY_MAX_TOKENS_CAP",
    "serialize_photo_play",
    "cleanup_attachment_photo_plays",
    "resolve_photo_play_preference",
    "build_photo_play_inference_options",
    "generate_or_get_photo_play",
    "list_attachment_photo_plays",
    "sync_user_photo_plays",
    "_build_diary_brief",
    "_collect_avoid_repeat_texts",
]
