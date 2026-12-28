import io
import os
import sys
import zipfile
from pathlib import Path
from PIL import Image
import pytest
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models
from app.database import Base, get_db
from app.services.stickers import (
    apply_luma_to_alpha_glow,
    build_animated_webp,
    confirm_import_stickers,
    crop_frames_union_bbox,
    export_sticker_series_zip,
    is_animated_image,
    preview_import_zip,
    save_sticker_image_file,
)
from app.services.stickers import import_export as ie_mod
from app.services.stickers import storage as storage_mod


def _make_pixel_frames(count: int = 8, size=(60, 104)) -> list[Image.Image]:
    frames = []
    for i in range(count):
        im = Image.new("RGBA", size, (0, 0, 0, 0))
        px = im.load()
        for y in range(10, 50):
            for x in range(15 + i, 35 + i):
                px[x, y] = (30 * i % 255, 180, 240, 255)
        frames.append(im)
    return frames


def _png_bytes(im: Image.Image) -> bytes:
    buf = io.BytesIO()
    im.save(buf, format="PNG")
    return buf.getvalue()


@pytest.fixture
def sticker_env(tmp_path, monkeypatch):
    engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)

    upload_dir = tmp_path / "stickers_uploads"
    temp_dir = tmp_path / "temp_import"
    upload_dir.mkdir(parents=True, exist_ok=True)
    temp_dir.mkdir(parents=True, exist_ok=True)

    monkeypatch.setattr(storage_mod, "STICKERS_UPLOAD_DIR", upload_dir)
    monkeypatch.setattr(storage_mod, "TEMP_IMPORT_DIR", temp_dir)
    monkeypatch.setattr(ie_mod, "STICKERS_UPLOAD_DIR", upload_dir)
    monkeypatch.setattr(ie_mod, "TEMP_IMPORT_DIR", temp_dir)

    db = TestingSessionLocal()
    admin = models.User(
        id=1,
        username="admin_tester",
        hashed_password="fake",
        is_admin=True,
        is_active=True,
    )
    child = models.User(
        id=2,
        username="child_tester",
        hashed_password="fake",
        is_admin=False,
        is_active=True,
    )
    col = models.AssetCollection(id=8001, name="测试主题", sort_order=1, is_active=True)
    series = models.StickerSeries(id=101, collection_id=8001, name="仙剑测试", sort_order=1, is_active=True)
    db.add_all([admin, child, col, series])
    db.commit()

    yield {
        "db": db,
        "TestingSessionLocal": TestingSessionLocal,
        "upload_dir": upload_dir,
    }
    db.close()


def test_build_animated_webp_pixel_upscale_and_frames():
    frames = _make_pixel_frames(8, (60, 104))
    webp_bytes = build_animated_webp(frames, fps=8, pixel_upscale=True, remove_black_glow=False)
    assert is_animated_image(webp_bytes) is True

    with Image.open(io.BytesIO(webp_bytes)) as im:
        # 8 帧联合包围盒为 x=[15,42) y=[10,50) 即 27x40，5x 最近邻放大后为 135x200
        assert im.size == (135, 200)
        assert im.n_frames == 8
        # 验证近邻放大与帧间相对位移：第 0 帧靠左不透明、右侧留白；末帧左侧留白、右侧贴边
        im.seek(0)
        px0 = im.convert("RGBA").load()
        assert px0[2, 2][3] == 255
        assert px0[130, 100][3] == 0
        im.seek(7)
        px7 = im.convert("RGBA").load()
        assert px7[2, 100][3] == 0
        assert px7[132, 100][3] == 255


def test_build_animated_webp_auto_crop_false_preserves_canvas():
    frames = _make_pixel_frames(8, (60, 104))
    webp_bytes = build_animated_webp(
        frames, fps=8, pixel_upscale=True, remove_black_glow=False, auto_crop=False
    )
    with Image.open(io.BytesIO(webp_bytes)) as im:
        assert im.size == (300, 520)
        assert im.n_frames == 8


def test_build_animated_webp_glow_then_crop_preserves_dim_glow():
    # 验证黑底先转透明后再联合裁切，既彻底去黑底白边又完整保留微弱发光边缘
    frames = []
    for _ in range(2):
        im = Image.new("RGBA", (120, 120), (0, 0, 0, 255))
        px = im.load()
        for y in range(40, 80):
            for x in range(30, 70):
                px[x, y] = (255, 200, 100, 255)
        # 左侧微弱但有效的光晕像素（luma=18 > black_floor=14）
        px[25, 60] = (18, 18, 18, 255)
        frames.append(im)

    webp_bytes = build_animated_webp(
        frames, fps=8, pixel_upscale=False, remove_black_glow=True, auto_crop=True
    )
    with Image.open(io.BytesIO(webp_bytes)) as im:
        # 联合包围盒应精确贴合 x=[25,70) y=[40,80) 即 45x40（绝不丢掉微弱光晕，也不留黑边）
        assert im.size == (45, 40)
        im.seek(0)
        rgba = im.convert("RGBA")
        assert rgba.getchannel("A").getbbox() == (0, 0, 45, 40)
        assert rgba.getpixel((0, 20))[3] > 0


