"""
服务器多模型配置模板库（独立 JSON 文件）业务编排服务：
- 严禁预置或硬编码任何个人私密模型配置；
- 支持全生命周期：脱敏列表+差异对比+实时运行态、创建/克隆/固化运行态、编辑/安全重命名、置顶、
  草稿隔离试连、安全排空自动切换（Strict 409 / Graceful Drain & Switch）与删除；
- 全部返回 DTO 一律脱敏，严禁明文 API Key 外泄；
- 单个 JSON 损坏时仅将该项标 corrupted=True，绝不影响其余模板或主服务。
"""

import datetime
import logging
from typing import Any, Dict, List, Optional

from fastapi import HTTPException
from sqlalchemy.orm import Session

from ...schemas.ai import (
    AiConnectionTestRequest,
    AiConnectionTestResponse,
    AiModelProfileActivateResponse,
)
from ...schemas.ai_model_profiles import (
    AiModelProfileDeleteResponse,
    AiModelProfileDiffItem,
    AiModelProfileDraftTestRequest,
    AiModelProfileDto,
    AiModelProfileListResponse,
    AiModelProfileSaveRequest,
    AiModelProfileUpdateRequest,
    AiPendingModelSwitchDto,
    SwitchMode,
)
from .config_service import get_or_init_config, serialize_service_config
from .gateway import probe_health, run_connection_test
from .gateway_options import (
    parse_and_validate_extra_body,
    validate_temperature_min,
)
from .model_profile_storage import (
    STORAGE_HINT,
    apply_canon_to_cfg,
    apply_field_overrides,
    assert_can_activate,
    atomic_write_json,
    build_health_only_test_response,
    build_inference_options_from_canon,
    build_profile_doc,
    canonical_fields_from_cfg,
    canonical_fields_from_raw,
    compute_profile_diff,
    get_model_profiles_dir,
    normalize_profile_tags,
    read_profile_file,
    read_source_api_key,
    resolve_profile_path,
    serialize_profile_dto,
    validate_profile_key,
)
from .runtime_guard import (
    build_model_busy_http_exception,
    clear_pending_switch,
    get_pending_switch_key,
    get_runtime_status,
    on_profile_deleted,
    on_profile_renamed,
    register_switch_executor,
    schedule_pending_switch,
)

logger = logging.getLogger("DinoRoar.ai_model_profiles")

# 保持既有导入路径向后兼容
__all__ = [
    "get_model_profiles_dir",
    "validate_profile_key",
    "list_model_profiles",
    "save_model_profile",
    "update_model_profile",
    "set_model_profile_pinned",
    "activate_model_profile",
    "test_model_profile_connection",
    "test_model_profile_draft",
    "delete_model_profile",
]


def _execute_queued_profile_switch(ai_db: Session, raw_key: str) -> None:
    """供 runtime_guard 在安全排空归零时调用的原子切换回调。"""
    key, target = resolve_profile_path(raw_key)
    if not target.is_file():
        raise RuntimeError(f"待切换模型模板「{key}.json」不存在")
    raw, err = read_profile_file(target, key)
    if raw is None:
        raise RuntimeError(f"待切换模型模板格式损坏：{err}")
    canon = canonical_fields_from_raw(raw)
    cfg = get_or_init_config(ai_db)
    assert_can_activate(cfg, canon)
    apply_canon_to_cfg(ai_db, cfg, key, canon)


register_switch_executor(_execute_queued_profile_switch)


def _apply_or_queue_switch(
    ai_db: Session,
    cfg: Any,
    key: str,
    profile_name: str,
    filename: str,
    canon: Dict[str, Any],
    switch_mode: SwitchMode,
) -> tuple[str, Optional[AiPendingModelSwitchDto]]:
    """统一安全切换状态机：空闲直接生效，忙碌时 strict 抛 409、queue 登记排空自动切换。"""
    status = get_runtime_status(ai_db)
    if not status.busy:
        apply_canon_to_cfg(ai_db, cfg, key, canon)
        clear_pending_switch()
        return "applied", None
    if switch_mode == "strict":
        raise build_model_busy_http_exception(status)

    pending = schedule_pending_switch(key, profile_name, filename)
    # 防止登记瞬间在途调用刚好结束导致空等
    recheck = get_runtime_status(ai_db)
    if not recheck.busy:
        apply_canon_to_cfg(ai_db, cfg, key, canon)
        clear_pending_switch()
        return "applied", None
    return "queued", pending


