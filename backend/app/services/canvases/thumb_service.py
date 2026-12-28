"""
背景画布列表 Retina 级缩略图按需懒生成与磁盘缓存服务。
按源图文件修改时间戳（mtime_ns）自动绑定与失效更新，全屏预览与日记底图继续使用原始大图。
"""

import os
import uuid
from pathlib import Path
from typing import Set, Tuple

from fastapi import HTTPException
from PIL import Image, ImageOps
from sqlalchemy.orm import Session

from ...config import settings
from ...models import CanvasInstance
from ..cleanup import resolve_static_url_to_path

ALLOWED_THUMB_WIDTHS: Tuple[int, ...] = (360, 540, 720)
DEFAULT_THUMB_WIDTH = 540
MIN_THUMB_WIDTH = 240
MAX_THUMB_WIDTH = 720
THUMBS_SUBDIR_NAME = ".thumbs"
THUMB_CACHE_CONTROL = "public, max-age=86400"


def resolve_thumb_width_bucket(requested_width: int) -> int:
    """将请求宽度约束至 [240, 720] 并收敛到固定档位（360 / 540 / 720），防止恶意参数打爆磁盘。"""
    clamped = max(MIN_THUMB_WIDTH, min(MAX_THUMB_WIDTH, int(requested_width)))
    if clamped <= 450:
        return 360
    if clamped <= 630:
        return 540
    return 720


def get_canvas_thumbs_dir() -> Path:
    """动态解析画布缩略图缓存目录（兼容测试运行时 monkeypatch settings.upload_dir）。"""
    return Path(settings.upload_dir) / "canvases" / THUMBS_SUBDIR_NAME


def build_thumb_filename(instance_id: int, bucket_w: int, mtime_ns: int) -> str:
    """生成绑定实例 ID、宽度档位与源图修改时间戳的缩略图文件名。"""
    return f"inst_{instance_id}_w{bucket_w}_{mtime_ns}.jpg"


def build_thumb_etag(instance_id: int, bucket_w: int, mtime_ns: int) -> str:
    """生成确定性缩略图 ETag，供客户端条件请求命中 304。"""
    return f'"canvas-thumb-{instance_id}-w{bucket_w}-{mtime_ns}"'


def _remove_stale_thumbs_for_bucket(
    thumbs_dir: Path, instance_id: int, bucket_w: int, keep_name: str
) -> None:
    prefix = f"inst_{instance_id}_w{bucket_w}_"
    try:
        for entry in thumbs_dir.iterdir():
            if entry.is_file() and entry.name.startswith(prefix) and entry.name != keep_name:
                try:
                    entry.unlink()
                except OSError:
                    pass
    except OSError:
        pass


def ensure_canvas_instance_thumb(
    db: Session,
    instance_id: int,
    requested_width: int = DEFAULT_THUMB_WIDTH,
) -> Tuple[Path, str]:
    """
    确保指定画布实例对应档位的缩略图已在磁盘缓存就绪，返回 (缩略图绝对路径, ETag)。
    源图覆盖导致 mtime_ns 变化时自动原子重生成并清理同档位旧缩略图。
    """
    instance = (
        db.query(CanvasInstance)
        .filter(CanvasInstance.id == instance_id, CanvasInstance.is_deleted == False)
        .first()
    )
    if not instance or not instance.image_url:
        raise HTTPException(status_code=404, detail="画布图片实例不存在")

    src_path_str = resolve_static_url_to_path(instance.image_url)
    if not src_path_str or not os.path.isfile(src_path_str):
        raise HTTPException(status_code=404, detail="画布源图片文件不存在")

    try:
        mtime_ns = os.stat(src_path_str).st_mtime_ns
    except OSError as exc:
        raise HTTPException(status_code=404, detail=f"无法读取画布源图片: {exc}")

    bucket_w = resolve_thumb_width_bucket(requested_width)
    thumbs_dir = get_canvas_thumbs_dir()
    thumbs_dir.mkdir(parents=True, exist_ok=True)

    thumb_name = build_thumb_filename(instance.id, bucket_w, mtime_ns)
    thumb_path = thumbs_dir / thumb_name
    etag = build_thumb_etag(instance.id, bucket_w, mtime_ns)

    if thumb_path.is_file() and thumb_path.stat().st_size > 0:
        return thumb_path, etag

    tmp_path = thumbs_dir / f".tmp_{instance.id}_{bucket_w}_{uuid.uuid4().hex}.jpg"
    try:
        with Image.open(src_path_str) as raw_img:
            img = ImageOps.exif_transpose(raw_img)
            # 仅缩小不放大，保护小源图画质
            if img.width > bucket_w:
                target_h = max(1, round(img.height * (bucket_w / img.width)))
                img = img.resize((bucket_w, target_h), Image.Resampling.LANCZOS)
            rgb_img = img.convert("RGB")
            rgb_img.save(
                str(tmp_path),
                format="JPEG",
                quality=85,
                optimize=True,
                progressive=True,
            )
        os.replace(str(tmp_path), str(thumb_path))
    except Exception as exc:
        if tmp_path.exists():
            try:
                tmp_path.unlink()
            except OSError:
                pass
        raise HTTPException(status_code=500, detail=f"生成画布缩略图失败: {exc}")

    _remove_stale_thumbs_for_bucket(thumbs_dir, instance.id, bucket_w, thumb_name)
    return thumb_path, etag


def collect_valid_canvas_thumb_paths(db: Session) -> Set[str]:
    """
    收集全部未软删除画布实例匹配最新源图 mtime_ns 的有效缩略图绝对路径白名单，
    供 cleanup_canvas_orphans 保留有效缓存并清扫过期/孤立缩略图及 .tmp 碎片。
    """
    thumbs_dir = get_canvas_thumbs_dir()
    if not thumbs_dir.exists():
        return set()

    valid: Set[str] = set()
    instances = (
        db.query(CanvasInstance.id, CanvasInstance.image_url)
        .filter(CanvasInstance.is_deleted == False)
        .all()
    )
    for inst_id, image_url in instances:
        src_path_str = resolve_static_url_to_path(image_url)
        if not src_path_str or not os.path.isfile(src_path_str):
            continue
        try:
            mtime_ns = os.stat(src_path_str).st_mtime_ns
        except OSError:
            continue
        for bucket_w in ALLOWED_THUMB_WIDTHS:
            candidate = thumbs_dir / build_thumb_filename(inst_id, bucket_w, mtime_ns)
            valid.add(os.path.realpath(str(candidate)))
    return valid

