"""
素材淘金三模式检索服务（向后兼容旧 mode 与单标签参数）：
- tags（按标签找）：跳过主机探活，基于 5 维真实标签严格交集毫秒筛选并可同响应返回联动分面；
- keyword（搜关键词）：跳过主机探活、不叠加隐形标签，优先返回已分析素材并兜底命中未分析日记原文；
- prompt（作文要求）：支持 600 字长段作文要求，严格校白名单与单用户并发锁，融合词元命中与多样性候选池交大模型精排。
"""

import time
from typing import Any, Dict, List, Optional, Sequence, Tuple

from fastapi import HTTPException
from sqlalchemy.orm import Session

from ...models_ai import AiEssayMaterial
from ...schemas.ai import AiMaterialMatchItemDto, AiMaterialSearchResponse
from ..energy_boost.calculator import strip_sticker_tags
from .analyzer import parse_json_object
from .config_service import get_companion_name, get_or_init_config, is_user_ai_enabled, resolve_user_style_level
from .gateway import call_chat_completion, probe_health, probe_health_cached
from .runtime_guard import is_switch_draining, track_model_call
from sqlalchemy.orm import sessionmaker
from .gateway_options import build_inference_options_from_config
from .material_facets import compute_facets_from_materials, filter_materials_by_facets
from .material_raw_search import (
    build_analyzed_dto,
    collect_related_phrases,
    load_active_logs_map,
    query_fts_matches,
    record_search_metric,
    resolve_log_title,
    safe_json_list,
    search_raw_unanalyzed_diaries,
)
from .material_taxonomy import extract_search_terms, score_material_candidate
from .output_schemas import build_material_search_schema
from .prompts import build_material_search_messages

# 单用户并发深度检索内存互斥锁：防止重复连点打爆家庭内网主机
_IN_FLIGHT_AI_SEARCH_USERS: set[int] = set()


def _merge_tag_inputs(single_val: Optional[str], multi_vals: Optional[Sequence[str]]) -> List[str]:
    result: List[str] = []
    seen: set[str] = set()
    for raw in (*(multi_vals or ()), single_val or ""):
        clean = str(raw).strip().lstrip("#").strip()
        if clean and clean.lower() not in seen:
            seen.add(clean.lower())
            result.append(clean)
    return result


def _empty_miss_message(companion_name: str, query: str, has_filter: bool) -> str:
    clean_q = (query or "").strip()
    if clean_q:
        short_q = clean_q if len(clean_q) <= 24 else f"{clean_q[:24]}…"
        return f"{companion_name}翻遍了小本本，暂时没找到和「{short_q}」相关的日记，试试换个近义词吧！"
    if has_filter:
        return "暂时没有同时符合这些标签的日记，试试去掉一个标签再看看吧！"
    return f"{companion_name}翻遍了小本本，暂时没找到匹配的素材！"


def _build_diverse_prompt_candidates(
    scored_hits: List[Tuple[float, AiEssayMaterial, Any, List[str]]],
    active_materials: Sequence[AiEssayMaterial],
    log_map: Dict[str, Any],
    max_candidates: int = 15,
) -> List[Tuple[AiEssayMaterial, Any, List[str]]]:
    """为长段作文要求组建最多 15 篇候选池：先放词元命中，再用高含金量与跨题材多样性补足。"""
    picked = [(mat, log_row, matched) for _, mat, log_row, matched in scored_hits[:max_candidates]]
    if len(picked) >= max_candidates:
        return picked
    seen_uuids = {mat.log_uuid for mat, _, _ in picked}
    seen_themes: set[str] = set()
    remaining = [m for m in active_materials if m.log_uuid not in seen_uuids]
    for mat in remaining:
        themes = safe_json_list(mat.themes_json)
        if any(t not in seen_themes for t in themes):
            picked.append((mat, log_map[mat.log_uuid], []))
            seen_uuids.add(mat.log_uuid)
            seen_themes.update(themes)
            if len(picked) >= max_candidates:
                return picked
    for mat in remaining:
        if mat.log_uuid not in seen_uuids:
            picked.append((mat, log_map[mat.log_uuid], []))
            seen_uuids.add(mat.log_uuid)
            if len(picked) >= max_candidates:
                break
    return picked