def list_model_profiles(ai_db: Session) -> AiModelProfileListResponse:
    """实时扫描服务器模型模板目录，返回置顶有序脱敏列表、字段级差异与运行态。"""
    cfg = get_or_init_config(ai_db)
    active_key = (getattr(cfg, "active_profile_key", "") or "").strip()
    pending_key = get_pending_switch_key()
    base = get_model_profiles_dir()
    items: List[AiModelProfileDto] = []
    active_diff: List[AiModelProfileDiffItem] = []
    cfg_canon = canonical_fields_from_cfg(cfg)

    for path in sorted(base.glob("*.json")):
        if path.name.startswith(".") or not path.is_file():
            continue
        p_key = path.stem
        raw, err = read_profile_file(path, p_key)
        is_active = bool(active_key and p_key == active_key)
        if is_active and raw is not None:
            active_diff = compute_profile_diff(canonical_fields_from_raw(raw), cfg_canon)
        dto = serialize_profile_dto(p_key, path.name, raw, is_active, parse_error=err)
        dto.pending_switch_queued = bool(pending_key and p_key == pending_key)
        items.append(dto)

    # 排序：当前生效 → 常用置顶（pinned）→ 最近更新倒序（损坏文件置尾）
    active_items = [i for i in items if i.is_active]
    normal_others = sorted(
        [i for i in items if not i.is_active and not i.corrupted],
        key=lambda d: (0 if d.pinned else 1, d.profile_key),
    )
    normal_others = sorted(
        normal_others,
        key=lambda d: (1 if d.pinned else 0, d.updated_at or ""),
        reverse=True,
    )
    corrupted_others = sorted(
        [i for i in items if not i.is_active and i.corrupted],
        key=lambda d: d.profile_key,
    )

    return AiModelProfileListResponse(
        storage_hint=STORAGE_HINT,
        active_profile_key=active_key,
        active_profile_modified=bool(active_diff),
        active_profile_diff=active_diff,
        runtime_status=get_runtime_status(ai_db),
        items=[*active_items, *normal_others, *corrupted_others],
    )


def save_model_profile(ai_db: Session, payload: AiModelProfileSaveRequest) -> AiModelProfileDto:
    """新建、克隆、固化运行态或覆写独立 JSON 模板（支持可选安全立即生效/排空生效）。"""
    key, target = resolve_profile_path(payload.profile_key)
    if target.exists() and not payload.overwrite:
        raise HTTPException(
            status_code=409,
            detail=f"模板文件「{key}.json」已存在，请确认是否覆盖或更换文件名",
        )

    cfg = get_or_init_config(ai_db)
    cfg_canon = canonical_fields_from_cfg(cfg)
    existing_raw: Optional[Dict[str, Any]] = None
    if target.exists():
        existing_raw, _ = read_profile_file(target, key)

    if payload.from_current_config:
        merged = dict(cfg_canon)
    else:
        merged = dict(cfg_canon)
        apply_field_overrides(merged, payload)

        if payload.clear_api_key:
            merged["api_key"] = ""
        elif payload.api_key is not None and payload.api_key.strip():
            merged["api_key"] = payload.api_key.strip()
        elif payload.copy_api_key_from and payload.copy_api_key_from.strip():
            merged["api_key"] = read_source_api_key(payload.copy_api_key_from)
        elif existing_raw and str(existing_raw.get("api_key") or "").strip():
            merged["api_key"] = str(existing_raw.get("api_key") or "").strip()
        elif payload.inherit_current_api_key:
            merged["api_key"] = cfg_canon["api_key"]
        else:
            merged["api_key"] = ""

    if payload.apply_immediately:
        assert_can_activate(cfg, merged)
        # strict 模式下先于写盘检查忙碌态，防止被拒时已改动磁盘文件
        if payload.apply_mode == "strict":
            st = get_runtime_status(ai_db)
            if st.busy:
                raise build_model_busy_http_exception(st)

    doc = build_profile_doc(
        key=key,
        profile_name=payload.profile_name,
        description=payload.description,
        pinned=(
            payload.pinned
            if ("pinned" in payload.model_fields_set or not existing_raw)
            else bool(existing_raw.get("pinned", False))
        ),
        tags=(
            payload.tags
            if ("tags" in payload.model_fields_set or not existing_raw)
            else normalize_profile_tags(existing_raw.get("tags"))
        ),
        merged=merged,
    )
    atomic_write_json(target, doc)

    queued = False
    if payload.apply_immediately:
        switch_status, _ = _apply_or_queue_switch(
            ai_db, cfg, key, doc["profile_name"], target.name, merged, payload.apply_mode
        )
        queued = switch_status == "queued"

    active_key = (getattr(cfg, "active_profile_key", "") or "").strip()
    dto = serialize_profile_dto(key, target.name, doc, is_active=(key == active_key))
    dto.pending_switch_queued = queued or (get_pending_switch_key() == key)
    return dto


