"""
贴纸分级目录存储、历史平铺文件迁移与孤立图片清理服务。
"""

import os
import shutil
from pathlib import Path
from sqlalchemy.orm import Session

from .animated_builder import is_animated_image
from ...models import StickerConfig
from ...config import settings
from ..cleanup import resolve_static_url_to_path, purge_untracked_files

STATIC_DIR = Path(__file__).resolve().parent.parent.parent / "static"
UPLOAD_ROOT_DIR = Path(settings.upload_dir)
STICKERS_UPLOAD_DIR = UPLOAD_ROOT_DIR / "stickers"
TEMP_IMPORT_DIR = UPLOAD_ROOT_DIR / "temp_import"
LEGACY_STATIC_STICKERS_DIR = STATIC_DIR / "uploads" / "stickers"


def get_series_upload_dir(series_id: int) -> Path:
    """获取或创建特定贴纸系列的物理存储子目录 UPLOAD_ROOT_DIR/stickers/series_{series_id}/"""
    series_dir = STICKERS_UPLOAD_DIR / f"series_{series_id}"
    series_dir.mkdir(parents=True, exist_ok=True)
    return series_dir


def save_sticker_image_file(
    series_id: int, filename: str, content_bytes: bytes, remove_background: bool = False
) -> str:
    """
    保存贴纸图片到特定系列子目录，支持可选去背景扣图处理并返回相对 URL
    """
    series_dir = get_series_upload_dir(series_id)
    file_path = series_dir / filename
    with open(file_path, "wb") as f:
        f.write(content_bytes)

    # 多帧动图（Animated WebP / GIF）原样保留全部帧，禁止单帧重编码或静态去白底破坏动画
    if is_animated_image(content_bytes):
        return f"/static/uploads/stickers/series_{series_id}/{filename}"

    if remove_background:
        from .image_processor import remove_background_and_shadow
        remove_background_and_shadow(file_path, file_path)
    else:
        try:
            from PIL import Image
            with Image.open(file_path) as img:
                img.save(file_path, format=img.format, optimize=True)
        except Exception:
            pass

    return f"/static/uploads/stickers/series_{series_id}/{filename}"


def migrate_legacy_sticker_files(db: Session) -> dict:
    """将存量平铺贴纸图片归类迁移至 series_{series_id}/ 子目录并更新 image_url"""
    STICKERS_UPLOAD_DIR.mkdir(parents=True, exist_ok=True)
    migrated_count = 0
    errors = []

    stickers = db.query(StickerConfig).filter(StickerConfig.is_deleted == False).all()
    for st in stickers:
        if not st.image_url:
            continue

        filename = os.path.basename(st.image_url)
        target_path = get_series_upload_dir(st.series_id) / filename

        candidates = [
            STICKERS_UPLOAD_DIR / filename,
            LEGACY_STATIC_STICKERS_DIR / filename,
            LEGACY_STATIC_STICKERS_DIR / f"series_{st.series_id}" / filename,
        ]
        source_path = next((p for p in candidates if p.is_file()), None)

        if source_path and source_path.resolve() != target_path.resolve():
            try:
                shutil.move(str(source_path), str(target_path))
                st.image_url = f"/static/uploads/stickers/series_{st.series_id}/{filename}"
                migrated_count += 1
            except Exception as e:
                errors.append(f"迁移贴纸 ID {st.id} ({filename}) 失败: {str(e)}")
        elif "/series_" not in st.image_url:
            st.image_url = f"/static/uploads/stickers/series_{st.series_id}/{filename}"
            migrated_count += 1

    if migrated_count > 0:
        db.commit()

    return {"migrated_count": migrated_count, "errors": errors}


def cleanup_sticker_orphans(db: Session) -> dict:
    """递归扫描 uploads/stickers/ 清理未被数据库引用的孤立贴纸图片与空目录"""
    valid_paths = {
        p for (url,) in db.query(StickerConfig.image_url).all()
        if (p := resolve_static_url_to_path(url)) is not None
    }
    return purge_untracked_files(str(STICKERS_UPLOAD_DIR), valid_paths, log_label="sticker")
