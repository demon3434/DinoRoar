"""
未分析日记原文兜底检索与素材搜索轻量辅助模块。
- 本人最近 500 篇未分析未删除日记原文兜底检索与上下文摘要截取；
- 共享 FTS5 词元查询、活跃日记轻量投影、关联好词好句加载、DTO 组装与脱敏指标记账。
"""

import json
import re
from typing import Any, Dict, List, Optional, Sequence, Set

from sqlalchemy import text
from sqlalchemy.orm import Session

from ...ai_database import is_fts5_available
from ...models import Log
from ...models_ai import AiEssayMaterial, AiGoldenPhrase
from ...schemas.ai import AiGoldenPhraseItemDto, AiMaterialMatchItemDto
from ..energy_boost.calculator import strip_sticker_tags
from .metrics_recorder import record_ai_run_metric

MAX_RAW_SCAN_LOGS = 500
_WHITESPACE_RE = re.compile(r"\s+")


def safe_json_list(raw: Optional[str]) -> List[str]:
    if not raw:
        return []
    try:
        parsed = json.loads(raw)
        return [str(x) for x in parsed if str(x).strip()] if isinstance(parsed, list) else []
    except Exception:
        return []


def resolve_log_title(title: Optional[str], incident_date: Any) -> str:
    clean = (title or "").strip()
    if clean:
        return clean
    if incident_date:
        return f"{incident_date.strftime('%Y-%m-%d')} 日记"
    return "我的日记"


def load_active_logs_map(main_db: Session, user_id: int, uuids: List[str]) -> Dict[str, Any]:
    """轻量 5 列投影拉取本人未删除日记，防 N+1 与多媒体冗余加载。"""
    if not uuids:
        return {}
    rows = (
        main_db.query(Log.uuid, Log.title, Log.incident_date, Log.content, Log.own_thoughts)
        .filter(Log.uuid.in_(uuids), Log.user_id == user_id, Log.is_deleted == False)
        .all()
    )
    return {row.uuid: row for row in rows}


def query_fts_matches(ai_db: Session, user_id: int, keywords: List[str]) -> Set[str]:
    if not keywords or not is_fts5_available(ai_db):
        return set()
    safe_terms = [f'"{kw.replace(chr(34), "")}"' for kw in keywords[:10] if kw]
    if not safe_terms:
        return set()
    try:
        rows = ai_db.execute(
            text(
                "SELECT log_uuid FROM ai_essay_materials_fts "
                "WHERE user_id = :uid AND ai_essay_materials_fts MATCH :expr LIMIT 60"
            ),
            {"uid": str(user_id), "expr": " OR ".join(safe_terms)},
        ).fetchall()
        return {str(r[0]) for r in rows}
    except Exception:
        return set()


from .phrase_taxonomy import detect_phrase_kind, normalize_phrase_category


def collect_related_phrases(ai_db: Session, user_id: int, log_uuids: List[str]) -> List[AiGoldenPhraseItemDto]:
    if not log_uuids:
        return []
    rows = (
        ai_db.query(AiGoldenPhrase)
        .filter(
            AiGoldenPhrase.user_id == user_id,
            AiGoldenPhrase.log_uuid.in_(log_uuids),
            AiGoldenPhrase.is_hidden == False,
        )
        .order_by(AiGoldenPhrase.id.desc())
        .limit(8)
        .all()
    )
    items: List[AiGoldenPhraseItemDto] = []
    for r in rows:
        canonical = normalize_phrase_category(r.category, r.phrase)
        items.append(
            AiGoldenPhraseItemDto(
                id=r.id,
                log_uuid=r.log_uuid,
                phrase=r.phrase,
                category=r.category,
                canonical_category=canonical,
                phrase_kind=detect_phrase_kind(r.phrase, canonical),
                source_type=r.source_type,
                explanation=r.explanation,
                is_favorite=bool(r.is_favorite),
                favorited_at=r.favorited_at.strftime("%Y-%m-%d %H:%M:%S") if r.favorited_at else None,
                created_at=r.created_at.strftime("%Y-%m-%d %H:%M:%S") if r.created_at else "",
            )
        )
    return items


def build_analyzed_dto(
    mat: AiEssayMaterial,
    log_row: Any,
    matched_terms: Optional[List[str]] = None,
) -> AiMaterialMatchItemDto:
    skip_hints = safe_json_list(mat.skip_fluff_hints_json)
    return AiMaterialMatchItemDto(
        log_uuid=mat.log_uuid,
        title=resolve_log_title(log_row.title, log_row.incident_date),
        incident_date=log_row.incident_date.strftime("%Y-%m-%d") if log_row.incident_date else "",
        event_summary=mat.event_summary or "",
        richness_score=round(float(mat.richness_score or 0.0), 2),
        richness_grade=mat.richness_grade or "NORMAL",
        source_type="analyzed",
        excerpt="",
        emotion_arcs=safe_json_list(mat.emotion_arcs_json),
        themes=safe_json_list(mat.themes_json),
        key_details=safe_json_list(mat.key_details_json),
        matched_terms=list(matched_terms or []),
        reason="",
        suggested_section="",
        skip_fluff="；".join(skip_hints[:2]) if skip_hints else "",
    )


