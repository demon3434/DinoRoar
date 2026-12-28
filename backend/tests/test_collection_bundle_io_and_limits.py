"""
主题合集综合包（collection_bundle）双向兼容导入导出、分品类体积上限配置（50/50/100 MB、导出 0=不限制）、
ZIP_STORED 智能存储、流式超限中断、票据原生下载及临时文件清理集成测试。
"""

import io
import json
import os
import sys
import time
import zipfile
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
from app.auth import create_access_token, get_password_hash
from app.config import settings
from app.database import Base, get_db
from app.routers import (
    admin_asset_io,
    admin_canvases_io,
    admin_collections,
    admin_stickers_io,
)
from app.services.asset_io_config import ensure_asset_io_config_initialized
from app.services.canvases import import_export as canvas_ie_mod
from app.services.cleanup import perform_orphan_cleanup
from app.services.collections import storage as col_storage_mod
from app.services.export_ticket_store import get_exports_temp_dir
from app.services.stickers import import_export as sticker_ie_mod
from app.services.stickers import storage as sticker_storage_mod
from app.services.system_init import seed_energy_and_checkin_defaults


def _make_png_bytes(color=(120, 80, 220, 255), size=(320, 240)) -> bytes:
    im = Image.new("RGBA", size, color)
    buf = io.BytesIO()
    im.save(buf, format="PNG")
    return buf.getvalue()


