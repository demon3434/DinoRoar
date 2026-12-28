"""
孩子端伙伴建议卡 DTO 序列化工具（从 routers/ai_child.py 拆出保持单文件 ≤ 500 行）。
包含真实生效/抽中的文学风格模板四元组快照。
"""

import json
from typing import List, Optional

from ...models_ai import AiDiaryFeedback, AiEssayMaterial
from ...schemas.ai import (
    AiCorrectionIssueDto,
    AiDeepDiscussionDto,
    AiDiaryFeedbackResponse,
)
from ...schemas.ai_photo import AiDiaryPhotoPlayDto

DEFAULT_STYLE_NAME = "经典伙伴文风"
DEFAULT_STYLE_BADGE = "📖 经典文风"
DEFAULT_STYLE_INTRO = "温和自然、贴合日常的写作伙伴经典文风。"


def safe_list(raw: Optional[str]) -> List:
    if not raw:
        return []
    try:
        data = json.loads(raw)
        return data if isinstance(data, list) else []
    except Exception:
        return []


def parse_photo_plays(raw: Optional[str]) -> List[AiDiaryPhotoPlayDto]:
    items: List[AiDiaryPhotoPlayDto] = []
    for entry in safe_list(raw):
        if isinstance(entry, dict) and entry.get("attachment_uuid"):
            try:
                items.append(AiDiaryPhotoPlayDto(**entry))
            except Exception:
                continue
    return items


def serialize_feedback(
    log_uuid: str,
    companion_name: str,
    read_reward_energy: int,
    read_min_seconds: int,
    fb: Optional[AiDiaryFeedback],
    mat: Optional[AiEssayMaterial],
    task_status: Optional[str],
) -> AiDiaryFeedbackResponse:
    if fb is None:
        return AiDiaryFeedbackResponse(
            has_feedback=False,
            log_uuid=log_uuid,
            companion_name=companion_name,
            task_status=task_status,
            read_reward_energy=read_reward_energy,
            read_min_seconds=read_min_seconds,
        )

    issues = []
    for item in safe_list(fb.issues_json):
        if isinstance(item, dict):
            issues.append(AiCorrectionIssueDto(**item))

    deep_disc = None
    if fb.deep_discussion_json:
        try:
            raw_dd = json.loads(fb.deep_discussion_json)
            if isinstance(raw_dd, dict) and raw_dd.get("highlight"):
                deep_disc = AiDeepDiscussionDto(
                    highlight=str(raw_dd.get("highlight") or ""),
                    questions=[str(q) for q in (raw_dd.get("questions") or []) if str(q).strip()],
                )
        except Exception:
            deep_disc = None

    return AiDiaryFeedbackResponse(
        has_feedback=True,
        log_uuid=log_uuid,
        companion_name=fb.companion_name_snapshot or companion_name,
        task_status=task_status,
        feedback_id=fb.id,
        style_level=fb.style_level,
        template_id=getattr(fb, "template_id", None),
        template_name=(getattr(fb, "template_name_snapshot", "") or "").strip() or DEFAULT_STYLE_NAME,
        template_badge=(getattr(fb, "template_badge_snapshot", "") or "").strip() or DEFAULT_STYLE_BADGE,
        template_intro=(getattr(fb, "template_intro_snapshot", "") or "").strip() or DEFAULT_STYLE_INTRO,
        summary=fb.summary or "",
        issues=issues,
        prompts=[str(p) for p in safe_list(fb.prompts_json) if str(p).strip()],
        deep_discussion=deep_disc,
        badges=[str(b) for b in safe_list(fb.badges_json) if str(b).strip()],
        response_mode=(getattr(fb, "response_mode", None) or "normal"),
        comfort_letter=(getattr(fb, "comfort_letter", None) or ""),
        photo_plays=parse_photo_plays(getattr(fb, "photo_plays_json", None)),
        analyzed_image_count=int(getattr(fb, "analyzed_image_count", 0) or 0),
        event_summary=mat.event_summary if mat else None,
        richness_grade=mat.richness_grade if mat else None,
        emotion_arcs=[str(x) for x in safe_list(mat.emotion_arcs_json)] if mat else [],
        themes=[str(x) for x in safe_list(mat.themes_json)] if mat else [],
        is_read=bool(fb.is_read),
        reward_claimed=bool(fb.reward_claimed),
        reward_amount=int(fb.reward_amount or 0),
        read_reward_energy=read_reward_energy,
        read_min_seconds=read_min_seconds,
        updated_at=fb.updated_at.strftime("%Y-%m-%d %H:%M:%S") if fb.updated_at else None,
    )

