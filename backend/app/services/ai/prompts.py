"""
写作伙伴提示词组装模块（软硬分离）：
- 可调话术、成长档位口吻、情绪熔断规则与素材检索指令一律经 prompt_registry 热加载；
- 文学风格模板与成长阶段 L1~L4 正交叠加，并显式注入 comfort_guardrail；
- JSON 输出 Schema 与必需字段锁死在 Python 代码中，绝不被外部文案改动破坏。
"""

import json
from typing import Any, Dict, List, Optional, Sequence

from sqlalchemy.orm import Session

from ...models_ai import AiPromptTemplate
from .material_taxonomy import STANDARD_EMOTION_ARCS, STANDARD_THEMES
from .photo_prompts import build_diary_photo_prompt_section
from .phrase_taxonomy import STANDARD_PHRASE_CATEGORIES
from .prompt_registry import get_prompt_text

TEN_DIMENSIONS: List[str] = [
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
]

_STYLE_KEY_MAP: Dict[str, str] = {
    "L1_ENLIGHTEN": "diary.style_l1",
    "L2_GUIDED": "diary.style_l2",
    "L3_TEEN": "diary.style_l3",
    "L4_MATURE": "diary.style_l4",
}

STYLE_INSTRUCTIONS: Dict[str, str] = {
    level: get_prompt_text(key) for level, key in _STYLE_KEY_MAP.items()
}


def _build_literary_style_block(template: Optional[AiPromptTemplate]) -> str:
    """将文学风格模板正交叠加至日记分析提示词，并强附加情绪熔断护栏。"""
    if template is None:
        return ""
    avoid = (template.avoid_words or "").strip()
    lines = [
        f"\n【文学表达风格参考：{template.name}（与上述成长阶段档位正交叠加，严禁覆盖分龄去低龄约束；无痕化用——严禁在任何输出文字中提及该作家姓名、字号、尊称、书名或背诵原诗词）】",
        f"- 核心气质与技法：{template.core_persona}",
    ]
    if (template.diary_style_rule or "").strip():
        lines.append(f"- 日记引导侧重：{template.diary_style_rule.strip()}")
    if (template.comfort_guardrail or "").strip():
        lines.append(
            f"- 【情绪熔断专属温柔护栏（当 response_mode=comfort 时优先级绝对高于一切文学技法）】"
            f"{template.comfort_guardrail.strip()}"
        )
    if avoid:
        lines.append(f"- 本风格禁用词/忌讳：{avoid}")
    return "\n".join(lines)