def _resolve_search_kind(explicit_kind: Optional[str], mode: str, clean_query: str, has_tags: bool) -> str:
    if explicit_kind in ("tags", "keyword", "prompt"):
        return explicit_kind
    if mode == "ai" or (mode == "auto" and clean_query):
        return "prompt"
    return "tags" if (not clean_query and has_tags) else "keyword"


def _score_analyzed_materials(
    ai_db: Session,
    user_id: int,
    materials: Sequence[AiEssayMaterial],
    log_map: Dict[str, Any],
    primary_terms: List[str],
    synonym_terms: List[str],
) -> List[Tuple[float, AiEssayMaterial, Any, List[str]]]:
    fts_hits = query_fts_matches(ai_db, user_id, [*primary_terms, *synonym_terms[:6]])
    scored: List[Tuple[float, AiEssayMaterial, Any, List[str]]] = []
    for mat in materials:
        log_row = log_map[mat.log_uuid]
        score, matched = score_material_candidate(
            primary_terms=primary_terms, synonym_terms=synonym_terms,
            fts_hit=(mat.log_uuid in fts_hits), richness_score=float(mat.richness_score or 0.0),
            emotion_arcs=safe_json_list(mat.emotion_arcs_json), themes=safe_json_list(mat.themes_json),
            search_keywords=safe_json_list(getattr(mat, "search_keywords_json", "[]")),
            scenes=safe_json_list(getattr(mat, "scenes_json", "[]")),
            characters=safe_json_list(getattr(mat, "characters_json", "[]")),
            writing_points=safe_json_list(getattr(mat, "writing_points_json", "[]")),
            event_summary=mat.event_summary or "", key_details=safe_json_list(mat.key_details_json),
            log_title=log_row.title or "", clean_content=strip_sticker_tags(log_row.content),
            own_thoughts=log_row.own_thoughts or "", theme_filter=None, emotion_filter=None,
        )
        if score is not None:
            scored.append((score, mat, log_row, matched))
    scored.sort(key=lambda item: item[0], reverse=True)
    return scored


