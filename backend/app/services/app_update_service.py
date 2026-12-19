"""
Android 最新 APK 文件系统原子托管服务。

仅在 `data/app_releases/` 目录保留最新 1 份 APK 与 `latest.json` 元数据，
不新增 SQLite 表，避免跨环境拷库造成“有记录无文件”错位或被附件孤儿清理误删。
"""

from __future__ import annotations

import json
import logging
import os
import re
import threading
from datetime import datetime
from pathlib import Path
from typing import Any, Optional

from ..config import settings
from .apk_parser import ApkValidationError, parse_and_validate_apk

logger = logging.getLogger("DinoRoar.app_update")

_RELEASE_LOCK = threading.RLock()
_LATEST_META_NAME = "latest.json"
_MAX_SAFE_VER_LEN = 32


class ApkDowngradeConflictError(Exception):
    """上传包 versionCode 不高于当前已发布版本且未显式允许覆盖时抛出。"""

    def __init__(
        self,
        current_version_code: int,
        current_version_name: str,
        incoming_version_code: int,
        incoming_version_name: str,
    ) -> None:
        self.current_version_code = current_version_code
        self.current_version_name = current_version_name
        self.incoming_version_code = incoming_version_code
        self.incoming_version_name = incoming_version_name
        super().__init__(
            f"上传版本 v{incoming_version_name} (Build {incoming_version_code}) "
            f"不高于当前线上版本 v{current_version_name} (Build {current_version_code})"
        )


def get_app_releases_dir() -> Path:
    """动态解析 `data/app_releases` 目录（支持单测 monkeypatch `settings.data_dir`）。"""
    releases_dir = Path(settings.data_dir) / "app_releases"
    releases_dir.mkdir(parents=True, exist_ok=True)
    return releases_dir


def _sanitize_version_name(version_name: str) -> str:
    cleaned = re.sub(r"[^A-Za-z0-9._-]+", "_", version_name.strip()).strip("._-")
    return (cleaned or "unknown")[:_MAX_SAFE_VER_LEN]


def _resolve_safe_child(releases_dir: Path, filename: str) -> Optional[Path]:
    if not filename or "/" in filename or "\\" in filename:
        return None
    base_real = releases_dir.resolve()
    candidate = (releases_dir / filename).resolve()
    if candidate.parent != base_real:
        return None
    return candidate


def _write_meta_atomic(releases_dir: Path, meta: dict[str, Any]) -> None:
    meta_path = releases_dir / _LATEST_META_NAME
    tmp_meta = releases_dir / f".{_LATEST_META_NAME}.tmp"
    payload = json.dumps(meta, ensure_ascii=False, indent=2)
    tmp_meta.write_text(payload, encoding="utf-8")
    os.replace(tmp_meta, meta_path)


def _cleanup_other_files(releases_dir: Path, keep_names: set[str]) -> None:
    """清理目录内除保留文件之外的旧 APK 与孤儿临时文件。"""
    for entry in releases_dir.iterdir():
        if not entry.is_file() or entry.name in keep_names:
            continue
        if entry.name.endswith(".apk") or entry.name.endswith(".tmp"):
            try:
                entry.unlink()
            except OSError as exc:
                logger.warning(f"清理旧版本文件失败 ({entry.name}): {exc}")


def get_latest_release() -> Optional[dict[str, Any]]:
    """读取当前有效的最新版本元数据；若元数据缺失或物理 APK 不存在则返回 None。"""
    with _RELEASE_LOCK:
        releases_dir = get_app_releases_dir()
        meta_path = releases_dir / _LATEST_META_NAME
        if not meta_path.is_file():
            return None
        try:
            data = json.loads(meta_path.read_text(encoding="utf-8"))
            if not isinstance(data, dict):
                return None
        except Exception as exc:
            logger.warning(f"读取 latest.json 失败: {exc}")
            return None

        stored_file = str(data.get("stored_file") or "")
        apk_path = _resolve_safe_child(releases_dir, stored_file)
        if apk_path is None or not apk_path.is_file():
            return None
        return data


def resolve_latest_apk_path() -> Optional[tuple[dict[str, Any], Path]]:
    """返回当前最新版本的 (metadata, apk_path) 二元组；不存在则返回 None。"""
    with _RELEASE_LOCK:
        meta = get_latest_release()
        if meta is None:
            return None
        releases_dir = get_app_releases_dir()
        apk_path = _resolve_safe_child(releases_dir, str(meta.get("stored_file") or ""))
        if apk_path is None or not apk_path.is_file():
            return None
        return meta, apk_path


