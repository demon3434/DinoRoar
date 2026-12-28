"""
素材淘金双层标签词典、轻量中文切词、儿童高频同义词扩展与多字段相关性评分模块。
设计原则：零额外模型内存占用，适用于玩客云（ARMv7 / 1GB RAM）毫秒级精准召回。
"""

import re
from typing import Any, Dict, List, Optional, Sequence, Tuple

# 前台受控标准主标签（情绪弧线）：严格收敛数量，防止未来手机端筛选胶囊膨胀
STANDARD_EMOTION_ARCS: List[str] = [
    "跌宕起伏",
    "先抑后扬",
    "温暖治愈",
    "遗憾反思",
    "紧张转释然",
    "委屈到理解",
    "开心得意",
    "平静日常",
]

# 前台受控标准主标签（题材大类）
STANDARD_THEMES: List[str] = [
    "写人",
    "记事",
    "校园趣事",
    "成长感悟",
    "亲情友情",
    "克服困难",
    "自然观察",
    "生活感悟",
]

# 常见自由标签别名 -> 受控标准主标签映射
_EMOTION_ALIAS_MAP: Dict[str, str] = {
    "起伏": "跌宕起伏",
    "一波三折": "跌宕起伏",
    "曲折": "跌宕起伏",
    "反转": "先抑后扬",
    "逆袭": "先抑后扬",
    "逆转": "先抑后扬",
    "温暖": "温暖治愈",
    "治愈": "温暖治愈",
    "感动": "温暖治愈",
    "暖心": "温暖治愈",
    "遗憾": "遗憾反思",
    "反思": "遗憾反思",
    "后悔": "遗憾反思",
    "愧疚": "遗憾反思",
    "紧张": "紧张转释然",
    "忐忑": "紧张转释然",
    "释然": "紧张转释然",
    "松口气": "紧张转释然",
    "委屈": "委屈到理解",
    "误会": "委屈到理解",
    "和解": "委屈到理解",
    "开心": "开心得意",
    "快乐": "开心得意",
    "高兴": "开心得意",
    "兴奋": "开心得意",
    "得意": "开心得意",
    "平静": "平静日常",
    "日常": "平静日常",
    "轻松": "平静日常",
}

_THEME_ALIAS_MAP: Dict[str, str] = {
    "人物": "写人",
    "写人": "写人",
    "叙事": "记事",
    "记事": "记事",
    "校园": "校园趣事",
    "学校": "校园趣事",
    "课堂": "校园趣事",
    "班级": "校园趣事",
    "趣事": "校园趣事",
    "幽默": "校园趣事",
    "成长": "成长感悟",
    "蜕变": "成长感悟",
    "感悟": "成长感悟",
    "生命教育": "成长感悟",
    "道理": "成长感悟",
    "亲情": "亲情友情",
    "家庭": "亲情友情",
    "父母": "亲情友情",
    "友情": "亲情友情",
    "友谊": "亲情友情",
    "朋友": "亲情友情",
    "同学": "亲情友情",
    "坚持": "克服困难",
    "困难": "克服困难",
    "挑战": "克服困难",
    "突破": "克服困难",
    "勇敢": "克服困难",
    "自然": "自然观察",
    "动物": "自然观察",
    "植物": "自然观察",
    "观察": "自然观察",
    "风景": "自然观察",
    "生活": "生活感悟",
    "日常": "生活感悟",
    "习惯": "生活感悟",
}

