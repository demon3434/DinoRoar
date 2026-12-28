"""
层 2 单图看图互动序列化、上下文锚点、旧梗去重与只读查询辅助模块
（从 photo_play_service.py 拆出保持单文件 ≤ 500 行）。
"""

import json
from typing import Any, Dict, List, Optional, Tuple

from fastapi import HTTPException
from sqlalchemy.orm import Session, selectinload

from ...models import Attachment, Log
from ...models_ai import (
    AiDiaryFeedback,
    AiEssayMaterial,
    AiNotification,
    AiPhotoPlay,
    AiPhotoPlayTask,
)
from ...schemas.ai_photo import (
    AiPhotoPlayItemDto,
    AiPhotoPlaysListResponse,
    AiPhotoPlaysSyncResponse,
)
from ..energy_boost.calculator import strip_sticker_tags
from .config_service import get_companion_name
from .feedback_serializer import DEFAULT_STYLE_BADGE, DEFAULT_STYLE_INTRO, DEFAULT_STYLE_NAME
from .persona_guard import (
    clean_generated_text_artifact,
    is_copied_prompt_demo,
    is_schema_key_leak,
    strip_outer_book_quotes,
)
from .photo_prompts import PLAY_MODE_LABELS

_VALID_ENCYCLOPEDIA_CARDS = frozenset({
    "展品铭牌", "博物卡", "风景纪念卡", "运动高光卡", "舞台星光卡", "学习战报卡",
})
_VALID_MOOD_TAGS: tuple[str, ...] = ("日常", "幽默", "温馨", "小吐槽")
_DEFAULT_PHOTO_REACTION_REPLIES: Dict[str, str] = {
    "太像了": "嘿嘿，被我抓个正着吧！",
    "瞎编啦": "哎呀呀，那下次你告诉我真相嘛～",
    "被你猜中": "耶，本侦探眼神还挺犀利吧！",
    "差一点点": "哇喔，就差一点点就破案啦！",
    "这是秘密": "好嘞，那我就把这个小秘密替你藏好～",
}
_FALLBACK_PHOTO_REACTION_REPLIES: tuple[str, ...] = (
    "嘿嘿，收到你的小反馈啦！",
    "哎呀，被你发现我的小心思啦～",
    "好嘞，下次再换个新视角陪你玩！",
)


def _normalize_mood_tag(raw_tag: object) -> str:
    tag = clean_generated_text_artifact(raw_tag or "")
    if tag in _VALID_MOOD_TAGS:
        return tag
    if any(sep in tag for sep in ("/", "|")):
        return _VALID_MOOD_TAGS[0]
    for candidate in _VALID_MOOD_TAGS:
        if candidate in tag:
            return candidate
    return _VALID_MOOD_TAGS[0]


def _sanitize_photo_extra(raw_extra: object, play_mode: str = "") -> Dict[str, object]:
    if not isinstance(raw_extra, dict):
        return {"mood_tag": _VALID_MOOD_TAGS[0]} if play_mode == "mini_story" else {}
    cleaned: Dict[str, object] = {}
    for k, v in raw_extra.items():
        if isinstance(v, str):
            val = clean_generated_text_artifact(v)
            if k in ("speaker", "clue", "fun_fact") and (is_copied_prompt_demo(val) or is_schema_key_leak(val)):
                val = ""
            cleaned[k] = val
        elif k == "reactions" and isinstance(v, list):
            rlist = []
            for idx, item in enumerate(v):
                if not isinstance(item, dict):
                    continue
                lbl = clean_generated_text_artifact(item.get("label") or "")[:12]
                rpl = clean_generated_text_artifact(item.get("reply") or "")[:60]
                if not rpl or is_copied_prompt_demo(rpl):
                    rpl = _DEFAULT_PHOTO_REACTION_REPLIES.get(
                        lbl,
                        _FALLBACK_PHOTO_REACTION_REPLIES[idx % len(_FALLBACK_PHOTO_REACTION_REPLIES)],
                    )
                if lbl:
                    rlist.append({"label": lbl, "reply": rpl})
            cleaned[k] = rlist[:3]
        else:
            cleaned[k] = v
    if play_mode == "mini_story" or "mood_tag" in cleaned:
        cleaned["mood_tag"] = _normalize_mood_tag(cleaned.get("mood_tag"))
    return cleaned


