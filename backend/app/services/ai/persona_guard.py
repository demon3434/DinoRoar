"""
写作伙伴风格无痕化用防穿帮守卫、受控解码文本清洗与内置模板指纹升级底座。
职责：
- 零硬编码（不写入任何具体作家名、键名或分类列表），动态读取 TOML 元数据与模板自身字段；
- 检出输出文案中意外泄露的作家本名、字号、尊称、代表作或原诗词名句（豁免孩子日记原文自带词）；
- 清洗受控解码偶发的尾部残余括号/引号碎字符、双重外层书名号与照抄提示词示范占位语；
- 计算内置文学模板规格指纹，支持存量旧版未定制内置模板自动升级并保护管理员定制修改。
"""

import hashlib
import json
import re
from typing import Any, Dict, List, Optional, Sequence, Set

from ...models_ai import AiPromptTemplate
from .prompt_registry import load_builtin_templates

BUILTIN_SYNC_FIELDS: tuple[str, ...] = (
    "name",
    "badge_emoji",
    "badge_label",
    "category",
    "author_intro",
    "core_persona",
    "diary_style_rule",
    "photo_style_rule",
    "comfort_guardrail",
    "sample_preview",
    "avoid_words",
    "temp_diary",
    "temp_photo",
    "temp_photo_refresh",
    "sort_order",
)

_FIELD_MAX_LENS: Dict[str, int] = {
    "name": 48,
    "badge_emoji": 16,
    "badge_label": 24,
    "category": 24,
    "author_intro": 160,
    "avoid_words": 255,
}
_FLOAT_FIELDS: Set[str] = {"temp_diary", "temp_photo", "temp_photo_refresh"}
_TERM_SPLIT_RE = re.compile(r"[,，、;；]+")
_CJK_NAME_RE = re.compile(r"^[\u4e00-\u9fff]{2,3}$")
_TRAILING_JSON_SYNTAX_RE = re.compile(r'[\s{}\[\],:"”\']+$')
_LEADING_ROLE_PREFIX_RE = re.compile(
    r'^(?:assistant|user|system|model|ai|bot|reply|tip|note|suggestion|summary|feedback|don|ok|sure|well)\s*[:：]\s*(?=[\u4e00-\u9fff“「（《])',
    re.IGNORECASE,
)
_CJK_ONLY_RE = re.compile(r"[\u4e00-\u9fff]+")
_PUNCT_ONLY_PLACEHOLDER_RE = re.compile(r'[\s.。…·\-_~～/]+')
_WORD_PLACEHOLDERS: Set[str] = {"略", "暂无"}
_SCHEMA_KEY_LEAK_RE = re.compile(
    r'^\s*["\']?[a-z][a-z0-9_]{2,28}["\']?\s*[\]\[]*\s*:\s*(?:null|true|false|[\s{}\[\],:"\'])*$',
    re.IGNORECASE,
)
_KNOWN_SCHEMA_KEY_PREFIX_RE = re.compile(
    r'^\s*["\']?(?:deep_discussion|highlight|questions|badges|issues|prompts|material|golden_phrases|photo_plays|visual_tags|reactions|skip_play|comfort_letter|response_mode|event_summary)["\']?\s*[:=\[\]{}]',
    re.IGNORECASE,
)

_COPIED_DEMO_MARKERS: tuple[str, ...] = (
    "简短俏皮回应",
    "贴合台词的自然俏皮回应",
    "1句贴合台词的俏皮回应",
    "1句贴合线索的俏皮回应",
    "说话主角名",
    "画面里开口说话的真实具体对象",
    "你盯上的真实线索",
    "画面里真实可见的具体细节线索",
    "1句短小知识或接地气点评",
    "1句紧贴本图的短小知识或接地气点评",
    "日常/幽默/温馨/小吐槽",
    "云层把最后一道橘光留给水面啦",
    "我盯着那双微微扬起的球鞋/握紧的话筒看了一秒",
    "右下角那串划掉又重算的竖式",
    "右下角那两笔胡须画得真有神气",
    "贴合台词的自然回应",
)


def _read_field(data_or_row: Any, field: str) -> Any:
    if isinstance(data_or_row, dict):
        return data_or_row.get(field)
    return getattr(data_or_row, field, None)


