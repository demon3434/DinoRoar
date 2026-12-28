"""
中外文学名家与伙伴风格模板服务：
1. 幂等播种内置文学风格模板（不覆盖管理员已修改的内置模板）；
2. 4 级优先级生效解析（本次显式请求 > 孩子上次自选记忆 > 家长单账号覆盖 > 全局默认）；
3. 智能防连抽随机算法（启用模板 ≥ 2 时排除同场景上一次使用的 template_id）；
4. 孩子自选记忆读写（严格与家长覆盖隔离，推理失败不脏写记忆）与安全回退；
5. 管理端模板 CRUD、克隆、内置模板恢复默认与删除自定义模板时的安全引用清理。
"""

import datetime
import random
import re
from dataclasses import dataclass
from typing import Dict, Iterable, List, Optional, Tuple

from fastapi import HTTPException
from sqlalchemy.orm import Session

from ...models_ai import AiPromptTemplate, AiServiceConfig, AiUserPolicy
from .persona_guard import (
    apply_builtin_spec_to_row,
    compute_builtin_spec_hash,
    should_auto_upgrade_builtin_row,
)
from .prompt_registry import load_builtin_categories, load_builtin_templates, load_template_migration_rules

RANDOM_MODE_BADGE = "🎲 随机风格"
VALID_MODES = ("fixed", "random")
VALID_REQUEST_MODES = ("default", "fixed", "random", "follow_default")


@dataclass(frozen=True)
class StylePreferenceSummary:
    """供 /api/ai/status 与互动/重跑接口返回的当前账号风格偏好摘要。"""

    allow_child_template_switch: bool
    active_template_mode: str  # fixed | random
    active_template_id: Optional[int]
    active_template_badge: str
    style_preference_source: str  # child_memory | user_override | global_default
    default_template_badge: str


def format_template_badge(tpl: Optional[AiPromptTemplate]) -> str:
    if tpl is None:
        return ""
    emoji = (tpl.badge_emoji or "").strip()
    label = (tpl.badge_label or tpl.name or "").strip()
    return f"{emoji} {label}".strip()


def snapshot_from_template(tpl: Optional[AiPromptTemplate]) -> Dict[str, object]:
    """抽取落盘至 ai_diary_feedbacks / ai_photo_plays 的真实作家快照四元组。"""
    if tpl is None:
        return {
            "template_id": None,
            "template_name_snapshot": "",
            "template_badge_snapshot": "",
            "template_intro_snapshot": "",
        }
    return {
        "template_id": int(tpl.id),
        "template_name_snapshot": (tpl.name or "")[:48],
        "template_badge_snapshot": format_template_badge(tpl)[:32],
        "template_intro_snapshot": (tpl.author_intro or "")[:160],
    }


def _get_or_init_cfg(ai_db: Session) -> AiServiceConfig:
    cfg = ai_db.query(AiServiceConfig).filter(AiServiceConfig.id == 1).first()
    if cfg is None:
        cfg = AiServiceConfig(id=1)
        ai_db.add(cfg)
        ai_db.commit()
        ai_db.refresh(cfg)
    return cfg


def _clear_template_refs(ai_db: Session, template_id: int) -> None:
    """清理全局默认、家长覆盖与孩子记忆中对指定模板的悬空引用，安全切回随机模式。"""
    cfg = _get_or_init_cfg(ai_db)
    if cfg.default_template_id == template_id:
        cfg.default_template_id = None
        cfg.default_template_mode = "random"
        ai_db.add(cfg)
    ai_db.query(AiUserPolicy).filter(AiUserPolicy.template_id_override == template_id).update(
        {AiUserPolicy.template_mode_override: None, AiUserPolicy.template_id_override: None}, synchronize_session=False
    )
    ai_db.query(AiUserPolicy).filter(AiUserPolicy.child_last_template_id == template_id).update(
        {AiUserPolicy.child_last_template_mode: None, AiUserPolicy.child_last_template_id: None}, synchronize_session=False
    )


