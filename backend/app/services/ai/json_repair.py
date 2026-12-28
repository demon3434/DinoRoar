"""
大模型 JSON 输出多级容错修复与解析器。
专门应对 35B 级别模型在长中文点评内偶发输出未转义英文双引号、真实换行、
尾逗号或残留 <think> 思考标签导致的轻度不规范 JSON。
"""

import json
import re
from typing import Any, Dict, Optional

_THINK_BLOCK_RE = re.compile(r"<think>.*?</think>", re.DOTALL | re.IGNORECASE)
_CODE_FENCE_RE = re.compile(r"```(?:json)?\s*(.*?)\s*```", re.DOTALL | re.IGNORECASE)
_TRAILING_COMMA_RE = re.compile(r",\s*([}\]])")


def _try_loads_dict(text: str, strict: bool = True) -> Optional[Dict[str, Any]]:
    try:
        parsed = json.loads(text, strict=strict)
        return parsed if isinstance(parsed, dict) else None
    except Exception:
        return None


def _escape_unescaped_inner_quotes(text: str) -> str:
    """
    启发式修复 JSON 字符串值内部夹杂的未转义英文双引号：
    当处于字符串内部遇到未转义 `"` 时，仅当后续首个非空白字符不是
    JSON 结构终结符（`,` / `:` / `}` / `]`）且非结尾时，将其视为中文正文内引号并转义。
    """
    out: list[str] = []
    in_string = False
    escaped = False
    length = len(text)

    for idx, ch in enumerate(text):
        if not in_string:
            out.append(ch)
            if ch == '"':
                in_string = True
            continue

        if escaped:
            out.append(ch)
            escaped = False
            continue

        if ch == "\\":
            out.append(ch)
            escaped = True
            continue

        if ch == '"':
            look = idx + 1
            while look < length and text[look] in " \t\r\n":
                look += 1
            if look >= length or text[look] in ",:}]":
                in_string = False
                out.append(ch)
            else:
                out.append('\\"')
            continue

        out.append(ch)

    return "".join(out)


def parse_json_object(raw_text: str) -> Optional[Dict[str, Any]]:
    """
    强容错提取大模型返回的 JSON 对象：
    1. 剥离残留 `<think>...</think>` 与 Markdown 代码围栏；
    2. 依次尝试严格解析 -> `strict=False`（容忍控制字符/真实换行） -> 去尾逗号 -> 内部未转义引号修复。
    """
    cleaned = _THINK_BLOCK_RE.sub("", raw_text or "").strip()
    if not cleaned:
        return None

    fence_match = _CODE_FENCE_RE.search(cleaned)
    if fence_match:
        cleaned = fence_match.group(1).strip()

    parsed = _try_loads_dict(cleaned, strict=True)
    if parsed is not None:
        return parsed

    start = cleaned.find("{")
    end = cleaned.rfind("}")
    candidate = cleaned[start : end + 1] if (start != -1 and end > start) else cleaned

    for attempt_text in (
        candidate,
        _TRAILING_COMMA_RE.sub(r"\1", candidate),
    ):
        parsed = _try_loads_dict(attempt_text, strict=True)
        if parsed is not None:
            return parsed
        parsed = _try_loads_dict(attempt_text, strict=False)
        if parsed is not None:
            return parsed

    repaired = _TRAILING_COMMA_RE.sub(r"\1", _escape_unescaped_inner_quotes(candidate))
    parsed = _try_loads_dict(repaired, strict=False)
    if parsed is not None:
        return parsed

    return None

