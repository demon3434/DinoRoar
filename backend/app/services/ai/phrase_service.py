"""
好词好句本核心业务服务：
1. 批量关联主库未删除日记（真实标题与发生日期）及素材档案（受控题材/情绪），杜绝 N+1；
2. 零重跑受控 7 大写法归类与词/句形态识别；
3. 儿童同义词扩展检索与四维交集动态分面计数；
4. 严格按 user_id 隔离的收藏标星、软移除与防重跑智能合并保护。
"""

import datetime
from dataclasses import dataclass
from typing import Dict, List, Optional, Sequence, Tuple

from fastapi import HTTPException
from sqlalchemy.orm import Session

from ...models import Log
from ...models_ai import AiEssayMaterial, AiGoldenPhrase
from ...schemas.ai_phrases import (
    AiGoldenPhraseDeleteResponse,
    AiGoldenPhraseFacetItemDto,
    AiGoldenPhraseFacetsDto,
    AiGoldenPhraseItemDto,
    AiGoldenPhrasePageResponse,
    AiGoldenPhraseSyncResponse,
)
from .config_service import get_companion_name
from .material_raw_search import resolve_log_title, safe_json_list
from .material_taxonomy import (
    STANDARD_EMOTION_ARCS,
    STANDARD_THEMES,
    extract_search_terms,
    normalize_emotion_arcs,
    normalize_themes,
)
from .phrase_merge import refresh_diary_golden_phrases  # noqa: F401 统一重导出保持兼容
from .phrase_taxonomy import (
    STANDARD_PHRASE_CATEGORIES,
    detect_phrase_kind,
    normalize_phrase_category,
)


@dataclass
class _EnrichedPhrase:
    row: AiGoldenPhrase
    canonical_category: str
    phrase_kind: str
    diary_title: str
    incident_date: str
    diary_themes: List[str]
    diary_emotions: List[str]
    created_at_str: str
    favorited_at_str: Optional[str]


def _format_dt(dt: Optional[datetime.datetime]) -> str:
    return dt.strftime("%Y-%m-%d %H:%M:%S") if dt else ""


def _build_dto(item: _EnrichedPhrase, matched_terms: Optional[List[str]] = None) -> AiGoldenPhraseItemDto:
    r = item.row
    return AiGoldenPhraseItemDto(
        id=r.id,
        log_uuid=r.log_uuid,
        phrase=r.phrase,
        category=r.category or "",
        canonical_category=item.canonical_category,
        phrase_kind=item.phrase_kind,  # type: ignore[arg-type]
        source_type=r.source_type,
        explanation=r.explanation or "",
        diary_title=item.diary_title,
        incident_date=item.incident_date,
        diary_themes=list(item.diary_themes),
        diary_emotions=list(item.diary_emotions),
        is_favorite=bool(r.is_favorite),
        favorited_at=item.favorited_at_str,
        matched_terms=list(matched_terms or []),
        created_at=item.created_at_str,
    )