def test_crop_frames_union_bbox_aligns_mixed_frame_sizes():
    f1 = Image.new("RGBA", (40, 30), (0, 0, 0, 0))
    f2 = Image.new("RGBA", (60, 30), (0, 0, 0, 0))
    for y in range(5, 20):
        for x in range(10, 25):
            f1.putpixel((x, y), (255, 0, 0, 255))
    for y in range(5, 25):
        for x in range(10, 50):
            f2.putpixel((x, y), (0, 255, 0, 255))

    cropped = crop_frames_union_bbox([f1, f2])
    assert len(cropped) == 2
    assert cropped[0].size == cropped[1].size == (40, 20)
    # 两帧共享联合包围盒，产出结果整幅外框完全紧贴 alpha>0 像素
    union_alpha_boxes = [f.getchannel("A").getbbox() for f in cropped]
    x0 = min(b[0] for b in union_alpha_boxes if b)
    y0 = min(b[1] for b in union_alpha_boxes if b)
    x1 = max(b[2] for b in union_alpha_boxes if b)
    y1 = max(b[3] for b in union_alpha_boxes if b)
    assert (x0, y0, x1, y1) == (0, 0, 40, 20)


def test_apply_luma_to_alpha_glow_removes_black_bg():
    img = Image.new("RGBA", (20, 20), (0, 0, 0, 255))
    px = img.load()
    px[10, 10] = (255, 180, 40, 255)
    px[5, 5] = (80, 40, 0, 255)

    glow = apply_luma_to_alpha_glow(img, black_floor=14)
    gpx = glow.load()
    assert gpx[0, 0][3] == 0
    assert gpx[10, 10][3] == 255
    assert 0 < gpx[5, 5][3] < 255
    assert gpx[5, 5][0] > 80


def test_save_sticker_image_file_preserves_animated_frames(sticker_env):
    webp_bytes = build_animated_webp(_make_pixel_frames(8), fps=8, pixel_upscale=True)
    # 即使误传 remove_background=True，也必须保留全部 8 帧而不被覆盖破坏
    url = save_sticker_image_file(101, "zhao_linger.webp", webp_bytes, remove_background=True)
    assert url == "/static/uploads/stickers/series_101/zhao_linger.webp"

    saved_path = sticker_env["upload_dir"] / "series_101" / "zhao_linger.webp"
    assert saved_path.is_file()
    with Image.open(saved_path) as im:
        assert im.n_frames == 8


def test_zip_export_preview_and_import_preserves_animation(sticker_env):
    db = sticker_env["db"]
    webp_bytes = build_animated_webp(_make_pixel_frames(8), fps=10, pixel_upscale=True)
    url = save_sticker_image_file(101, "ling_er.webp", webp_bytes, remove_background=False)
    st = models.StickerConfig(
        series_id=101,
        name="赵灵儿正",
        image_url=url,
        sort_order=1,
        exchange_price=20,
        is_active=True,
    )
    db.add(st)
    db.commit()

    zip_stream = export_sticker_series_zip(db, [101])
    zip_bytes = zip_stream.getvalue()

    preview = preview_import_zip(zip_bytes, db)
    assert len(preview["series_list"]) == 1
    assert preview["series_list"][0]["stickers"][0]["image_b64"].startswith("data:image/webp;base64,")

    result = confirm_import_stickers(
        temp_token=preview["temp_token"],
        selected_series_names=["仙剑测试"],
        conflict_resolution="rename",
        db=db,
    )
    assert result["imported_count"] == 1

    new_series = db.query(models.StickerSeries).filter(models.StickerSeries.name == "仙剑测试_1").first()
    assert new_series is not None
    imported_st = db.query(models.StickerConfig).filter(models.StickerConfig.series_id == new_series.id).first()
    assert imported_st is not None
    assert imported_st.image_url.endswith(".webp")

    imported_file = sticker_env["upload_dir"] / f"series_{new_series.id}" / os.path.basename(imported_st.image_url)
    with Image.open(imported_file) as im:
        assert im.n_frames == 8