@pytest.fixture
def io_env(tmp_path, monkeypatch):
    data_dir = tmp_path / "data"
    upload_dir = tmp_path / "uploads"
    sticker_dir = upload_dir / "stickers"
    sticker_tmp = upload_dir / "temp" / "stickers"
    canvas_dir = upload_dir / "canvases"
    canvas_tmp = upload_dir / "temp" / "canvases"
    col_dir = upload_dir / "collections"
    for d in (data_dir, upload_dir, sticker_dir, sticker_tmp, canvas_dir, canvas_tmp, col_dir):
        d.mkdir(parents=True, exist_ok=True)

    monkeypatch.setattr(settings, "data_dir", str(data_dir))
    monkeypatch.setattr(settings, "upload_dir", str(upload_dir))
    monkeypatch.setattr(sticker_storage_mod, "STICKERS_UPLOAD_DIR", sticker_dir)
    monkeypatch.setattr(sticker_storage_mod, "TEMP_IMPORT_DIR", sticker_tmp)
    monkeypatch.setattr(sticker_ie_mod, "STICKERS_UPLOAD_DIR", sticker_dir)
    monkeypatch.setattr(sticker_ie_mod, "TEMP_IMPORT_DIR", sticker_tmp)
    monkeypatch.setattr(canvas_ie_mod, "CANVASES_UPLOAD_DIR", canvas_dir)
    monkeypatch.setattr(canvas_ie_mod, "TEMP_IMPORT_DIR", canvas_tmp)

    engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)
    db = TestingSessionLocal()
    seed_energy_and_checkin_defaults(db)
    ensure_asset_io_config_initialized(db)

    admin = models.User(
        id=1,
        username="io_admin",
        nickname="管理员",
        hashed_password=get_password_hash("admin123"),
        is_admin=True,
        is_active=True,
    )
    kid = models.User(
        id=2,
        username="io_kid",
        nickname="孩子",
        hashed_password=get_password_hash("kid123"),
        is_admin=False,
        is_active=True,
    )
    db.add_all([admin, kid])
    db.commit()

    # 准备测试合集：8001 双品类、8002 仅贴纸、8003 空合集
    cover_bytes = _make_png_bytes((20, 140, 220, 255), (400, 300))
    cover_url = col_storage_mod.save_collection_cover_bytes(8001, cover_bytes)
    col_both = models.AssetCollection(
        id=8001, name="星际漫游", description="双品类合集", cover_image_url=cover_url, sort_order=1, is_active=True
    )
    col_sticker_only = models.AssetCollection(
        id=8002, name="贴纸专场", description="仅贴纸", sort_order=2, is_active=True
    )
    col_empty = models.AssetCollection(
        id=8003, name="空合集", description="0系列", sort_order=3, is_active=True
    )
    db.add_all([col_both, col_sticker_only, col_empty])
    db.flush()

    st_series_1 = models.StickerSeries(id=101, collection_id=8001, name="太空恐龙", sort_order=1, is_active=True)
    st_series_2 = models.StickerSeries(id=102, collection_id=8002, name="萌宠贴纸", sort_order=1, is_active=True)
    cv_series_1 = models.CanvasSeries(id=201, collection_id=8001, name="星空画卷", sort_order=1, is_active=True)
    db.add_all([st_series_1, st_series_2, cv_series_1])
    db.flush()

    (sticker_dir / "series_101").mkdir(parents=True, exist_ok=True)
    (sticker_dir / "series_101" / "dino_1.png").write_bytes(_make_png_bytes((255, 100, 100, 255), (128, 128)))
    (sticker_dir / "series_102").mkdir(parents=True, exist_ok=True)
    (sticker_dir / "series_102" / "pet_1.png").write_bytes(_make_png_bytes((100, 255, 100, 255), (128, 128)))
    (canvas_dir / "series_201").mkdir(parents=True, exist_ok=True)
    (canvas_dir / "series_201" / "canvas_3001_16_9.png").write_bytes(_make_png_bytes((50, 90, 200, 255), (320, 180)))

    st1 = models.StickerConfig(
        id=1001, series_id=101, name="飞天龙", image_url="/static/uploads/stickers/series_101/dino_1.png",
        sort_order=1, exchange_price=20, is_active=True,
    )
    st2 = models.StickerConfig(
        id=1002, series_id=102, name="小橘猫", image_url="/static/uploads/stickers/series_102/pet_1.png",
        sort_order=1, exchange_price=15, is_active=True,
    )
    cset = models.CanvasSet(
        id=3001, series_id=201, name="银河夜", description="璀璨星空", sort_order=1, exchange_price=50, is_active=True,
    )
    cinst = models.CanvasInstance(
        id=4001, canvas_set_id=3001, aspect_ratio="16:9",
        image_url="/static/uploads/canvases/series_201/canvas_3001_16_9.png", width=320, height=180, is_active=True,
    )
    db.add_all([st1, st2, cset, cinst])
    db.commit()

    app = FastAPI()
    for r in (
        admin_collections.router,
        admin_asset_io.router,
        admin_stickers_io.router,
        admin_canvases_io.router,
    ):
        app.include_router(r)

    def _override_get_db():
        try:
            yield db
        finally:
            pass

    app.dependency_overrides[get_db] = _override_get_db
    client = TestClient(app)
    admin_headers = {"Authorization": f"Bearer {create_access_token({'sub': admin.username})}"}
    kid_headers = {"Authorization": f"Bearer {create_access_token({'sub': kid.username})}"}

    yield {
        "client": client,
        "db": db,
        "admin_headers": admin_headers,
        "kid_headers": kid_headers,
        "upload_dir": upload_dir,
    }
    db.close()


def test_asset_io_config_defaults_update_reset_and_auth(io_env):
    client = io_env["client"]
    ah = io_env["admin_headers"]
    kh = io_env["kid_headers"]

    # 未登录与普通用户必须被拒绝
    assert client.get("/api/admin/asset-io/config").status_code == 401
    assert client.get("/api/admin/asset-io/config", headers=kh).status_code == 403

    # 默认值 50 / 50 / 100
    res = client.get("/api/admin/asset-io/config", headers=ah)
    assert res.status_code == 200
    cfg = res.json()
    assert cfg["sticker_import_max_mb"] == 50
    assert cfg["sticker_export_max_mb"] == 50
    assert cfg["canvas_import_max_mb"] == 50
    assert cfg["canvas_export_max_mb"] == 50
    assert cfg["collection_import_max_mb"] == 100
    assert cfg["collection_export_max_mb"] == 100

    # 非法值拦截（导入不可为 0）
    bad = dict(cfg)
    bad["sticker_import_max_mb"] = 0
    assert client.put("/api/admin/asset-io/config", json=bad, headers=ah).status_code == 422

    # 合法更新（导出允许 0=不限制）
    upd = {
        "sticker_import_max_mb": 20,
        "sticker_export_max_mb": 0,
        "canvas_import_max_mb": 30,
        "canvas_export_max_mb": 0,
        "collection_import_max_mb": 80,
        "collection_export_max_mb": 0,
    }
    r_upd = client.put("/api/admin/asset-io/config", json=upd, headers=ah)
    assert r_upd.status_code == 200
    assert r_upd.json()["collection_export_max_mb"] == 0

    # 重置恢复默认
    r_rst = client.post("/api/admin/asset-io/config/reset", headers=ah)
    assert r_rst.status_code == 200
    assert r_rst.json()["sticker_import_max_mb"] == 50
    assert r_rst.json()["collection_export_max_mb"] == 100


