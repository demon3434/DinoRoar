"""
写作伙伴提示词三层零依赖热加载注册中心（基于 Python 3.11+ 标准库 tomllib）：
- L1：仓库内置默认 TOML（prompt_defaults.toml / literary_templates_defaults.toml）；
- L2：宿主机挂载可选覆盖文件 /workspace/data/ai_prompts_override.toml（按 mtime_ns + size 热重载）；
- L3：dinoroar_ai.db 在线覆盖表 ai_prompt_overrides（最高优先级，保存即刷新内存版本号热生效）。
硬校验与自愈：编辑保存时强制校验占位符完整性与温度区间；运行期坏 TOML 或缺失占位符自动 warning 并回退 L1。
"""

import logging
import os
import threading
import tomllib
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from sqlalchemy.orm import Session

from ...models_ai import AiPromptOverride

logger = logging.getLogger("DinoRoar.prompt_registry")

MODULE_DIR = Path(__file__).resolve().parent
BUILTIN_PROMPTS_PATH = MODULE_DIR / "prompt_defaults.toml"
BUILTIN_TEMPLATES_PATH = MODULE_DIR / "literary_templates_defaults.toml"
BUILTIN_TEMPLATES_PATHS = (
    MODULE_DIR / "literary_templates_defaults.toml",
    MODULE_DIR / "literary_templates_extended.toml",
)
DEFAULT_HOST_OVERRIDE_PATH = Path("/workspace/data/ai_prompts_override.toml")

MAX_PROMPT_LENGTH = 6000
TEMP_MIN = 0.0
TEMP_MAX = 1.2

_LOCK = threading.Lock()
_BUILTIN_PROMPTS_CACHE: Optional[Dict[str, Dict[str, Any]]] = None
_BUILTIN_TEMPLATES_CACHE: Optional[List[Dict[str, Any]]] = None
_BUILTIN_CATEGORIES_CACHE: Optional[List[Dict[str, str]]] = None
_TEMPLATE_MIGRATION_CACHE: Optional[Tuple[Dict[str, str], Dict[str, str]]] = None
_FILE_OVERRIDE_CACHE: Dict[str, Any] = {
    "path": "",
    "sig": None,
    "prompts": {},
}
_DB_VERSION = 0


class PromptValidationError(ValueError):
    """提示词覆盖校验失败（由 Admin 路由映射为 HTTP 400）。"""


@dataclass(frozen=True)
class ResolvedPrompt:
    """运行期解析后的单条基础提示词条目。"""

    prompt_key: str
    title: str
    used_in: str
    required_placeholders: List[str]
    editable: bool
    source: str  # builtin | file | db
    content: str
    default_content: str
    default_temperature: Optional[float] = None
    temperature: Optional[float] = None


def bump_prompt_registry_version() -> int:
    """DB 覆盖更新或删除后递增版本号，立即触发缓存失效。"""
    global _DB_VERSION
    with _LOCK:
        _DB_VERSION += 1
        return _DB_VERSION


def get_prompt_registry_version() -> int:
    with _LOCK:
        return _DB_VERSION


def _get_host_override_path() -> Path:
    env_path = (os.environ.get("DINOROAR_AI_PROMPTS_OVERRIDE_PATH") or "").strip()
    return Path(env_path) if env_path else DEFAULT_HOST_OVERRIDE_PATH


def load_builtin_prompts() -> Dict[str, Dict[str, Any]]:
    """读取并缓存 L1 内置基础提示词 TOML。"""
    global _BUILTIN_PROMPTS_CACHE
    with _LOCK:
        if _BUILTIN_PROMPTS_CACHE is not None:
            return _BUILTIN_PROMPTS_CACHE
        with open(BUILTIN_PROMPTS_PATH, "rb") as f:
            raw = tomllib.load(f)
        prompts = raw.get("prompts") if isinstance(raw.get("prompts"), dict) else {}
        _BUILTIN_PROMPTS_CACHE = prompts
        return _BUILTIN_PROMPTS_CACHE


