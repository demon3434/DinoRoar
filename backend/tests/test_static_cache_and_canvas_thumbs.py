"""
静态资源分级强缓存响应头、选择性 GZip 压缩、画布 Retina 缩略图懒生成与孤儿清理单测。
"""

import gzip
import io
import os
import sys
import time
from pathlib import Path

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from PIL import Image
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models
from app.config import settings
from app.database import Base, get_db
from app.routers import canvases as canvases_router
from app.services.canvases.thumb_service import (
    DEFAULT_THUMB_WIDTH,
    build_thumb_filename,
    get_canvas_thumbs_dir,
    resolve_thumb_width_bucket,
)
from app.services.cleanup import cleanup_canvas_orphans
from app.services.static_cache import (
    CachedStaticFiles,
    SelectiveGZipMiddleware,
    resolve_static_cache_control,
)


def _make_jpeg_bytes(size=(1440, 810), color=(40, 120, 200)) -> bytes:
    img = Image.new("RGB", size, color)
    buf = io.BytesIO()
    img.save(buf, format="JPEG", quality=92)
    return buf.getvalue()


def _make_webp_bytes(size=(128, 128), color=(255, 80, 60, 255)) -> bytes:
    img = Image.new("RGBA", size, color)
    buf = io.BytesIO()
    img.save(buf, format="WEBP", quality=85)
    return buf.getvalue()


@pytest.fixture
def media_env(tmp_path, monkeypatch):
    """构建隔离的上传目录、静态目录、SQLite 内存库与 TestClient。"""
    upload_dir = tmp_path / "uploads"
    static_dir = tmp_path / "static"
    (upload_dir / "stickers" / "series_1001").mkdir(parents=True, exist_ok=True)
    (upload_dir / "canvases" / "series_2001").mkdir(parents=True, exist_ok=True)
    (upload_dir / "collections").mkdir(parents=True, exist_ok=True)
    (static_dir / "images").mkdir(parents=True, exist_ok=True)
    (static_dir / "js").mkdir(parents=True, exist_ok=True)

    sticker_file = upload_dir / "stickers" / "series_1001" / "sample.webp"
    sticker_file.write_bytes(_make_webp_bytes(size=(512, 512)))

    canvas_file = upload_dir / "canvases" / "series_2001" / "canvas_3001_16_9.jpg"
    canvas_file.write_bytes(_make_jpeg_bytes(size=(1440, 810), color=(20, 140, 220)))

    cover_file = upload_dir / "collections" / "cover_8001.webp"
    cover_file.write_bytes(_make_webp_bytes(size=(800, 600)))

    js_file = static_dir / "js" / "stickers.js"
    js_file.write_text("console.log('dinoroar');" * 120, encoding="utf-8")

    builtin_img = static_dir / "images" / "logo.png"
    buf = io.BytesIO()
    Image.new("RGBA", (64, 64), (10, 200, 10, 255)).save(buf, format="PNG")
    builtin_img.write_bytes(buf.getvalue())

    monkeypatch.setattr(settings, "upload_dir", str(upload_dir))

    engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)

    app = FastAPI()
    app.add_middleware(SelectiveGZipMiddleware, minimum_size=1024)
    app.include_router(canvases_router.router)
    app.mount(
        "/static/uploads",
        CachedStaticFiles(directory=str(upload_dir), mount_prefix="/static/uploads"),
        name="uploads",
    )
    app.mount(
        "/static",
        CachedStaticFiles(directory=str(static_dir), mount_prefix="/static"),
        name="static",
    )

    @app.get("/api/big-json")
    def big_json():
        return {"items": [{"id": i, "name": f"贴纸_{i}", "desc": "高清动图贴纸描述"} for i in range(80)]}

    @app.get("/api/small-json")
    def small_json():
        return {"ok": True}

    def override_get_db():
        db = TestingSessionLocal()
        try:
            yield db
        finally:
            db.close()

    app.dependency_overrides[get_db] = override_get_db

    db = TestingSessionLocal()
    col = models.AssetCollection(id=8001, name="测试合集", sort_order=1, is_active=True)
    series = models.CanvasSeries(id=2001, collection_id=8001, name="测试系列", sort_order=1, is_active=True)
    cset = models.CanvasSet(id=3001, series_id=2001, name="测试画布套", sort_order=1, exchange_price=50, is_active=True)
    inst = models.CanvasInstance(
        id=4001,
        canvas_set_id=3001,
        aspect_ratio="16:9",
        image_url="/static/uploads/canvases/series_2001/canvas_3001_16_9.jpg",
        width=1440,
        height=810,
        is_active=True,
    )
    deleted_inst = models.CanvasInstance(
        id=4002,
        canvas_set_id=3001,
        aspect_ratio="4:3",
        image_url="/static/uploads/canvases/series_2001/deleted.jpg",
        width=1440,
        height=1080,
        is_active=True,
        is_deleted=True,
    )
    db.add_all([col, series, cset, inst, deleted_inst])
    db.commit()

    client = TestClient(app)
    yield client, db, upload_dir, canvas_file
    db.close()