def test_collection_bundle_export_modes_zip_stored_and_zero_series_blocked(io_env):
    client = io_env["client"]
    ah = io_env["admin_headers"]

    # 0 系列空合集必须被拒绝
    r_empty = client.post(
        "/api/admin/collections/export/estimate",
        json={"collection_ids": [8003], "include_stickers": True, "include_canvases": True},
        headers=ah,
    )
    assert r_empty.status_code == 400
    assert "0 系列" in r_empty.json()["detail"]

    # 仅选画布时，仅含贴纸的 8002 必须被拒绝
    r_mismatch = client.post(
        "/api/admin/collections/export/prepare",
        json={"collection_ids": [8002], "include_stickers": False, "include_canvases": True},
        headers=ah,
    )
    assert r_mismatch.status_code == 400

    # 品类全不选必须被拒绝
    r_none = client.post(
        "/api/admin/collections/export/estimate",
        json={"collection_ids": [8001], "include_stickers": False, "include_canvases": False},
        headers=ah,
    )
    assert r_none.status_code == 400

    # 仅贴纸 -> 产出标准贴纸 2.0 包
    r_st = client.post(
        "/api/admin/collections/export/prepare",
        json={"collection_ids": [8002], "include_stickers": True, "include_canvases": False},
        headers=ah,
    )
    assert r_st.status_code == 200
    assert r_st.json()["pack_mode"] == "stickers"
    st_dl = client.get(r_st.json()["download_url"])
    assert st_dl.status_code == 200
    assert "no-store" in st_dl.headers.get("cache-control", "")
    assert int(st_dl.headers.get("content-length", "0")) > 0
    with zipfile.ZipFile(io.BytesIO(st_dl.content)) as zf:
        info = json.loads(zf.read("pack_info.json").decode("utf-8"))
        assert info["spec_version"] == "2.0"
        assert "series_list" in info
        png_entries = [z for z in zf.infolist() if z.filename.endswith(".png")]
        assert png_entries and all(z.compress_type == zipfile.ZIP_STORED for z in png_entries)

    # 双品类 -> 产出 collection_bundle 综合包，封面只打包 1 份，图片 ZIP_STORED，JSON ZIP_DEFLATED
    r_bd = client.post(
        "/api/admin/collections/export/prepare",
        json={"collection_ids": [8001], "include_stickers": True, "include_canvases": True},
        headers=ah,
    )
    assert r_bd.status_code == 200
    bd_meta = r_bd.json()
    assert bd_meta["pack_mode"] == "collection_bundle"
    bd_dl = client.get(bd_meta["download_url"])
    assert bd_dl.status_code == 200
    with zipfile.ZipFile(io.BytesIO(bd_dl.content)) as zf:
        info = json.loads(zf.read("pack_info.json").decode("utf-8"))
        assert info["type"] == "collection_bundle"
        assert info["spec_version"] == "2.0"
        assert set(info["included_types"]) == {"stickers", "canvases"}
        cover_entries = [n for n in zf.namelist() if n.startswith("collections/")]
        assert len(cover_entries) == 1
        assert any(n.startswith("stickers/") for n in zf.namelist())
        assert any(n.startswith("canvases/") for n in zf.namelist())
        for z in zf.infolist():
            if z.filename.endswith((".png", ".webp", ".jpg")):
                assert z.compress_type == zipfile.ZIP_STORED
            elif z.filename.endswith(".json"):
                assert z.compress_type == zipfile.ZIP_DEFLATED

    # 非法票据 404
    assert client.get("/api/admin/asset-io/download/../../etc/passwd").status_code in (404, 400)
    assert client.get("/api/admin/asset-io/download/nonexistent_ticket_123456").status_code == 404


