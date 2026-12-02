import copy
import json
import re
import threading
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Optional

from ..config import settings

_REGISTRY_LOCK = threading.RLock()
_MODEL_ID_PATTERN = re.compile(r"^[a-z0-9][a-z0-9_-]{1,63}$")
_URL_PATTERN = re.compile(r"^https?://[^\s]+$", re.IGNORECASE)

# 与 Android 端 sherpa-onnx-2.0.3.aar 内置离线 ASR 家族完全对齐的白名单
SUPPORTED_ENGINE_TYPES: tuple[dict[str, str], ...] = (
    {"value": "offline_sensevoice", "label": "SenseVoice（多语种中文/标点/情感）"},
    {"value": "offline_paraformer", "label": "Paraformer（达摩院纯中文/双语非自回归）"},
    {"value": "offline_whisper", "label": "Whisper（OpenAI Encoder+Decoder 多语种）"},
    {"value": "offline_transducer", "label": "Zipformer/Conformer Transducer（Encoder+Decoder+Joiner）"},
    {"value": "offline_fire_red_asr", "label": "FireRedASR（小红书 Encoder+Decoder 高精中文）"},
    {"value": "offline_fire_red_asr_ctc", "label": "FireRedASR CTC（单文件轻量中文）"},
    {"value": "offline_dolphin", "label": "Dolphin（多方言中文 CTC 单文件）"},
    {"value": "offline_zipformer_ctc", "label": "Zipformer CTC（单文件高效识别）"},
)

SUPPORTED_ENGINE_TYPE_SET: frozenset[str] = frozenset(
    item["value"] for item in SUPPORTED_ENGINE_TYPES
)

DEFAULT_MANIFEST_URLS: list[str] = [
    "https://gh-proxy.com/https://raw.githubusercontent.com/zixidaxian/DinoRoar/main/stt_models_manifest.json",
    "https://raw.githubusercontent.com/zixidaxian/DinoRoar/main/stt_models_manifest.json",
]

DEFAULT_MODEL_ENTRIES: list[dict[str, Any]] = [
    {
        "id": "sensevoice_small_int8",
        "name": "SenseVoiceSmall 中文增强版",
        "version": "2024-07-17",
        "engine_type": "offline_sensevoice",
        "badge": "推荐 · 中文高精",
        "description": "阿里通义多语种中文语音模型，普通话、方言与中英混杂准确率极高，原生自带中文标点与数字转换",
        "archive_name": "sensevoice_small_int8.zip",
        "approx_size_mb": 228,
        "recommended": True,
        "required_files": ["model.int8.onnx", "tokens.txt"],
        "min_total_onnx_bytes": 150 * 1024 * 1024,
        "file_mirror_bases": [
            "https://modelscope.cn/models/mariolux/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/master",
            "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main",
            "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main",
        ],
        "fallback_tar_bz2_urls": [
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2",
        ],
        "prefer_tar_first": False,
    },
    {
        "id": "paraformer_zh_small_int8",
        "name": "Paraformer 纯中文轻量版",
        "version": "2024-03-09",
        "engine_type": "offline_paraformer",
        "badge": "省空间 · 纯中文",
        "description": "阿里达摩院纯中文非自回归轻量模型，存储与运行内存占用极低，适合小内存或存储紧张机型",
        "archive_name": "paraformer_zh_small_int8.zip",
        "approx_size_mb": 75,
        "recommended": False,
        "required_files": ["model.int8.onnx", "tokens.txt"],
        "min_total_onnx_bytes": 40 * 1024 * 1024,
        "file_mirror_bases": [
            "https://hf-mirror.com/csukuangfj/sherpa-onnx-paraformer-zh-small-2024-03-09/resolve/main",
            "https://huggingface.co/csukuangfj/sherpa-onnx-paraformer-zh-small-2024-03-09/resolve/main",
        ],
        "fallback_tar_bz2_urls": [
            "https://modelscope.cn/models/ZhaoChaoqun/sherpa-onnx-asr-models/resolve/master/sherpa-onnx-paraformer-zh-small-2024-03-09.tar.bz2",
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-paraformer-zh-small-2024-03-09.tar.bz2",
        ],
        "prefer_tar_first": True,
    },
]