def test_resolve_static_cache_control_tiers():
    assert (
        resolve_static_cache_control("/static/uploads", "stickers/series_1001/a.webp")
        == "public, max-age=2592000, immutable"
    )
    assert (
        resolve_static_cache_control("/static/uploads", "canvases/series_2001/c.jpg")
        == "public, max-age=86400"
    )
    assert (
        resolve_static_cache_control("/static/uploads", "collections/c.webp")
        == "public, max-age=86400"
    )
    assert (
        resolve_static_cache_control("/static", "images/logo.png")
        == "public, max-age=604800"
    )
    assert (
        resolve_static_cache_control("/static", "js/stickers.js")
        == "public, max-age=0, must-revalidate"
    )


def test_cached_static_files_and_selective_gzip(media_env):
    client, _, _, _ = media_env

    # 1. 贴纸 immutable 强缓存且跳过 gzip
    resp_sticker = client.get(
        "/static/uploads/stickers/series_1001/sample.webp",
        headers={"Accept-Encoding": "gzip"},
    )
    assert resp_sticker.status_code == 200
    assert resp_sticker.headers.get("cache-control") == "public, max-age=2592000, immutable"
    assert resp_sticker.headers.get("content-encoding") is None

    # 2. 画布 1 天缓存 + ETag 且跳过 gzip
    resp_canvas = client.get(
        "/static/uploads/canvases/series_2001/canvas_3001_16_9.jpg",
        headers={"Accept-Encoding": "gzip"},
    )
    assert resp_canvas.status_code == 200
    assert resp_canvas.headers.get("cache-control") == "public, max-age=86400"
    assert "etag" in resp_canvas.headers
    assert resp_canvas.headers.get("content-encoding") is None

    # 3. JS 协商缓存并启用 gzip
    resp_js = client.get("/static/js/stickers.js", headers={"Accept-Encoding": "gzip"})
    assert resp_js.status_code == 200
    assert resp_js.headers.get("cache-control") == "public, max-age=0, must-revalidate"
    assert resp_js.headers.get("content-encoding") == "gzip"

    # 4. 大 JSON 开启 gzip 且内容无损；小 JSON 不压缩
    resp_big = client.get("/api/big-json", headers={"Accept-Encoding": "gzip"})
    assert resp_big.status_code == 200
    assert resp_big.headers.get("content-encoding") == "gzip"
    assert "accept-encoding" in resp_big.headers.get("vary", "").lower()
    assert len(resp_big.json()["items"]) == 80

    resp_small = client.get("/api/small-json", headers={"Accept-Encoding": "gzip"})
    assert resp_small.status_code == 200
    assert resp_small.headers.get("content-encoding") is None