def seed_builtin_templates(ai_db: Session) -> int:
    """启动时幂等播种内置文学风格模板，平滑迁移旧分类、自动升级未定制旧版模板并退场已下线模板。"""
    builtins = load_builtin_templates()
    legacy_cat_map, realign_old_cats = load_template_migration_rules()
    valid_cats = {c["name"] for c in load_builtin_categories()}
    legacy_cats = set(legacy_cat_map.keys())
    builtin_map = {str(it["template_key"]).strip(): it for it in builtins if str(it.get("template_key") or "").strip()}
    existing_keys = {str(r[0]) for r in ai_db.query(AiPromptTemplate.template_key).all()}
    inserted, now = 0, datetime.datetime.now()
    for idx, item in enumerate(builtins, start=1):
        key = str(item["template_key"]).strip()
        if not key or key in existing_keys:
            continue
        ai_db.add(AiPromptTemplate(
            template_key=key, name=str(item.get("name") or key)[:48],
            badge_emoji=str(item.get("badge_emoji") or "✍️")[:16],
            badge_label=str(item.get("badge_label") or item.get("name") or key)[:24],
            category=str(item.get("category") or "未分类")[:24],
            author_intro=str(item.get("author_intro") or "")[:160],
            core_persona=str(item.get("core_persona") or ""), diary_style_rule=str(item.get("diary_style_rule") or ""),
            photo_style_rule=str(item.get("photo_style_rule") or ""), comfort_guardrail=str(item.get("comfort_guardrail") or ""),
            sample_preview=str(item.get("sample_preview") or ""), avoid_words=str(item.get("avoid_words") or "")[:255],
            temp_diary=float(item.get("temp_diary", 0.35)), temp_photo=float(item.get("temp_photo", 0.35)),
            temp_photo_refresh=float(item.get("temp_photo_refresh", 0.50)), is_builtin=True, is_enabled=True,
            sort_order=int(item.get("sort_order", idx * 10)),
            builtin_spec_hash=compute_builtin_spec_hash(item), created_at=now, updated_at=now,
        ))
        inserted += 1
    if inserted > 0:
        ai_db.commit()
    retired_rows = [r for r in ai_db.query(AiPromptTemplate).filter(AiPromptTemplate.is_builtin == True).all() if r.template_key not in builtin_map]
    for old_row in retired_rows:
        _clear_template_refs(ai_db, int(old_row.id))
        ai_db.delete(old_row)
    if retired_rows:
        ai_db.commit()
    migrated = 0
    for row in ai_db.query(AiPromptTemplate).filter(AiPromptTemplate.is_builtin == True).all():
        cur_cat, spec = (row.category or "").strip(), builtin_map.get(row.template_key)
        if not spec:
            continue
        latest_hash = compute_builtin_spec_hash(spec)
        if row.template_key in realign_old_cats and cur_cat == realign_old_cats[row.template_key]:
            apply_builtin_spec_to_row(row, spec)
            migrated += 1
        elif should_auto_upgrade_builtin_row(row, latest_hash, valid_cats, legacy_cats):
            apply_builtin_spec_to_row(row, spec)
            migrated += 1
        elif cur_cat in legacy_cat_map:
            row.category = legacy_cat_map[cur_cat]
            migrated += 1
    cfg = _get_or_init_cfg(ai_db)
    if (getattr(cfg, "default_template_mode", "random") or "random") == "fixed" and not getattr(cfg, "default_template_id", None):
        cfg.default_template_mode = "random"
        ai_db.add(cfg)
        migrated += 1
    if migrated > 0:
        ai_db.commit()
    return inserted


def list_all_templates(ai_db: Session) -> List[AiPromptTemplate]:
    return (
        ai_db.query(AiPromptTemplate)
        .order_by(AiPromptTemplate.sort_order.asc(), AiPromptTemplate.id.asc())
        .all()
    )