# 轻量儿童日记高频双向同义词群（纯内存结构，< 10KB）
CHILD_SYNONYM_GROUPS: Tuple[Tuple[str, ...], ...] = (
    ("疲劳", "疲惫", "累", "好累", "太累", "累坏了", "累死", "筋疲力尽", "没力气", "辛苦", "乏力", "好困", "犯困", "困倦", "喘不过气", "腿软"),
    ("开心", "高兴", "快乐", "兴奋", "雀跃", "喜悦", "得意", "笑得", "好玩", "有趣", "欢乐"),
    ("难过", "伤心", "委屈", "哭", "流泪", "眼泪", "失落", "沮丧", "低落", "难受", "心酸"),
    ("害怕", "紧张", "忐忑", "发抖", "心跳", "冒汗", "担心", "焦虑", "慌", "好怕", "生怕"),
    ("生气", "愤怒", "气呼呼", "发火", "吵架", "冷战", "矛盾", "赌气", "不理", "怨气"),
    ("坚持", "咬牙", "努力", "不放弃", "拼命", "忍住", "克服", "熬过去", "突破", "苦练"),
    ("温暖", "感动", "治愈", "善良", "关心", "照顾", "心疼", "安慰", "帮忙", "鼓励", "关爱", "疼爱"),
    ("小猫", "猫", "猫咪", "流浪猫", "小狗", "狗", "小狗子", "宠物", "小动物"),
    ("妈妈", "母亲", "老妈", "爸爸", "父亲", "老爸", "爸妈", "父母", "外婆", "奶奶", "爷爷", "外公"),
    ("朋友", "好朋友", "同学", "同桌", "伙伴", "闺蜜", "兄弟", "友谊", "友情"),
    ("老师", "班主任", "教练", "教室", "操场", "校园", "学校", "考试", "比赛", "运动会", "接力赛"),
    ("后悔", "遗憾", "抱歉", "对不起", "反思", "道歉", "愧疚", "吸取教训", "原谅", "和好"),
    ("勇敢", "胆大", "鼓起勇气", "迈出", "尝试", "挑战", "战胜"),
    ("粗心", "马虎", "忘带", "丢了", "搞错", "失误", "犯错"),
    ("暴雨", "下雨", "雨天", "打伞", "雨水", "淋湿", "雷声"),
)

# 预构建双向词表索引
_SYNONYM_INDEX: Dict[str, List[str]] = {}
for _grp in CHILD_SYNONYM_GROUPS:
    for _word in _grp:
        _bucket = _SYNONYM_INDEX.setdefault(_word, [])
        for _peer in _grp:
            if _peer != _word and _peer not in _bucket:
                _bucket.append(_peer)

_TOKEN_SPLIT_RE = re.compile(r"[\s,，。、；;！!？?：:\-\"'“”‘’（）()【】\[\]/]+")
_KEYWORD_DELIM_RE = re.compile(r"[、,，;；]+")
_CHINESE_RUN_RE = re.compile(r"[\u4e00-\u9fff]+")

# 检索停用短语：优先剥离自然语言提问外壳词，保留核心语义词
_STOP_PHRASES: Tuple[str, ...] = (
    "写一个", "写一篇", "帮我找", "找一篇", "找一下", "想找", "关于", "有关",
    "的一次", "一次", "让我", "令我", "使我", "的经历", "的故事", "的事情",
    "经历了", "经历", "故事", "事情", "时候", "心情", "感觉", "作文", "素材",
    "一下", "什么", "哪些", "如何", "怎么", "可以", "用来", "适合", "里面",
    "一篇", "一段", "一个", "一些", "有点", "非常", "特别", "比较",
)
_STOP_CHARS = set("的了着过是在有和与及把被向从对为而就都很也还又却之乎者也")


def normalize_keyword_list(raw: Any, max_items: int = 20, max_len: int = 24) -> List[str]:
    """清洗、按顿号/逗号/分号二次拆词并去重字符串词表（保持顺序）。"""
    if not isinstance(raw, list):
        return []
    result: List[str] = []
    seen: set[str] = set()
    for item in raw:
        for piece in _KEYWORD_DELIM_RE.split(str(item)):
            val = piece.strip().lstrip("#").strip()
            if not val:
                continue
            if len(val) > max_len:
                val = val[:max_len]
            key = val.lower()
            if key in seen:
                continue
            seen.add(key)
            result.append(val)
            if len(result) >= max_items:
                return result
    return result