def save_uploaded_apk_from_temp(
    tmp_path: Path,
    original_filename: str,
    file_size: int,
    sha256: str,
    release_notes: str,
    uploaded_by: str,
    allow_downgrade: bool = False,
) -> dict[str, Any]:
    """
    校验临时上传的 APK 文件并原子替换线上最新版本。
    若校验失败或版本冲突，函数内保证删除 `tmp_path` 后再抛出异常。
    """
    try:
        parsed = parse_and_validate_apk(tmp_path)
    except Exception:
        tmp_path.unlink(missing_ok=True)
        raise

    sha_lower = sha256.strip().lower()
    safe_ver = _sanitize_version_name(parsed.version_name)
    stored_file = f"dinoroar-v{safe_ver}-{parsed.version_code}-{sha_lower[:8]}.apk"
    display_file_name = f"DinoRoar-v{safe_ver}.apk"

    with _RELEASE_LOCK:
        existing = get_latest_release()
        if (
            existing is not None
            and parsed.version_code <= int(existing.get("version_code") or 0)
            and not allow_downgrade
        ):
            tmp_path.unlink(missing_ok=True)
            raise ApkDowngradeConflictError(
                current_version_code=int(existing.get("version_code") or 0),
                current_version_name=str(existing.get("version_name") or ""),
                incoming_version_code=parsed.version_code,
                incoming_version_name=parsed.version_name,
            )

        releases_dir = get_app_releases_dir()
        target_apk = releases_dir / stored_file
        try:
            os.replace(tmp_path, target_apk)
        except Exception:
            tmp_path.unlink(missing_ok=True)
            raise

        meta: dict[str, Any] = {
            "package_name": parsed.package_name,
            "version_code": parsed.version_code,
            "version_name": parsed.version_name,
            "abi_list": parsed.abi_list,
            "cert_sha256": parsed.cert_sha256,
            "stored_file": stored_file,
            "file_name": display_file_name,
            "original_filename": original_filename or display_file_name,
            "file_size": int(file_size),
            "sha256": sha_lower,
            "release_notes": (release_notes or "").strip(),
            "uploaded_at": datetime.now().isoformat(timespec="seconds"),
            "uploaded_by": uploaded_by or "admin",
        }
        _write_meta_atomic(releases_dir, meta)
        _cleanup_other_files(releases_dir, {stored_file, _LATEST_META_NAME})

    logger.info(
        f"AppUpdate: 已发布新版 {display_file_name} (Build {parsed.version_code}, "
        f"{file_size} bytes, sha256={sha_lower[:12]}...)"
    )
    return meta


def update_release_notes(release_notes: str) -> dict[str, Any]:
    """在不重新上传 APK 的情况下单独更新版本说明。"""
    with _RELEASE_LOCK:
        meta = get_latest_release()
        if meta is None:
            raise FileNotFoundError("当前服务端尚未发布任何安装包")
        meta["release_notes"] = (release_notes or "").strip()
        _write_meta_atomic(get_app_releases_dir(), meta)
        return meta


def delete_current_release() -> bool:
    """下架并彻底删除当前托管的安装包、元数据与全部残留临时文件。"""
    with _RELEASE_LOCK:
        releases_dir = get_app_releases_dir()
        existed = (releases_dir / _LATEST_META_NAME).is_file()
        for entry in releases_dir.iterdir():
            if not entry.is_file():
                continue
            if (
                entry.name == _LATEST_META_NAME
                or entry.name.endswith(".apk")
                or entry.name.endswith(".tmp")
            ):
                try:
                    entry.unlink()
                    existed = True
                except OSError as exc:
                    logger.warning(f"删除发布文件失败 ({entry.name}): {exc}")
        return existed


def build_public_release_payload(meta: Optional[dict[str, Any]]) -> dict[str, Any]:
    """组装免登录查询响应字典。"""
    if meta is None:
        return {"has_release": False}
    return {
        "has_release": True,
        "version_code": int(meta["version_code"]),
        "version_name": str(meta["version_name"]),
        "package_name": str(meta["package_name"]),
        "abi_list": list(meta.get("abi_list") or []),
        "file_name": str(meta.get("file_name") or ""),
        "file_size": int(meta.get("file_size") or 0),
        "sha256": str(meta.get("sha256") or ""),
        "release_notes": str(meta.get("release_notes") or ""),
        "uploaded_at": meta.get("uploaded_at"),
        "download_url": "/api/app-update/download",
    }


def build_admin_release_payload(meta: Optional[dict[str, Any]]) -> dict[str, Any]:
    """组装管理端查询响应字典。"""
    payload = build_public_release_payload(meta)
    if meta is None:
        payload.update(
            {
                "cert_sha256": "",
                "uploaded_by": "",
                "download_page_path": "/app/download",
            }
        )
    else:
        payload.update(
            {
                "cert_sha256": str(meta.get("cert_sha256") or ""),
                "uploaded_by": str(meta.get("uploaded_by") or ""),
                "download_page_path": "/app/download",
            }
        )
    return payload


__all__ = [
    "ApkDowngradeConflictError",
    "ApkValidationError",
    "build_admin_release_payload",
    "build_public_release_payload",
    "delete_current_release",
    "get_app_releases_dir",
    "get_latest_release",
    "resolve_latest_apk_path",
    "save_uploaded_apk_from_temp",
    "update_release_notes",
]

