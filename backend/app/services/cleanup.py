"""
附件、画布与贴纸的磁盘孤立文件扫描及清理通用工具。
"""

import os
import logging
from datetime import datetime, timedelta
from typing import Optional
from sqlalchemy.orm import Session
from ..models import Attachment, CanvasInstance, AssetCollection
from ..config import settings

logger = logging.getLogger("DinoRoar.cleanup")
cleanup_running = False

STATIC_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "static"))


def resolve_static_url_to_path(url: Optional[str]) -> Optional[str]:
    """
    将数据库记录的 /static/... 或 /static/uploads/... 相对 URL 解析为规范化的磁盘绝对路径
    """
    if not url:
        return None
    clean_url = url.split("?")[0]
    if clean_url.startswith("/static/uploads/"):
        rel_path = clean_url.replace("/static/uploads/", "", 1)
        return os.path.realpath(os.path.join(settings.upload_dir, rel_path))
    if clean_url.startswith("/static/"):
        rel_path = clean_url.replace("/static/", "", 1)
        return os.path.realpath(os.path.join(STATIC_DIR, rel_path))
    return None


def purge_untracked_files(scan_dir: str, valid_paths: set, log_label: str = "file") -> dict:
    """
    自底向上遍历 scan_dir，删除不在 valid_paths 集合中的孤立磁盘文件并清理空子目录
    """
    if not os.path.exists(scan_dir):
        return {"deleted_files": [], "freed_bytes": 0}

    deleted_files = []
    freed_bytes = 0
    scan_dir_real = os.path.realpath(scan_dir)

    try:
        for root, _, files in os.walk(scan_dir, topdown=False):
            for filename in files:
                file_path = os.path.realpath(os.path.join(root, filename))
                if file_path not in valid_paths:
                    try:
                        file_size = os.path.getsize(file_path)
                        os.remove(file_path)
                        rel_name = os.path.relpath(file_path, scan_dir)
                        deleted_files.append(rel_name)
                        freed_bytes += file_size
                        logger.info(f"Cleanup: Removed untracked {log_label} {rel_name} ({file_size} bytes)")
                    except Exception as e:
                        logger.error(f"Cleanup: Failed to remove {log_label} {file_path}: {e}")

            if os.path.realpath(root) != scan_dir_real and os.path.exists(root):
                try:
                    if not os.listdir(root):
                        os.rmdir(root)
                        logger.info(f"Cleanup: Removed empty directory {root}")
                except Exception as dir_e:
                    logger.debug(f"Cleanup: Directory {root} not empty or cannot remove: {dir_e}")
    except Exception as e:
        logger.error(f"Cleanup: Directory scan failed for {scan_dir}: {e}")

    return {"deleted_files": deleted_files, "freed_bytes": freed_bytes}


def perform_orphan_cleanup(db: Session) -> dict:
    """
    清理未在数据库中注册的附件孤儿文件，超过 24 小时仍未关联日记的失效上传记录，
    以及上传目录中的废弃主题合集封面文件
    """
    deleted_files = []
    freed_bytes = 0
    attachments_dir = os.path.join(settings.upload_dir, "attachments")
    if os.path.exists(attachments_dir):
        db_file_paths = {os.path.realpath(att.file_path) for att in db.query(Attachment).all() if att.file_path}
        canvas_paths = {
            p for (url,) in db.query(CanvasInstance.image_url).all()
            if (p := resolve_static_url_to_path(url)) is not None
        }
        res = purge_untracked_files(attachments_dir, db_file_paths | canvas_paths, log_label="attachment")
        deleted_files.extend(res["deleted_files"])
        freed_bytes += res["freed_bytes"]

    stale_threshold = datetime.utcnow() - timedelta(hours=24)
    stale_attachments = db.query(Attachment).filter(
        Attachment.log_id.is_(None),
        Attachment.created_at < stale_threshold,
    ).all()

    for att in stale_attachments:
        file_path = att.file_path
        filename = att.file_name
        file_size = att.file_size

        if file_path and os.path.exists(file_path):
            try:
                parent_dir = os.path.dirname(file_path)
                os.remove(file_path)
                deleted_files.append(f"{att.uuid}_{filename} (stale)")
                freed_bytes += file_size
                logger.info(f"Cleanup: Removed stale file {filename} from disk")

                if parent_dir != attachments_dir and os.path.exists(parent_dir) and not os.listdir(parent_dir):
                    try:
                        os.rmdir(parent_dir)
                    except Exception:
                        pass
            except Exception as e:
                logger.error(f"Cleanup: Failed to remove stale file {filename} from disk: {e}")

        try:
            db.delete(att)
            logger.info(f"Cleanup: Deleted stale attachment database record: {att.uuid}")
        except Exception as e:
            logger.error(f"Cleanup: Failed to delete stale database record: {e}")

    if stale_attachments:
        db.commit()

    col_res = cleanup_collection_orphans(db)
    deleted_files.extend([f"collections/{f}" for f in col_res["deleted_files"]])
    freed_bytes += col_res["freed_bytes"]

    temp_res = cleanup_temp_io_files()
    deleted_files.extend(temp_res["deleted_files"])
    freed_bytes += temp_res["freed_bytes"]

    return {"deleted_files": deleted_files, "freed_bytes": freed_bytes}


def cleanup_temp_io_files(max_age_seconds: int = 1800) -> dict:
    """清理 uploads/temp/* 与 uploads/temp_import 下超时的导入导出临时文件与目录。"""
    from pathlib import Path
    from .export_ticket_store import clean_stale_export_tickets
    from .pack_io_utils import clean_stale_temp_imports

    deleted_files = []
    freed_bytes = 0

    exp_res = clean_stale_export_tickets(max_age_seconds=max_age_seconds)
    deleted_files.extend([f"temp/exports/{f}" for f in exp_res["deleted_files"]])
    freed_bytes += exp_res["freed_bytes"]

    upload_root = Path(settings.upload_dir)
    for rel_label in ("temp/multipart", "temp/collections", "temp/canvases", "temp/stickers", "temp_import"):
        sub_dir = upload_root / rel_label
        if sub_dir.exists():
            res = clean_stale_temp_imports(sub_dir, max_age_seconds=max_age_seconds)
            deleted_files.extend([f"{rel_label}/{f}" for f in res["deleted_files"]])
            freed_bytes += res["freed_bytes"]

    return {"deleted_files": deleted_files, "freed_bytes": freed_bytes}


def cleanup_collection_orphans(db: Session) -> dict:
    """清理未被有效主题合集引用的合集封面孤立文件（uploads/collections/）"""
    collections_dir = os.path.join(settings.upload_dir, "collections")
    valid_paths = {
        p
        for (url,) in db.query(AssetCollection.cover_image_url)
        .filter(AssetCollection.is_deleted == False)
        .all()
        if (p := resolve_static_url_to_path(url)) is not None
    }
    return purge_untracked_files(collections_dir, valid_paths, log_label="collection_cover")


def cleanup_canvas_orphans(db: Session) -> dict:
    """
    清理未被 CanvasInstance 记录引用的画布图片孤立文件，以及过期/无主缩略图与 .tmp 碎片
    """
    from .canvases.thumb_service import collect_valid_canvas_thumb_paths

    canvases_dir = os.path.join(settings.upload_dir, "canvases")
    valid_paths = {
        p for (url,) in db.query(CanvasInstance.image_url).all()
        if (p := resolve_static_url_to_path(url)) is not None
    }
    valid_thumb_paths = collect_valid_canvas_thumb_paths(db)
    return purge_untracked_files(canvases_dir, valid_paths | valid_thumb_paths, log_label="canvas")