def _load_enriched_user_phrases(
    main_db: Session,
    ai_db: Session,
    user_id: int,
) -> List[_EnrichedPhrase]:
    """批量加载本人未隐藏好词好句并拼接真实日记出处与素材题材/情绪（排除已删除原日记）。"""
    rows = (
        ai_db.query(AiGoldenPhrase)
        .filter(AiGoldenPhrase.user_id == user_id, AiGoldenPhrase.is_hidden == False)
        .order_by(AiGoldenPhrase.id.desc())
        .all()
    )
    if not rows:
        return []

    uuids = list({r.log_uuid for r in rows if r.log_uuid})
    log_map: Dict[str, Tuple[Optional[str], Optional[datetime.date], bool]] = {}
    mat_map: Dict[str, Tuple[List[str], List[str]]] = {}
    if uuids:
        for l_uuid, l_title, l_date, l_deleted in (
            main_db.query(Log.uuid, Log.title, Log.incident_date, Log.is_deleted)
            .filter(Log.uuid.in_(uuids), Log.user_id == user_id)
            .all()
        ):
            log_map[l_uuid] = (l_title, l_date, bool(l_deleted))

        for m_uuid, m_themes, m_emotions in (
            ai_db.query(
                AiEssayMaterial.log_uuid,
                AiEssayMaterial.themes_json,
                AiEssayMaterial.emotion_arcs_json,
            )
            .filter(AiEssayMaterial.user_id == user_id, AiEssayMaterial.log_uuid.in_(uuids))
            .all()
        ):
            mat_map[m_uuid] = (safe_json_list(m_themes), safe_json_list(m_emotions))

    enriched: List[_EnrichedPhrase] = []
    for r in rows:
        log_info = log_map.get(r.log_uuid)
        # 若主库存在该日记且已被软删除，严格过滤不返回
        if log_info is not None and log_info[2]:
            continue
        created_str = _format_dt(r.created_at)
        if log_info is not None:
            l_title, l_date, _ = log_info
            diary_title = resolve_log_title(l_title, l_date)
            incident_date = l_date.strftime("%Y-%m-%d") if l_date else created_str[:10]
        else:
            # 兼容独立测试夹具中未插入主库 Log 的历史条目
            diary_title = "我的日记"
            incident_date = created_str[:10]

        raw_themes, raw_emotions = mat_map.get(r.log_uuid, ([], []))
        # 存量旧记录兜底归并至受控 8 大标准题材/情绪，避免标签无限发散
        themes = normalize_themes(raw_themes, max_items=5) or raw_themes
        emotions = normalize_emotion_arcs(raw_emotions, max_items=4) or raw_emotions
        canonical = normalize_phrase_category(r.category, r.phrase)
        kind = detect_phrase_kind(r.phrase, canonical)
        enriched.append(
            _EnrichedPhrase(
                row=r,
                canonical_category=canonical,
                phrase_kind=kind,
                diary_title=diary_title,
                incident_date=incident_date,
                diary_themes=themes,
                diary_emotions=emotions,
                created_at_str=created_str,
                favorited_at_str=_format_dt(r.favorited_at) if r.favorited_at else None,
            )
        )
    return enriched


# 单字多义排除词表：避免搜索疲惫义的“累”误中“积累 / 累计”等无关词
_POLYSEMY_EXCLUSIONS: Dict[str, Tuple[str, ...]] = {
    "累": ("积累", "累计", "累次", "连累", "拖累", "日积月累", "硕果累累"),
}


def _term_in_text(term_low: str, haystack: str) -> bool:
    if not term_low or term_low not in haystack:
        return False
    blocked = _POLYSEMY_EXCLUSIONS.get(term_low)
    if not blocked:
        return True
    cleaned = haystack
    for word in blocked:
        cleaned = cleaned.replace(word, "")
    return term_low in cleaned


def _match_query_terms(
    item: _EnrichedPhrase,
    primary_terms: Sequence[str],
    synonym_terms: Sequence[str],
) -> Tuple[bool, List[str]]:
    """使用原词与儿童同义词匹配卡片可见文本（正文/赏析/标准分类/原日记标题），不查隐藏原始分类。"""
    if not primary_terms and not synonym_terms:
        return True, []
    haystack = "\n".join(
        [item.row.phrase or "", item.row.explanation or "", item.canonical_category or "", item.diary_title or ""]
    ).lower()
    hits: List[str] = []
    seen: set[str] = set()
    for term in (*primary_terms, *synonym_terms):
        low = term.lower()
        if low and low not in seen and _term_in_text(low, haystack):
            seen.add(low)
            hits.append(term)
    return bool(hits), hits


def _matches_filters(
    item: _EnrichedPhrase,
    *,
    query_hit: bool,
    source_type: str = "",
    canonical_category: str = "",
    legacy_category: str = "",
    phrase_kind: str = "",
    theme: str = "",
    emotion_arc: str = "",
    skip_dim: str = "",
) -> bool:
    if skip_dim != "query" and not query_hit:
        return False
    if skip_dim != "source_type" and source_type:
        if source_type == "favorite":
            if not item.row.is_favorite:
                return False
        elif source_type in ("child_original", "companion_suggested"):
            if item.row.source_type != source_type:
                return False
    if skip_dim != "canonical_category" and canonical_category:
        if item.canonical_category != canonical_category:
            return False
    if skip_dim != "legacy_category" and legacy_category:
        raw_cat = (item.row.category or "").strip()
        if raw_cat != legacy_category and item.canonical_category != legacy_category:
            return False
    if skip_dim != "phrase_kind" and phrase_kind:
        if item.phrase_kind != phrase_kind:
            return False
    if skip_dim != "theme" and theme:
        if theme not in item.diary_themes:
            return False
    if skip_dim != "emotion_arc" and emotion_arc:
        if emotion_arc not in item.diary_emotions:
            return False
    return True


