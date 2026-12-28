"""
写作伙伴双档案与看图彩蛋字段安全归一化、违禁词过滤与槽位映射模块。
职责：从 analyzer.py 剥离纯数据清洗与校验逻辑，保证 analyzer.py 精简可读（<= 500 行）。
"""

import logging
import re
from typing import Any, Dict, List, Optional, Sequence, Tuple

from sqlalchemy.orm import Session

from ...models import DinoConfig
from .persona_guard import (
    clean_generated_text_artifact,
    is_copied_prompt_demo,
    is_schema_key_leak,
    strip_outer_book_quotes,
)
from .prompts import TEN_DIMENSIONS

logger = logging.getLogger("DinoRoar.ai_normalizer")

VALID_ISSUE_CATEGORIES = {"错别字", "病句", "逻辑", "结构", "流水账", "表达优化"}

LENS_LABEL_MAP: Dict[str, str] = {
    "voice": "万物开口说",
    "万物开口说": "万物开口说",
    "museum": "恐龙美术馆",
    "恐龙美术馆": "恐龙美术馆",
    "encyclopedia": "恐龙图鉴卡",
    "恐龙图鉴卡": "恐龙图鉴卡",
    "恐龙博物图鉴": "恐龙图鉴卡",
    "展品铭牌": "展品铭牌",
    "博物卡": "博物卡",
    "风景纪念卡": "风景纪念卡",
    "运动高光卡": "运动高光卡",
    "舞台星光卡": "舞台星光卡",
    "学习战报卡": "学习战报卡",
    "foodie": "恐龙干饭雷达",
    "恐龙干饭雷达": "恐龙干饭雷达",
    "detective": "大侦探猜谜",
    "大侦探猜谜": "大侦探猜谜",
    "brainstorm": "脑洞小剧场",
    "脑洞小剧场": "脑洞小剧场",
    "mini_story": "3句日记小番外",
    "3句日记小番外": "3句日记小番外",
}

DEFAULT_REACTIONS: List[Dict[str, str]] = [
    {"label": "哈哈戳中", "reply": "嘿嘿，被我抓个正着吧！"},
    {"label": "猜错咯", "reply": "哎呀呀，那下次你告诉我真相嘛～"},
]


_TAG_SPLIT_RE = re.compile(r"[、,，;；]+")


def normalize_str_list(raw: Any, max_items: int) -> List[str]:
    if not isinstance(raw, list):
        return []
    result: List[str] = []
    for item in raw:
        if is_schema_key_leak(item):
            continue
        s = clean_generated_text_artifact(item)
        if s and not is_schema_key_leak(s) and not is_copied_prompt_demo(s):
            result.append(s)
        if len(result) >= max_items:
            break
    return result


def normalize_split_str_list(raw: Any, max_items: int, max_len: int = 24) -> List[str]:
    """按顿号/中英文逗号/分号二次拆词、去 # 与空白并保序去重（专用于 badges 等短标签列表）。"""
    if not isinstance(raw, list):
        return []
    result: List[str] = []
    seen: set[str] = set()
    for item in raw:
        for piece in _TAG_SPLIT_RE.split(str(item)):
            s = piece.strip().lstrip("#").strip()
            if not s:
                continue
            if len(s) > max_len:
                s = s[:max_len]
            key = s.lower()
            if key in seen:
                continue
            seen.add(key)
            result.append(s)
            if len(result) >= max_items:
                return result
    return result


def normalize_issues(raw: Any) -> List[Dict[str, str]]:
    if not isinstance(raw, list):
        return []
    issues: List[Dict[str, str]] = []
    for item in raw:
        if not isinstance(item, dict):
            continue
        cat = clean_generated_text_artifact(item.get("category") or "表达优化") or "表达优化"
        if cat not in VALID_ISSUE_CATEGORIES:
            cat = "表达优化"
        original = clean_generated_text_artifact(item.get("original") or "")
        raw_issue = item.get("issue") or ""
        raw_suggestion = item.get("suggestion") or ""
        issue = "" if is_schema_key_leak(raw_issue) else clean_generated_text_artifact(raw_issue)
        suggestion = "" if is_schema_key_leak(raw_suggestion) else clean_generated_text_artifact(raw_suggestion)
        if is_copied_prompt_demo(issue) or is_schema_key_leak(issue):
            issue = ""
        if is_copied_prompt_demo(suggestion) or is_schema_key_leak(suggestion):
            suggestion = ""
        if not (issue or suggestion):
            continue
        if not issue and suggestion:
            issue = "表达可以更精炼"
        issues.append(
            {
                "category": cat,
                "original": original,
                "issue": issue,
                "suggestion": suggestion,
            }
        )
        if len(issues) >= 6:
            break
    return issues