def test_bidirectional_bundle_import_and_single_tx_new_collection(io_env):
    client = io_env["client"]
    db = io_env["db"]
    ah = io_env["admin_headers"]

    # 先导出一份 8001 综合包
    r_bd = client.post(
        "/api/admin/collections/export/prepare",
        json={"collection_ids": [8001], "include_stickers": True, "include_canvases": True},
        headers=ah,
    )
    bundle_bytes = client.get(r_bd.json()["download_url"]).content

    # 修改 pack_info 中合集名为全新合集「测试新主题」，验证单事务只创建 1 次新合集且同时落库贴纸+画布
    patched = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(bundle_bytes), "r") as zin, zipfile.ZipFile(patched, "w") as zout:
        for item in zin.infolist():
            data = zin.read(item.filename)
            if item.filename == "pack_info.json":
                pi = json.loads(data.decode("utf-8"))
                pi["collections"][0]["name"] = "测试新主题"
                for x in pi["sticker_series_list"]:
                    x["collection_name"] = "测试新主题"
                for x in pi["canvas_series_list"]:
                    x["collection_name"] = "测试新主题"
                data = json.dumps(pi, ensure_ascii=False).encode("utf-8")
            elif item.filename.endswith("series.json"):
                sj = json.loads(data.decode("utf-8"))
                sj["collection_name"] = "测试新主题"
                data = json.dumps(sj, ensure_ascii=False).encode("utf-8")
            zout.writestr(item, data)
    patched_bytes = patched.getvalue()

    # 1) 主题合集页预览 + 确认导入
    r_prev = client.post(
        "/api/admin/collections/import/preview",
        files={"file": ("bundle.zip", patched_bytes, "application/zip")},
        headers=ah,
    )
    assert r_prev.status_code == 200
    prev = r_prev.json()
    assert prev["pack_type"] == "collection_bundle"
    assert prev["collections"][0]["will_create"] is True
    assert prev["collections"][0]["will_create_new"] is True
    assert len(prev["sticker_series_list"]) == 1
    assert len(prev["canvas_series_list"]) == 1

    # preview-file 路径穿越防御
    bad_pf = client.get(
        "/api/admin/collections/import/preview-file",
        params={"temp_token": prev["temp_token"], "file_path": "../../etc/passwd"},
    )
    assert bad_pf.status_code == 404

    # 正常读取原图预览
    fp = prev["canvas_series_list"][0]["canvas_sets"][0]["instances"][0]["file_path"]
    ok_pf = client.get(
        "/api/admin/collections/import/preview-file",
        params={"temp_token": prev["temp_token"], "file_path": fp},
    )
    assert ok_pf.status_code == 200

    r_cf = client.post(
        "/api/admin/collections/import/confirm",
        json={
            "temp_token": prev["temp_token"],
            "selected_sticker_series_names": ["太空恐龙"],
            "selected_canvas_series_names": ["星空画卷"],
            "selected_canvas_sets_map": {"星空画卷": ["银河夜"]},
            "conflict_resolution": "rename",
            "use_pack_collections": True,
        },
        headers=ah,
    )
    assert r_cf.status_code == 200
    assert r_cf.json()["imported_sticker_series_count"] == 1
    assert r_cf.json()["imported_canvas_series_count"] == 1
    assert r_cf.json()["created_collection_count"] == 1
    new_cols = db.query(models.AssetCollection).filter(models.AssetCollection.name == "测试新主题").all()
    assert len(new_cols) == 1

    # 2) 贴纸页兼容提取综合包 stickers/
    r_st_prev = client.post(
        "/api/stickers/admin/import/preview",
        files={"file": ("bundle.zip", bundle_bytes, "application/zip")},
        headers=ah,
    )
    assert r_st_prev.status_code == 200
    assert r_st_prev.json()["pack_type"] == "collection_bundle"
    assert len(r_st_prev.json()["series_list"]) == 1
    assert r_st_prev.json()["collections"][0]["matched_collection_name"] == "星际漫游"
    client.post("/api/stickers/admin/import/cancel", json={"temp_token": r_st_prev.json()["temp_token"]}, headers=ah)

    # 3) 画布页兼容提取综合包 canvases/
    r_cv_prev = client.post(
        "/api/canvases/admin/import/preview",
        files={"file": ("bundle.zip", bundle_bytes, "application/zip")},
        headers=ah,
    )
    assert r_cv_prev.status_code == 200
    assert r_cv_prev.json()["pack_type"] == "collection_bundle"
    assert len(r_cv_prev.json()["series_list"]) == 1
    client.post("/api/canvases/admin/import/cancel", json={"temp_token": r_cv_prev.json()["temp_token"]}, headers=ah)


