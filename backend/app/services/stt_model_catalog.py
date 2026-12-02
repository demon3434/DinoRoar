import hashlib
from datetime import datetime
from pathlib import Path
from typing import Any, Optional

from ..config import settings
from .stt_model_store import (
    SttModelConfigEntry,
    get_model_config,
    list_model_configs,
)

# 缓存结构: {绝对路径字符串: (mtime_ns, file_size, sha256_hex)}
_SHA256_CACHE: dict[str, tuple[int, int, str]] = {}


def get_models_dir() -> Path:
    """获取并确保服务端模型归档托管目录存在"""
    models_dir = Path(settings.stt_models_dir)
    models_dir.mkdir(parents=True, exist_ok=True)
    return models_dir


def compute_sha256_cached(path: Path) -> str:
    """流式计算模型归档包 SHA256，结合文件修改时间与字节大小做内存级缓存"""
    stat = path.stat()
    key = str(path.resolve())
    cached = _SHA256_CACHE.get(key)
    if cached and cached[0] == stat.st_mtime_ns and cached[1] == stat.st_size:
        return cached[2]

    digest = hashlib.sha256()
    with path.open("rb") as fp:
        while chunk := fp.read(1024 * 1024):
            digest.update(chunk)
    hex_val = digest.hexdigest()
    _SHA256_CACHE[key] = (stat.st_mtime_ns, stat.st_size, hex_val)
    return hex_val


def invalidate_sha256_cache(path: Optional[Path] = None) -> None:
    """清理指定归档或全部 SHA256 内存缓存"""
    if path is None:
        _SHA256_CACHE.clear()
    else:
        _SHA256_CACHE.pop(str(path.resolve()), None)


def get_model_spec(model_id: str) -> Optional[SttModelConfigEntry]:
    """根据模型标识从动态配置中查找模型条目"""
    return get_model_config(model_id)


def resolve_model_archive(model_id: str) -> Optional[tuple[SttModelConfigEntry, Path]]:
    """根据 model_id 解析对应的模型配置与归档目标路径"""
    spec = get_model_spec(model_id)
    if spec is None:
        return None
    archive_path = get_models_dir() / spec.archive_name
    return spec, archive_path


def _compose_runtime_item(
    spec: SttModelConfigEntry,
    models_dir: Path,
    states: dict[str, dict[str, Any]],
) -> dict[str, Any]:
    archive_path = models_dir / spec.archive_name
    rt = states.get(spec.id, {})
    rt_status = rt.get("status")
    is_file_ready = archive_path.is_file() and archive_path.stat().st_size > 1024

    # 若后台正在强制重新拉取中，状态透传为 downloading，但已有文件仍可供客户端回退下载
    if rt_status == "downloading":
        status_str = "downloading"
        progress = int(rt.get("progress", 0))
        error_msg = ""
        size_bytes = archive_path.stat().st_size if is_file_ready else 0
        sha256 = compute_sha256_cached(archive_path) if is_file_ready else ""
    elif is_file_ready:
        status_str = "ready"
        progress = 100
        error_msg = rt.get("error", "") if rt_status == "failed" else ""
        size_bytes = archive_path.stat().st_size
        sha256 = compute_sha256_cached(archive_path)
    else:
        status_str = rt_status or "missing"
        progress = int(rt.get("progress", 0))
        error_msg = rt.get("error", "")
        size_bytes = 0
        sha256 = ""

    file_mtime = (
        datetime.fromtimestamp(archive_path.stat().st_mtime).strftime("%Y-%m-%d %H:%M:%S")
        if is_file_ready
        else ""
    )

    return {
        "id": spec.id,
        "name": spec.name,
        "version": spec.version,
        "engine_type": spec.engine_type,
        "badge": spec.badge,
        "description": spec.description,
        "archive_name": spec.archive_name,
        "approx_size_mb": spec.approx_size_mb,
        "size_bytes": size_bytes,
        "sha256": sha256,
        "recommended": spec.recommended,
        "available_on_server": is_file_ready,
        "status": status_str,
        "download_progress": progress,
        "error_message": error_msg,
        "download_path": f"/api/stt/models/{spec.id}/download",
        "file_updated_at": file_mtime,
    }


def build_model_catalog_items(
    runtime_states: Optional[dict[str, dict[str, Any]]] = None,
) -> list[dict[str, Any]]:
    """组合动态模型配置、磁盘文件状态与后台下载实时状态，返回客户端所需的完整清单"""
    models_dir = get_models_dir()
    states = runtime_states or {}
    return [
        _compose_runtime_item(spec, models_dir, states)
        for spec in list_model_configs()
    ]


def build_admin_model_catalog_items(
    runtime_states: Optional[dict[str, dict[str, Any]]] = None,
) -> list[dict[str, Any]]:
    """返回供 Web Admin 管理后台使用的扩展模型清单（含镜像源与必需文件配置）"""
    models_dir = get_models_dir()
    states = runtime_states or {}
    items: list[dict[str, Any]] = []
    for spec in list_model_configs():
        item = _compose_runtime_item(spec, models_dir, states)
        item.update(
            {
                "required_files": list(spec.required_files),
                "min_total_onnx_bytes": spec.min_total_onnx_bytes,
                "file_mirror_bases": list(spec.file_mirror_bases),
                "fallback_tar_bz2_urls": list(spec.fallback_tar_bz2_urls),
                "prefer_tar_first": spec.prefer_tar_first,
            }
        )
        items.append(item)
    return items