@dataclass(frozen=True)
class SttModelConfigEntry:
    """统一的端侧离线语音模型动态配置实体"""
    id: str
    name: str
    version: str
    engine_type: str
    badge: str
    description: str
    archive_name: str
    approx_size_mb: int
    recommended: bool
    required_files: tuple[str, ...]
    min_total_onnx_bytes: int
    file_mirror_bases: tuple[str, ...]
    fallback_tar_bz2_urls: tuple[str, ...]
    prefer_tar_first: bool = False

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "name": self.name,
            "version": self.version,
            "engine_type": self.engine_type,
            "badge": self.badge,
            "description": self.description,
            "archive_name": self.archive_name,
            "approx_size_mb": self.approx_size_mb,
            "recommended": self.recommended,
            "required_files": list(self.required_files),
            "min_total_onnx_bytes": self.min_total_onnx_bytes,
            "file_mirror_bases": list(self.file_mirror_bases),
            "fallback_tar_bz2_urls": list(self.fallback_tar_bz2_urls),
            "prefer_tar_first": self.prefer_tar_first,
        }


def _get_settings_path() -> Path:
    data_dir = Path(settings.data_dir)
    data_dir.mkdir(parents=True, exist_ok=True)
    return data_dir / "settings.json"


def _read_settings_json() -> dict[str, Any]:
    path = _get_settings_path()
    if not path.is_file():
        return {}
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
        return raw if isinstance(raw, dict) else {}
    except Exception:
        return {}


