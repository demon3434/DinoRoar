"""
看图互动反套路提示词工程模块（软硬分离热加载版）：
- 基础规则、分龄口吻、全场景 4 按钮说明与克制换表达提示均经 prompt_registry 热加载；
- 文学风格模板与成长阶段 L1~L4 正交叠加；
- JSON 输出 Schema、多图槽位 photo_index 映射与合法弃权出口（clarity / skip_play）锁死在代码硬层。
"""

from typing import Any, Dict, List, Optional, Sequence

from sqlalchemy.orm import Session

from ...models_ai import AiPromptTemplate
from .prompt_registry import get_prompt_text

PLAY_MODE_LABELS: Dict[str, str] = {
    "voice": "万物开口说",
    "detective": "大侦探猜谜",
    "encyclopedia": "恐龙图鉴卡",
    "mini_story": "3句日记小番外",
}

_TONE_KEY_MAP: Dict[str, str] = {
    "L1_ENLIGHTEN": "photo.tone_l1",
    "L2_GUIDED": "photo.tone_l2",
    "L3_TEEN": "photo.tone_l3",
    "L4_MATURE": "photo.tone_l4",
}

STYLE_TONE_GUARDRAILS: Dict[str, str] = {
    level: get_prompt_text(key) for level, key in _TONE_KEY_MAP.items()
}


def _build_photo_literary_block(template: Optional[AiPromptTemplate]) -> str:
    if template is None:
        return ""
    avoid = (template.avoid_words or "").strip()
    lines = [
        f"\n【文学表达风格：{template.name}（与分龄口吻正交叠加，严格锚定日记事实；无痕化用——严禁在任何输出文字中出现该作家姓名、字号、尊称、书名或原诗词）】",
        f"- 表达质感：{template.core_persona}",
    ]
    if (template.photo_style_rule or "").strip():
        lines.append(f"- 看图切入侧重：{template.photo_style_rule.strip()}")
    if avoid:
        lines.append(f"- 本风格禁用词：{avoid}")
    return "\n".join(lines)


def build_shared_vision_rules(
    companion_name: str,
    style_level: str,
    ai_db: Optional[Session] = None,
) -> str:
    tone_key = _TONE_KEY_MAP.get(style_level, "photo.tone_l2")
    tone = get_prompt_text(tone_key, ai_db=ai_db)
    return get_prompt_text(
        "photo.shared_rules",
        ai_db=ai_db,
        companion_name=companion_name,
        tone=tone,
    )


def build_diary_photo_prompt_section(
    companion_name: str,
    style_level: str,
    photo_slots: Sequence[Dict[str, Any]],
    ai_db: Optional[Session] = None,
    template: Optional[AiPromptTemplate] = None,
) -> str:
    """为层 1 单次双档案推理拼接带槽位编号的多图分析与精选规则。"""
    if not photo_slots:
        return ""
    slot_lines: List[str] = []
    for slot in photo_slots:
        idx = slot["photo_index"]
        title = (slot.get("title") or "").strip() or "无备注"
        warn = (
            "（系统提示：此图偏模糊/偏暗，看不清主体请直接设 skip_play=true 弃权）"
            if slot.get("clarity_warn")
            else ""
        )
        slot_lines.append(f"- 图{idx}：照片备注「{title}」{warn}")
    slots_text = "\n".join(slot_lines)
    shared = build_shared_vision_rules(companion_name, style_level, ai_db=ai_db)
    layer1_rules = get_prompt_text("photo.layer1_strip", ai_db=ai_db)
    literary_block = _build_photo_literary_block(template)
    return f"""
{shared}{literary_block}

【本次附带照片槽位】（顺序与附带图片一一对应，严禁手抄 UUID，只返回整数 photo_index）
{slots_text}

{layer1_rules}"""


def _mode_specific_instruction(
    play_mode: str,
    companion_name: str,
    ai_db: Optional[Session] = None,
) -> str:
    if play_mode == "voice":
        soft = get_prompt_text("photo.mode_voice", ai_db=ai_db)
        schema = '`extra` 返回 `{"speaker":"画面里开口说话的真实具体对象（严禁照抄占位词）","reactions":[{"label":"太像了","reply":"1句贴合台词的俏皮回应（严禁填省略号）"},{"label":"瞎编啦","reply":"1句贴合台词的俏皮回应（严禁填省略号）"}]}`。'
        return f"{soft}\n{schema}"
    if play_mode == "detective":
        soft = get_prompt_text("photo.mode_detective", ai_db=ai_db)
        schema = '`extra` 返回 `{"clue":"画面里真实可见的具体细节线索（严禁照抄占位词）","reactions":[{"label":"被你猜中","reply":"1句贴合线索的俏皮回应（严禁填省略号）"},{"label":"差一点点","reply":"1句贴合线索的俏皮回应（严禁填省略号）"},{"label":"这是秘密","reply":"1句贴合线索的俏皮回应（严禁填省略号）"}]}`。'
        return f"{soft}\n{schema}"
    if play_mode == "encyclopedia":
        soft = get_prompt_text("photo.mode_encyclopedia", ai_db=ai_db)
        schema = '`extra` 返回 `{"card_type":"展品铭牌|博物卡|风景纪念卡|运动高光卡|舞台星光卡|学习战报卡","stars":3,"fun_fact":"1句紧贴本图的短小知识或接地气点评（严禁照抄占位词）"}`。'
        return f"{soft}\n{schema}"
    soft = get_prompt_text("photo.mode_mini_story", ai_db=ai_db, companion_name=companion_name)
    schema = '`extra` 返回 `{"mood_tag":"从 日常|幽默|温馨|小吐槽 中单选1个标签"}`。'
    return f"{soft}\n{schema}"


