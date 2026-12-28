"""
服务器多模型配置模板库（JSON 独立文件）纯存储、校验与序列化底座：
- 负责路径穿越阻断、原子写入（临时文件 + fsync + os.replace + 非 Windows chmod 0600）；
- 负责 15 项运行态模型参数的规范化、管理元数据（pinned/tags）规范化与脱敏 DTO 构建；
- 负责计算模板与运行态之间的字段级脱敏差异（严格排除 pinned/tags，杜绝误报漂移）。
"""

import datetime
import json
import logging
import os
import re
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from fastapi import HTTPException
from sqlalchemy.orm import Session

from ...config import settings
from ...schemas.ai_model_profiles import AiModelProfileDiffItem, AiModelProfileDto
from .config_service import mask_api_key
from .gateway import clear_health_cache
from .gateway_options import (
    InferenceOptions,
    normalize_json_output_mode,
    normalize_thinking_mode,
    parse_and_validate_extra_body,
    resolve_json_output_mode,
    validate_temperature_min,
)

logger = logging.getLogger("DinoRoar.ai_model_profiles")

SCHEMA_VERSION = 1
STORAGE_HINT = "data/ai_model_profiles"
MAX_TAGS = 8
MAX_TAG_LEN = 16
_SAFE_KEY_RE = re.compile(r"^[\u4e00-\u9fffA-Za-z0-9._-]+$")

# 参与运行态漂移比对的字段顺序与中文标签（严禁纳入 pinned / tags 管理元数据）
PROFILE_DIFF_LABELS: Tuple[Tuple[str, str], ...] = (
    ("base_url", "接口地址 (Base URL)"),
    ("api_key", "API Key"),
    ("model_name", "模型名称 (Model ID)"),
    ("image_analysis_enabled", "图片附件分析"),
    ("max_vision_images", "单篇最多送图张数"),
    ("max_tokens", "最大输出 Tokens"),
    ("request_timeout_seconds", "单次请求超时（秒）"),
    ("max_concurrency", "最大并发数"),
    ("normal_cooldown_seconds", "常规冷却间隔（秒）"),
    ("backfill_cooldown_seconds", "补跑冷却间隔（秒）"),
    ("offline_probe_interval_seconds", "离线探测周期（秒）"),
    ("thinking_mode", "思考强度策略"),
    ("json_output_mode", "JSON 输出约束"),
    ("temperature_min", "温度下限"),
    ("extra_body", "扩展透传参数"),
)

_THINKING_DISPLAY = {
    "default": "默认（跟随服务端）",
    "low": "低思考（low）",
    "off": "关闭思考（off）",
}

_JSON_OUTPUT_DISPLAY = {
    "off": "关闭（仅靠提示词）",
    "json_object": "基础 JSON 对象",
    "json_schema": "严格 JSON Schema",
}


def get_model_profiles_dir() -> Path:
    """解析模型配置模板持久化目录并在首次访问时幂等创建。"""
    env_dir = (os.environ.get("DINOROAR_AI_MODEL_PROFILES_DIR") or "").strip()
    base = Path(env_dir) if env_dir else (Path(settings.data_dir) / "ai_model_profiles")
    base.mkdir(parents=True, exist_ok=True)
    return base


def validate_profile_key(raw_key: str) -> str:
    """严格校验模板文件名 Key，彻底阻断路径穿越与非法文件名字符。"""
    cleaned = str(raw_key or "").strip()
    if cleaned.lower().endswith(".json"):
        cleaned = cleaned[:-5].strip()
    if not cleaned:
        raise HTTPException(status_code=400, detail="模板文件名不能为空")
    if len(cleaned) > 80:
        raise HTTPException(status_code=400, detail="模板文件名长度不能超过 80 字符")
    if any(tok in cleaned for tok in ("/", "\\", "..")) or cleaned.startswith(".") or cleaned.endswith("."):
        raise HTTPException(status_code=400, detail="模板文件名包含非法路径字符")
    if not _SAFE_KEY_RE.match(cleaned):
        raise HTTPException(
            status_code=400,
            detail="模板文件名仅支持中文、字母、数字、下划线、连字符与点号",
        )
    return cleaned