def list_enabled_templates(ai_db: Session) -> List[AiPromptTemplate]:
    return (
        ai_db.query(AiPromptTemplate)
        .filter(AiPromptTemplate.is_enabled == True)
        .order_by(AiPromptTemplate.sort_order.asc(), AiPromptTemplate.id.asc())
        .all()
    )


def get_fallback_default_template(ai_db: Session) -> Optional[AiPromptTemplate]:
    """安全获取兜底模板（纯按排序取首条启用模板，再否则首条模板，不硬编码任何具体作家）。"""
    enabled = list_enabled_templates(ai_db)
    if enabled:
        return enabled[0]
    return ai_db.query(AiPromptTemplate).order_by(AiPromptTemplate.sort_order.asc(), AiPromptTemplate.id.asc()).first()


def _get_enabled_by_id(ai_db: Session, template_id: Optional[int]) -> Optional[AiPromptTemplate]:
    if not template_id:
        return None
    return (
        ai_db.query(AiPromptTemplate)
        .filter(AiPromptTemplate.id == int(template_id), AiPromptTemplate.is_enabled == True)
        .first()
    )


def pick_random_template(
    ai_db: Session,
    exclude_template_id: Optional[int] = None,
    exclude_template_ids: Optional[Iterable[int]] = None,
) -> Optional[AiPromptTemplate]:
    """智能防连抽随机算法：启用模板 ≥ 2 时排除同场景上次及本任务已失败的 template_id 集合。"""
    pool = list_enabled_templates(ai_db)
    if not pool:
        return get_fallback_default_template(ai_db)
    failed_set = {int(tid) for tid in (exclude_template_ids or ()) if tid}
    exclude_set = set(failed_set)
    if exclude_template_id:
        exclude_set.add(int(exclude_template_id))
    if len(pool) >= 2 and exclude_set:
        filtered = [t for t in pool if int(t.id) not in exclude_set]
        if filtered:
            return random.choice(filtered)
        if failed_set and failed_set != exclude_set:
            fallback_no_failed = [t for t in pool if int(t.id) not in failed_set]
            if fallback_no_failed:
                return random.choice(fallback_no_failed)
    return random.choice(pool)


def _resolve_parent_default(
    ai_db: Session,
    cfg: AiServiceConfig,
    policy: Optional[AiUserPolicy],
) -> Tuple[str, Optional[AiPromptTemplate], str]:
    """解析家长覆盖层 + 全局默认层，返回 (mode, fixed_tpl_or_none, source)。"""
    p_mode = (getattr(policy, "template_mode_override", None) or "").strip() if policy else ""
    if p_mode == "random":
        return "random", None, "user_override"
    if p_mode == "fixed":
        tpl = _get_enabled_by_id(ai_db, getattr(policy, "template_id_override", None))
        if tpl is not None:
            return "fixed", tpl, "user_override"

    g_mode = (getattr(cfg, "default_template_mode", None) or "random").strip()
    if g_mode == "fixed":
        tpl = _get_enabled_by_id(ai_db, getattr(cfg, "default_template_id", None))
        if tpl is not None:
            return "fixed", tpl, "global_default"
    return "random", None, "global_default"