def normalize_deep_discussion(raw: Any) -> Optional[Dict[str, Any]]:
    if not isinstance(raw, dict):
        return None
    raw_hl = raw.get("highlight") or ""
    if is_schema_key_leak(raw_hl):
        return None
    highlight = clean_generated_text_artifact(raw_hl)
    questions = normalize_str_list(raw.get("questions"), 3)
    if (
        not highlight
        or highlight.lower() == "null"
        or is_schema_key_leak(highlight)
        or is_copied_prompt_demo(highlight)
    ):
        return None
    return {"highlight": highlight, "questions": questions}


def normalize_dimension_scores(raw: Any) -> Tuple[Dict[str, int], float, str]:
    """校验并补齐完整十维含金量分值（1~5 整数），计算总分与评级。"""
    scores: Dict[str, int] = {}
    src = raw if isinstance(raw, dict) else {}
    for key in TEN_DIMENSIONS:
        val = src.get(key)
        try:
            num = int(round(float(val)))
        except (TypeError, ValueError):
            num = 3
        scores[key] = max(1, min(5, num))
    avg_score = round(sum(scores.values()) / float(len(TEN_DIMENSIONS)), 2)
    if avg_score >= 4.0:
        grade = "TREASURE"
    elif avg_score >= 2.8:
        grade = "NORMAL"
    else:
        grade = "PLAIN"
    return scores, avg_score, grade


def collect_builtin_mood_terms(main_db: Session) -> set[str]:
    """收集系统内置恐龙名称与纯文字心情标签，防止被模型误当作好词好句收录。"""
    terms: set[str] = set()
    rows = main_db.query(DinoConfig.name, DinoConfig.mood_label).all()
    for name, mood_label in rows:
        if name and str(name).strip():
            terms.add(str(name).strip())
        if mood_label:
            clean_mood = re.sub(r"[^\u4e00-\u9fffA-Za-z0-9]+", "", str(mood_label)).strip()
            if len(clean_mood) >= 2:
                terms.add(clean_mood)
    return terms


def normalize_golden_phrases(
    raw: Any,
    banned_terms: Optional[set[str]] = None,
    child_raw_text: str = "",
) -> List[Dict[str, str]]:
    if not isinstance(raw, list):
        return []
    phrases: List[Dict[str, str]] = []
    banned = banned_terms or set()
    for item in raw:
        if not isinstance(item, dict):
            continue
        raw_phrase = item.get("phrase") or ""
        if is_schema_key_leak(raw_phrase):
            continue
        phrase = clean_generated_text_artifact(raw_phrase)
        if not phrase or is_schema_key_leak(phrase) or is_copied_prompt_demo(phrase):
            continue
        # 二次防线：若命中系统内置恐龙/心情术语且并非孩子亲笔写出，直接剔除
        if banned and any(
            (term == phrase or (len(term) >= 3 and term in phrase)) and term not in child_raw_text
            for term in banned
        ):
            logger.info(f"好词好句过滤内置心情术语: {phrase}")
            continue
        category = clean_generated_text_artifact(item.get("category") or "好词好句")[:32] or "好词好句"
        src_type = str(item.get("source_type") or "companion_suggested").strip()
        if src_type not in ("child_original", "companion_suggested"):
            src_type = "companion_suggested"
        raw_exp = item.get("explanation") or ""
        explanation = "" if is_schema_key_leak(raw_exp) else clean_generated_text_artifact(raw_exp)
        if is_schema_key_leak(explanation) or is_copied_prompt_demo(explanation):
            explanation = ""
        phrases.append(
            {
                "phrase": phrase,
                "category": category,
                "source_type": src_type,
                "explanation": explanation,
            }
        )
        if len(phrases) >= 6:
            break
    return phrases


def normalize_response_mode(raw_mode: Any, comfort_letter: Any) -> Tuple[str, str]:
    """规整情绪熔断模式与暖心回信正文；空回信自动回退为 normal。"""
    letter = clean_generated_text_artifact(comfort_letter or "")
    if letter.lower() == "null":
        letter = ""
    mode = str(raw_mode or "normal").strip().lower()
    if mode == "comfort" and letter:
        return "comfort", letter
    return "normal", ""


def _normalize_reactions(raw: Any) -> List[Dict[str, str]]:
    if not isinstance(raw, list):
        return list(DEFAULT_REACTIONS)
    out: List[Dict[str, str]] = []
    for idx, item in enumerate(raw):
        if not isinstance(item, dict):
            continue
        label = clean_generated_text_artifact(item.get("label") or "")[:12]
        reply = clean_generated_text_artifact(item.get("reply") or "")[:60]
        if not reply or is_copied_prompt_demo(reply):
            reply = DEFAULT_REACTIONS[idx % len(DEFAULT_REACTIONS)]["reply"]
        if label:
            out.append({"label": label, "reply": reply})
        if len(out) >= 3:
            break
    return out if len(out) >= 2 else list(DEFAULT_REACTIONS)