def load_builtin_templates() -> List[Dict[str, Any]]:
    """读取并合并全部 L1 内置文学风格模板 TOML 分片（按 template_key 去重保序）。"""
    global _BUILTIN_TEMPLATES_CACHE
    with _LOCK:
        if _BUILTIN_TEMPLATES_CACHE is not None:
            return _BUILTIN_TEMPLATES_CACHE
        merged: List[Dict[str, Any]] = []
        seen_keys: set[str] = set()
        for path in BUILTIN_TEMPLATES_PATHS:
            if not path.is_file():
                continue
            with open(path, "rb") as f:
                raw = tomllib.load(f)
            items = raw.get("templates") if isinstance(raw.get("templates"), list) else []
            for item in items:
                if not isinstance(item, dict):
                    continue
                key = str(item.get("template_key") or "").strip()
                if key and key not in seen_keys:
                    seen_keys.add(key)
                    merged.append(item)
        _BUILTIN_TEMPLATES_CACHE = merged
        return _BUILTIN_TEMPLATES_CACHE


def load_builtin_categories() -> List[Dict[str, str]]:
    """读取并缓存 L1 配置中的 [[categories]] 文学分类元数据（图标与管理端说明单一事实源）。"""
    global _BUILTIN_CATEGORIES_CACHE
    with _LOCK:
        if _BUILTIN_CATEGORIES_CACHE is not None:
            return _BUILTIN_CATEGORIES_CACHE
        cats: List[Dict[str, str]] = []
        seen: set[str] = set()
        if BUILTIN_TEMPLATES_PATH.is_file():
            with open(BUILTIN_TEMPLATES_PATH, "rb") as f:
                raw = tomllib.load(f)
            items = raw.get("categories") if isinstance(raw.get("categories"), list) else []
            for item in items:
                if not isinstance(item, dict):
                    continue
                name = str(item.get("name") or "").strip()
                if not name or name in seen:
                    continue
                seen.add(name)
                cats.append({
                    "name": name,
                    "icon": str(item.get("icon") or "🏷️").strip() or "🏷️",
                    "description": str(item.get("description") or "").strip(),
                })
        _BUILTIN_CATEGORIES_CACHE = cats
        return _BUILTIN_CATEGORIES_CACHE


def get_category_meta(category: str) -> Dict[str, str]:
    """按分类名查询元数据；未配置（如管理员新建自定义分类）统一回退通用标签图标。"""
    cleaned = (category or "").strip()
    for item in load_builtin_categories():
        if item["name"] == cleaned:
            return item
    return {"name": cleaned, "icon": "🏷️", "description": ""}


def get_category_icon(category: str) -> str:
    return get_category_meta(category)["icon"]


def load_template_migration_rules() -> Tuple[Dict[str, str], Dict[str, str]]:
    """读取并缓存 L1 配置中的 [migration] 历史分类平滑迁移映射表。"""
    global _TEMPLATE_MIGRATION_CACHE
    with _LOCK:
        if _TEMPLATE_MIGRATION_CACHE is not None:
            return _TEMPLATE_MIGRATION_CACHE
        legacy_map: Dict[str, str] = {}
        realign_map: Dict[str, str] = {}
        if BUILTIN_TEMPLATES_PATH.is_file():
            with open(BUILTIN_TEMPLATES_PATH, "rb") as f:
                raw = tomllib.load(f)
            mig = raw.get("migration") if isinstance(raw.get("migration"), dict) else {}
            raw_legacy = mig.get("legacy_category_map")
            if isinstance(raw_legacy, dict):
                legacy_map = {str(k).strip(): str(v).strip() for k, v in raw_legacy.items() if str(k).strip() and str(v).strip()}
            raw_realign = mig.get("realign_old_categories")
            if isinstance(raw_realign, dict):
                realign_map = {str(k).strip(): str(v).strip() for k, v in raw_realign.items() if str(k).strip() and str(v).strip()}
        _TEMPLATE_MIGRATION_CACHE = (legacy_map, realign_map)
        return _TEMPLATE_MIGRATION_CACHE