def test_thumb_width_bucket_clamping():
    assert resolve_thumb_width_bucket(10) == 360
    assert resolve_thumb_width_bucket(360) == 360
    assert resolve_thumb_width_bucket(DEFAULT_THUMB_WIDTH) == 540
    assert resolve_thumb_width_bucket(600) == 540
    assert resolve_thumb_width_bucket(700) == 720
    assert resolve_thumb_width_bucket(4096) == 720


def test_canvas_thumb_lifecycle_and_orphan_cleanup(media_env):
    client, db, _, canvas_file = media_env

    # 1. 不存在 / 已软删实例返回 404
    assert client.get("/api/canvases/instances/9999/thumb").status_code == 404
    assert client.get("/api/canvases/instances/4002/thumb").status_code == 404

    # 2. 首次生成 540px 缩略图，验证缓存头、尺寸与小于原图
    r1 = client.get("/api/canvases/instances/4001/thumb?w=540")
    assert r1.status_code == 200
    assert r1.headers.get("content-type", "").startswith("image/jpeg")
    assert r1.headers.get("cache-control") == "public, max-age=86400"
    etag1 = r1.headers.get("etag")
    assert etag1
    with Image.open(io.BytesIO(r1.content)) as thumb_img:
        assert thumb_img.width == 540
        assert thumb_img.height == 304

    # 3. 携带 If-None-Match 命中 304
    r_304 = client.get(
        "/api/canvases/instances/4001/thumb?w=540",
        headers={"If-None-Match": etag1},
    )
    assert r_304.status_code == 304

    # 4. 越界参数收敛至 720 档位，磁盘不会产生 4096 尺寸文件
    r_clamp = client.get("/api/canvases/instances/4001/thumb?w=4096")
    assert r_clamp.status_code == 200
    with Image.open(io.BytesIO(r_clamp.content)) as clamp_img:
        assert clamp_img.width == 720

    thumbs_dir = get_canvas_thumbs_dir()
    old_mtime_ns = os.stat(canvas_file).st_mtime_ns
    old_thumb_name = build_thumb_filename(4001, 540, old_mtime_ns)
    assert (thumbs_dir / old_thumb_name).is_file()

    # 5. 覆盖源画布更新 mtime_ns，下次请求自动重生成并删除旧缩略图
    time.sleep(0.02)
    canvas_file.write_bytes(_make_jpeg_bytes(size=(1440, 810), color=(220, 60, 40)))
    new_mtime_ns = os.stat(canvas_file).st_mtime_ns
    if new_mtime_ns == old_mtime_ns:
        os.utime(canvas_file, ns=(old_mtime_ns + 1_000_000, old_mtime_ns + 1_000_000))
        new_mtime_ns = os.stat(canvas_file).st_mtime_ns

    r2 = client.get("/api/canvases/instances/4001/thumb?w=540")
    assert r2.status_code == 200
    assert r2.headers.get("etag") != etag1
    new_thumb_name = build_thumb_filename(4001, 540, new_mtime_ns)
    assert (thumbs_dir / new_thumb_name).is_file()
    assert not (thumbs_dir / old_thumb_name).exists()

    # 6. 写入过期缩略图、孤立缩略图与 .tmp 碎片，执行孤儿清理仅保留最新有效缩略图
    stale_file = thumbs_dir / build_thumb_filename(4001, 540, old_mtime_ns)
    orphan_file = thumbs_dir / build_thumb_filename(4999, 540, new_mtime_ns)
    tmp_file = thumbs_dir / ".tmp_4001_540_deadbeef.jpg"
    stale_file.write_bytes(b"stale")
    orphan_file.write_bytes(b"orphan")
    tmp_file.write_bytes(b"partial")

    cleanup_canvas_orphans(db)
    assert (thumbs_dir / new_thumb_name).is_file()
    assert not stale_file.exists()
    assert not orphan_file.exists()
    assert not tmp_file.exists()

