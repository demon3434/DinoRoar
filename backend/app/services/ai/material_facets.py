"""
素材淘金 5 维真实标签分面聚合与多选交集联动引擎。
仅统计当前用户未删除日记关联的 AiEssayMaterial，支持数百个真实标签去重计数、
跨组严格交集 matched_count 联动重算与行内标签关键词秒滤。
"""

import json
from typing import Dict, List, Optional, Sequence, Set, Tuple

from sqlalchemy.orm import Session

from ...models import Log
from ...models_ai import AiEssayMaterial
from ...schemas.ai import AiMaterialFacetItemDto, AiMaterialFacetsResponse


def _safe_str_list(raw: Optional[str]) -> List[str]:
    if not raw:
        return []
    try:
        parsed = json.loads(raw)
        if not isinstance(parsed, list):
            return []
        return [str(x).strip().lstrip("#").strip() for x in parsed if str(x).strip().lstrip("#").strip()]
    except Exception:
        return []


def _norm_selected(values: Optional[Sequence[str]]) -> List[str]:
    result: List[str] = []
    seen: Set[str] = set()
    for val in values or ():
        clean = str(val).strip().lstrip("#").strip()
        if not clean:
            continue
        key = clean.lower()
        if key in seen:
            continue
        seen.add(key)
        result.append(clean)
    return result


def extract_material_tag_sets(mat: AiEssayMaterial) -> Dict[str, Set[str]]:
    """
    从单条素材档案提取 5 维去重标签集合：
    - emotion_arcs / themes / scenes / characters 各自独立；
    - keywords 合并 search_keywords_json 与 writing_points_json，剔除已归入 scenes/characters 的重复词。
    """
    emotions = set(_safe_str_list(mat.emotion_arcs_json))
    themes = set(_safe_str_list(mat.themes_json))
    scenes = set(_safe_str_list(getattr(mat, "scenes_json", "[]")))
    characters = set(_safe_str_list(getattr(mat, "characters_json", "[]")))
    reserved_lower = {x.lower() for x in (*scenes, *characters)}
    raw_kw = _safe_str_list(getattr(mat, "search_keywords_json", "[]")) + _safe_str_list(
        getattr(mat, "writing_points_json", "[]")
    )
    keywords = {k for k in raw_kw if k.lower() not in reserved_lower}
    return {
        "emotion_arcs": emotions,
        "themes": themes,
        "scenes": scenes,
        "characters": characters,
        "keywords": keywords,
    }


def _matches_group_all(tag_set: Set[str], selected: Sequence[str]) -> bool:
    if not selected:
        return True
    lower_set = {x.lower() for x in tag_set}
    return all(sel.lower() in lower_set for sel in selected)


def filter_materials_by_facets(
    active_materials: Sequence[AiEssayMaterial],
    *,
    selected_emotion_arcs: Optional[Sequence[str]] = None,
    selected_themes: Optional[Sequence[str]] = None,
    selected_scenes: Optional[Sequence[str]] = None,
    selected_characters: Optional[Sequence[str]] = None,
    selected_keywords: Optional[Sequence[str]] = None,
) -> List[AiEssayMaterial]:
    """按 5 维已选标签执行严格交集（AND）筛选。"""
    sel_e = _norm_selected(selected_emotion_arcs)
    sel_t = _norm_selected(selected_themes)
    sel_s = _norm_selected(selected_scenes)
    sel_c = _norm_selected(selected_characters)
    sel_k = _norm_selected(selected_keywords)
    if not (sel_e or sel_t or sel_s or sel_c or sel_k):
        return list(active_materials)

    matched: List[AiEssayMaterial] = []
    for mat in active_materials:
        sets = extract_material_tag_sets(mat)
        if (
            _matches_group_all(sets["emotion_arcs"], sel_e)
            and _matches_group_all(sets["themes"], sel_t)
            and _matches_group_all(sets["scenes"], sel_s)
            and _matches_group_all(sets["characters"], sel_c)
            and _matches_group_all(sets["keywords"], sel_k)
        ):
            matched.append(mat)
    return matched


def _build_group_items(
    total_counts: Dict[str, int],
    matched_counts: Dict[str, int],
    display_names: Dict[str, str],
    selected: Sequence[str],
    tag_query_lower: str,
    max_items: Optional[int] = None,
) -> Tuple[List[AiMaterialFacetItemDto], int]:
    selected_lower = {s.lower() for s in selected}
    # 确保即使某些已选标签异常不在计数字典中，也不会丢失已选展示状态
    all_keys = set(total_counts.keys()) | selected_lower
    items: List[AiMaterialFacetItemDto] = []
    for key in all_keys:
        tag_label = display_names.get(key) or next((s for s in selected if s.lower() == key), key)
        total_cnt = int(total_counts.get(key, 0))
        is_sel = key in selected_lower
        if total_cnt <= 0 and not is_sel:
            continue
        if tag_query_lower and not is_sel and tag_query_lower not in tag_label.lower():
            continue
        items.append(
            AiMaterialFacetItemDto(
                tag=tag_label,
                count=total_cnt,
                matched_count=int(matched_counts.get(key, 0)),
                selected=is_sel,
            )
        )
    items.sort(key=lambda x: (-int(x.selected), -x.matched_count, -x.count, x.tag))
    raw_total = sum(1 for k, cnt in total_counts.items() if cnt > 0)
    if max_items is not None and len(items) > max_items:
        # 始终保留已选中项再按上限截取
        selected_items = [i for i in items if i.selected]
        unselected_items = [i for i in items if not i.selected]
        keep_unselected = max(0, max_items - len(selected_items))
        items = selected_items + unselected_items[:keep_unselected]
    return items, raw_total


