"""
情绪熔断低落信号预筛与跨时空历史治愈记忆轻捞取服务。
原则：
1. 零额外大模型调用，仅使用一条轻量本地 SQL 检索本人历史素材；
2. 明确区分真实负面情绪与搞笑夸张/身体累，防尬安慰；
3. 历史治愈记忆强制执行题材/人物/关键词相关性门控，交集为 0 绝不强行注入。
"""

import json
import re
from typing import List, Optional, Sequence

from sqlalchemy.orm import Session

from ...models_ai import AiEssayMaterial
from .material_taxonomy import extract_search_terms

_HEALING_ARCS = ("先抑后扬", "克服困难", "紧张转释然", "委屈到理解", "温暖治愈")

# 明显搞笑夸张或纯身体疲惫表达（命中时不当作情绪熔断信号）
_PLAYFUL_HYPERBOLE_PATTERNS = (
    re.compile(r"累死[啦了啊]?\s*[哈呵嘻~～!！]"),
    re.compile(r"笑死[啦了啊我]?"),
    re.compile(r"困死[啦了啊]?\s*[哈呵嘻]"),
    re.compile(r"饿死[啦了啊]?\s*[哈呵嘻]"),
    re.compile(r"气死[啦了啊我]?\s*[哈呵嘻]"),
    re.compile(r"哈哈[哈]*"),
)

# 真实低落、委屈、挫败、孤独或危机词表
_DISTRESS_KEYWORDS: tuple[str, ...] = (
    "委屈", "难过", "伤心", "哭了", "掉眼泪", "流泪", "好想哭", "崩溃", "孤单",
    "孤独", "没人理", "讨厌自己", "我好笨", "好没用", "好失望", "挫败", "失败",
    "被冤枉", "误会我", "欺负", "排挤", "吵架", "冷战", "好害怕", "睡不着",
    "压力好大", "撑不住", "不想上学", "不想活", "伤害自己", "绝望", "心寒",
    "生气", "好气", "烦死", "郁闷", "心情不好", "低落", "失落", "难受", "愧疚",
    "后悔", "自责", "怕黑", "被批评", "挨骂", "挨打",
)


def _strip_playful_hyperbole(text: str) -> str:
    cleaned = text or ""
    for pat in _PLAYFUL_HYPERBOLE_PATTERNS:
        cleaned = pat.sub(" ", cleaned)
    return cleaned


def has_low_mood_signal(
    mood_score: Optional[int],
    mood_label: Optional[str],
    text: str,
) -> bool:
    """
    轻量预判当前日记是否可能存在低落/委屈情绪信号（仅决定是否轻捞历史治愈素材，
    最终是否触发 comfort 暖心模式仍由大模型结合完整语义与悄悄话综合判断）。
    """
    merged = (text or "").strip()
    if any(kw in merged for kw in _DISTRESS_KEYWORDS):
        return True

    # 若文本充满明显搞笑哈哈语气，且仅轻度抱怨身体累，不轻率预判为低落
    has_laugh = bool(re.search(r"哈{2,}|嘻{2,}|笑死", merged))
    stripped = _strip_playful_hyperbole(merged)
    if has_laugh and not any(kw in stripped for kw in _DISTRESS_KEYWORDS):
        if mood_score is not None and mood_score >= 4:
            return False

    if mood_score is not None and int(mood_score) <= 3:
        return True

    if mood_label:
        low_labels = ("伤心", "难过", "哭", "生气", "愤怒", "害怕", "焦虑", "委屈", "遗憾", "低落", "烦", "沮丧")
        if any(lbl in str(mood_label) for lbl in low_labels):
            return True

    return False


def _safe_json_list(raw: Optional[str]) -> List[str]:
    if not raw:
        return []
    try:
        data = json.loads(raw)
        if isinstance(data, list):
            return [str(x).strip() for x in data if str(x).strip()]
    except Exception:
        pass
    return []


def find_related_healing_memories(
    ai_db: Session,
    user_id: int,
    current_log_uuid: str,
    text: str,
    persons: Sequence[str] = (),
    limit: int = 2,
) -> List[str]:
    """
    从当前孩子本人历史素材档案中，筛选带有“波折转释然/克服困难/先抑后扬”弧线，
    且与当前日记题材、人物或关键词存在真实交集的摘要（最多 limit 条，每条 ≤ 80 字）。
    无交集时返回空数组，严禁硬塞无关往事。
    """
    primary_terms, syn_terms = extract_search_terms((text or "")[:200])
    person_names: List[str] = []
    for p in persons:
        name = str(p).split("（", 1)[0].split("(", 1)[0].strip()
        if name and len(name) >= 1:
            person_names.append(name)

    match_tokens = {t.lower() for t in (*primary_terms, *syn_terms) if len(t) >= 2}
    person_tokens = {p.lower() for p in person_names if len(p) >= 2}
    if not match_tokens and not person_tokens:
        return []

    rows = (
        ai_db.query(AiEssayMaterial)
        .filter(
            AiEssayMaterial.user_id == user_id,
            AiEssayMaterial.log_uuid != current_log_uuid,
        )
        .order_by(AiEssayMaterial.updated_at.desc(), AiEssayMaterial.id.desc())
        .limit(80)
        .all()
    )

    scored: List[tuple[float, str]] = []
    for row in rows:
        summary = (row.event_summary or "").strip()
        if not summary:
            continue
        arcs = _safe_json_list(row.emotion_arcs_json)
        themes = _safe_json_list(row.themes_json)
        if not any(arc in _HEALING_ARCS for arc in arcs) and "克服困难" not in themes:
            continue

        chars = _safe_json_list(row.characters_json)
        keywords = _safe_json_list(row.search_keywords_json)
        points = _safe_json_list(row.writing_points_json)
        haystack = " ".join([summary, *themes, *chars, *keywords, *points]).lower()

        score = 0.0
        for ptok in person_tokens:
            if ptok in haystack:
                score += 3.0
        for tok in match_tokens:
            if tok in haystack:
                score += 1.5
        if score <= 0.0:
            continue

        clipped = summary[:80] + ("…" if len(summary) > 80 else "")
        scored.append((score, clipped))

    scored.sort(key=lambda item: item[0], reverse=True)
    return [item[1] for item in scored[: max(1, limit)]]

