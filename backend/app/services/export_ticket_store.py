"""
临时导出 ZIP 票据（Ticket）管理服务。
导出打包落盘于 uploads/temp/exports/{ticket}.zip，并通过高熵短时令牌下载，
使前端走浏览器原生下载管理器流式落盘，避免 JS Blob 内存膨胀与 URL 暴露 JWT。
"""

import json
import re
import secrets
import time
from pathlib import Path
from typing import Optional, Tuple

from ..config import settings

EXPORT_TICKET_TTL_SECONDS = 1800  # 30 分钟
_TICKET_PATTERN = re.compile(r"^[A-Za-z0-9_-]{16,64}$")


def get_exports_temp_dir() -> Path:
    """动态读取导出临时目录（兼容测试 monkeypatch settings.upload_dir）。"""
    d = Path(settings.upload_dir) / "temp" / "exports"
    d.mkdir(parents=True, exist_ok=True)
    return d


def clean_stale_export_tickets(max_age_seconds: int = EXPORT_TICKET_TTL_SECONDS) -> dict:
    """清理过期的导出临时 .zip 文件与 .json 票据元数据。"""
    exports_dir = get_exports_temp_dir()
    now = time.time()
    deleted_files = []
    freed_bytes = 0
    for item in exports_dir.iterdir():
        if not item.is_file():
            continue
        try:
            age = now - item.stat().st_mtime
            if age > max_age_seconds:
                size = item.stat().st_size
                item.unlink(missing_ok=True)
                deleted_files.append(item.name)
                freed_bytes += size
        except Exception:
            pass
    return {"deleted_files": deleted_files, "freed_bytes": freed_bytes}


def allocate_export_zip_path() -> Tuple[str, Path]:
    """清理过期票据并分配新的高熵导出 ticket 与磁盘临时 ZIP 路径。"""
    clean_stale_export_tickets()
    exports_dir = get_exports_temp_dir()
    ticket = secrets.token_urlsafe(24)
    return ticket, exports_dir / f"{ticket}.zip"


def register_export_ticket(
    ticket: str,
    zip_path: Path,
    filename: str,
    pack_mode: str,
    estimated_bytes: int,
    owner_user_id: Optional[int] = None,
) -> dict:
    """写入票据元数据 sidecar JSON 并返回 ExportPrepareResponse 兼容结构。"""
    exports_dir = get_exports_temp_dir()
    size_bytes = zip_path.stat().st_size if zip_path.exists() else 0
    now = time.time()
    meta = {
        "ticket": ticket,
        "filename": filename,
        "pack_mode": pack_mode,
        "estimated_bytes": int(estimated_bytes),
        "size_bytes": int(size_bytes),
        "owner_user_id": owner_user_id,
        "created_at": now,
        "expires_at": now + EXPORT_TICKET_TTL_SECONDS,
    }
    meta_path = exports_dir / f"{ticket}.json"
    meta_path.write_text(json.dumps(meta, ensure_ascii=False), encoding="utf-8")
    return {
        "ticket": ticket,
        "filename": filename,
        "size_bytes": int(size_bytes),
        "download_url": f"/api/admin/asset-io/download/{ticket}",
        "pack_mode": pack_mode,
        "estimated_bytes": int(estimated_bytes),
    }


def resolve_export_ticket(ticket: str) -> Optional[Tuple[Path, dict]]:
    """安全校验票据格式、过期时间与 ZIP 文件存在性。"""
    clean_ticket = (ticket or "").strip()
    if not _TICKET_PATTERN.match(clean_ticket):
        return None
    exports_dir = get_exports_temp_dir()
    zip_path = exports_dir / f"{clean_ticket}.zip"
    meta_path = exports_dir / f"{clean_ticket}.json"
    if not zip_path.is_file() or not meta_path.is_file():
        return None
    try:
        meta = json.loads(meta_path.read_text(encoding="utf-8"))
    except Exception:
        return None
    if time.time() > float(meta.get("expires_at") or 0):
        zip_path.unlink(missing_ok=True)
        meta_path.unlink(missing_ok=True)
        return None
    return zip_path, meta


def remove_export_ticket_files(ticket: str, zip_path: Optional[Path] = None) -> None:
    """按票据立即清理关联临时文件（用于异常回滚等场景）。"""
    clean_ticket = (ticket or "").strip()
    if zip_path is not None:
        zip_path.unlink(missing_ok=True)
    if _TICKET_PATTERN.match(clean_ticket):
        exports_dir = get_exports_temp_dir()
        (exports_dir / f"{clean_ticket}.zip").unlink(missing_ok=True)
        (exports_dir / f"{clean_ticket}.json").unlink(missing_ok=True)