def safe_json_dict(raw: Optional[str]) -> Dict[str, Any]:
    if not raw:
        return {}
    try:
        data = json.loads(raw)
        return data if isinstance(data, dict) else {}
    except Exception:
        return {}


def safe_json_list(raw: Optional[str]) -> List[Any]:
    if not raw:
        return []
    try:
        data = json.loads(raw)
        return data if isinstance(data, list) else []
    except Exception:
        return []


def serialize_photo_play(row: AiPhotoPlay) -> AiPhotoPlayItemDto:
    raw_pref_mode = (getattr(row, "preferred_template_mode", None) or "random").strip().lower()
    pref_mode = "fixed" if (raw_pref_mode == "fixed" and getattr(row, "preferred_template_id", None)) else "random"
    pref_tid = int(row.preferred_template_id) if (pref_mode == "fixed" and row.preferred_template_id) else None
    return AiPhotoPlayItemDto(
        id=int(row.id),
        log_uuid=row.log_uuid,
        attachment_uuid=row.attachment_uuid,
        play_mode=row.play_mode,  # type: ignore[arg-type]
        lens_label=row.lens_label or PLAY_MODE_LABELS.get(row.play_mode, "万物开口说"),
        headline=row.headline or "",
        content_text=row.content_text or "",
        extra=safe_json_dict(row.extra_json),
        companion_name=row.companion_name_snapshot or "小恐龙",
        template_id=getattr(row, "template_id", None),
        template_name=(getattr(row, "template_name_snapshot", "") or "").strip() or DEFAULT_STYLE_NAME,
        template_badge=(getattr(row, "template_badge_snapshot", "") or "").strip() or DEFAULT_STYLE_BADGE,
        template_intro=(getattr(row, "template_intro_snapshot", "") or "").strip() or DEFAULT_STYLE_INTRO,
        preferred_template_mode=pref_mode,  # type: ignore[arg-type]
        preferred_template_id=pref_tid,
        created_at=row.created_at.strftime("%Y-%m-%d %H:%M:%S") if row.created_at else "",
        updated_at=row.updated_at.strftime("%Y-%m-%d %H:%M:%S") if row.updated_at else "",
    )


def collect_other_mode_template_ids(
    ai_db: Session,
    user_id: int,
    attachment_uuid: str,
    exclude_play_mode: str,
) -> List[int]:
    """收集同张照片其他已解锁花样使用过的 template_id，供随机盲盒联合防连抽。"""
    rows = (
        ai_db.query(AiPhotoPlay.template_id)
        .filter(
            AiPhotoPlay.user_id == user_id,
            AiPhotoPlay.attachment_uuid == attachment_uuid,
            AiPhotoPlay.play_mode != exclude_play_mode,
            AiPhotoPlay.template_id.isnot(None),
        )
        .all()
    )
    return [int(r[0]) for r in rows if r and r[0]]


def load_owned_image_attachment(
    main_db: Session,
    user_id: int,
    attachment_uuid: str,
) -> Tuple[Attachment, Log]:
    att = main_db.query(Attachment).filter(Attachment.uuid == attachment_uuid).first()
    if att is None or not att.log_uuid:
        raise HTTPException(status_code=404, detail="没有找到这张照片")
    log = (
        main_db.query(Log)
        .options(selectinload(Log.persons), selectinload(Log.dino_config))
        .filter(Log.uuid == att.log_uuid, Log.user_id == user_id, Log.is_deleted == False)
        .first()
    )
    if log is None:
        raise HTTPException(status_code=404, detail="没有找到这张照片所属的日记")
    if not (att.mime_type or "").startswith("image/"):
        raise HTTPException(status_code=400, detail="当前仅支持图片附件参与看图互动哦")
    return att, log