async def search_essay_materials(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    query: str,
    theme: Optional[str] = None,
    emotion_arc: Optional[str] = None,
    limit: int = 12,
    mode: str = "auto",
    search_kind: Optional[str] = None,
    emotion_arcs: Optional[Sequence[str]] = None,
    themes: Optional[Sequence[str]] = None,
    scenes: Optional[Sequence[str]] = None,
    characters: Optional[Sequence[str]] = None,
    keywords: Optional[Sequence[str]] = None,
    include_facets: bool = False,
    include_raw_logs: bool = True,
) -> AiMaterialSearchResponse:
    """执行三模式素材淘金检索（tags / keyword / prompt）。"""
    clean_query = (query or "").strip()
    sel_emotions = _merge_tag_inputs(emotion_arc, emotion_arcs)
    sel_themes = _merge_tag_inputs(theme, themes)
    sel_scenes = _merge_tag_inputs(None, scenes)
    sel_chars = _merge_tag_inputs(None, characters)
    sel_keywords = _merge_tag_inputs(None, keywords)
    has_tags = bool(sel_emotions or sel_themes or sel_scenes or sel_chars or sel_keywords)
    norm_mode = mode if mode in ("auto", "local", "ai") else "auto"
    kind = _resolve_search_kind(search_kind, norm_mode, clean_query, has_tags)

    if kind in ("keyword", "prompt") and not clean_query and not has_tags:
        detail = "请先描述一下你的需求哦" if kind == "prompt" else "请先输入关键词再搜索哦"
        raise HTTPException(status_code=400, detail=detail)

    started_ts = time.perf_counter()
    cfg = get_or_init_config(ai_db)
    companion_name = get_companion_name(ai_db)
    user_ai_enabled = is_user_ai_enabled(ai_db, user_id)

    all_materials = (
        ai_db.query(AiEssayMaterial)
        .filter(AiEssayMaterial.user_id == user_id)
        .order_by(AiEssayMaterial.richness_score.desc(), AiEssayMaterial.id.desc())
        .all()
    )
    log_map = load_active_logs_map(main_db, user_id, [m.log_uuid for m in all_materials])
    active_materials = [m for m in all_materials if m.log_uuid in log_map]
    analyzed_uuids = {m.log_uuid for m in active_materials}

    # 1. 按标签找（tags）：完全跳过主机探活，5 维严格交集 + 可选联动分面
    if kind == "tags":
        filtered = filter_materials_by_facets(
            active_materials, selected_emotion_arcs=sel_emotions, selected_themes=sel_themes,
            selected_scenes=sel_scenes, selected_characters=sel_chars, selected_keywords=sel_keywords,
        )
        matches = [build_analyzed_dto(m, log_map[m.log_uuid]) for m in filtered[:limit]]
        facets_resp = (
            compute_facets_from_materials(
                active_materials, selected_emotion_arcs=sel_emotions, selected_themes=sel_themes,
                selected_scenes=sel_scenes, selected_characters=sel_chars, selected_keywords=sel_keywords,
            )
            if include_facets else None
        )
        record_search_metric(ai_db, user_id, int((time.perf_counter() - started_ts) * 1000), success=True)
        return AiMaterialSearchResponse(
            companion_name=companion_name, search_kind="tags", search_mode="local", degraded=False,
            degraded_message=None if matches else _empty_miss_message(companion_name, "", has_tags),
            facets=facets_resp, matches=matches,
            related_phrases=collect_related_phrases(ai_db, user_id, [m.log_uuid for m in matches[:6]]),
        )

    primary_terms, synonym_terms = extract_search_terms(clean_query)
    use_tag_filter = (has_tags and kind != "keyword") or (has_tags and search_kind is None)
    base_pool = (
        filter_materials_by_facets(
            active_materials, selected_emotion_arcs=sel_emotions, selected_themes=sel_themes,
            selected_scenes=sel_scenes, selected_characters=sel_chars, selected_keywords=sel_keywords,
        )
        if use_tag_filter else active_materials
    )
    scored_hits = _score_analyzed_materials(ai_db, user_id, base_pool, log_map, primary_terms, synonym_terms)
    analyzed_top = [build_analyzed_dto(m, log_row, matched) for _, m, log_row, matched in scored_hits[:limit]]

    # 2. 搜关键词（keyword）：跳过探活，无隐形标签叠加，已分析优先 + 未分析日记原文兜底
    if kind == "keyword":
        raw_matches: List[AiMaterialMatchItemDto] = []
        if include_raw_logs and clean_query and len(analyzed_top) < limit:
            raw_matches = search_raw_unanalyzed_diaries(
                main_db, user_id, analyzed_uuids, primary_terms, synonym_terms, limit=limit - len(analyzed_top),
            )
        combined = analyzed_top + raw_matches
        record_search_metric(ai_db, user_id, int((time.perf_counter() - started_ts) * 1000), success=True)
        return AiMaterialSearchResponse(
            companion_name=companion_name, search_kind="keyword", search_mode="local", degraded=False,
            degraded_message=None if combined else _empty_miss_message(companion_name, clean_query, has_tags),
            raw_match_count=len(raw_matches), matches=combined,
            related_phrases=collect_related_phrases(ai_db, user_id, [m.log_uuid for m in analyzed_top[:6]]),
        )

    # 3. 作文要求（prompt）：严格白名单隔离 + 并发互斥锁 + 短缓存探活 + 多样性候选池
    if not active_materials:
        msg = (
            f"{companion_name}还没攒够你的素材档案，多写几篇日记后就能帮你按需求挑素材啦！"
            if user_ai_enabled else "目前还没有已整理好的历史素材档案（当前账号暂未开启新日记分析）"
        )
        return AiMaterialSearchResponse(
            companion_name=companion_name, search_kind="prompt", search_mode="local", degraded=False, degraded_message=msg,
        )

    if not user_ai_enabled:
        hint = (
            "当前暂未开启深度分析，已先为你按词库找到这些历史素材！"
            if analyzed_top else "当前暂未开启深度分析，且词库暂未找到匹配的历史素材，试试换到「搜关键词」或「按标签找」吧！"
        )
        return AiMaterialSearchResponse(
            companion_name=companion_name, search_kind="prompt", search_mode="local", degraded=True,
            degraded_message=hint, ai_search_available=False, host_online=False, host_loaded=False,
            matches=analyzed_top, related_phrases=collect_related_phrases(ai_db, user_id, [m.log_uuid for m in analyzed_top[:6]]),
        )

    if user_id in _IN_FLIGHT_AI_SEARCH_USERS:
        return AiMaterialSearchResponse(
            companion_name=companion_name, search_kind="prompt", search_mode="local", degraded=True,
            degraded_message=f"{companion_name}正在帮你认真翻找上一次的问题，请稍等一会儿再点哦！",
            ai_search_available=True, matches=analyzed_top,
            related_phrases=collect_related_phrases(ai_db, user_id, [m.log_uuid for m in analyzed_top[:6]]),
        )

    if is_switch_draining():
        record_search_metric(ai_db, user_id, 0, success=False, error_category="degraded_draining")
        return AiMaterialSearchResponse(
            companion_name=companion_name, search_kind="prompt", search_mode="local", degraded=True,
            degraded_message=f"{companion_name}正在切换新大脑，已先为你展示按词库找到的结果，稍后再试深度找素材吧！",
            ai_search_available=False, host_online=True, host_loaded=False, matches=analyzed_top,
            related_phrases=collect_related_phrases(ai_db, user_id, [m.log_uuid for m in analyzed_top[:6]]),
        )

    can_call_llm = bool((cfg.base_url or "").strip() and (cfg.model_name or "").strip())
    health = (
        await probe_health_cached(cfg.base_url, ttl_seconds=15.0, timeout=1.2, probe_fn=probe_health)
        if can_call_llm else {"online": False, "loaded": False}
    )
    host_online, host_loaded = bool(health.get("online")), bool(health.get("loaded"))
    if not can_call_llm or not host_online or not host_loaded:
        record_search_metric(ai_db, user_id, 0, success=False, error_category="degraded_offline")
        hint = (
            f"{companion_name}正在打盹，已先为你按词库找到这些相关日记，等它醒来后就能帮你写出详细的选材理由和写作提纲啦！"
            if analyzed_top else f"{companion_name}正在打盹，且词库暂时没找到相关日记，试试切换「按标签找」或「搜关键词」吧！"
        )
        return AiMaterialSearchResponse(
            companion_name=companion_name, search_kind="prompt", search_mode="local", degraded=True,
            degraded_message=hint, ai_search_available=False, host_online=host_online, host_loaded=host_loaded,
            matches=analyzed_top, related_phrases=collect_related_phrases(ai_db, user_id, [m.log_uuid for m in analyzed_top[:6]]),
        )

    deep_candidates = _build_diverse_prompt_candidates(scored_hits, base_pool, log_map, max_candidates=15)
    payload_candidates = [
        {
            "log_uuid": mat.log_uuid, "title": resolve_log_title(log_row.title, log_row.incident_date),
            "date": log_row.incident_date.strftime("%Y-%m-%d") if log_row.incident_date else "",
            "event_summary": mat.event_summary, "richness_grade": mat.richness_grade, "richness_score": mat.richness_score,
            "emotion_arcs": safe_json_list(mat.emotion_arcs_json), "themes": safe_json_list(mat.themes_json),
            "search_keywords": safe_json_list(getattr(mat, "search_keywords_json", "[]")),
            "scenes": safe_json_list(getattr(mat, "scenes_json", "[]")),
            "key_details": safe_json_list(mat.key_details_json), "skip_fluff_hints": safe_json_list(mat.skip_fluff_hints_json),
        }
        for mat, log_row, _ in deep_candidates
    ]
    llm_query = clean_query or f"符合标签：{' '.join([*sel_emotions, *sel_themes, *sel_scenes])}".strip()
    messages = build_material_search_messages(
        companion_name, resolve_user_style_level(ai_db, user_id), llm_query, payload_candidates, ai_db=ai_db
    )

    _IN_FLIGHT_AI_SEARCH_USERS.add(user_id)
    try:
        _sf = sessionmaker(autocommit=False, autoflush=False, bind=ai_db.get_bind())
        with track_model_call("material_search", str(cfg.model_name or ""), session_factory=_sf):
            res = await call_chat_completion(
                base_url=cfg.base_url, api_key=cfg.api_key, model_name=cfg.model_name, messages=messages,
                max_tokens=min(4096, int(cfg.max_tokens or 4096)), timeout_seconds=min(85, int(cfg.request_timeout_seconds or 180)),
                temperature=0.35, inference_options=build_inference_options_from_config(cfg),
                expect_json=True, response_schema=build_material_search_schema(),
            )
    finally:
        _IN_FLIGHT_AI_SEARCH_USERS.discard(user_id)

    parsed = parse_json_object(res.content) if res.success else None
    search_ok = bool(res.success and parsed)
    search_err = (
        res.error_category
        if not res.success
        else (None if parsed else ("truncated_json" if res.is_truncated else "json_parse_error"))
    )
    record_search_metric(
        ai_db=ai_db, user_id=user_id, duration_ms=res.duration_ms,
        prompt_tokens=res.prompt_tokens, completion_tokens=res.completion_tokens,
        reasoning_tokens=res.reasoning_tokens, is_truncated=res.is_truncated,
        http_status=res.http_status, success=search_ok, error_category=search_err,
        model_name=cfg.model_name, finish_reason=res.finish_reason,
        temperature=(res.effective_temperature if res.effective_temperature is not None else 0.35),
        content_len=len(res.content or ""),
    )
    if not parsed:
        return AiMaterialSearchResponse(
            companion_name=companion_name, search_kind="prompt", search_mode="local", degraded=True,
            degraded_message=f"{companion_name}刚才有点走神，已先为你展示按词库筛选的结果！",
            ai_search_available=True, host_online=True, host_loaded=True, matches=analyzed_top,
            related_phrases=collect_related_phrases(ai_db, user_id, [m.log_uuid for m in analyzed_top[:6]]),
        )

    valid_map = {mat.log_uuid: (mat, log_row, matched) for mat, log_row, matched in deep_candidates}
    ranked: List[AiMaterialMatchItemDto] = []
    seen: set[str] = set()
    for item in parsed.get("matches") or []:
        if not isinstance(item, dict):
            continue
        luuid = str(item.get("log_uuid") or "").strip()
        if luuid not in valid_map or luuid in seen:
            continue
        seen.add(luuid)
        mat, log_row, matched = valid_map[luuid]
        dto = build_analyzed_dto(mat, log_row, matched)
        dto.reason = str(item.get("reason") or "").strip()
        dto.suggested_section = str(item.get("suggested_section") or "").strip()
        if item.get("skip_fluff"):
            dto.skip_fluff = str(item.get("skip_fluff")).strip()
        ranked.append(dto)
        if len(ranked) >= limit:
            break

    outline = [str(step).strip() for step in (parsed.get("outline") or []) if str(step).strip()][:8]
    writing_tips = str(parsed.get("writing_tips") or "").strip()
    return AiMaterialSearchResponse(
        companion_name=companion_name, search_kind="prompt", search_mode="ai", degraded=False,
        degraded_message=None if ranked else (writing_tips or _empty_miss_message(companion_name, clean_query, has_tags)),
        ai_search_available=True, host_online=True, host_loaded=True, matches=ranked,
        outline=outline, writing_tips=writing_tips,
        related_phrases=collect_related_phrases(ai_db, user_id, [m.log_uuid for m in ranked[:6]]),
    )