def compute_facets_from_materials(
    active_materials: Sequence[AiEssayMaterial],
    *,
    selected_emotion_arcs: Optional[Sequence[str]] = None,
    selected_themes: Optional[Sequence[str]] = None,
    selected_scenes: Optional[Sequence[str]] = None,
    selected_characters: Optional[Sequence[str]] = None,
    selected_keywords: Optional[Sequence[str]] = None,
    tag_query: str = "",
    max_keywords: int = 300,
) -> AiMaterialFacetsResponse:
    """基于已过滤未删除日记的素材列表实时计算 5 维分面统计与交集计数。"""
    sel_e = _norm_selected(selected_emotion_arcs)
    sel_t = _norm_selected(selected_themes)
    sel_s = _norm_selected(selected_scenes)
    sel_c = _norm_selected(selected_characters)
    sel_k = _norm_selected(selected_keywords)
    q_lower = (tag_query or "").strip().lower()

    groups = ("emotion_arcs", "themes", "scenes", "characters", "keywords")
    total_counts: Dict[str, Dict[str, int]] = {g: {} for g in groups}
    matched_counts: Dict[str, Dict[str, int]] = {g: {} for g in groups}
    display_names: Dict[str, Dict[str, str]] = {g: {} for g in groups}

    filtered_count = 0
    for mat in active_materials:
        sets = extract_material_tag_sets(mat)
        in_filtered = (
            _matches_group_all(sets["emotion_arcs"], sel_e)
            and _matches_group_all(sets["themes"], sel_t)
            and _matches_group_all(sets["scenes"], sel_s)
            and _matches_group_all(sets["characters"], sel_c)
            and _matches_group_all(sets["keywords"], sel_k)
        )
        if in_filtered:
            filtered_count += 1
        for grp in groups:
            seen_in_doc: Set[str] = set()
            for raw_tag in sets[grp]:
                key = raw_tag.lower()
                if key in seen_in_doc:
                    continue
                seen_in_doc.add(key)
                display_names[grp].setdefault(key, raw_tag)
                total_counts[grp][key] = total_counts[grp].get(key, 0) + 1
                if in_filtered:
                    matched_counts[grp][key] = matched_counts[grp].get(key, 0) + 1

    e_items, e_raw = _build_group_items(total_counts["emotion_arcs"], matched_counts["emotion_arcs"], display_names["emotion_arcs"], sel_e, q_lower)
    t_items, t_raw = _build_group_items(total_counts["themes"], matched_counts["themes"], display_names["themes"], sel_t, q_lower)
    s_items, s_raw = _build_group_items(total_counts["scenes"], matched_counts["scenes"], display_names["scenes"], sel_s, q_lower)
    c_items, c_raw = _build_group_items(total_counts["characters"], matched_counts["characters"], display_names["characters"], sel_c, q_lower)
    k_limit = max(1, min(500, int(max_keywords or 300)))
    k_items, k_raw = _build_group_items(total_counts["keywords"], matched_counts["keywords"], display_names["keywords"], sel_k, q_lower, max_items=k_limit)

    return AiMaterialFacetsResponse(
        total_materials=len(active_materials),
        filtered_count=filtered_count,
        total_tag_count=e_raw + t_raw + s_raw + c_raw + k_raw,
        total_keywords_count=k_raw,
        emotion_arcs=e_items,
        themes=t_items,
        scenes=s_items,
        characters=c_items,
        keywords=k_items,
    )


def build_material_facets(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    *,
    selected_emotion_arcs: Optional[Sequence[str]] = None,
    selected_themes: Optional[Sequence[str]] = None,
    selected_scenes: Optional[Sequence[str]] = None,
    selected_characters: Optional[Sequence[str]] = None,
    selected_keywords: Optional[Sequence[str]] = None,
    tag_query: str = "",
    max_keywords: int = 300,
) -> AiMaterialFacetsResponse:
    """加载指定孩子未删除日记对应的素材档案并生成 5 维动态分面统计。"""
    all_materials = (
        ai_db.query(AiEssayMaterial)
        .filter(AiEssayMaterial.user_id == user_id)
        .all()
    )
    if not all_materials:
        return AiMaterialFacetsResponse()

    uuids = [m.log_uuid for m in all_materials]
    alive_uuids = {
        row[0]
        for row in main_db.query(Log.uuid)
        .filter(Log.uuid.in_(uuids), Log.user_id == user_id, Log.is_deleted == False)
        .all()
    }
    active_materials = [m for m in all_materials if m.log_uuid in alive_uuids]
    return compute_facets_from_materials(
        active_materials,
        selected_emotion_arcs=selected_emotion_arcs,
        selected_themes=selected_themes,
        selected_scenes=selected_scenes,
        selected_characters=selected_characters,
        selected_keywords=selected_keywords,
        tag_query=tag_query,
        max_keywords=max_keywords,
    )