def _normalize_spec_value(field: str, val: Any) -> Any:
    if field in _FLOAT_FIELDS:
        try:
            return round(float(val if val is not None else 0.0), 4)
        except (TypeError, ValueError):
            return 0.0
    if field == "sort_order":
        try:
            return int(val if val is not None else 100)
        except (TypeError, ValueError):
            return 100
    text = str(val or "").strip()
    max_len = _FIELD_MAX_LENS.get(field)
    return text[:max_len] if max_len else text


def compute_builtin_spec_hash(data_or_row: Any) -> str:
    """计算内置文学模板 15 个同步字段的规范化 SHA-256 指纹（前 32 位）。"""
    payload = {field: _normalize_spec_value(field, _read_field(data_or_row, field)) for field in BUILTIN_SYNC_FIELDS}
    canonical = json.dumps(payload, sort_keys=True, ensure_ascii=False, separators=(",", ":"))
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()[:32]


def apply_builtin_spec_to_row(tpl: AiPromptTemplate, spec: Dict[str, Any]) -> None:
    """将 TOML 内置模板规格写入 ORM 行并同步刷新 builtin_spec_hash。"""
    for field in BUILTIN_SYNC_FIELDS:
        if field in spec:
            setattr(tpl, field, _normalize_spec_value(field, spec[field]))
    tpl.builtin_spec_hash = compute_builtin_spec_hash(spec)


def should_auto_upgrade_builtin_row(
    row: AiPromptTemplate,
    latest_hash: str,
    valid_categories: Set[str],
    legacy_categories: Set[str],
) -> bool:
    """
    判定存量内置模板是否允许启动时自动升级至最新 TOML 规格：
    - 已有 builtin_spec_hash：仅当行当前指纹与已存指纹完全一致（未被管理员改写）且异于最新版时升级；
    - 存量旧库 builtin_spec_hash 为空：仅当仍位于内置标准分类或历史旧默认分类时自动升级并补齐指纹，
      保留已被管理员移入自定义分类的记录。
    """
    stored_hash = (getattr(row, "builtin_spec_hash", None) or "").strip()
    if stored_hash:
        return compute_builtin_spec_hash(row) == stored_hash and stored_hash != latest_hash
    cur_cat = (getattr(row, "category", None) or "").strip()
    return cur_cat in (valid_categories | legacy_categories)


def clean_generated_text_artifact(text: Any) -> str:
    """去除首尾空白、误混英文角色前缀与受控解码粘连在末尾的多余 JSON 括号/逗号/未配对引号碎字符。"""
    s = str(text or "").strip()
    if not s:
        return ""
    s = _LEADING_ROLE_PREFIX_RE.sub("", s).strip()
    if not s:
        return ""
    m = _TRAILING_JSON_SYNTAX_RE.search(s)
    if not m:
        return s

    prefix = s[: m.start()]
    tail = s[m.start() :]
    open_curly = 0
    open_square = 0
    for ch in prefix:
        if ch == "{":
            open_curly += 1
        elif ch == "}" and open_curly > 0:
            open_curly -= 1
        elif ch == "[":
            open_square += 1
        elif ch == "]" and open_square > 0:
            open_square -= 1

    curly_stack: List[int] = []
    square_stack: List[int] = []
    cut_pos: Optional[int] = None
    for offset, ch in enumerate(tail):
        idx = m.start() + offset
        if ch == "{":
            curly_stack.append(idx)
        elif ch == "}":
            if curly_stack:
                curly_stack.pop()
            elif open_curly > 0:
                open_curly -= 1
            else:
                cut_pos = idx
                break
        elif ch == "[":
            square_stack.append(idx)
        elif ch == "]":
            if square_stack:
                square_stack.pop()
            elif open_square > 0:
                open_square -= 1
            else:
                cut_pos = idx
                break

    if cut_pos is None:
        unmatched = curly_stack + square_stack
        if unmatched:
            cut_pos = min(unmatched)

    if cut_pos is not None:
        s = s[:cut_pos].rstrip()

    while s:
        if s.endswith(","):
            s = s[:-1].rstrip()
        elif cut_pos is not None and s.endswith('"') and s.count('"') % 2 == 1:
            s = s[:-1].rstrip()
        else:
            break
    return s