def record_search_metric(
    ai_db: Session,
    user_id: int,
    duration_ms: int,
    success: bool,
    error_category: Optional[str] = None,
    prompt_tokens: int = 0,
    completion_tokens: int = 0,
    reasoning_tokens: int = 0,
    is_truncated: bool = False,
    http_status: int = 0,
    model_name: Optional[str] = None,
    temperature: Optional[float] = None,
    finish_reason: Optional[str] = None,
    content_len: Optional[int] = None,
) -> None:
    record_ai_run_metric(
        ai_db, task_type="material_search", user_id=user_id,
        duration_ms=duration_ms, prompt_tokens=prompt_tokens,
        completion_tokens=completion_tokens, reasoning_tokens=reasoning_tokens,
        is_truncated=is_truncated, http_status=http_status,
        success=success, error_category=error_category,
        model_name=model_name, temperature=temperature,
        finish_reason=finish_reason, content_len=content_len, commit=True,
    )


def build_match_excerpt(text_val: str, terms: Sequence[str], max_len: int = 86) -> str:
    """围绕首个命中词截取 60~90 字可读摘要片段。"""
    cleaned = _WHITESPACE_RE.sub(" ", (text_val or "").strip())
    if not cleaned:
        return ""
    if len(cleaned) <= max_len:
        return cleaned

    lower_text = cleaned.lower()
    hit_pos = -1
    for term in terms:
        norm = (term or "").replace("近义·", "").strip().lower()
        if not norm:
            continue
        idx = lower_text.find(norm)
        if idx >= 0:
            hit_pos = idx
            break

    if hit_pos < 0:
        return cleaned[:max_len].rstrip() + "…"
    half = max_len // 3
    start = max(0, hit_pos - half)
    end = min(len(cleaned), start + max_len)
    if end - start < max_len:
        start = max(0, end - max_len)
    return f"{'…' if start > 0 else ''}{cleaned[start:end].strip()}{'…' if end < len(cleaned) else ''}"


def search_raw_unanalyzed_diaries(
    main_db: Session,
    user_id: int,
    excluded_uuids: Set[str],
    primary_terms: Sequence[str],
    synonym_terms: Sequence[str],
    limit: int = 8,
) -> List[AiMaterialMatchItemDto]:
    """扫描本人未删除且未生成素材档案的近期日记，返回严格相关性命中的原文条目。"""
    if not primary_terms or limit <= 0:
        return []
    rows = (
        main_db.query(Log.uuid, Log.title, Log.incident_date, Log.content, Log.own_thoughts)
        .filter(Log.user_id == user_id, Log.is_deleted == False)
        .order_by(Log.incident_date.desc(), Log.id.desc())
        .limit(MAX_RAW_SCAN_LOGS)
        .all()
    )
    scored: List[tuple[float, Any, List[str], str]] = []
    for row in rows:
        if row.uuid in excluded_uuids:
            continue
        title_txt = (row.title or "").strip()
        body_txt = strip_sticker_tags(row.content)
        thoughts_txt = (row.own_thoughts or "").strip()
        combined = " ".join(p for p in (body_txt, thoughts_txt) if p)
        title_low, body_low = title_txt.lower(), combined.lower()

        relevance = 0.0
        matched: List[str] = []
        matched_seen: Set[str] = set()
        for term in primary_terms:
            t_low = term.lower()
            hit = False
            if t_low in title_low:
                relevance += 5.0
                hit = True
            if t_low in body_low:
                relevance += 3.0
                hit = True
            if hit and t_low not in matched_seen:
                matched_seen.add(t_low)
                matched.append(term)
        for syn in synonym_terms:
            s_low = syn.lower()
            if s_low in title_low or s_low in body_low:
                relevance += 3.0 if s_low in title_low else 2.0
                label = f"近义·{syn}"
                if label.lower() not in matched_seen:
                    matched_seen.add(label.lower())
                    matched.append(label)
        if relevance <= 0.0:
            continue
        scored.append((relevance, row, matched[:4], build_match_excerpt(combined or title_txt, matched, 86)))

    scored.sort(key=lambda item: item[0], reverse=True)
    return [
        AiMaterialMatchItemDto(
            log_uuid=row.uuid,
            title=resolve_log_title(row.title, row.incident_date),
            incident_date=row.incident_date.strftime("%Y-%m-%d") if row.incident_date else "",
            event_summary="", excerpt=excerpt, source_type="raw_diary",
            richness_score=0.0, richness_grade="", emotion_arcs=[], themes=[],
            key_details=[], matched_terms=matched, reason="", suggested_section="", skip_fluff="",
        )
        for _, row, matched, excerpt in scored[:limit]
    ]