def _load_file_overrides() -> Dict[str, Dict[str, Any]]:
    """按文件 (mtime_ns, size) 热重载 L2 宿主机可选 TOML 覆盖文件；损坏时静默回退空集。"""
    target = _get_host_override_path()
    path_str = str(target)
    if not target.is_file():
        with _LOCK:
            _FILE_OVERRIDE_CACHE.update({"path": path_str, "sig": None, "prompts": {}})
        return {}
    try:
        st = target.stat()
        sig: Tuple[int, int] = (st.st_mtime_ns, st.st_size)
    except OSError:
        return {}

    with _LOCK:
        if _FILE_OVERRIDE_CACHE["path"] == path_str and _FILE_OVERRIDE_CACHE["sig"] == sig:
            return _FILE_OVERRIDE_CACHE["prompts"]

    try:
        with open(target, "rb") as f:
            parsed = tomllib.load(f)
        prompts_map = parsed.get("prompts") if isinstance(parsed.get("prompts"), dict) else {}
        cleaned: Dict[str, Dict[str, Any]] = {}
        for k, v in prompts_map.items():
            if isinstance(v, dict):
                cleaned[str(k)] = v
            elif isinstance(v, str):
                cleaned[str(k)] = {"content": v}
        with _LOCK:
            _FILE_OVERRIDE_CACHE.update({"path": path_str, "sig": sig, "prompts": cleaned})
        return cleaned
    except Exception as err:
        logger.warning(f"宿主机提示词覆盖文件解析失败，已自动回退内置默认 ({target}): {err}")
        with _LOCK:
            _FILE_OVERRIDE_CACHE.update({"path": path_str, "sig": sig, "prompts": {}})
        return {}


def validate_prompt_content(
    prompt_key: str,
    content: str,
    required_placeholders: List[str],
    temperature: Optional[float] = None,
) -> None:
    """强校验提示词非空、长度、必需占位符完整性及采样温度范围。"""
    text = (content or "").strip()
    if not text:
        raise PromptValidationError(f"提示词 [{prompt_key}] 内容不能为空")
    if len(text) > MAX_PROMPT_LENGTH:
        raise PromptValidationError(f"提示词 [{prompt_key}] 长度不能超过 {MAX_PROMPT_LENGTH} 字符")
    missing = [ph for ph in required_placeholders if ph and ph not in text]
    if missing:
        raise PromptValidationError(
            f"提示词 [{prompt_key}] 缺失必需占位符：{', '.join(missing)}"
        )
    if temperature is not None:
        val = float(temperature)
        if val < TEMP_MIN or val > TEMP_MAX:
            raise PromptValidationError(
                f"采样温度必须在 {TEMP_MIN} ~ {TEMP_MAX} 之间（当前：{val}）"
            )


def _is_valid_runtime_override(
    prompt_key: str,
    content: str,
    required_placeholders: List[str],
    source_label: str,
) -> bool:
    if not content or not content.strip() or len(content) > MAX_PROMPT_LENGTH:
        logger.warning(f"{source_label} 覆盖项 [{prompt_key}] 为空或超长，已自动回退")
        return False
    missing = [ph for ph in required_placeholders if ph and ph not in content]
    if missing:
        logger.warning(
            f"{source_label} 覆盖项 [{prompt_key}] 缺少占位符 {missing}，已自动回退"
        )
        return False
    return True


def _load_db_override_map(ai_db: Optional[Session]) -> Dict[str, AiPromptOverride]:
    if ai_db is None:
        return {}
    try:
        rows = ai_db.query(AiPromptOverride).all()
        return {str(r.prompt_key): r for r in rows}
    except Exception as err:
        logger.warning(f"读取 DB 提示词覆盖表失败，已回退文件/内置层: {err}")
        return {}


