"""
写作伙伴原生带上限 JSON Schema 单一事实源。
职责：
- 集中维护日记分析（无图/带图）、作文素材精排与单图看图互动（按 play_mode 精细约束 extra）
  的标准 OpenAI / llama.cpp response_format(json_schema) 定义；
- 全部对象声明 additionalProperties: false、全部数组声明 maxItems、全部字符串声明 maxLength，
  从语法层面阻止量化/剪枝模型在数组或字符串中无限复读退化；
- 所有节点均通过工厂函数独立构造，严禁跨字段共享可变 dict。
"""

from typing import Any, Dict, List, Optional, Sequence

_TEN_DIMENSIONS: tuple[str, ...] = (
    "literary",
    "storytelling",
    "novelty",
    "fun",
    "life_wisdom",
    "golden_expressions",
    "logic_coherence",
    "emotional_tension",
    "detail_richness",
    "topic_transferability",
)

_ISSUE_CATEGORIES: List[str] = ["错别字", "病句", "逻辑", "结构", "流水账", "表达优化"]
_ENCYCLOPEDIA_CARD_TYPES: List[str] = [
    "展品铭牌",
    "博物卡",
    "风景纪念卡",
    "运动高光卡",
    "舞台星光卡",
    "学习战报卡",
]
_MINI_STORY_MOOD_TAGS: List[str] = ["日常", "幽默", "温馨", "小吐槽"]
_CLARITY_VALUES: List[str] = ["clear", "partial", "unclear"]


def _str(max_len: int, enum: Optional[Sequence[str]] = None) -> Dict[str, Any]:
    """构造独立字符串 Schema（恒带 maxLength）。"""
    node: Dict[str, Any] = {"type": "string", "maxLength": int(max_len)}
    if enum is not None:
        node["enum"] = list(enum)
    return node


def _int(lo: int, hi: int) -> Dict[str, Any]:
    """构造独立整数范围 Schema。"""
    return {"type": "integer", "minimum": int(lo), "maximum": int(hi)}


def _bool() -> Dict[str, Any]:
    """构造独立布尔 Schema。"""
    return {"type": "boolean"}


def _arr(
    items: Dict[str, Any],
    max_items: int,
    min_items: Optional[int] = None,
) -> Dict[str, Any]:
    """构造独立数组 Schema（恒带 maxItems）。"""
    node: Dict[str, Any] = {
        "type": "array",
        "items": items,
        "maxItems": int(max_items),
    }
    if min_items is not None:
        node["minItems"] = int(min_items)
    return node


def _obj(
    properties: Dict[str, Any],
    required: Optional[Sequence[str]] = None,
) -> Dict[str, Any]:
    """构造独立对象 Schema（恒禁额外字段，默认全部属性必填）。"""
    return {
        "type": "object",
        "properties": properties,
        "required": list(required) if required is not None else list(properties.keys()),
        "additionalProperties": False,
    }


def _wrap_response_format(name: str, schema: Dict[str, Any]) -> Dict[str, Any]:
    """封装为 OpenAI / vLLM / llama.cpp 通用 response_format(json_schema) 对象。"""
    return {
        "type": "json_schema",
        "json_schema": {
            "name": name,
            "strict": True,
            "schema": schema,
        },
    }


def _reactions_array(label_max: int, reply_max: int) -> Dict[str, Any]:
    """构造互动反馈按钮数组（2~3 项）。"""
    return _arr(
        _obj(
            {
                "label": _str(label_max),
                "reply": _str(reply_max),
            }
        ),
        max_items=3,
        min_items=2,
    )