def is_schema_key_leak(text: Any) -> bool:
    """识别模型受控解码误混入数组/正文中的 JSON Schema 键名碎片。"""
    raw = str(text or "").strip()
    if not raw:
        return False
    if _SCHEMA_KEY_LEAK_RE.match(raw) or _KNOWN_SCHEMA_KEY_PREFIX_RE.match(raw):
        return True
    cleaned = clean_generated_text_artifact(raw)
    if not cleaned:
        return False
    return bool(_SCHEMA_KEY_LEAK_RE.match(cleaned) or _KNOWN_SCHEMA_KEY_PREFIX_RE.match(cleaned))


def find_duplicate_headline(candidate: str, used_headlines: Sequence[str]) -> Optional[str]:
    """检测候选标题是否与同图已有标题相同、包含或中文 2-gram 重合率过高（>= 0.55）。"""
    cand = strip_outer_book_quotes(clean_generated_text_artifact(candidate))
    if not cand:
        return None
    cand_cjk = "".join(_CJK_ONLY_RE.findall(cand))
    cand_grams = {cand_cjk[i : i + 2] for i in range(len(cand_cjk) - 1)} if len(cand_cjk) >= 3 else set()
    for raw_old in used_headlines:
        old = strip_outer_book_quotes(clean_generated_text_artifact(raw_old))
        if not old:
            continue
        if cand == old:
            return old
        if len(cand) >= 4 and len(old) >= 4 and (cand in old or old in cand):
            return old
        old_cjk = "".join(_CJK_ONLY_RE.findall(old))
        if cand_grams and len(old_cjk) >= 3:
            old_grams = {old_cjk[i : i + 2] for i in range(len(old_cjk) - 1)}
            denom = min(len(cand_grams), len(old_grams))
            if denom > 0 and (len(cand_grams & old_grams) / float(denom)) >= 0.55:
                return old
    return None


def strip_outer_book_quotes(text: Any) -> str:
    """剥离字符串最外层成对多余书名号，避免拼接旧梗去重或渲染时出现《《...》》。"""
    s = str(text or "").strip()
    while len(s) >= 2 and s.startswith("《") and s.endswith("》"):
        depth = 0
        wraps_all = True
        for idx, ch in enumerate(s):
            if ch == "《":
                depth += 1
            elif ch == "》":
                depth -= 1
                if depth == 0 and idx < len(s) - 1:
                    wraps_all = False
                    break
        if wraps_all and depth == 0:
            s = s[1:-1].strip()
        else:
            break
    return s


def is_copied_prompt_demo(text: Any) -> bool:
    """检测输出文本是否原样照抄了提示词示范原句、占位提示或纯标点/省略号。"""
    s = str(text or "").strip()
    if not s:
        return False
    if s in _WORD_PLACEHOLDERS or _PUNCT_ONLY_PLACEHOLDER_RE.fullmatch(s):
        return True
    return any(marker in s for marker in _COPIED_DEMO_MARKERS)


def _lookup_builtin_leak_terms(template_key: str) -> List[str]:
    if not template_key:
        return []
    for item in load_builtin_templates():
        if str(item.get("template_key") or "").strip() == template_key:
            raw = str(item.get("persona_leak_terms") or "").strip()
            if not raw:
                return []
            return [p.strip() for p in _TERM_SPLIT_RE.split(raw) if p.strip()]
    return []


def collect_template_leak_terms(template: Optional[AiPromptTemplate]) -> List[str]:
    """零硬编码聚合当前模板对应的作家名号、派生尊称与 TOML 配置禁词列表。"""
    if template is None:
        return []
    terms: Set[str] = set()
    tpl_key = (getattr(template, "template_key", None) or "").strip()
    for t in _lookup_builtin_leak_terms(tpl_key):
        if len(t) >= 2:
            terms.add(t)

    badge = (getattr(template, "badge_label", None) or "").strip()
    name_prefix = (getattr(template, "name", None) or "").split("·")[0].strip()
    for label in (badge, name_prefix):
        if not label or len(label) < 2:
            continue
        terms.add(label)
        terms.add(f"{label}式")
        if "·" in label:
            compact = label.replace("·", "").strip()
            if len(compact) >= 2:
                terms.add(compact)
                terms.add(f"{compact}式")
        elif _CJK_NAME_RE.match(label):
            surname = label[0]
            terms.update({
                f"{label}先生",
                f"{label}老先生",
                f"{label}老爷爷",
                f"{label}老奶奶",
                f"{surname}老夫子",
                f"{surname}夫子",
                f"{surname}老先生",
            })
    return sorted(terms, key=len, reverse=True)