def _resolve_entry(
    prompt_key: str,
    meta: Dict[str, Any],
    file_overrides: Dict[str, Dict[str, Any]],
    db_overrides: Dict[str, AiPromptOverride],
) -> ResolvedPrompt:
    title = str(meta.get("title") or prompt_key)
    used_in = str(meta.get("used_in") or "")
    required = [str(p) for p in (meta.get("required_placeholders") or []) if p]
    editable = bool(meta.get("editable", True))
    default_content = str(meta.get("default_content") or "").strip()
    raw_def_temp = meta.get("default_temperature")
    default_temp = float(raw_def_temp) if raw_def_temp is not None else None

    source = "builtin"
    content = default_content
    temperature = default_temp

    file_entry = file_overrides.get(prompt_key)
    if file_entry:
        cand = str(file_entry.get("content") or file_entry.get("override_content") or "").strip()
        if cand and _is_valid_runtime_override(prompt_key, cand, required, "L2文件"):
            source = "file"
            content = cand
        raw_ft = file_entry.get("temperature")
        if raw_ft is not None:
            try:
                ft = float(raw_ft)
                if TEMP_MIN <= ft <= TEMP_MAX:
                    temperature = ft
            except (TypeError, ValueError):
                pass

    db_row = db_overrides.get(prompt_key)
    if db_row is not None:
        cand = str(db_row.override_content or "").strip()
        if cand and _is_valid_runtime_override(prompt_key, cand, required, "L3数据库"):
            source = "db"
            content = cand
        if db_row.temperature_override is not None:
            try:
                dt = float(db_row.temperature_override)
                if TEMP_MIN <= dt <= TEMP_MAX:
                    temperature = dt
            except (TypeError, ValueError):
                pass

    return ResolvedPrompt(
        prompt_key=prompt_key,
        title=title,
        used_in=used_in,
        required_placeholders=required,
        editable=editable,
        source=source,
        content=content,
        default_content=default_content,
        default_temperature=default_temp,
        temperature=temperature,
    )


def get_prompt_text(
    prompt_key: str,
    ai_db: Optional[Session] = None,
    **replacements: Any,
) -> str:
    """获取单条基础提示词生效文本并安全替换占位符（不受 JSON 花括号影响）。"""
    builtins = load_builtin_prompts()
    meta = builtins.get(prompt_key)
    if not meta:
        raise KeyError(f"未登记的基础提示词键: {prompt_key}")
    file_overrides = _load_file_overrides()
    db_overrides = _load_db_override_map(ai_db)
    resolved = _resolve_entry(prompt_key, meta, file_overrides, db_overrides)
    text = resolved.content
    for k, v in replacements.items():
        text = text.replace("{" + k + "}", str(v))
    return text


def list_all_prompts(ai_db: Session) -> List[ResolvedPrompt]:
    """列出全部已登记的基础提示词（含中文名、使用位置、生效源与必需占位符）。"""
    builtins = load_builtin_prompts()
    file_overrides = _load_file_overrides()
    db_overrides = _load_db_override_map(ai_db)
    return [
        _resolve_entry(key, meta, file_overrides, db_overrides)
        for key, meta in builtins.items()
    ]


def save_prompt_override(
    ai_db: Session,
    prompt_key: str,
    content: str,
    temperature_override: Optional[float] = None,
) -> ResolvedPrompt:
    """校验并保存 L3 DB 在线提示词覆盖，立即刷新版本号实现免重启热生效。"""
    builtins = load_builtin_prompts()
    meta = builtins.get(prompt_key)
    if not meta:
        raise KeyError(f"未登记的基础提示词键: {prompt_key}")
    required = [str(p) for p in (meta.get("required_placeholders") or []) if p]
    validate_prompt_content(prompt_key, content, required, temperature=temperature_override)

    row = ai_db.query(AiPromptOverride).filter(AiPromptOverride.prompt_key == prompt_key).first()
    if row is None:
        row = AiPromptOverride(
            prompt_key=prompt_key,
            override_content=content.strip(),
            temperature_override=temperature_override,
        )
        ai_db.add(row)
    else:
        row.override_content = content.strip()
        row.temperature_override = temperature_override
        ai_db.add(row)
    ai_db.commit()
    ai_db.refresh(row)
    bump_prompt_registry_version()

    return _resolve_entry(
        prompt_key,
        meta,
        _load_file_overrides(),
        {prompt_key: row},
    )


def delete_prompt_override(ai_db: Session, prompt_key: str) -> ResolvedPrompt:
    """清空指定基础提示词的 L3 DB 覆盖，恢复为 L2 文件覆盖或 L1 内置默认。"""
    builtins = load_builtin_prompts()
    meta = builtins.get(prompt_key)
    if not meta:
        raise KeyError(f"未登记的基础提示词键: {prompt_key}")
    ai_db.query(AiPromptOverride).filter(AiPromptOverride.prompt_key == prompt_key).delete(
        synchronize_session=False
    )
    ai_db.commit()
    bump_prompt_registry_version()
    return _resolve_entry(prompt_key, meta, _load_file_overrides(), {})

