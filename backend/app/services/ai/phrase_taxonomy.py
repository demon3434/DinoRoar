"""
好词好句受控 7 大写法主分类归并词典与词/句形态识别纯函数模块。
零大模型重跑成本，将存量自由分类自动收敛至标准写法大类，并与 Android 端保持一致。
"""

import re
from typing import Literal, Optional, Tuple

PhraseKind = Literal["word", "sentence"]

# 受控 7 大写法主分类（纯中文无图标，双端零转换直传，图标由各端渲染层挂载）
STANDARD_PHRASE_CATEGORIES: Tuple[str, ...] = (
    "精炼好词",
    "画面景物",
    "动作神态",
    "心理感受",
    "修辞比喻",
    "对话金句",
    "表达润色",
)

# 按匹配优先级排列的别名关键词表
_CATEGORY_ALIAS_RULES: Tuple[Tuple[str, Tuple[str, ...]], ...] = (
    ("修辞比喻", ("修辞", "比喻", "拟人", "排比", "夸张", "设问", "反问", "对比", "通感")),
    ("动作神态", ("动作", "神态", "外貌", "举动", "姿态", "人物刻画")),
    ("心理感受", ("心理", "情绪", "感受", "心情", "内心", "真情", "抒情", "情感")),
    ("画面景物", ("画面", "景物", "环境", "场景", "风景", "感官", "细节", "外景", "氛围")),
    ("对话金句", ("对话", "语言", "金句", "点睛", "哲理", "感悟", "道理", "开头", "结尾", "升华")),
    ("精炼好词", ("好词", "佳词", "成语", "四字", "动词", "形容词", "叠词", "词汇", "用词")),
)

_WRAP_QUOTES = " \t\r\n\"'“”‘’《》「」『』【】()"
_SENTENCE_PUNCT_RE = re.compile(r"[。！？!?；;，,、：:]")
_WHITESPACE_RE = re.compile(r"\s+")


def normalize_phrase_category(raw_category: Optional[str], phrase: str = "") -> str:
    """将存量自由分类标签归并至 7 大受控标准写法主分类。"""
    clean = (raw_category or "").strip()
    if clean in STANDARD_PHRASE_CATEGORIES:
        return clean
    if clean:
        for canonical, keywords in _CATEGORY_ALIAS_RULES:
            if any(kw in clean for kw in keywords):
                return canonical
    # 若原分类为空或完全泛化，尝试依据极短好词形态兜底归入“精炼好词”
    if (not clean or clean in ("好词好句", "其他", "表达")) and phrase:
        stripped = phrase.strip(_WRAP_QUOTES)
        if stripped and len(stripped) <= 6 and not _SENTENCE_PUNCT_RE.search(stripped) and not _WHITESPACE_RE.search(stripped):
            return "精炼好词"
    return "表达润色"


def detect_phrase_kind(phrase: str, canonical_category: str = "") -> PhraseKind:
    """识别单条好词好句属于“word”（短词好词）还是“sentence”（精彩整句）。"""
    text = (phrase or "").strip(_WRAP_QUOTES)
    if not text:
        return "sentence"
    if _SENTENCE_PUNCT_RE.search(text) or len(text) > 12:
        return "sentence"
    if canonical_category == "精炼好词":
        return "word"
    if len(text) <= 8 and not _WHITESPACE_RE.search(text):
        return "word"
    return "sentence"


def normalize_phrase_key(phrase: str) -> str:
    """生成用于防重跑合并去重的归一化文本键（去除所有空白并转小写）。"""
    return _WHITESPACE_RE.sub("", (phrase or "").strip(_WRAP_QUOTES)).lower()