def normalize_diary_photo_plays(
    raw: Any,
    slot_to_uuid: Dict[int, str],
    is_comfort_mode: bool,
    max_highlights: int = 2,
) -> Tuple[List[Dict[str, Any]], List[str]]:
    """
    安全归一化层 1 自动彩蛋与视觉检索标签（清晰度主导）：
    - 仅接受整数槽位 photo_index (1..N) 并确定性映射为真实 attachment_uuid（严禁让模型抄写 UUID）；
    - 仅当 clarity == 'unclear' 时静默丢弃该图彩蛋与 visual_tags；
    - clarity 为 clear/partial 且 bubble 非空、非照抄提示词示范时，即使 skip_play 被误置 true 亦正常采信；
    - 情绪熔断 comfort 模式下抑制搞笑彩蛋（但仍允许保留清晰视觉标签便于未来检索）；
    - 最多精选 max_highlights 张（默认 2 张）高光彩蛋防复读与卡片过长。
    """
    if not isinstance(raw, list) or not slot_to_uuid:
        return [], []

    highlights: List[Dict[str, Any]] = []
    used_uuids: set[str] = set()
    visual_tags_all: List[str] = []
    seen_tags: set[str] = set()

    for item in raw:
        if not isinstance(item, dict):
            continue
        try:
            idx = int(item.get("photo_index"))
        except (TypeError, ValueError):
            continue
        att_uuid = slot_to_uuid.get(idx)
        if not att_uuid:
            continue

        clarity = str(item.get("clarity") or "clear").strip().lower()
        if clarity == "unclear":
            continue

        item_tags: List[str] = []
        raw_tags = item.get("visual_tags")
        if isinstance(raw_tags, list):
            for tag in raw_tags:
                for piece in _TAG_SPLIT_RE.split(str(tag)):
                    clean_tag = clean_generated_text_artifact(piece).lstrip("#").strip()[:16]
                    if clean_tag and clean_tag not in item_tags:
                        item_tags.append(clean_tag)
                    if clean_tag and clean_tag.lower() not in seen_tags:
                        seen_tags.add(clean_tag.lower())
                        visual_tags_all.append(clean_tag)
                    if len(item_tags) >= 6:
                        break
                if len(item_tags) >= 6:
                    break

        if is_comfort_mode or att_uuid in used_uuids or len(highlights) >= max_highlights:
            continue

        raw_lens = str(item.get("lens") or "brainstorm").strip()
        lens_label = LENS_LABEL_MAP.get(raw_lens, "脑洞小剧场")
        headline = strip_outer_book_quotes(clean_generated_text_artifact(item.get("headline") or ""))[:24]
        bubble = clean_generated_text_artifact(item.get("bubble") or "")[:160]
        if not bubble or is_copied_prompt_demo(bubble):
            continue

        used_uuids.add(att_uuid)
        highlights.append(
            {
                "attachment_uuid": att_uuid,
                "lens": raw_lens[:24],
                "lens_label": lens_label,
                "headline": headline or lens_label,
                "bubble": bubble,
                "reactions": _normalize_reactions(item.get("reactions")),
                "visual_tags": item_tags,
            }
        )

    return highlights, visual_tags_all[:12]


def is_short_photo_diary(
    clean_content: str,
    own_thoughts: str,
    valid_image_count: int,
    response_mode: str,
) -> bool:
    """判定是否为超短纯晒图卡（去贴纸纯文字 < 25 字、带有效图片且非低落情绪）。"""
    if response_mode == "comfort" or valid_image_count <= 0:
        return False
    merged_len = len((clean_content or "").strip()) + len((own_thoughts or "").strip())
    return merged_len < 25


def filter_fluff_issues_for_photo_share(issues: Sequence[Dict[str, str]]) -> List[Dict[str, str]]:
    """轻晒图日记豁免“流水账/太简短/缺少细节”类挑刺，仅保留确有价值的错字或病句提示。"""
    fluff_words = ("流水账", "太短", "简短", "太少", "字数", "扩写", "具体", "细节", "内容少")
    kept: List[Dict[str, str]] = []
    for item in issues:
        cat = str(item.get("category") or "")
        desc = f"{item.get('issue') or ''} {item.get('suggestion') or ''}"
        if cat in ("流水账", "结构"):
            continue
        if any(w in desc for w in fluff_words):
            continue
        kept.append(dict(item))
    return kept

