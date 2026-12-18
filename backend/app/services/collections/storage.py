"""
主题合集 `4:3` 封面图存储、规范裁切缩放与默认封面复制工具。
"""

import io
import os
import shutil
import uuid
from pathlib import Path
from typing import Optional
from PIL import Image

from ...config import settings

STATIC_DIR = Path(os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "static")))
DEFAULT_COLLECTIONS_DIR = STATIC_DIR / "images" / "default_collections"
COVER_WIDTH = 800
COVER_HEIGHT = 600


def get_collections_upload_dir() -> Path:
    """动态获取当前配置的合集封面上传目录（适配测试 monkeypatch `settings.upload_dir`）。"""
    d = Path(settings.upload_dir) / "collections"
    d.mkdir(parents=True, exist_ok=True)
    return d


def _center_crop_4_3(img: Image.Image) -> Image.Image:
    """将任意输入图片按中心裁切为严格 4:3 比例并缩放至 800x600。"""
    w, h = img.size
    if w <= 0 or h <= 0:
        raise ValueError("无效的图片尺寸")
    target_ratio = 4.0 / 3.0
    cur_ratio = w / float(h)
    if abs(cur_ratio - target_ratio) > 0.01:
        if cur_ratio > target_ratio:
            new_w = max(1, int(round(h * target_ratio)))
            left = (w - new_w) // 2
            img = img.crop((left, 0, left + new_w, h))
        else:
            new_h = max(1, int(round(w / target_ratio)))
            top = (h - new_h) // 2
            img = img.crop((0, top, w, top + new_h))
    if img.size != (COVER_WIDTH, COVER_HEIGHT):
        img = img.resize((COVER_WIDTH, COVER_HEIGHT), Image.Resampling.LANCZOS)
    return img


def save_collection_cover_bytes(collection_id: int, raw_bytes: bytes) -> str:
    """校验并保存合集 `4:3` WebP 封面至 `uploads/collections/`，返回静态相对 URL。"""
    if not raw_bytes:
        raise ValueError("封面图片内容不能为空")
    try:
        with Image.open(io.BytesIO(raw_bytes)) as im:
            im.seek(0)
            rgb = im.convert("RGB")
            cropped = _center_crop_4_3(rgb)
            filename = f"col_{collection_id}_{uuid.uuid4().hex[:8]}.webp"
            out_dir = get_collections_upload_dir()
            out_path = out_dir / filename
            cropped.save(out_path, format="WEBP", quality=90)
            return f"/static/uploads/collections/{filename}"
    except ValueError:
        raise
    except Exception as exc:
        raise ValueError(f"合集封面图片解析或保存失败: {exc}")


def ensure_default_cover_copied(default_filename: str) -> str:
    """
    将内置默认合集封面复制到持久化 `uploads/collections/` 目录（若存在源图）。
    源文件缺失（如最小单测目录）时回退返回内置静态路径，保证不中断流程。
    """
    src_path = DEFAULT_COLLECTIONS_DIR / default_filename
    if src_path.exists():
        dest_dir = get_collections_upload_dir()
        dest_path = dest_dir / default_filename
        if not dest_path.exists():
            shutil.copy2(src_path, dest_path)
        return f"/static/uploads/collections/{default_filename}"
    return f"/static/images/default_collections/{default_filename}"


def resolve_collection_cover_path(cover_image_url: Optional[str]) -> Optional[Path]:
    """将合集封面 URL 解析为当前磁盘可读物理路径。"""
    if not cover_image_url:
        return None
    clean_url = cover_image_url.split("?")[0].strip()
    if clean_url.startswith("/static/uploads/"):
        rel = clean_url.replace("/static/uploads/", "", 1)
        p = Path(settings.upload_dir) / rel
        return p if p.exists() else None
    if clean_url.startswith("/static/"):
        rel = clean_url.replace("/static/", "", 1)
        p = STATIC_DIR / rel
        return p if p.exists() else None
    return None