def resolve_profile_path(raw_key: str) -> Tuple[str, Path]:
    key = validate_profile_key(raw_key)
    base = get_model_profiles_dir().resolve()
    target = (base / f"{key}.json").resolve()
    if target.parent != base:
        raise HTTPException(status_code=400, detail="非法的模板文件路径")
    return key, target


def atomic_write_json(target: Path, data: Dict[str, Any]) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = target.parent / f".{target.name}.{os.getpid()}.tmp"
    content = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    try:
        with open(tmp_path, "w", encoding="utf-8") as f:
            f.write(content)
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp_path, target)
        if os.name != "nt":
            try:
                os.chmod(target, 0o600)
            except OSError as chmod_err:
                logger.warning(f"设置模型模板文件权限 0600 失败 ({target}): {chmod_err}")
    except Exception:
        if tmp_path.exists():
            try:
                tmp_path.unlink()
            except OSError:
                pass
        raise


def clamp_int(val: Any, default_val: int, lo: int, hi: int) -> int:
    try:
        num = int(val)
    except (TypeError, ValueError):
        num = default_val
    return max(lo, min(hi, num))


def normalize_profile_tags(raw_tags: Any) -> List[str]:
    """清洗并去重模型模板短标签（上限 8 项，每项 ≤ 16 字符）。"""
    if not raw_tags:
        return []
    if isinstance(raw_tags, str):
        items = re.split(r"[,，\s]+", raw_tags)
    elif isinstance(raw_tags, list):
        items = raw_tags
    else:
        return []
    result: List[str] = []
    seen = set()
    for item in items:
        text = str(item or "").strip()[:MAX_TAG_LEN]
        if not text:
            continue
        low = text.lower()
        if low in seen:
            continue
        seen.add(low)
        result.append(text)
        if len(result) >= MAX_TAGS:
            break
    return result


def canonical_fields_from_cfg(cfg: Any) -> Dict[str, Any]:
    """提取运行态配置中的 16 项模型字段（排除业务开关与管理元数据）。"""
    raw_tmin = getattr(cfg, "temperature_min", None)
    temp_min: Optional[float] = None
    if raw_tmin is not None:
        try:
            temp_min = validate_temperature_min(raw_tmin)
        except ValueError:
            temp_min = None
    json_mode = resolve_json_output_mode(
        getattr(cfg, "json_output_mode", ""), getattr(cfg, "use_json_format", False)
    )
    return {
        "base_url": (cfg.base_url or "").strip().rstrip("/"),
        "api_key": (cfg.api_key or "").strip(),
        "model_name": (cfg.model_name or "").strip(),
        "image_analysis_enabled": bool(cfg.image_analysis_enabled),
        "max_vision_images": clamp_int(getattr(cfg, "max_vision_images", 4), 4, 1, 6),
        "max_tokens": clamp_int(getattr(cfg, "max_tokens", 6144), 6144, 512, 16384),
        "request_timeout_seconds": clamp_int(getattr(cfg, "request_timeout_seconds", 180), 180, 10, 600),
        "max_concurrency": clamp_int(getattr(cfg, "max_concurrency", 1), 1, 1, 4),
        "normal_cooldown_seconds": clamp_int(getattr(cfg, "normal_cooldown_seconds", 5), 5, 0, 300),
        "backfill_cooldown_seconds": clamp_int(getattr(cfg, "backfill_cooldown_seconds", 20), 20, 0, 600),
        "offline_probe_interval_seconds": clamp_int(
            getattr(cfg, "offline_probe_interval_seconds", 180), 180, 15, 3600
        ),
        "thinking_mode": normalize_thinking_mode(getattr(cfg, "thinking_mode", "default")),
        "use_json_format": json_mode != "off",
        "json_output_mode": json_mode,
        "temperature_min": temp_min,
        "extra_body": parse_and_validate_extra_body(getattr(cfg, "extra_body_json", "{}"), strict=False),
    }