def build_dual_archive_messages(
    companion_name: str,
    style_level: str,
    diary_context: Dict[str, Any],
    image_data_urls: Optional[List[str]] = None,
    photo_slots: Optional[Sequence[Dict[str, Any]]] = None,
    healing_memories: Optional[Sequence[str]] = None,
    is_short_photo_share: bool = False,
    ai_db: Optional[Session] = None,
    template: Optional[AiPromptTemplate] = None,
) -> List[Dict[str, Any]]:
    """构建单次调用同时产出双档案（建议卡/暖心回信 + 十维素材 + 好词好句 + 精选彩蛋）的消息列表。"""
    name = (companion_name or "小恐龙").strip() or "小恐龙"
    style_key = _STYLE_KEY_MAP.get(style_level, "diary.style_l2")
    base_rules = get_prompt_text("diary.base_rules", ai_db=ai_db, companion_name=name)
    style_rule = get_prompt_text(style_key, ai_db=ai_db)
    comfort_rule = get_prompt_text("diary.comfort_rule", ai_db=ai_db)
    literary_block = _build_literary_style_block(template)

    emotion_enum_str = "、".join(STANDARD_EMOTION_ARCS)
    theme_enum_str = "、".join(STANDARD_THEMES)
    phrase_cat_enum_str = "|".join(STANDARD_PHRASE_CATEGORIES)

    photo_section = ""
    photo_schema_block = ""
    if image_data_urls and photo_slots:
        photo_section = build_diary_photo_prompt_section(
            name, style_level, photo_slots, ai_db=ai_db, template=template
        )
        photo_schema_block = """,
  "photo_plays": [
    {
      "photo_index": 1,
      "clarity": "clear|partial|unclear",
      "lens": "万物开口说|恐龙美术馆|恐龙图鉴卡|恐龙干饭雷达|大侦探猜谜|3句日记小番外",
      "headline": "6~14字有趣标题（不要外加书名号）",
      "bubble": "1~2句鲜活有趣的互动台词（禁用“哇”开头、尾巴/恐龙蛋套话与作家名号）",
      "reactions": [{"label": "哈哈戳中", "reply": "结合本句台词现写的俏皮回应"}, {"label": "猜错咯", "reply": "结合本句台词现写的俏皮回应"}],
      "visual_tags": ["清晰可见物体或场景短词，最多5个"],
      "skip_play": false
    }
  ]"""

    healing_text = ""
    if healing_memories:
        mem_lines = "\n".join(f"  - {m}" for m in healing_memories)
        healing_text = (
            f"\n【可选参考：孩子过去曾走出来或感到温暖的相关经历】\n{mem_lines}\n"
            "仅当确实触发 comfort 模式且与今天的事情**自然贴合**时，才可极轻柔地呼应一句；若不自然契合，严禁硬提！"
        )

    short_share_hint = (
        "\n【轻晒图提示】本篇正文较短但附带了照片且非低落情绪，请视为“轻晒图记录”："
        "`issues` 尽量留空数组（不要批评“流水账”“太简短”“缺少细节”），用轻松好奇口吻聊照片和 1 个小追问即可。"
        if is_short_photo_share
        else ""
    )

    system_prompt = f"""{base_rules}
【成长阶段风格要求】{style_rule}{literary_block}
{comfort_rule}{short_share_hint}{healing_text}{photo_section}

【输出 JSON 结构（硬约束，严禁缺省或改名字段）】
{{
  "feedback": {{
    "response_mode": "normal|comfort",
    "comfort_letter": "仅 comfort 模式填写 2~4 句真诚暖心回信；normal 模式填空字符串",
    "summary": "2~3句话的简明总评与真诚闪光点肯定",
    "issues": [
      {{
        "category": "错别字|病句|逻辑|结构|流水账",
        "original": "摘录日记原句（简短）",
        "issue": "用最精炼的一句话指出问题",
        "suggestion": "给出{name}的精妙修正示范版本"
      }}
    ],
    "prompts": ["1~2个轻松的启发式小提问（可为空数组）"],
    "deep_discussion": {{
      "highlight": "如果这篇日记有思想性或故事性亮点，点出它的珍贵之处；没有则为null",
      "questions": ["1~2个引申探讨的小问题，启发进一步思考"]
    }},
    "badges": ["0~3个正向亮点小徽章，如：故事大王、细节捕手、真实情感、小小思想家、金句小达人"]
  }},
  "material": {{
    "event_summary": "剔除流水账废话后的1~2句话核心事件梗概",
    "dimension_scores": {{
      "literary": 1到5整数,
      "storytelling": 1到5整数,
      "novelty": 1到5整数,
      "fun": 1到5整数,
      "life_wisdom": 1到5整数,
      "golden_expressions": 1到5整数,
      "logic_coherence": 1到5整数,
      "emotional_tension": 1到5整数,
      "detail_richness": 1到5整数,
      "topic_transferability": 1到5整数
    }},
    "emotion_arcs": ["从标准枚举选1~3项：{emotion_enum_str}"],
    "themes": ["从标准枚举选1~4项：{theme_enum_str}"],
    "search_keywords": ["10~20个后台检索近义词/口语触发词/身体或情绪感受词"],
    "scenes": ["1~4个具体场景地点"],
    "characters": ["0~6个关键人物或对象"],
    "writing_points": ["1~5个冲突、转折或立意要点词"],
    "key_details": ["高光动作、心理或对话细节摘录，最多4条"],
    "skip_fluff_hints": ["写作文时建议直接跳过的流水账部分提示，最多3条"]
  }},
  "golden_phrases": [
    {{
      "phrase": "值得收集的好词或好句",
      "category": "优先从标准写法中选一项：{phrase_cat_enum_str}",
      "source_type": "child_original|companion_suggested",
      "explanation": "1句话简短赏析或用法提示"
    }}
  ]{photo_schema_block}
}}
补充说明：若日记确实没有明显思想性或故事性亮点，deep_discussion 可设为 null；issues 控制在 0~5 条最关键的问题；golden_phrases 控制在 1~5 条。"""

    persons_text = "、".join(diary_context.get("persons") or []) or "无"
    mood_score = diary_context.get("mood_score")
    mood_label = diary_context.get("mood_label") or ""
    mood_line = (
        f"- 当天心情参考（仅作情绪理解，严禁当作好词好句）：{mood_label}（情绪分值 {mood_score}）\n"
        if mood_score is not None or mood_label
        else ""
    )
    user_text = (
        f"请阅读这篇日记并给出{name}的回应与作文素材档案：\n"
        f"- 日期：{diary_context.get('incident_date') or '未知'}\n"
        f"- 标题：{diary_context.get('title') or '（无标题）'}\n"
        f"{mood_line}"
        f"- 关联人物：{persons_text}\n"
        f"- 日记正文：\n{diary_context.get('content') or '（空）'}\n"
        f"- 私密悄悄话：\n{diary_context.get('own_thoughts') or '（无）'}"
    )

    if image_data_urls:
        user_content: Any = [{"type": "text", "text": user_text}]
        for data_url in image_data_urls:
            user_content.append({"type": "image_url", "image_url": {"url": data_url}})
    else:
        user_content = user_text

    return [
        {"role": "system", "content": system_prompt},
        {"role": "user", "content": user_content},
    ]


def build_material_search_messages(
    companion_name: str,
    style_level: str,
    query: str,
    candidates: List[Dict[str, Any]],
    ai_db: Optional[Session] = None,
) -> List[Dict[str, Any]]:
    """构建作文命题淘金精排与提纲生成提示词（支持热加载）。"""
    name = (companion_name or "小恐龙").strip() or "小恐龙"
    style_key = _STYLE_KEY_MAP.get(style_level, "diary.style_l2")
    deep_rules = get_prompt_text("material.deep_search", ai_db=ai_db, companion_name=name)
    style_rule = get_prompt_text(style_key, ai_db=ai_db)

    system_prompt = f"""{deep_rules}
【风格要求】{style_rule}
【严格只输出一个合法 JSON 对象（硬约束）】
{{
  "matches": [
    {{
      "log_uuid": "必须来自候选列表",
      "reason": "为什么推荐这篇（点出情绪起伏、故事冲突或亮点）",
      "suggested_section": "适合放在作文的开头/发展/高潮/结尾哪部分",
      "skip_fluff": "提醒哪些流水账内容写作文时可直接跳过"
    }}
  ],
  "outline": ["清晰的作文提纲步骤1", "步骤2", "步骤3", "步骤4"],
  "writing_tips": "1~2句简明实用的写好这篇作文的小窍门"
}}"""

    user_text = (
        f"作文需求：{query}\n\n"
        f"候选日记素材档案（JSON）：\n"
        f"{json.dumps(candidates, ensure_ascii=False)}"
    )
    return [
        {"role": "system", "content": system_prompt},
        {"role": "user", "content": user_text},
    ]