def test_upload_animated_endpoint_success_and_validation(sticker_env):
    pytest.importorskip("jose")
    from fastapi import FastAPI
    from fastapi.testclient import TestClient
    from app.auth import create_access_token
    from app.routers import admin_stickers, admin_stickers_io

    TestingSessionLocal = sticker_env["TestingSessionLocal"]
    app = FastAPI()
    app.include_router(admin_stickers.router)
    app.include_router(admin_stickers_io.router)

    def override_get_db():
        s = TestingSessionLocal()
        try:
            yield s
        finally:
            s.close()

    app.dependency_overrides[get_db] = override_get_db
    client = TestClient(app)
    admin_token = create_access_token({"sub": "admin_tester"})
    child_token = create_access_token({"sub": "child_tester"})

    frames = _make_pixel_frames(4, (60, 104))
    multipart_files = [("files", (f"f_{i}.png", _png_bytes(f), "image/png")) for i, f in enumerate(frames)]

    # 1. 非管理员鉴权拦截
    res_forbidden = client.post(
        "/api/stickers/admin/upload-animated",
        headers={"Authorization": f"Bearer {child_token}"},
        files=multipart_files,
        data={"series_id": "101", "name": "灵儿测试", "fps": "8", "exchange_price": "20"},
    )
    assert res_forbidden.status_code == 403

    # 2. 超 6 字名称校验拦截
    res_too_long = client.post(
        "/api/stickers/admin/upload-animated",
        headers={"Authorization": f"Bearer {admin_token}"},
        files=multipart_files,
        data={"series_id": "101", "name": "这是一个七个字名称", "fps": "8", "exchange_price": "20"},
    )
    assert res_too_long.status_code == 400

    # 3. 管理员正常多帧合成入库与商城同步
    res_ok = client.post(
        "/api/stickers/admin/upload-animated",
        headers={"Authorization": f"Bearer {admin_token}"},
        files=multipart_files,
        data={
            "series_id": "101",
            "name": "赵灵儿正",
            "fps": "8",
            "pixel_upscale": "true",
            "remove_black_glow": "false",
            "exchange_price": "20",
            "sort_order": "1",
        },
    )
    assert res_ok.status_code == 200, res_ok.text
    payload = res_ok.json()
    assert payload["name"] == "赵灵儿正"
    assert payload["image_url"].endswith(".webp")

    saved_file = sticker_env["upload_dir"] / "series_101" / os.path.basename(payload["image_url"])
    with Image.open(saved_file) as im:
        # 4 帧联合包围盒为 23x40，5x 最近邻放大后为 115x200
        assert im.size == (115, 200)
        assert im.n_frames == 4

    db = sticker_env["db"]
    shop_item = db.query(models.ShopItem).filter(
        models.ShopItem.item_type == "STICKER",
        models.ShopItem.target_id == payload["id"],
    ).first()
    assert shop_item is not None
    assert shop_item.original_price == 20


def test_confirm_import_static_webp_passthrough_bytes(sticker_env):
    """静态预编码 WebP（如 quality=90 高清物品）导入时必须原字节透传，严禁被 Pillow 二次降质重压。"""
    import json

    db = sticker_env["db"]
    im = Image.new("RGBA", (120, 120), (0, 0, 0, 0))
    px = im.load()
    for y in range(10, 110):
        for x in range(10, 110):
            px[x, y] = ((x * 2) % 255, (y * 2) % 255, (x + y) % 255, 255)
    src_buf = io.BytesIO()
    im.save(src_buf, format="WEBP", lossless=False, method=3, quality=92)
    src_webp = src_buf.getvalue()

    zip_buf = io.BytesIO()
    with zipfile.ZipFile(zip_buf, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("pack_info.json", json.dumps({
            "spec_version": "1.0",
            "app": "DinoRoar",
            "series_count": 1,
            "series_list": [{"series_name": "静态透传测试", "dir_name": "series_9001_静态透传测试", "sort_order": 1}],
        }, ensure_ascii=False))
        zf.writestr("series_9001_静态透传测试/series.json", json.dumps({
            "series_name": "静态透传测试",
            "sort_order": 1,
            "stickers": [{"name": "高清剑", "image_file": "sword.webp", "sort_order": 1, "exchange_price": 8}],
        }, ensure_ascii=False))
        zf.writestr("series_9001_静态透传测试/sword.webp", src_webp)

    preview = preview_import_zip(zip_buf.getvalue(), db)
    confirm_import_stickers(
        temp_token=preview["temp_token"],
        selected_series_names=["静态透传测试"],
        conflict_resolution="rename",
        db=db,
        target_collection_id=8001,
    )
    new_s = db.query(models.StickerSeries).filter(models.StickerSeries.name == "静态透传测试").first()
    st = db.query(models.StickerConfig).filter(models.StickerConfig.series_id == new_s.id).first()
    saved_path = sticker_env["upload_dir"] / f"series_{new_s.id}" / os.path.basename(st.image_url)
    assert saved_path.read_bytes() == src_webp