def update_model_profile(
    ai_db: Session,
    raw_key: str,
    payload: AiModelProfileUpdateRequest,
) -> AiModelProfileDto:
    """直接编辑任意已激活/未激活模板全部字段，支持安全重命名与安全生效/排空生效。"""
    old_key, old_target = resolve_profile_path(raw_key)
    if not old_target.is_file():
        raise HTTPException(status_code=404, detail=f"未找到模型模板「{old_key}.json」")
    existing_raw, err = read_profile_file(old_target, old_key)
    if existing_raw is None:
        raise HTTPException(status_code=400, detail=f"模板文件格式损坏，无法编辑：{err}")

    target_key, target_path = old_key, old_target
    if payload.new_profile_key is not None and payload.new_profile_key.strip():
        target_key, target_path = resolve_profile_path(payload.new_profile_key)
        if target_key != old_key and target_path.exists():
            raise HTTPException(
                status_code=409,
                detail=f"目标文件名「{target_key}.json」已存在，请换一个文件名",
            )

    merged = canonical_fields_from_raw(existing_raw)
    apply_field_overrides(merged, payload)
    if payload.clear_api_key:
        merged["api_key"] = ""
    elif payload.api_key is not None and payload.api_key.strip():
        merged["api_key"] = payload.api_key.strip()

    fields_set = payload.model_fields_set
    new_name = (
        payload.profile_name
        if ("profile_name" in fields_set and payload.profile_name is not None)
        else str(existing_raw.get("profile_name") or target_key)
    )
    new_desc = (
        payload.description
        if ("description" in fields_set and payload.description is not None)
        else str(existing_raw.get("description") or "")
    )
    new_pinned = (
        bool(payload.pinned)
        if ("pinned" in fields_set and payload.pinned is not None)
        else bool(existing_raw.get("pinned", False))
    )
    new_tags = (
        normalize_profile_tags(payload.tags)
        if ("tags" in fields_set and payload.tags is not None)
        else normalize_profile_tags(existing_raw.get("tags"))
    )

    cfg = get_or_init_config(ai_db)
    if payload.apply_immediately:
        assert_can_activate(cfg, merged)
        if payload.apply_mode == "strict":
            st = get_runtime_status(ai_db)
            if st.busy:
                raise build_model_busy_http_exception(st)

    doc = build_profile_doc(target_key, new_name, new_desc, new_pinned, new_tags, merged)
    atomic_write_json(target_path, doc)

    renamed = target_key != old_key
    if renamed:
        try:
            old_target.unlink()
        except OSError as unlink_err:
            logger.warning(f"重命名模板后清理旧文件失败 ({old_target}): {unlink_err}")
            raise HTTPException(
                status_code=500,
                detail=f"新文件「{target_key}.json」已创建，但清理旧文件失败，请手动删除旧文件",
            ) from unlink_err
        on_profile_renamed(old_key, target_key, doc["profile_name"])

    queued = False
    if payload.apply_immediately:
        switch_status, _ = _apply_or_queue_switch(
            ai_db, cfg, target_key, doc["profile_name"], target_path.name, merged, payload.apply_mode
        )
        queued = switch_status == "queued"
    elif renamed and (getattr(cfg, "active_profile_key", "") or "").strip() == old_key:
        cfg.active_profile_key = target_key
        cfg.updated_at = datetime.datetime.now()
        ai_db.add(cfg)
        ai_db.commit()
        ai_db.refresh(cfg)

    active_key = (getattr(cfg, "active_profile_key", "") or "").strip()
    dto = serialize_profile_dto(target_key, target_path.name, doc, is_active=(target_key == active_key))
    dto.pending_switch_queued = queued or (get_pending_switch_key() == target_key)
    return dto


def set_model_profile_pinned(ai_db: Session, raw_key: str, pinned: bool) -> AiModelProfileDto:
    """轻量切换模板常用置顶标志（保留全部密钥与 updated_at，不改动运行态）。"""
    key, target = resolve_profile_path(raw_key)
    if not target.is_file():
        raise HTTPException(status_code=404, detail=f"未找到模型模板「{key}.json」")
    existing_raw, err = read_profile_file(target, key)
    if existing_raw is None:
        raise HTTPException(status_code=400, detail=f"模板文件格式损坏，无法置顶：{err}")

    updated_doc = dict(existing_raw)
    updated_doc["pinned"] = bool(pinned)
    atomic_write_json(target, updated_doc)

    cfg = get_or_init_config(ai_db)
    active_key = (getattr(cfg, "active_profile_key", "") or "").strip()
    dto = serialize_profile_dto(key, target.name, updated_doc, is_active=(key == active_key))
    dto.pending_switch_queued = get_pending_switch_key() == key
    return dto