def resolve_user_style_preference(ai_db: Session, user_id: int) -> StylePreferenceSummary:
    """计算孩子当前生效的偏好摘要（不触发随机抽取，随机态返回 🎲 随机风格）。"""
    cfg = _get_or_init_cfg(ai_db)
    allow_switch = bool(getattr(cfg, "allow_child_template_switch", True))
    policy = ai_db.query(AiUserPolicy).filter(AiUserPolicy.user_id == user_id).first()

    def_mode, def_tpl, def_source = _resolve_parent_default(ai_db, cfg, policy)
    default_badge = RANDOM_MODE_BADGE if def_mode == "random" else format_template_badge(def_tpl)

    if allow_switch and policy is not None:
        child_mode = (getattr(policy, "child_last_template_mode", None) or "").strip()
        if child_mode == "random":
            return StylePreferenceSummary(
                allow_child_template_switch=True,
                active_template_mode="random",
                active_template_id=None,
                active_template_badge=RANDOM_MODE_BADGE,
                style_preference_source="child_memory",
                default_template_badge=default_badge,
            )
        if child_mode == "fixed":
            child_tpl = _get_enabled_by_id(ai_db, getattr(policy, "child_last_template_id", None))
            if child_tpl is not None:
                return StylePreferenceSummary(
                    allow_child_template_switch=True,
                    active_template_mode="fixed",
                    active_template_id=int(child_tpl.id),
                    active_template_badge=format_template_badge(child_tpl),
                    style_preference_source="child_memory",
                    default_template_badge=default_badge,
                )

    return StylePreferenceSummary(
        allow_child_template_switch=allow_switch,
        active_template_mode=def_mode,
        active_template_id=int(def_tpl.id) if (def_mode == "fixed" and def_tpl is not None) else None,
        active_template_badge=default_badge,
        style_preference_source=def_source,
        default_template_badge=default_badge,
    )


def resolve_effective_template(
    ai_db: Session,
    user_id: int,
    requested_mode: Optional[str] = None,
    requested_template_id: Optional[int] = None,
    exclude_template_id: Optional[int] = None,
    force_requested: bool = False,
    exclude_template_ids: Optional[Iterable[int]] = None,
) -> Optional[AiPromptTemplate]:
    """
    严格按 4 级优先级解析本次推理实际使用的文学模板实例（若为随机则立即防连抽抽取具体实例）：
    1. 本次显式请求（allow_child_template_switch=true 或管理员强制指定 force_requested=true）
    2. 孩子上次自选记忆层（allow_child_template_switch=true 且记忆非空且启用）
    3. 家长单账号覆盖层
    4. 全局默认层（默认随机风格，不硬编码具体作家）
    """
    cfg = _get_or_init_cfg(ai_db)
    allow_switch = bool(getattr(cfg, "allow_child_template_switch", True))
    policy = ai_db.query(AiUserPolicy).filter(AiUserPolicy.user_id == user_id).first()
    req_mode = (requested_mode or "").strip()

    if allow_switch or force_requested:
        if req_mode == "random":
            return pick_random_template(ai_db, exclude_template_id, exclude_template_ids)
        if req_mode == "fixed":
            tpl = _get_enabled_by_id(ai_db, requested_template_id)
            if tpl is not None:
                return tpl
            # 管理员批量补跑指定的模板若在执行前被停用，直接回退随机，防止穿透落入孩子临时记忆
            if force_requested:
                return pick_random_template(ai_db, exclude_template_id, exclude_template_ids)
        if req_mode == "follow_default":
            def_mode, def_tpl, _ = _resolve_parent_default(ai_db, cfg, policy)
            if def_mode == "random":
                return pick_random_template(ai_db, exclude_template_id, exclude_template_ids)
            return def_tpl or get_fallback_default_template(ai_db)

    if allow_switch and policy is not None:
        child_mode = (getattr(policy, "child_last_template_mode", None) or "").strip()
        if child_mode == "random":
            return pick_random_template(ai_db, exclude_template_id, exclude_template_ids)
        if child_mode == "fixed":
            child_tpl = _get_enabled_by_id(ai_db, getattr(policy, "child_last_template_id", None))
            if child_tpl is not None:
                return child_tpl

    def_mode, def_tpl, _ = _resolve_parent_default(ai_db, cfg, policy)
    if def_mode == "random":
        return pick_random_template(ai_db, exclude_template_id, exclude_template_ids)
    return def_tpl or get_fallback_default_template(ai_db)


