"""服务器实例指纹服务：提供独立于业务 SQLite 数据库的持久化实例标识。"""

import os
import threading
import uuid
from pathlib import Path
from typing import Optional

from ..config import settings

SERVER_ID_FILENAME = ".server_instance_id"

_lock = threading.Lock()
_cached_server_id: Optional[str] = None
_cached_data_dir: Optional[str] = None


def invalidate_server_id_cache() -> None:
    """重置内存中的服务器实例指纹缓存（主要用于单元测试隔离）。"""
    global _cached_server_id, _cached_data_dir
    with _lock:
        _cached_server_id = None
        _cached_data_dir = None


def get_server_id() -> str:
    """
    获取当前后端服务实例的稳定唯一指纹（server_id）。

    优先级：
    1. 环境变量/配置项 `settings.server_instance_id`（非空时直接返回）；
    2. `settings.data_dir/.server_instance_id` 文件持久化值；
    3. 首次启动时原子生成 UUIDv4 并写入 `.server_instance_id`。
    """
    global _cached_server_id, _cached_data_dir

    configured_id = (settings.server_instance_id or "").strip()
    if configured_id:
        return configured_id

    data_dir_path = Path(settings.data_dir)
    normalized_data_dir = str(data_dir_path.resolve()) if data_dir_path.exists() else str(data_dir_path)

    with _lock:
        if _cached_server_id and _cached_data_dir == normalized_data_dir:
            return _cached_server_id

        data_dir_path.mkdir(parents=True, exist_ok=True)
        normalized_data_dir = str(data_dir_path.resolve())
        id_file = data_dir_path / SERVER_ID_FILENAME

        if id_file.is_file():
            existing = id_file.read_text(encoding="utf-8").strip()
            if existing:
                _cached_server_id = existing
                _cached_data_dir = normalized_data_dir
                return existing

        new_id = str(uuid.uuid4())
        tmp_file = data_dir_path / f"{SERVER_ID_FILENAME}.{uuid.uuid4().hex}.tmp"
        tmp_file.write_text(new_id, encoding="utf-8")
        os.replace(tmp_file, id_file)

        _cached_server_id = new_id
        _cached_data_dir = normalized_data_dir
        return new_id