def activate_model_profile(
    main_db: Session,
    ai_db: Session,
    raw_key: str,
    switch_mode: SwitchMode = "strict",
) -> AiModelProfileActivateResponse:
    """安全切换加载模型模板：空闲立即生效；忙碌时 strict 返 409、queue 排空等待自动切换。"""
    key, target = resolve_profile_path(raw_key)
    if not target.is_file():
        raise HTTPException(status_code=404, detail=f"未找到模型模板「{key}.json」")
    raw, err = read_profile_file(target, key)
    if raw is None:
        raise HTTPException(status_code=400, detail=f"模板文件格式损坏，无法加载：{err}")

    canon = canonical_fields_from_raw(raw)
    cfg = get_or_init_config(ai_db)
    assert_can_activate(cfg, canon)
    profile_name = str(raw.get("profile_name") or key).strip() or key

    switch_status, pending_dto = _apply_or_queue_switch(
        ai_db, cfg, key, profile_name, target.name, canon, switch_mode
    )
    msg = (
        f"已切换加载模型模板「{profile_name}」"
        if switch_status == "applied"
        else f"已暂停新任务派发，当前调用完成后将自动切换至「{profile_name}」"
    )
    return AiModelProfileActivateResponse(
        profile_key=key,
        profile_name=profile_name,
        message=msg,
        switch_status=switch_status,  # type: ignore[arg-type]
        pending_switch=pending_dto,
        config=serialize_service_config(main_db, ai_db),
    )


async def test_model_profile_connection(
    ai_db: Session,
    raw_key: str,
    timeout_seconds: int = 30,
) -> AiConnectionTestResponse:
    """严格使用指定模板文件内的连接与密钥参数进行隔离试连，不改写线上运行态配置。"""
    key, target = resolve_profile_path(raw_key)
    if not target.is_file():
        raise HTTPException(status_code=404, detail=f"未找到模型模板「{key}.json」")
    raw, err = read_profile_file(target, key)
    if raw is None:
        raise HTTPException(status_code=400, detail=f"模板文件格式损坏，无法试连：{err}")

    canon = canonical_fields_from_raw(raw)
    req = AiConnectionTestRequest(
        base_url=canon["base_url"],
        api_key=canon["api_key"],
        model_name=canon["model_name"],
        timeout_seconds=timeout_seconds,
    )
    opts = build_inference_options_from_canon(canon)
    return await run_connection_test(ai_db, req, override_options=opts, allow_cfg_key_fallback=False)


async def test_model_profile_draft(
    ai_db: Session,
    payload: AiModelProfileDraftTestRequest,
) -> AiConnectionTestResponse:
    """编辑器草稿隔离试连：严禁误借当前线上其他模型的地址、Model ID 或 API Key。"""
    base_url = (payload.base_url or "").strip().rstrip("/")
    model_name = (payload.model_name or "").strip()
    if not base_url:
        return AiConnectionTestResponse(
            health_online=False, model_loaded=False, chat_ok=False,
            message="请先填写接口地址（Base URL）", error_category="config_missing",
        )
    try:
        t_min = validate_temperature_min(payload.temperature_min)
        e_body = parse_and_validate_extra_body(payload.extra_body, strict=True)
    except ValueError as err:
        return AiConnectionTestResponse(
            health_online=False, model_loaded=False, chat_ok=False,
            message=str(err), error_category="config_invalid",
        )

    if payload.clear_api_key:
        resolved_key = ""
    elif payload.api_key is not None and payload.api_key.strip():
        resolved_key = payload.api_key.strip()
    elif payload.source_profile_key and payload.source_profile_key.strip():
        resolved_key = read_source_api_key(payload.source_profile_key)
    else:
        resolved_key = ""

    if not model_name:
        return build_health_only_test_response(await probe_health(base_url, timeout=4.0))

    req = AiConnectionTestRequest(
        base_url=base_url, api_key=resolved_key, model_name=model_name, timeout_seconds=payload.timeout_seconds
    )
    opts = build_inference_options_from_canon({
        "thinking_mode": payload.thinking_mode, "use_json_format": payload.use_json_format,
        "json_output_mode": payload.json_output_mode, "temperature_min": t_min, "extra_body": e_body,
    })
    return await run_connection_test(ai_db, req, override_options=opts, allow_cfg_key_fallback=False)


def delete_model_profile(ai_db: Session, raw_key: str) -> AiModelProfileDeleteResponse:
    """删除服务器指定模型模板文件（若处于待切换队列则同步取消排空）。"""
    key, target = resolve_profile_path(raw_key)
    if not target.is_file():
        raise HTTPException(status_code=404, detail=f"未找到模型模板「{key}.json」")
    target.unlink()
    on_profile_deleted(key)

    cfg = get_or_init_config(ai_db)
    cleared_active = False
    if (getattr(cfg, "active_profile_key", "") or "").strip() == key:
        cfg.active_profile_key = ""
        cfg.updated_at = datetime.datetime.now()
        ai_db.add(cfg)
        ai_db.commit()
        cleared_active = True

    return AiModelProfileDeleteResponse(
        deleted=True,
        profile_key=key,
        filename=target.name,
        cleared_active=cleared_active,
    )