def _write_settings_json(data: dict[str, Any]) -> None:
    path = _get_settings_path()
    tmp_path = path.with_suffix(".json.tmp")
    tmp_path.write_text(
        json.dumps(data, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    tmp_path.replace(path)


def _clean_str_list(values: Any) -> list[str]:
    if not isinstance(values, (list, tuple)):
        return []
    result: list[str] = []
    seen: set[str] = set()
    for v in values:
        s = str(v).strip()
        if s and s not in seen:
            seen.add(s)
            result.append(s)
    return result


def validate_and_normalize_model_dict(raw: dict[str, Any]) -> dict[str, Any]:
    """校验并规范化单个动态模型配置，不合法时抛出 ValueError"""
    if not isinstance(raw, dict):
        raise ValueError("模型配置必须为 JSON 对象")

    model_id = str(raw.get("id", "")).strip().lower()
    if not _MODEL_ID_PATTERN.match(model_id):
        raise ValueError("模型 ID 仅允许小写字母、数字、下划线或连字符，长度 2~64 位且需以字母或数字开头")

    name = str(raw.get("name", "")).strip()
    if not name or len(name) > 80:
        raise ValueError("模型名称不能为空且长度不超过 80 字")

    version = str(raw.get("version", "")).strip()[:40] or "1.0"

    engine_type = str(raw.get("engine_type", "")).strip()
    if engine_type not in SUPPORTED_ENGINE_TYPE_SET:
        raise ValueError(f"不支持的引擎家族: {engine_type}")

    badge = str(raw.get("badge", "")).strip()[:32]
    description = str(raw.get("description", "")).strip()[:300]

    archive_name = str(raw.get("archive_name", "")).strip() or f"{model_id}.zip"
    if "/" in archive_name or "\\" in archive_name or ".." in archive_name or not archive_name.endswith(".zip"):
        archive_name = f"{model_id}.zip"

    try:
        approx_size_mb = max(1, int(raw.get("approx_size_mb", 50)))
    except (TypeError, ValueError):
        approx_size_mb = 50

    recommended = bool(raw.get("recommended", False))

    required_files = _clean_str_list(raw.get("required_files") or ["model.int8.onnx", "tokens.txt"])
    if not required_files:
        raise ValueError("必需文件清单 (required_files) 不能为空")
    for fname in required_files:
        if "/" in fname or "\\" in fname or ".." in fname:
            raise ValueError(f"必需文件名非法（不可包含路径分隔符）: {fname}")
    if not any(f.endswith(".onnx") for f in required_files):
        raise ValueError("必需文件清单必须包含至少一个 .onnx 模型权重文件")
    if "tokens.txt" not in required_files:
        raise ValueError("必需文件清单必须包含 tokens.txt 词表文件")

    try:
        min_bytes = max(1024 * 1024, int(raw.get("min_total_onnx_bytes", 5 * 1024 * 1024)))
    except (TypeError, ValueError):
        min_bytes = 5 * 1024 * 1024

    file_mirrors = [u.rstrip("/") for u in _clean_str_list(raw.get("file_mirror_bases"))]
    tar_urls = _clean_str_list(raw.get("fallback_tar_bz2_urls"))
    for url in file_mirrors + tar_urls:
        if not _URL_PATTERN.match(url):
            raise ValueError(f"镜像源地址格式非法（仅支持 http/https）: {url}")

    prefer_tar_first = bool(raw.get("prefer_tar_first", False))

    return {
        "id": model_id,
        "name": name,
        "version": version,
        "engine_type": engine_type,
        "badge": badge,
        "description": description,
        "archive_name": archive_name,
        "approx_size_mb": approx_size_mb,
        "recommended": recommended,
        "required_files": required_files,
        "min_total_onnx_bytes": min_bytes,
        "file_mirror_bases": file_mirrors,
        "fallback_tar_bz2_urls": tar_urls,
        "prefer_tar_first": prefer_tar_first,
    }


def _to_entry(item: dict[str, Any]) -> SttModelConfigEntry:
    return SttModelConfigEntry(
        id=item["id"],
        name=item["name"],
        version=item.get("version", "1.0"),
        engine_type=item["engine_type"],
        badge=item.get("badge", ""),
        description=item.get("description", ""),
        archive_name=item.get("archive_name") or f"{item['id']}.zip",
        approx_size_mb=int(item.get("approx_size_mb", 50)),
        recommended=bool(item.get("recommended", False)),
        required_files=tuple(item.get("required_files") or ("model.int8.onnx", "tokens.txt")),
        min_total_onnx_bytes=int(item.get("min_total_onnx_bytes", 5 * 1024 * 1024)),
        file_mirror_bases=tuple(item.get("file_mirror_bases") or ()),
        fallback_tar_bz2_urls=tuple(item.get("fallback_tar_bz2_urls") or ()),
        prefer_tar_first=bool(item.get("prefer_tar_first", False)),
    )


def _ensure_registry_loaded_locked() -> tuple[dict[str, Any], dict[str, Any]]:
    data = _read_settings_json()
    registry = data.get("stt_model_registry")
    dirty = False
    if not isinstance(registry, dict):
        registry = {
            "manifest_urls": copy.deepcopy(DEFAULT_MANIFEST_URLS),
            "models": copy.deepcopy(DEFAULT_MODEL_ENTRIES),
        }
        data["stt_model_registry"] = registry
        dirty = True
    else:
        if not isinstance(registry.get("manifest_urls"), list):
            registry["manifest_urls"] = copy.deepcopy(DEFAULT_MANIFEST_URLS)
            dirty = True
        if not isinstance(registry.get("models"), list) or len(registry["models"]) == 0:
            registry["models"] = copy.deepcopy(DEFAULT_MODEL_ENTRIES)
            dirty = True

    if dirty:
        _write_settings_json(data)
    return data, registry


def list_model_configs() -> list[SttModelConfigEntry]:
    """获取当前持久化的全部动态模型配置"""
    with _REGISTRY_LOCK:
        _, registry = _ensure_registry_loaded_locked()
        entries: list[SttModelConfigEntry] = []
        for raw in registry.get("models", []):
            try:
                norm = validate_and_normalize_model_dict(raw)
                entries.append(_to_entry(norm))
            except Exception:
                continue
        return entries


def get_model_config(model_id: str) -> Optional[SttModelConfigEntry]:
    for entry in list_model_configs():
        if entry.id == model_id:
            return entry
    return None


def upsert_model_config(raw: dict[str, Any], is_create: bool = False) -> SttModelConfigEntry:
    """新增或更新单个模型配置并持久化到 settings.json"""
    norm = validate_and_normalize_model_dict(raw)
    with _REGISTRY_LOCK:
        data, registry = _ensure_registry_loaded_locked()
        models: list[dict[str, Any]] = list(registry.get("models", []))
        existing_idx = next((i for i, m in enumerate(models) if m.get("id") == norm["id"]), None)
        if is_create and existing_idx is not None:
            raise ValueError(f"模型标识 '{norm['id']}' 已存在，请使用其他 ID 或直接编辑")
        if not is_create and existing_idx is None:
            raise ValueError(f"模型标识 '{norm['id']}' 不存在")

        if existing_idx is not None:
            models[existing_idx] = norm
        else:
            models.append(norm)

        registry["models"] = models
        data["stt_model_registry"] = registry
        _write_settings_json(data)
        return _to_entry(norm)


def batch_upsert_model_configs(raw_list: list[dict[str, Any]]) -> list[SttModelConfigEntry]:
    """批量合并写入模型配置（用于远端清单应用）"""
    normalized = [validate_and_normalize_model_dict(item) for item in raw_list]
    with _REGISTRY_LOCK:
        data, registry = _ensure_registry_loaded_locked()
        models: list[dict[str, Any]] = list(registry.get("models", []))
        result: list[SttModelConfigEntry] = []
        for norm in normalized:
            existing_idx = next((i for i, m in enumerate(models) if m.get("id") == norm["id"]), None)
            if existing_idx is not None:
                models[existing_idx] = norm
            else:
                models.append(norm)
            result.append(_to_entry(norm))
        registry["models"] = models
        data["stt_model_registry"] = registry
        _write_settings_json(data)
        return result


def delete_model_config(model_id: str) -> Optional[SttModelConfigEntry]:
    """从配置中删除指定模型（返回被删除的条目，若不存在返回 None）"""
    with _REGISTRY_LOCK:
        data, registry = _ensure_registry_loaded_locked()
        models: list[dict[str, Any]] = list(registry.get("models", []))
        target = next((m for m in models if m.get("id") == model_id), None)
        if target is None:
            return None
        registry["models"] = [m for m in models if m.get("id") != model_id]
        data["stt_model_registry"] = registry
        _write_settings_json(data)
        return _to_entry(validate_and_normalize_model_dict(target))


def reset_default_model_configs() -> list[SttModelConfigEntry]:
    """将模型清单与订阅地址恢复为内置默认配置"""
    with _REGISTRY_LOCK:
        data, registry = _ensure_registry_loaded_locked()
        registry["models"] = copy.deepcopy(DEFAULT_MODEL_ENTRIES)
        registry["manifest_urls"] = copy.deepcopy(DEFAULT_MANIFEST_URLS)
        data["stt_model_registry"] = registry
        _write_settings_json(data)
        return [_to_entry(m) for m in registry["models"]]


def get_manifest_urls() -> list[str]:
    with _REGISTRY_LOCK:
        _, registry = _ensure_registry_loaded_locked()
        urls = _clean_str_list(registry.get("manifest_urls"))
        return urls or copy.deepcopy(DEFAULT_MANIFEST_URLS)


def set_manifest_urls(urls: list[str]) -> list[str]:
    cleaned = _clean_str_list(urls)
    if not cleaned:
        raise ValueError("远端清单订阅地址列表不能为空")
    for u in cleaned:
        if not _URL_PATTERN.match(u):
            raise ValueError(f"远端清单地址格式非法（仅支持 http/https）: {u}")
    with _REGISTRY_LOCK:
        data, registry = _ensure_registry_loaded_locked()
        registry["manifest_urls"] = cleaned
        data["stt_model_registry"] = registry
        _write_settings_json(data)
        return cleaned