def _sort_enriched(
    entries: List[Tuple[_EnrichedPhrase, List[str]]],
    sort_by: str,
) -> None:
    if sort_by == "diary_date_asc":
        entries.sort(key=lambda pair: (pair[0].incident_date or pair[0].created_at_str[:10], pair[0].row.id))
    elif sort_by == "favorite_first":
        entries.sort(
            key=lambda pair: (
                int(bool(pair[0].row.is_favorite)),
                pair[0].favorited_at_str or "",
                pair[0].incident_date or pair[0].created_at_str[:10],
                pair[0].row.id,
            ),
            reverse=True,
        )
    else:
        entries.sort(
            key=lambda pair: (pair[0].incident_date or pair[0].created_at_str[:10], pair[0].row.id),
            reverse=True,
        )


def _build_facets(
    all_items: List[_EnrichedPhrase],
    hit_map: Dict[int, Tuple[bool, List[str]]],
    *,
    source_type: str,
    canonical_category: str,
    legacy_category: str,
    phrase_kind: str,
    theme: str,
    emotion_arc: str,
) -> AiGoldenPhraseFacetsDto:
    total_all = len(all_items)
    favorite_count = sum(1 for x in all_items if x.row.is_favorite)
    original_count = sum(1 for x in all_items if x.row.source_type == "child_original")
    suggested_count = sum(1 for x in all_items if x.row.source_type == "companion_suggested")

    def build_dim(
        dim_name: str,
        extractor,
        selected_val: str,
        order_hint: Optional[Sequence[str]] = None,
    ) -> List[AiGoldenPhraseFacetItemDto]:
        totals: Dict[str, int] = {}
        matched: Dict[str, int] = {}
        for item in all_items:
            q_hit = hit_map[item.row.id][0]
            keys = list(dict.fromkeys(extractor(item)))
            for k in keys:
                if not k:
                    continue
                totals[k] = totals.get(k, 0) + 1
            if _matches_filters(
                item,
                query_hit=q_hit,
                source_type=source_type,
                canonical_category=canonical_category,
                legacy_category=legacy_category,
                phrase_kind=phrase_kind,
                theme=theme,
                emotion_arc=emotion_arc,
                skip_dim=dim_name,
            ):
                for k in keys:
                    if k:
                        matched[k] = matched.get(k, 0) + 1
        all_keys = [k for k, cnt in totals.items() if cnt > 0]
        if selected_val and selected_val not in all_keys:
            all_keys.append(selected_val)
        if order_hint:
            hint_idx = {k: i for i, k in enumerate(order_hint)}
            all_keys.sort(key=lambda k: (hint_idx.get(k, 999), -totals.get(k, 0), k))
        else:
            all_keys.sort(key=lambda k: (-totals.get(k, 0), k))
        return [
            AiGoldenPhraseFacetItemDto(
                key=k,
                count=int(totals.get(k, 0)),
                matched_count=int(matched.get(k, 0)),
                selected=(k == selected_val),
            )
            for k in all_keys
        ]

    return AiGoldenPhraseFacetsDto(
        total_all=total_all,
        favorite_count=favorite_count,
        original_count=original_count,
        suggested_count=suggested_count,
        categories=build_dim(
            "canonical_category",
            lambda x: [x.canonical_category],
            canonical_category,
            order_hint=STANDARD_PHRASE_CATEGORIES,
        ),
        phrase_kinds=build_dim(
            "phrase_kind",
            lambda x: [x.phrase_kind],
            phrase_kind,
            order_hint=("word", "sentence"),
        ),
        themes=build_dim(
            "theme",
            lambda x: x.diary_themes,
            theme,
            order_hint=STANDARD_THEMES,
        ),
        emotion_arcs=build_dim(
            "emotion_arc",
            lambda x: x.diary_emotions,
            emotion_arc,
            order_hint=STANDARD_EMOTION_ARCS,
        ),
    )