def collect_avoid_repeat_texts(
    ai_db: Session,
    user_id: int,
    log_uuid: str,
    attachment_uuid: str,
    current_play_mode: Optional[str] = None,
) -> List[str]:
    """收集精准短旧梗摘要：当前花样保留《标题》+前28字，其余花样与层1彩蛋仅留短标题防拉黑核心主体词。"""
    snippets: List[str] = []
    cached_rows = (
        ai_db.query(AiPhotoPlay)
        .filter(AiPhotoPlay.user_id == user_id, AiPhotoPlay.attachment_uuid == attachment_uuid)
        .all()
    )
    if current_play_mode:
        for row in cached_rows:
            if row.play_mode == current_play_mode:
                head = strip_outer_book_quotes(row.headline)
                body = (row.content_text or "").strip()[:28]
                item = f"《{head}》{body}" if head else body
                if item:
                    snippets.append(item)
                break
    for row in cached_rows:
        if len(snippets) >= 4:
            break
        if row.play_mode != current_play_mode:
            other_head = strip_outer_book_quotes(row.headline)
            if other_head:
                snippets.append(f"《{other_head}》")
    if len(snippets) < 4:
        fb = ai_db.query(AiDiaryFeedback).filter(AiDiaryFeedback.log_uuid == log_uuid).first()
        if fb and fb.photo_plays_json:
            for item in safe_json_list(fb.photo_plays_json):
                if len(snippets) >= 4:
                    break
                if isinstance(item, dict) and item.get("attachment_uuid") == attachment_uuid:
                    hl = strip_outer_book_quotes(item.get("headline"))
                    if hl:
                        snippets.append(f"《{hl}》")
    deduped: List[str] = []
    for s in snippets:
        if s and s not in deduped:
            deduped.append(s)
    return deduped[:4]


def collect_used_photo_headlines(
    ai_db: Session,
    user_id: int,
    log_uuid: str,
    attachment_uuid: str,
) -> List[str]:
    """保序去重收集同张照片全部已缓存花样标题与层 1 彩蛋标题（供防撞车校验）。"""
    headlines: List[str] = []
    seen: set[str] = set()

    def _add(raw_hl: Optional[str]) -> None:
        hl = strip_outer_book_quotes(clean_generated_text_artifact(raw_hl or ""))
        if hl and hl not in seen:
            seen.add(hl)
            headlines.append(hl)

    cached_rows = (
        ai_db.query(AiPhotoPlay.headline)
        .filter(AiPhotoPlay.user_id == user_id, AiPhotoPlay.attachment_uuid == attachment_uuid)
        .all()
    )
    for (raw_hl,) in cached_rows:
        _add(raw_hl)
    fb = ai_db.query(AiDiaryFeedback).filter(AiDiaryFeedback.log_uuid == log_uuid).first()
    if fb and fb.photo_plays_json:
        for item in safe_json_list(fb.photo_plays_json):
            if isinstance(item, dict) and item.get("attachment_uuid") == attachment_uuid:
                _add(item.get("headline"))
    return headlines


def build_diary_brief(ai_db: Session, log: Log) -> Dict[str, Any]:
    """构建方案 A 日记事实锚点（标题/日期/情绪标签/人物/正文前350字/悄悄话前150字，不传内置恐龙名）。"""
    persons = [
        f"{p.name}（{p.relationship}）" if p.relationship else p.name
        for p in (log.persons or [])
        if not p.is_deleted
    ]
    clean_content = strip_sticker_tags(log.content).strip()
    content_excerpt = clean_content[:350]
    own_thoughts = (log.own_thoughts or "").strip()[:150]
    dino = getattr(log, "dino_config", None)
    mood_label = str(dino.mood_label).strip() if (dino and dino.mood_label) else ""
    incident_date = log.incident_date.strftime("%Y-%m-%d") if log.incident_date else ""
    summary = ""
    if not clean_content or len(clean_content) > 350:
        mat = ai_db.query(AiEssayMaterial.event_summary).filter(AiEssayMaterial.log_uuid == log.uuid).first()
        summary = (mat[0] or "").strip() if mat else content_excerpt[:80]
    return {
        "title": (log.title or "").strip(),
        "incident_date": incident_date,
        "mood_label": mood_label,
        "persons": persons,
        "content_excerpt": content_excerpt,
        "own_thoughts": own_thoughts,
        "summary": summary,
    }