def _map_to_controlled(raw: Any, allowed: Sequence[str], alias_map: Dict[str, str], max_items: int) -> List[str]:
    """将大模型输出的标签映射收敛至受控标准枚举，避免筛选胶囊爆炸。"""
    allowed_set = set(allowed)
    items = normalize_keyword_list(raw, max_items=max_items * 2, max_len=16)
    mapped: List[str] = []
    seen: set[str] = set()
    for item in items:
        chosen: Optional[str] = None
        if item in allowed_set:
            chosen = item
        else:
            for alias, canonical in alias_map.items():
                if alias in item:
                    chosen = canonical
                    break
        if chosen and chosen not in seen:
            seen.add(chosen)
            mapped.append(chosen)
        if len(mapped) >= max_items:
            break
    return mapped


def normalize_emotion_arcs(raw: Any, max_items: int = 4) -> List[str]:
    return _map_to_controlled(raw, STANDARD_EMOTION_ARCS, _EMOTION_ALIAS_MAP, max_items)


def normalize_themes(raw: Any, max_items: int = 5) -> List[str]:
    return _map_to_controlled(raw, STANDARD_THEMES, _THEME_ALIAS_MAP, max_items)


def _append_unique(target: List[str], seen: set[str], value: str) -> None:
    clean = value.strip()
    if not clean:
        return
    key = clean.lower()
    if key in seen:
        return
    seen.add(key)
    target.append(clean)


def _strip_shell_phrases(text: str) -> str:
    cleaned = text
    for phrase in _STOP_PHRASES:
        cleaned = cleaned.replace(phrase, " ")
    return cleaned


def _add_known_vocab_hits(segment: str, target: List[str], seen: set[str]) -> None:
    """在长中文片段中逆向匹配受控主标签与同义词词典词条。"""
    for vocab in (*STANDARD_EMOTION_ARCS, *STANDARD_THEMES):
        if vocab in segment:
            _append_unique(target, seen, vocab)
    for word in _SYNONYM_INDEX:
        if len(word) >= 2 and word in segment:
            _append_unique(target, seen, word)


def expand_synonym_terms(terms: Sequence[str], max_items: int = 24) -> List[str]:
    """根据双向同义词词典扩展查询词（排除已存在的原词）。"""
    base_lower = {t.strip().lower() for t in terms if t.strip()}
    expanded: List[str] = []
    seen: set[str] = set()
    for term in terms:
        clean = term.strip()
        if not clean:
            continue
        peers = _SYNONYM_INDEX.get(clean)
        if not peers:
            # 容错子串命中（如“好累啊”命中“好累”）
            for key, key_peers in _SYNONYM_INDEX.items():
                if len(key) >= 2 and key in clean:
                    for peer in key_peers:
                        if peer.lower() not in base_lower:
                            _append_unique(expanded, seen, peer)
            continue
        for peer in peers:
            if peer.lower() not in base_lower:
                _append_unique(expanded, seen, peer)
        if len(expanded) >= max_items:
            break
    return expanded[:max_items]