def build_single_photo_play_messages(
    companion_name: str,
    style_level: str,
    play_mode: str,
    diary_brief: Dict[str, Any],
    photo_title: str,
    clarity_warn: bool,
    clarity_reason: str,
    avoid_repeat_texts: Sequence[str],
    image_data_url: str,
    ai_db: Optional[Session] = None,
    template: Optional[AiPromptTemplate] = None,
) -> List[Dict[str, Any]]:
    """构建层 2（大图页单图按需互动）消息列表，强制注入方案 A 轻量日记上下文、旧梗去重与作家风格。"""
    name = (companion_name or "小恐龙").strip() or "小恐龙"
    lens_label = PLAY_MODE_LABELS.get(play_mode, "万物开口说")
    shared = build_shared_vision_rules(name, style_level, ai_db=ai_db)
    literary_block = _build_photo_literary_block(template)
    mode_rule = _mode_specific_instruction(play_mode, name, ai_db=ai_db)

    avoid_block = ""
    cleaned_avoid = [t.strip() for t in avoid_repeat_texts if t and t.strip()]
    if cleaned_avoid:
        joined = "；".join(cleaned_avoid)[:120]
        hint_text = get_prompt_text("photo.avoid_repeat_hint", ai_db=ai_db, joined=joined)
        avoid_block = f"\n{hint_text}\n"

    warn_block = (
        f"\n【清晰度预警】系统检测到该图存在「{clarity_reason or '偏暗或偏模糊'}」，但若主体轮廓仍可辨认请设 `clarity: \"partial\", skip_play: false` 并围绕确信的主体发挥；仅当完全无法辨认任何物体时才返回 `clarity: \"unclear\", skip_play: true`！\n"
        if clarity_warn
        else ""
    )

    system_prompt = f"""你是“{name}”，孩子秘密日记本里的趣味看图搭档。
{shared}{literary_block}
{mode_rule}{avoid_block}{warn_block}
【严格只输出一个合法 JSON 对象（硬约束；先完成清晰度判断与正文撰写，clear/partial 时 skip_play 必须为 false）】
{{
  "clarity": "clear|partial|unclear",
  "lens_label": "{lens_label}",
  "headline": "6~14字有趣标题（不要外加书名号）",
  "content_text": "正文（简洁鲜活，1~3 句，不长篇说教，严禁出现作家姓名/字号/尊称/书名）",
  "extra": {{}},
  "skip_play": false
}}"""

    persons_text = "、".join(diary_brief.get("persons") or []) or "未标注"
    content_excerpt = (diary_brief.get("content_excerpt") or "").strip()
    summary = (diary_brief.get("summary") or "").strip()
    own_thoughts = (diary_brief.get("own_thoughts") or "").strip()
    mood_label = (diary_brief.get("mood_label") or "").strip()
    incident_date = (diary_brief.get("incident_date") or "").strip()

    lines = [
        f"请结合以下日记事实与这张照片，按【{lens_label}】玩法输出 JSON：",
        f"- 所属日记标题：{diary_brief.get('title') or '（无标题）'}",
    ]
    if incident_date:
        lines.append(f"- 日记日期：{incident_date}")
    if mood_label:
        lines.append(f"- 当天情绪：{mood_label}")
    lines.extend([
        f"- 关联人物：{persons_text}",
        f"- 照片备注：{photo_title or '（无）'}",
        f"- 日记原文：{content_excerpt or summary or '（无）'}",
    ])
    if own_thoughts:
        lines.append(f"- 悄悄话：{own_thoughts}")
    if summary and (not content_excerpt or (len(content_excerpt) >= 350 and summary != content_excerpt)):
        lines.append(f"- 补充梗概：{summary}")
    lines.append("所有内容必须严格符合上述日记事实与画面实景，不要过度联想。")
    user_text = "\n".join(lines)
    return [
        {"role": "system", "content": system_prompt},
        {
            "role": "user",
            "content": [
                {"type": "text", "text": user_text},
                {"type": "image_url", "image_url": {"url": image_data_url}},
            ],
        },
    ]