def detect_author_persona_leak(
    template: Optional[AiPromptTemplate],
    texts: Sequence[str],
    child_raw_text: str = "",
) -> Optional[str]:
    """扫描模型输出文本是否泄露作家名号/别称/代表作；孩子日记原文自带词自动豁免。"""
    if template is None:
        return None
    blob = "\n".join(str(t or "") for t in texts if t)
    if not blob:
        return None
    raw_ref = str(child_raw_text or "")
    for term in collect_template_leak_terms(template):
        if term in blob and term not in raw_ref:
            return term
    return None


def build_persona_leak_correction_note(leaked_term: str, companion_name: str) -> str:
    """构造穿帮即时纠偏指令，要求模型抹除作家名号与原诗词引用并保持神韵重写。"""
    cname = (companion_name or "小恐龙").strip() or "小恐龙"
    return (
        f"\n【紧急纠偏重写】你刚才的草稿误提了禁词「{leaked_term}」。"
        f"请牢记你的唯一身份是“{cname}”：必须彻底删去「{leaked_term}」以及任何作家姓名、字号、尊称、代表作书名或古诗词原句照搬，"
        "只暗中借用那种语言节奏与观察视角重新写出自然鲜活的原创表述，并严格输出合法 JSON。"
    )


def collect_diary_output_texts(
    summary: str,
    comfort_letter: str,
    issues: Sequence[Dict[str, Any]],
    prompts: Sequence[str],
    deep_disc: Optional[Dict[str, Any]],
    photo_plays: Sequence[Dict[str, Any]],
    golden_phrases: Sequence[Dict[str, Any]],
) -> List[str]:
    """汇总层 1 日记分析全部面向孩子展示的输出文本供穿帮扫描。"""
    out: List[str] = [summary, comfort_letter, *prompts]
    for it in issues:
        out.extend([str(it.get("issue") or ""), str(it.get("suggestion") or "")])
    if deep_disc:
        out.append(str(deep_disc.get("highlight") or ""))
        out.extend(str(q) for q in (deep_disc.get("questions") or []))
    for pp in photo_plays:
        out.extend([str(pp.get("headline") or ""), str(pp.get("bubble") or "")])
        for r in (pp.get("reactions") or []):
            out.append(str(r.get("reply") or ""))
    for gp in golden_phrases:
        out.extend([str(gp.get("phrase") or ""), str(gp.get("explanation") or "")])
    return out


def collect_photo_play_output_texts(headline: str, content_text: str, extra: Dict[str, Any]) -> List[str]:
    """汇总层 2 单图看图互动全部面向孩子展示的输出文本供穿帮扫描。"""
    out: List[str] = [headline, content_text]
    for key in ("speaker", "clue", "fun_fact", "mood_tag"):
        if extra.get(key):
            out.append(str(extra.get(key)))
    for r in (extra.get("reactions") or []):
        if isinstance(r, dict):
            out.extend([str(r.get("label") or ""), str(r.get("reply") or "")])
    return out


__all__ = [
    "BUILTIN_SYNC_FIELDS",
    "compute_builtin_spec_hash",
    "apply_builtin_spec_to_row",
    "should_auto_upgrade_builtin_row",
    "clean_generated_text_artifact",
    "strip_outer_book_quotes",
    "is_copied_prompt_demo",
    "is_schema_key_leak",
    "find_duplicate_headline",
    "collect_template_leak_terms",
    "detect_author_persona_leak",
    "build_persona_leak_correction_note",
    "collect_diary_output_texts",
    "collect_photo_play_output_texts",
]