def test_stream_limit_and_export_zero_unlimited_and_temp_cleanup(io_env):
    client = io_env["client"]
    db = io_env["db"]
    ah = io_env["admin_headers"]

    # 动态将贴纸导入上限设为 1MB，上传 >1MB 文件应被流式中断拦截且不留临时 .zip
    client.put(
        "/api/admin/asset-io/config",
        json={
            "sticker_import_max_mb": 1,
            "sticker_export_max_mb": 50,
            "canvas_import_max_mb": 50,
            "canvas_export_max_mb": 50,
            "collection_import_max_mb": 100,
            "collection_export_max_mb": 0,
        },
        headers=ah,
    )
    oversized = b"0" * (1024 * 1024 + 50000)
    r_over = client.post(
        "/api/stickers/admin/import/preview",
        files={"file": ("big.zip", oversized, "application/zip")},
        headers=ah,
    )
    assert r_over.status_code == 400
    assert "1 MB" in r_over.json()["detail"]
    leftover_uploads = list(sticker_ie_mod.TEMP_IMPORT_DIR.glob(".upload_*.zip"))
    assert leftover_uploads == []

    # 校验导出上限=0 时放行，且 perform_orphan_cleanup 清扫超时临时文件
    r_exp = client.post(
        "/api/admin/collections/export/prepare",
        json={"collection_ids": [8001], "include_stickers": True, "include_canvases": True},
        headers=ah,
    )
    assert r_exp.status_code == 200
    stale_file = get_exports_temp_dir() / "stale_export.zip"
    stale_file.write_bytes(b"old")
    old_ts = time.time() - 3600
    os.utime(stale_file, (old_ts, old_ts))

    res_clean = perform_orphan_cleanup(db)
    assert not stale_file.exists()
    assert any("temp/exports/stale_export.zip" in f for f in res_clean["deleted_files"])


def test_animated_preview_budget_downgrade_to_static_png(tmp_path):
    """验证动图缩略图在预算熔断时可强制降级为静态 PNG，且 JPEG draft 降采样正常。"""
    from app.services.pack_io_utils import generate_thumbnail_b64

    anim_path = tmp_path / "anim.webp"
    f1 = Image.new("RGBA", (32, 32), (255, 0, 0, 255))
    f2 = Image.new("RGBA", (32, 32), (0, 255, 0, 255))
    f1.save(anim_path, format="WEBP", save_all=True, append_images=[f2], duration=100, loop=0)

    b64_anim = generate_thumbnail_b64(anim_path, max_dim=160, preserve_jpeg=False, allow_animated_passthrough=True)
    assert b64_anim.startswith("data:image/webp;base64,")

    b64_static = generate_thumbnail_b64(anim_path, max_dim=160, preserve_jpeg=False, allow_animated_passthrough=False)
    assert b64_static.startswith("data:image/png;base64,")

    jpg_path = tmp_path / "canvas.jpg"
    Image.new("RGB", (1440, 810), (40, 120, 200)).save(jpg_path, format="JPEG", quality=85)
    b64_jpg = generate_thumbnail_b64(jpg_path, max_dim=240, preserve_jpeg=True)
    assert b64_jpg.startswith("data:image/jpeg;base64,")