def canonical_fields_from_raw(raw: Dict[str, Any]) -> Dict[str, Any]:
    """提取 JSON 模板文件中的 16 项模型字段（严格排除 pinned / tags）。"""
    raw_tmin = raw.get("temperature_min")
    temp_min: Optional[float] = None
    if raw_tmin is not None and raw_tmin != "":
        temp_min = validate_temperature_min(raw_tmin)
    json_mode = resolve_json_output_mode(
        raw.get("json_output_mode", ""), raw.get("use_json_format", False)
    )
    return {
        "base_url": str(raw.get("base_url") or "").strip().rstrip("/"),
        "api_key": str(raw.get("api_key") or "").strip(),
        "model_name": str(raw.get("model_name") or "").strip(),
        "image_analysis_enabled": bool(raw.get("image_analysis_enabled", False)),
        "max_vision_images": clamp_int(raw.get("max_vision_images", 4), 4, 1, 6),
        "max_tokens": clamp_int(raw.get("max_tokens", 6144), 6144, 512, 16384),
        "request_timeout_seconds": clamp_int(raw.get("request_timeout_seconds", 180), 180, 10, 600),
        "max_concurrency": clamp_int(raw.get("max_concurrency", 1), 1, 1, 4),
        "normal_cooldown_seconds": clamp_int(raw.get("normal_cooldown_seconds", 5), 5, 0, 300),
        "backfill_cooldown_seconds": clamp_int(raw.get("backfill_cooldown_seconds", 20), 20, 0, 600),
        "offline_probe_interval_seconds": clamp_int(
            raw.get("offline_probe_interval_seconds", 180), 180, 15, 3600
        ),
        "thinking_mode": normalize_thinking_mode(raw.get("thinking_mode", "default")),
        "use_json_format": json_mode != "off",
        "json_output_mode": json_mode,
        "temperature_min": temp_min,
        "extra_body": parse_and_validate_extra_body(raw.get("extra_body"), strict=False),
    }


def build_inference_options_from_canon(canon: Dict[str, Any]) -> InferenceOptions:
    """从规范化模板参数构造网关 InferenceOptions（供隔离试连与草稿试连复用）。"""
    j_mode = resolve_json_output_mode(canon.get("json_output_mode", ""), canon.get("use_json_format", False))
    return InferenceOptions(
        thinking_mode=normalize_thinking_mode(canon.get("thinking_mode", "default")),
        use_json_format=(j_mode != "off"),
        json_output_mode=j_mode,
        temperature_min=canon.get("temperature_min"),
        extra_body=canon.get("extra_body") or {},
    )


def read_profile_file(path: Path, profile_key: str) -> Tuple[Optional[Dict[str, Any]], Optional[str]]:
    try:
        with open(path, "r", encoding="utf-8") as f:
            raw = json.load(f)
        if not isinstance(raw, dict):
            return None, "模板根节点必须是 JSON 对象"
        raw_eb = raw.get("extra_body")
        if raw_eb is not None and not isinstance(raw_eb, dict):
            return None, "extra_body 必须是 JSON 对象"
        raw_tmin = raw.get("temperature_min")
        if raw_tmin is not None and raw_tmin != "":
            validate_temperature_min(raw_tmin)
        return raw, None
    except Exception as err:
        logger.warning(f"模型模板文件解析失败 ({path.name}): {err}")
        return None, str(err)[:160]


def _format_diff_value(field: str, val: Any) -> str:
    if field == "api_key":
        return mask_api_key(str(val or "")) if val else "（未配置）"
    if isinstance(val, bool):
        return "开启" if val else "关闭"
    if field == "thinking_mode":
        return _THINKING_DISPLAY.get(str(val), str(val))
    if field == "json_output_mode":
        return _JSON_OUTPUT_DISPLAY.get(str(val), str(val))
    if field == "temperature_min":
        return "不限制" if val is None else str(val)
    if field == "extra_body":
        return json.dumps(val or {}, ensure_ascii=False, sort_keys=True)
    if val is None or val == "":
        return "（未填）"
    return str(val)