def unreadable_message(companion_name: str) -> str:
    return f"{companion_name}把放大镜贴到鼻尖上啦，但这张照片有点糊或太暗，实在没看清藏着啥宝藏～你能偷偷告诉我拍的是什么吗？"


def cleanup_attachment_photo_plays(
    ai_db: Session,
    attachment_uuid: str,
    log_uuid: Optional[str] = None,
) -> int:
    """删图或同 UUID 覆盖换图时，立即物理清理该图缓存、排队任务与看图通知并剔除层 1 彩蛋。"""
    if not attachment_uuid:
        return 0
    deleted = (
        ai_db.query(AiPhotoPlay)
        .filter(AiPhotoPlay.attachment_uuid == attachment_uuid)
        .delete(synchronize_session=False)
    )
    ai_db.query(AiPhotoPlayTask).filter(
        AiPhotoPlayTask.attachment_uuid == attachment_uuid
    ).delete(synchronize_session=False)
    ai_db.query(AiNotification).filter(
        AiNotification.attachment_uuid == attachment_uuid
    ).delete(synchronize_session=False)
    if log_uuid:
        fb = ai_db.query(AiDiaryFeedback).filter(AiDiaryFeedback.log_uuid == log_uuid).first()
        if fb and fb.photo_plays_json:
            items = safe_json_list(fb.photo_plays_json)
            filtered = [
                it for it in items
                if not (isinstance(it, dict) and it.get("attachment_uuid") == attachment_uuid)
            ]
            if len(filtered) != len(items):
                fb.photo_plays_json = json.dumps(filtered, ensure_ascii=False)
                fb.analyzed_image_count = max(0, int(fb.analyzed_image_count or 0) - 1)
                ai_db.add(fb)
    ai_db.commit()
    return int(deleted or 0)


def list_attachment_photo_plays(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    attachment_uuid: str,
) -> AiPhotoPlaysListResponse:
    """只读查询某张照片已缓存的全部互动花样（停用白名单账号策略 B 放行）。"""
    load_owned_image_attachment(main_db, user_id, attachment_uuid)
    rows = (
        ai_db.query(AiPhotoPlay)
        .filter(AiPhotoPlay.user_id == user_id, AiPhotoPlay.attachment_uuid == attachment_uuid)
        .order_by(AiPhotoPlay.id.asc())
        .all()
    )
    return AiPhotoPlaysListResponse(
        companion_name=get_companion_name(ai_db),
        attachment_uuid=attachment_uuid,
        items=[serialize_photo_play(r) for r in rows],
    )


def sync_user_photo_plays(
    main_db: Session,
    ai_db: Session,
    user_id: int,
) -> AiPhotoPlaysSyncResponse:
    """全量同步当前孩子账号全部存活图片附件的互动缓存（供 Android L3 Room 离线秒开）。"""
    rows = (
        ai_db.query(AiPhotoPlay)
        .filter(AiPhotoPlay.user_id == user_id)
        .order_by(AiPhotoPlay.id.asc())
        .all()
    )
    if not rows:
        return AiPhotoPlaysSyncResponse(companion_name=get_companion_name(ai_db), items=[])

    active_log_uuids = {
        str(r[0])
        for r in main_db.query(Log.uuid).filter(Log.user_id == user_id, Log.is_deleted == False).all()
    }
    valid_att_uuids = {
        str(r[0])
        for r in main_db.query(Attachment.uuid)
        .filter(Attachment.log_uuid.in_(active_log_uuids))
        .all()
    } if active_log_uuids else set()

    valid_items = [
        serialize_photo_play(r)
        for r in rows
        if r.log_uuid in active_log_uuids and r.attachment_uuid in valid_att_uuids
    ]
    return AiPhotoPlaysSyncResponse(
        companion_name=get_companion_name(ai_db),
        items=valid_items,
    )