def save_child_style_memory(
    ai_db: Session,
    user_id: int,
    requested_mode: Optional[str],
    requested_template_id: Optional[int],
) -> bool:
    """
    更新孩子上次自选记忆层（严禁覆盖家长覆盖列）：
    - allow_child_template_switch=false 或 mode="default"/空 → 不修改记忆；
    - mode="follow_default" → 清空记忆恢复家长/全局默认；
    - mode="random" → 记住随机模式；
    - mode="fixed" 且模板存在并启用 → 记住指定模板 ID。
    """
    mode = (requested_mode or "").strip()
    if mode not in ("fixed", "random", "follow_default"):
        return False
    cfg = _get_or_init_cfg(ai_db)
    if not getattr(cfg, "allow_child_template_switch", True):
        return False

    if mode == "fixed" and _get_enabled_by_id(ai_db, requested_template_id) is None:
        return False

    policy = ai_db.query(AiUserPolicy).filter(AiUserPolicy.user_id == user_id).first()
    if policy is None:
        policy = AiUserPolicy(user_id=user_id, is_enabled=False)
        ai_db.add(policy)

    if mode == "follow_default":
        policy.child_last_template_mode = None
        policy.child_last_template_id = None
    elif mode == "random":
        policy.child_last_template_mode = "random"
        policy.child_last_template_id = None
    else:
        policy.child_last_template_mode = "fixed"
        policy.child_last_template_id = int(requested_template_id)  # type: ignore[arg-type]

    policy.updated_at = datetime.datetime.now()
    ai_db.add(policy)
    ai_db.commit()
    return True


def _sanitize_template_key(raw: str) -> str:
    slug = re.sub(r"[^a-z0-9_]+", "_", (raw or "").strip().lower()).strip("_")
    return slug[:40] if slug else f"custom_{int(datetime.datetime.now().timestamp())}"


def create_custom_template(ai_db: Session, data: Dict[str, object]) -> AiPromptTemplate:
    base_key = _sanitize_template_key(str(data.get("template_key") or data.get("name") or "custom"))
    key = base_key
    suffix = 1
    while ai_db.query(AiPromptTemplate.id).filter(AiPromptTemplate.template_key == key).first() is not None:
        suffix += 1
        key = f"{base_key[:34]}_{suffix}"
    now = datetime.datetime.now()
    tpl = AiPromptTemplate(
        template_key=key,
        name=str(data.get("name") or "").strip()[:48],
        badge_emoji=str(data.get("badge_emoji") or "✍️").strip()[:16],
        badge_label=str(data.get("badge_label") or data.get("name") or "").strip()[:24],
        category=str(data.get("category") or "自定义").strip()[:24],
        author_intro=str(data.get("author_intro") or "").strip()[:160],
        core_persona=str(data.get("core_persona") or "").strip(),
        diary_style_rule=str(data.get("diary_style_rule") or "").strip(),
        photo_style_rule=str(data.get("photo_style_rule") or "").strip(),
        comfort_guardrail=str(data.get("comfort_guardrail") or "").strip(),
        sample_preview=str(data.get("sample_preview") or "").strip(),
        avoid_words=str(data.get("avoid_words") or "").strip()[:255],
        temp_diary=float(data.get("temp_diary", 0.35)),
        temp_photo=float(data.get("temp_photo", 0.35)),
        temp_photo_refresh=float(data.get("temp_photo_refresh", 0.50)),
        is_builtin=False,
        is_enabled=bool(data.get("is_enabled", True)),
        sort_order=int(data.get("sort_order", 200)),
        created_at=now,
        updated_at=now,
    )
    ai_db.add(tpl)
    ai_db.commit()
    ai_db.refresh(tpl)
    return tpl