def query_golden_phrases(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    *,
    page: int = 1,
    limit: int = 20,
    query: Optional[str] = None,
    category: Optional[str] = None,
    canonical_category: Optional[str] = None,
    source_type: Optional[str] = None,
    phrase_kind: Optional[str] = None,
    theme: Optional[str] = None,
    emotion_arc: Optional[str] = None,
    sort: str = "diary_date_desc",
) -> AiGoldenPhrasePageResponse:
    """四维深度联动检索、同义词召回与分页输出好词好句。"""
    all_items = _load_enriched_user_phrases(main_db, ai_db, user_id)
    clean_q = (query or "").strip()
    if clean_q:
        primary_terms, synonym_terms = extract_search_terms(clean_q)
        if clean_q not in primary_terms:
            primary_terms.insert(0, clean_q)
        synonym_terms = synonym_terms[:20]
    else:
        primary_terms, synonym_terms = [], []

    clean_src = (source_type or "").strip()
    if clean_src not in ("favorite", "child_original", "companion_suggested"):
        clean_src = ""
    clean_canon = (canonical_category or "").strip()
    clean_legacy_cat = (category or "").strip()
    clean_kind = (phrase_kind or "").strip()
    if clean_kind not in ("word", "sentence"):
        clean_kind = ""
    clean_theme = (theme or "").strip()
    clean_emotion = (emotion_arc or "").strip()

    hit_map: Dict[int, Tuple[bool, List[str]]] = {}
    filtered: List[Tuple[_EnrichedPhrase, List[str]]] = []
    for item in all_items:
        q_hit, hits = _match_query_terms(item, primary_terms, synonym_terms)
        hit_map[item.row.id] = (q_hit, hits)
        if _matches_filters(
            item,
            query_hit=q_hit,
            source_type=clean_src,
            canonical_category=clean_canon,
            legacy_category=clean_legacy_cat,
            phrase_kind=clean_kind,
            theme=clean_theme,
            emotion_arc=clean_emotion,
        ):
            filtered.append((item, hits))

    _sort_enriched(filtered, sort)
    total = len(filtered)
    start = (page - 1) * limit
    page_slice = filtered[start : start + limit]
    facets = _build_facets(
        all_items,
        hit_map,
        source_type=clean_src,
        canonical_category=clean_canon,
        legacy_category=clean_legacy_cat,
        phrase_kind=clean_kind,
        theme=clean_theme,
        emotion_arc=clean_emotion,
    )
    return AiGoldenPhrasePageResponse(
        total=total,
        page=page,
        limit=limit,
        companion_name=get_companion_name(ai_db),
        items=[_build_dto(item, hits) for item, hits in page_slice],
        facets=facets,
    )


def sync_all_golden_phrases(
    main_db: Session,
    ai_db: Session,
    user_id: int,
) -> AiGoldenPhraseSyncResponse:
    """全量同步本人未隐藏且原日记未删除的好词好句（突破百条截断）。"""
    all_items = _load_enriched_user_phrases(main_db, ai_db, user_id)
    pairs = [(item, []) for item in all_items]
    _sort_enriched(pairs, "diary_date_desc")
    return AiGoldenPhraseSyncResponse(
        companion_name=get_companion_name(ai_db),
        total=len(pairs),
        items=[_build_dto(item) for item, _ in pairs],
    )


def set_phrase_favorite(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    phrase_id: int,
    is_favorite: bool,
) -> AiGoldenPhraseItemDto:
    """切换单条好词好句的收藏星标（严格校验本人且未移除）。"""
    row = (
        ai_db.query(AiGoldenPhrase)
        .filter(
            AiGoldenPhrase.id == phrase_id,
            AiGoldenPhrase.user_id == user_id,
            AiGoldenPhrase.is_hidden == False,
        )
        .first()
    )
    if row is None:
        raise HTTPException(status_code=404, detail="没有找到这条好词好句")
    row.is_favorite = bool(is_favorite)
    row.favorited_at = datetime.datetime.now() if is_favorite else None
    ai_db.add(row)
    ai_db.commit()
    ai_db.refresh(row)

    enriched = _load_enriched_user_phrases(main_db, ai_db, user_id)
    target = next((x for x in enriched if x.row.id == phrase_id), None)
    if target is None:
        raise HTTPException(status_code=404, detail="原日记已删除")
    return _build_dto(target)


def soft_remove_phrase(
    ai_db: Session,
    user_id: int,
    phrase_id: int,
) -> AiGoldenPhraseDeleteResponse:
    """软移除单条好词好句（保留隐藏哨兵防重跑复现，不影响原日记）。"""
    row = (
        ai_db.query(AiGoldenPhrase)
        .filter(
            AiGoldenPhrase.id == phrase_id,
            AiGoldenPhrase.user_id == user_id,
            AiGoldenPhrase.is_hidden == False,
        )
        .first()
    )
    if row is None:
        raise HTTPException(status_code=404, detail="没有找到这条好词好句")
    row.is_hidden = True
    ai_db.add(row)
    ai_db.commit()
    return AiGoldenPhraseDeleteResponse(removed=True, id=phrase_id)