def extract_search_terms(query: str) -> Tuple[List[str], List[str]]:
    """
    轻量中文切词：返回 (primary_terms, expanded_synonyms)。
    - 先切分标点并剥离自然语言提问外壳词；
    - 保留短整词、受控主标签与词典命中词，并对 >= 4 字中文长片段切分 2~3 字滑窗词元；
    - 同步生成儿童高频同义词扩展列表，支撑零小模型近义召回。
    """
    raw_query = (query or "").strip()
    if not raw_query:
        return [], []

    primary: List[str] = []
    seen: set[str] = set()

    for part in _TOKEN_SPLIT_RE.split(raw_query):
        part = part.strip()
        if not part:
            continue
        if 2 <= len(part) <= 6:
            _append_unique(primary, seen, part)
        stripped = _strip_shell_phrases(part)
        for sub in _TOKEN_SPLIT_RE.split(stripped):
            sub = sub.strip()
            if not sub:
                continue
            if len(sub) >= 2:
                _append_unique(primary, seen, sub)
            for run in _CHINESE_RUN_RE.findall(sub):
                _add_known_vocab_hits(run, primary, seen)
                if len(run) == 1 and run not in _STOP_CHARS:
                    _append_unique(primary, seen, run)
                elif len(run) >= 4:
                    # 生成 2 字及少量 3 字滑窗，解决“心情跌宕起伏”等长句切词
                    for size in (2, 3):
                        for i in range(0, len(run) - size + 1):
                            gram = run[i : i + size]
                            if gram[0] in _STOP_CHARS or gram[-1] in _STOP_CHARS:
                                continue
                            _append_unique(primary, seen, gram)

    if not primary:
        _append_unique(primary, seen, raw_query)

    # 控制词元数量避免长输入放大遍历开销
    primary = primary[:16]
    synonyms = expand_synonym_terms(primary, max_items=24)
    return primary, synonyms


def _contains_term(text: str, term: str) -> bool:
    if not text or not term:
        return False
    return term.lower() in text.lower()


def score_material_candidate(
    *,
    primary_terms: Sequence[str],
    synonym_terms: Sequence[str],
    fts_hit: bool,
    richness_score: float,
    emotion_arcs: Sequence[str],
    themes: Sequence[str],
    search_keywords: Sequence[str],
    scenes: Sequence[str],
    characters: Sequence[str],
    writing_points: Sequence[str],
    event_summary: str,
    key_details: Sequence[str],
    log_title: str,
    clean_content: str,
    own_thoughts: str,
    theme_filter: Optional[str],
    emotion_filter: Optional[str],
) -> Tuple[Optional[float], List[str]]:
    """
    多字段融合加权打分器：
    - 若设置了受控主标签过滤且不匹配，直接淘汰；
    - 若输入了查询词（primary_terms 非空），则相关性必须 > 0 才允许入选，杜绝无关高分日记混入；
    - 仅在无查询词且有主标签筛选时，才直接按 richness_score 放行排序。
    """
    if theme_filter and not any(theme_filter in t for t in themes):
        return None, []
    if emotion_filter and not any(emotion_filter in a for a in emotion_arcs):
        return None, []

    if not primary_terms:
        return float(richness_score or 0.0), []

    tier_high = " ".join([log_title, " ".join(themes), " ".join(emotion_arcs), " ".join(search_keywords)])
    tier_mid = " ".join([" ".join(scenes), " ".join(characters), " ".join(writing_points), event_summary, " ".join(key_details)])
    tier_body = " ".join([clean_content, own_thoughts])

    relevance = 0.0
    matched: List[str] = []
    matched_seen: set[str] = set()

    if fts_hit:
        relevance += 1.5

    for term in primary_terms:
        hit = False
        if _contains_term(tier_high, term):
            relevance += 6.0 if term in (themes or ()) or term in (emotion_arcs or ()) else 5.0
            hit = True
        if _contains_term(tier_mid, term):
            relevance += 4.0
            hit = True
        if _contains_term(tier_body, term):
            relevance += 3.0
            hit = True
        if hit:
            _append_unique(matched, matched_seen, term)

    for syn in synonym_terms:
        if _contains_term(tier_high, syn):
            relevance += 3.0
            _append_unique(matched, matched_seen, f"近义·{syn}")
        elif _contains_term(tier_mid, syn):
            relevance += 2.5
            _append_unique(matched, matched_seen, f"近义·{syn}")
        elif _contains_term(tier_body, syn):
            relevance += 2.0
            _append_unique(matched, matched_seen, f"近义·{syn}")

    if relevance <= 0.0:
        return None, []

    # 相关性占绝对主导，十维含金量仅作微调 tie-breaker
    total_score = relevance + float(richness_score or 0.0) * 0.25
    return total_score, matched[:4]