def update_template(ai_db: Session, template_id: int, data: Dict[str, object]) -> AiPromptTemplate:
    tpl = ai_db.query(AiPromptTemplate).filter(AiPromptTemplate.id == template_id).first()
    if tpl is None:
        raise HTTPException(status_code=404, detail="未找到该文学风格模板")
    allowed = (
        "name", "badge_emoji", "badge_label", "category", "author_intro",
        "core_persona", "diary_style_rule", "photo_style_rule", "comfort_guardrail",
        "sample_preview", "avoid_words", "temp_diary", "temp_photo",
        "temp_photo_refresh", "is_enabled", "sort_order",
    )
    for field in allowed:
        if field in data and data[field] is not None:
            setattr(tpl, field, data[field])
    # 至少保留 1 套启用模板，防止随机/回退池空置
    if not tpl.is_enabled:
        other_enabled = (
            ai_db.query(AiPromptTemplate.id)
            .filter(AiPromptTemplate.id != template_id, AiPromptTemplate.is_enabled == True)
            .first()
        )
        if other_enabled is None:
            ai_db.rollback()
            raise HTTPException(status_code=400, detail="至少需要保留 1 套启用的风格模板")
    tpl.updated_at = datetime.datetime.now()
    ai_db.add(tpl)
    ai_db.commit()
    ai_db.refresh(tpl)
    return tpl


def clone_template(ai_db: Session, source_id: int, new_name: Optional[str] = None) -> AiPromptTemplate:
    src = ai_db.query(AiPromptTemplate).filter(AiPromptTemplate.id == source_id).first()
    if src is None:
        raise HTTPException(status_code=404, detail="未找到要克隆的模板")
    cloned_name = (new_name or f"{src.name} 副本").strip()[:48]
    return create_custom_template(ai_db, {
        "template_key": f"{src.template_key}_copy", "name": cloned_name,
        "badge_emoji": src.badge_emoji,
        "badge_label": (new_name.split("·")[0].strip() if new_name else f"{src.badge_label}副本")[:24],
        "category": src.category, "author_intro": src.author_intro,
        "core_persona": src.core_persona, "diary_style_rule": src.diary_style_rule,
        "photo_style_rule": src.photo_style_rule, "comfort_guardrail": src.comfort_guardrail,
        "sample_preview": src.sample_preview, "avoid_words": src.avoid_words,
        "temp_diary": src.temp_diary, "temp_photo": src.temp_photo,
        "temp_photo_refresh": src.temp_photo_refresh, "is_enabled": True,
        "sort_order": int(src.sort_order or 100) + 5,
    })


def reset_builtin_template(ai_db: Session, template_id: int) -> AiPromptTemplate:
    tpl = ai_db.query(AiPromptTemplate).filter(AiPromptTemplate.id == template_id).first()
    if tpl is None:
        raise HTTPException(status_code=404, detail="未找到该文学风格模板")
    if not tpl.is_builtin:
        raise HTTPException(status_code=400, detail="仅内置模板支持一键恢复出厂默认")
    src = {str(it["template_key"]): it for it in load_builtin_templates()}.get(tpl.template_key)
    if src is None:
        raise HTTPException(status_code=404, detail="内置默认表中未找到该模板定义")
    apply_builtin_spec_to_row(tpl, src)
    tpl.is_enabled = True
    tpl.updated_at = datetime.datetime.now()
    ai_db.add(tpl)
    ai_db.commit()
    ai_db.refresh(tpl)
    return tpl


def delete_custom_template(ai_db: Session, template_id: int) -> Dict[str, object]:
    tpl = ai_db.query(AiPromptTemplate).filter(AiPromptTemplate.id == template_id).first()
    if tpl is None:
        raise HTTPException(status_code=404, detail="未找到该文学风格模板")
    if tpl.is_builtin:
        raise HTTPException(status_code=400, detail="内置文学风格模板不可删除，如需屏蔽请切换停用")

    # 清理全局默认、家长覆盖与孩子记忆中对该自定义模板的引用，安全回退上级默认
    _clear_template_refs(ai_db, int(template_id))
    name = tpl.name
    ai_db.delete(tpl)
    ai_db.commit()
    return {"deleted": True, "id": int(template_id), "name": name}