def compute_profile_diff(
    profile_canon: Dict[str, Any],
    runtime_canon: Dict[str, Any],
) -> List[AiModelProfileDiffItem]:
    """计算模板与运行态 15 项模型字段的脱敏差异列表（不含 pinned / tags）。"""
    diffs: List[AiModelProfileDiffItem] = []
    for field, label in PROFILE_DIFF_LABELS:
        pv = profile_canon.get(field)
        rv = runtime_canon.get(field)
        if pv == rv:
            continue
        p_txt = _format_diff_value(field, pv)
        r_txt = _format_diff_value(field, rv)
        if field == "api_key" and p_txt == r_txt:
            r_txt = f"{r_txt}（密钥已变更）"
        diffs.append(
            AiModelProfileDiffItem(
                field=field,
                label=label,
                profile_value=p_txt,
                runtime_value=r_txt,
            )
        )
    return diffs


def serialize_profile_dto(
    profile_key: str,
    filename: str,
    raw: Optional[Dict[str, Any]],
    is_active: bool,
    parse_error: Optional[str] = None,
) -> AiModelProfileDto:
    if raw is None:
        return AiModelProfileDto(
            profile_key=profile_key,
            filename=filename,
            profile_name=profile_key,
            description="",
            is_active=is_active,
            corrupted=True,
            parse_error=parse_error or "JSON 文件损坏",
        )
    canon = canonical_fields_from_raw(raw)
    raw_key = canon.pop("api_key")
    return AiModelProfileDto(
        profile_key=profile_key,
        filename=filename,
        profile_name=str(raw.get("profile_name") or profile_key).strip()[:60] or profile_key,
        description=str(raw.get("description") or "").strip()[:240],
        pinned=bool(raw.get("pinned", False)),
        tags=normalize_profile_tags(raw.get("tags")),
        has_api_key=bool(raw_key),
        api_key_masked=mask_api_key(raw_key),
        updated_at=(str(raw.get("updated_at")).strip() if raw.get("updated_at") else None),
        is_active=is_active,
        corrupted=False,
        **canon,
    )


_SIMPLE_MODEL_FIELDS = (
    "base_url",
    "model_name",
    "image_analysis_enabled",
    "max_vision_images",
    "max_tokens",
    "request_timeout_seconds",
    "max_concurrency",
    "normal_cooldown_seconds",
    "backfill_cooldown_seconds",
    "offline_probe_interval_seconds",
)


def apply_field_overrides(merged: Dict[str, Any], payload: Any) -> None:
    """将请求中显式传入的模型字段合并进 merged 并执行严格校验。"""
    fields_set = payload.model_fields_set
    for fname in _SIMPLE_MODEL_FIELDS:
        if fname in fields_set and getattr(payload, fname) is not None:
            val = getattr(payload, fname)
            if fname == "base_url":
                val = str(val).strip().rstrip("/")
            elif fname == "model_name":
                val = str(val).strip()
            merged[fname] = val
    if "thinking_mode" in fields_set and payload.thinking_mode is not None:
        merged["thinking_mode"] = normalize_thinking_mode(payload.thinking_mode)
    if "json_output_mode" in fields_set and getattr(payload, "json_output_mode", None) is not None:
        norm_jm = normalize_json_output_mode(payload.json_output_mode)
        if norm_jm is None:
            raise HTTPException(status_code=400, detail="json_output_mode 仅支持 off / json_object / json_schema")
        merged["json_output_mode"] = norm_jm
        merged["use_json_format"] = norm_jm != "off"
    elif "use_json_format" in fields_set and getattr(payload, "use_json_format", None) is not None:
        enabled_jf = bool(payload.use_json_format)
        merged["use_json_format"] = enabled_jf
        cur_jm = resolve_json_output_mode(merged.get("json_output_mode", ""), False)
        merged["json_output_mode"] = "off" if not enabled_jf else ("json_schema" if cur_jm == "json_schema" else "json_object")
    if "temperature_min" in fields_set:
        try:
            merged["temperature_min"] = validate_temperature_min(payload.temperature_min)
        except ValueError as err:
            raise HTTPException(status_code=400, detail=str(err)) from err
    if "extra_body" in fields_set:
        try:
            merged["extra_body"] = parse_and_validate_extra_body(payload.extra_body, strict=True)
        except ValueError as err:
            raise HTTPException(status_code=400, detail=str(err)) from err