def build_diary_analysis_schema(has_images: bool = False) -> Dict[str, Any]:
    """构造日记双档案分析 JSON Schema（带有效图片时强制要求返回 photo_plays）。"""
    feedback_schema = _obj(
        {
            "response_mode": _str(16, enum=["normal", "comfort"]),
            "comfort_letter": _str(600),
            "summary": _str(500),
            "issues": _arr(
                _obj(
                    {
                        "category": _str(16, enum=_ISSUE_CATEGORIES),
                        "original": _str(300),
                        "issue": _str(300),
                        "suggestion": _str(400),
                    }
                ),
                max_items=5,
            ),
            "prompts": _arr(_str(260), max_items=3),
            "deep_discussion": {
                "anyOf": [
                    _obj(
                        {
                            "highlight": _str(400),
                            "questions": _arr(_str(260), max_items=3),
                        }
                    ),
                    {"type": "null"},
                ]
            },
            "badges": _arr(_str(48), max_items=4),
        }
    )

    material_schema = _obj(
        {
            "event_summary": _str(400),
            "dimension_scores": _obj({dim: _int(1, 5) for dim in _TEN_DIMENSIONS}),
            "emotion_arcs": _arr(_str(32), max_items=4),
            "themes": _arr(_str(32), max_items=5),
            "search_keywords": _arr(_str(40), max_items=22),
            "scenes": _arr(_str(40), max_items=6),
            "characters": _arr(_str(40), max_items=8),
            "writing_points": _arr(_str(48), max_items=8),
            "key_details": _arr(_str(260), max_items=5),
            "skip_fluff_hints": _arr(_str(260), max_items=4),
        }
    )

    golden_phrases_schema = _arr(
        _obj(
            {
                "phrase": _str(240),
                "category": _str(32),
                "source_type": _str(32, enum=["child_original", "companion_suggested"]),
                "explanation": _str(260),
            }
        ),
        max_items=6,
    )

    root_props: Dict[str, Any] = {
        "feedback": feedback_schema,
        "material": material_schema,
        "golden_phrases": golden_phrases_schema,
    }
    if has_images:
        root_props["photo_plays"] = _arr(
            _obj(
                {
                    "photo_index": _int(1, 6),
                    "clarity": _str(16, enum=_CLARITY_VALUES),
                    "lens": _str(32),
                    "headline": _str(64),
                    "bubble": _str(400),
                    "reactions": _reactions_array(label_max=32, reply_max=160),
                    "visual_tags": _arr(_str(32), max_items=5),
                    "skip_play": _bool(),
                }
            ),
            max_items=4,
            min_items=1,
        )
        return _wrap_response_format("diary_analysis_vision", _obj(root_props))

    return _wrap_response_format("diary_analysis_text", _obj(root_props))


def build_material_search_schema() -> Dict[str, Any]:
    """构造作文命题深度精排 JSON Schema。"""
    root_schema = _obj(
        {
            "matches": _arr(
                _obj(
                    {
                        "log_uuid": _str(64),
                        "reason": _str(400),
                        "suggested_section": _str(80),
                        "skip_fluff": _str(300),
                    }
                ),
                max_items=10,
            ),
            "outline": _arr(_str(200), max_items=8),
            "writing_tips": _str(400),
        }
    )
    return _wrap_response_format("material_search", root_schema)


def _build_photo_play_extra_schema(play_mode: str) -> Dict[str, Any]:
    """按单图互动玩法精确约束 extra 子对象，彻底消除自由对象复读隐患。"""
    if play_mode == "voice":
        return _obj(
            {
                "speaker": _str(48),
                "reactions": _reactions_array(label_max=24, reply_max=120),
            }
        )
    if play_mode == "detective":
        return _obj(
            {
                "clue": _str(160),
                "reactions": _reactions_array(label_max=24, reply_max=120),
            }
        )
    if play_mode == "encyclopedia":
        return _obj(
            {
                "card_type": _str(24, enum=_ENCYCLOPEDIA_CARD_TYPES),
                "stars": _int(1, 5),
                "fun_fact": _str(300),
            }
        )
    return _obj({"mood_tag": _str(16, enum=_MINI_STORY_MOOD_TAGS)})


def build_photo_play_schema(play_mode: str) -> Dict[str, Any]:
    """构造层 2 单图按需互动 JSON Schema（按 play_mode 精确定义 extra）。"""
    norm_mode = (play_mode or "").strip().lower()
    if norm_mode not in ("voice", "detective", "encyclopedia", "mini_story"):
        norm_mode = "mini_story"
    root_schema = _obj(
        {
            "clarity": _str(16, enum=_CLARITY_VALUES),
            "lens_label": _str(32),
            "headline": _str(64),
            "content_text": _str(400),
            "extra": _build_photo_play_extra_schema(norm_mode),
            "skip_play": _bool(),
        }
    )
    return _wrap_response_format(f"photo_play_{norm_mode}", root_schema)


__all__ = [
    "build_diary_analysis_schema",
    "build_material_search_schema",
    "build_photo_play_schema",
]