def build_profile_doc(
    key: str,
    profile_name: str,
    description: str,
    pinned: bool,
    tags: List[str],
    merged: Dict[str, Any],
    updated_at: Optional[str] = None,
) -> Dict[str, Any]:
    ts = updated_at or datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    return {
        "schema_version": SCHEMA_VERSION,
        "profile_key": key,
        "profile_name": profile_name.strip()[:60] or key,
        "description": (description or "").strip()[:240],
        "pinned": bool(pinned),
        "tags": normalize_profile_tags(tags),
        **merged,
        "updated_at": ts,
    }


def read_source_api_key(source_key: str) -> str:
    """读取指定来源模板文件内的真实 API Key（仅供服务端内部克隆/隔离试连使用）。"""
    key, target = resolve_profile_path(source_key)
    if not target.is_file():
        raise HTTPException(status_code=404, detail=f"来源模型模板「{key}.json」不存在")
    raw, err = read_profile_file(target, key)
    if raw is None:
        raise HTTPException(status_code=400, detail=f"来源模型模板格式损坏：{err}")
    return str(raw.get("api_key") or "").strip()


def apply_canon_to_cfg(ai_db: Session, cfg: Any, key: str, canon: Dict[str, Any]) -> None:
    """将规范化模型字段原子写入运行态配置并清理健康探测缓存。"""
    cfg.base_url = canon["base_url"]
    cfg.api_key = canon["api_key"]
    cfg.model_name = canon["model_name"]
    cfg.image_analysis_enabled = canon["image_analysis_enabled"]
    cfg.max_vision_images = canon["max_vision_images"]
    cfg.max_tokens = canon["max_tokens"]
    cfg.request_timeout_seconds = canon["request_timeout_seconds"]
    cfg.max_concurrency = canon["max_concurrency"]
    cfg.normal_cooldown_seconds = canon["normal_cooldown_seconds"]
    cfg.backfill_cooldown_seconds = canon["backfill_cooldown_seconds"]
    cfg.offline_probe_interval_seconds = canon["offline_probe_interval_seconds"]
    cfg.thinking_mode = canon["thinking_mode"]
    j_mode = resolve_json_output_mode(canon.get("json_output_mode", ""), canon.get("use_json_format", False))
    cfg.json_output_mode = j_mode
    cfg.use_json_format = j_mode != "off"
    cfg.temperature_min = canon["temperature_min"]
    cfg.extra_body_json = json.dumps(canon["extra_body"], ensure_ascii=False)
    cfg.active_profile_key = key
    cfg.updated_at = datetime.datetime.now()
    ai_db.add(cfg)
    ai_db.commit()
    ai_db.refresh(cfg)
    clear_health_cache()


def assert_can_activate(cfg: Any, canon: Dict[str, Any]) -> None:
    if cfg.enabled and (not canon["base_url"] or not canon["model_name"]):
        raise HTTPException(
            status_code=400,
            detail="当前总开关已开启，目标模板缺少接口地址（Base URL）或模型名称（Model ID），无法直接生效",
        )


def build_health_only_test_response(health: Dict[str, Any]) -> Any:
    """草稿试连缺少 Model ID 时，仅基于 /health 探测结果构建响应（绝不回退线上模型）。"""
    from ...schemas.ai import AiConnectionTestResponse

    if not health["online"]:
        return AiConnectionTestResponse(
            health_online=False,
            model_loaded=False,
            chat_ok=False,
            message=f"内网模型主机暂不可达（{health.get('error') or '可能已关机'}）",
            error_category="offline",
        )
    if not health["loaded"]:
        return AiConnectionTestResponse(
            health_online=True,
            model_loaded=False,
            detected_model=health.get("model"),
            supports_images=health.get("images"),
            api_key_required=health.get("api_key_required"),
            chat_ok=False,
            message="主机在线但模型仍在加载中，请稍后再测",
            error_category="loading",
        )
    return AiConnectionTestResponse(
        health_online=True,
        model_loaded=True,
        detected_model=health.get("model"),
        supports_images=health.get("images"),
        api_key_required=health.get("api_key_required"),
        chat_ok=False,
        message="主机在线就绪，请再填写模型名称（Model ID）后完成对话自检",
        error_category="config_missing",
    )
