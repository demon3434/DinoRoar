"""主题合集全栈后端逻辑、冷启动幂等迁移、三层启用态、策略 B、合集促销、ZIP 2.0/1.0 与清理保护集成测试。"""

import datetime
import io
import json
import os
import sys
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
    admin_canvases,
    admin_canvases_io,
    admin_collections,
    admin_stickers,
    admin_stickers_io,
    canvases,
    collections,
    shop,
    stickers,
)
from app.services.canvases import import_export as canvas_ie_mod
from app.services.cleanup import perform_orphan_cleanup
from app.services.collections import ensure_collections_migrated
from app.services.shop.items import sync_asset_shop_item
from app.services.shop.migration import migrate_shop_items
from app.services.stickers import import_export as sticker_ie_mod
from app.services.stickers import storage as sticker_storage_mod
from app.services.system_init import seed_energy_and_checkin_defaults


def _make_png_bytes(color=(120, 80, 220, 255), size=(640, 480)) -> bytes:
    im = Image.new("RGBA", size, color)
    buf = io.BytesIO()
    im.save(buf, format="PNG")
    return buf.getvalue()


@pytest.fixture
def collections_env(tmp_path, monkeypatch):
    """构建完整隔离测试环境（FastAPI TestClient + 独立临时磁盘 + SQLite 内存库）。"""
    data_dir = tmp_path / "data"
    upload_dir = tmp_path / "uploads"
    data_dir.mkdir(parents=True, exist_ok=True)
    upload_dir.mkdir(parents=True, exist_ok=True)

    sticker_dir = upload_dir / "stickers"
    sticker_tmp = upload_dir / "temp" / "stickers"
    canvas_dir = upload_dir / "canvases"
    canvas_tmp = upload_dir / "temp" / "canvases"
    for d in (sticker_dir, sticker_tmp, canvas_dir, canvas_tmp):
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

    admin = models.User(
        id=1,
        username="col_admin",
        nickname="管理员",
        hashed_password=get_password_hash("admin123"),
        is_admin=True,
        is_active=True,
        egg_energy=5000,
    )
    kid = models.User(
        id=2,
        username="col_kid",
        nickname="小恐龙",
        hashed_password=get_password_hash("kid123"),
        is_admin=False,
        is_active=True,
        egg_energy=1000,
        sticker_inventory="",
        canvas_inventory="",
    )
    db.add_all([admin, kid])
    db.commit()

    app = FastAPI()
    for r in (
        collections.router,
        admin_collections.router,
        stickers.router,
        admin_stickers.router,
        admin_stickers_io.router,
        canvases.router,
        admin_canvases.router,
        admin_canvases_io.router,
        shop.router,
    ):
        app.include_router(r)

    def override_get_db():
        s = TestingSessionLocal()
        try:
            yield s
        finally:
            s.close()

    app.dependency_overrides[get_db] = override_get_db
    client = TestClient(app)

    admin_headers = {"Authorization": f"Bearer {create_access_token({'sub': 'col_admin'})}"}
    kid_headers = {"Authorization": f"Bearer {create_access_token({'sub': 'col_kid'})}"}

    yield {
        "db": db,
        "client": client,
        "upload_dir": upload_dir,
        "admin_headers": admin_headers,
        "kid_headers": kid_headers,
    }
    db.close()


def test_legacy_migration_idempotent_and_mapping(collections_env):
    """验证 8001~8004 播种、186 存量系列规则映射、重跑幂等不覆盖人工编辑。"""
    db = collections_env["db"]

    # 模拟 186 实库迁移前无 collection_id 的存量贴纸与画布系列
    s_dino = models.StickerSeries(id=1, name="3D恐龙", sort_order=1, is_active=False)
    s_pop_fest = models.StickerSeries(id=108, name="泡泡马特-仙剑节日系列", sort_order=2, is_active=True)
    s_pop_music = models.StickerSeries(id=120, name="泡泡玛特-仙剑乐器系列", sort_order=3, is_active=True)
    s_pal1 = models.StickerSeries(id=109, name="新仙剑_角色", sort_order=4, is_active=True)
    s_pal2 = models.StickerSeries(id=113, name="仙剑2_角色", sort_order=5, is_active=True)
    s_unknown = models.StickerSeries(id=999, name="春日郊游", sort_order=6, is_active=True)

    c_dino = models.CanvasSeries(id=1, name="恐龙世界", sort_order=1, is_active=False)
    c_pal1_old = models.CanvasSeries(id=7, name="新仙剑", sort_order=2, is_active=False)
    c_pal1_new = models.CanvasSeries(id=8, name="新仙剑·景物", sort_order=3, is_active=True)
    c_pal2 = models.CanvasSeries(id=13, name="仙剑2·江湖", sort_order=4, is_active=True)
    db.add_all([s_dino, s_pop_fest, s_pop_music, s_pal1, s_pal2, s_unknown, c_dino, c_pal1_old, c_pal1_new, c_pal2])
    db.commit()

    res1 = ensure_collections_migrated(db)
    assert res1["migrated_sticker_series"] == 6
    assert res1["migrated_canvas_series"] == 4

    for row in (s_dino, s_pop_fest, s_pop_music, s_pal1, s_pal2, s_unknown, c_dino, c_pal1_old, c_pal1_new, c_pal2):
        db.refresh(row)

    assert s_dino.collection_id == 8001
    assert s_unknown.collection_id == 8001
    assert s_pal1.collection_id == 8002
    assert s_pal2.collection_id == 8003
    assert s_pop_fest.collection_id == 8004
    assert s_pop_music.collection_id == 8004

    assert c_dino.collection_id == 8001
    assert c_pal1_old.collection_id == 8002
    assert c_pal1_new.collection_id == 8002
    assert c_pal2.collection_id == 8003

    # 人工调整 8001 名称并改绑 s_unknown -> 8002 后重跑必须严格保持幂等且不覆盖
    col_8001 = db.query(models.AssetCollection).filter(models.AssetCollection.id == 8001).first()
    col_8001.name = "恐龙总动员"
    s_unknown.collection_id = 8002
    db.commit()

    res2 = ensure_collections_migrated(db)
    assert res2 == {"migrated_sticker_series": 0, "migrated_canvas_series": 0}
    db.refresh(col_8001)
    db.refresh(s_unknown)
    assert col_8001.name == "恐龙总动员"
    assert s_unknown.collection_id == 8002


def test_collection_crud_cover_filter_and_delete_guard(collections_env):
    """验证合集 CRUD、4:3 封面生成、按品类过滤隐藏 0 画布合集、非空防删及排序。"""
    db = collections_env["db"]
    client = collections_env["client"]
    admin_headers = collections_env["admin_headers"]

    ensure_collections_migrated(db)

    # 仅给 8002 添加贴纸与画布、给 8004 仅添加贴纸（0 画布）
    st_series_8002 = models.StickerSeries(id=101, collection_id=8002, name="侠客贴纸", sort_order=1, is_active=True)
    st_series_8004 = models.StickerSeries(id=102, collection_id=8004, name="盲盒节日", sort_order=1, is_active=True)
    cv_series_8002 = models.CanvasSeries(id=10, collection_id=8002, name="仙灵岛", sort_order=1, is_active=True)
    db.add_all([st_series_8002, st_series_8004, cv_series_8002])
    db.flush()

    st1 = models.StickerConfig(id=201, series_id=101, name="逍遥", image_url="/static/a.webp", exchange_price=20, is_active=True)
    st2 = models.StickerConfig(id=202, series_id=102, name="铃铛", image_url="/static/b.webp", exchange_price=30, is_active=True)
    cset = models.CanvasSet(id=3010, series_id=10, name="水月宫", exchange_price=50, is_active=True)
    db.add_all([st1, st2, cset])
    db.flush()
    db.add(models.CanvasInstance(id=4010, canvas_set_id=3010, aspect_ratio="16:9", image_url="/static/c.jpg", width=1600, height=900, is_active=True))
    db.commit()
    migrate_shop_items(db)

    # C 端按品类查询：画布商城必须自动排除只有贴纸的 8004，仅返回 8002
    r_cv = client.get("/api/collections?asset_type=CANVAS_SET")
    assert r_cv.status_code == 200
    cv_ids = [c["id"] for c in r_cv.json()]
    assert cv_ids == [8002]

    # 贴纸商城返回 8002 与 8004
    r_st = client.get("/api/collections?asset_type=STICKER")
    assert r_st.status_code == 200
    assert [c["id"] for c in r_st.json()] == [8002, 8004]

    # 新建合集（应从 8005 开始并自动裁切 4:3 800x600 WebP）
    png_wide = _make_png_bytes(size=(1200, 600))
    r_create = client.post(
        "/api/admin/collections",
        data={"name": "梦幻星河", "description": "自定义主题"},
        files={"file": ("cover.png", png_wide, "image/png")},
        headers=admin_headers,
    )
    assert r_create.status_code == 200, r_create.text
    created = r_create.json()
    assert created["id"] == 8005
    assert created["cover_image_url"].startswith("/static/uploads/collections/")
    cover_file = collections_env["upload_dir"] / "collections" / os.path.basename(created["cover_image_url"])
    with Image.open(cover_file) as im:
        assert im.size == (800, 600)

    # 非空合集 8002 拒绝删除
    r_del_nonempty = client.delete("/api/admin/collections/8002", headers=admin_headers)
    assert r_del_nonempty.status_code == 400

    # 空合集 8005 允许删除
    r_del_empty = client.delete("/api/admin/collections/8005", headers=admin_headers)
    assert r_del_empty.status_code == 200

    # 调整合集排序
    r_sort = client.post("/api/admin/collections/reorder", json={"ordered_ids": [8004, 8002, 8001, 8003]}, headers=admin_headers)
    assert r_sort.status_code == 200
    cols_after = client.get("/api/admin/collections", headers=admin_headers).json()
    assert [c["id"] for c in cols_after][:2] == [8004, 8002]


def test_three_layer_active_and_strategy_b_and_no_resurrection(collections_env):
    """验证三层有效态、策略 B 保权与合集复启不误复活原停用系列/单品。"""
    db = collections_env["db"]
    client = collections_env["client"]
    admin_headers = collections_env["admin_headers"]
    kid_headers = collections_env["kid_headers"]

    ensure_collections_migrated(db)
    ser_active = models.StickerSeries(id=101, collection_id=8002, name="常驻系列", sort_order=1, is_active=True)
    ser_off = models.StickerSeries(id=102, collection_id=8002, name="原已停用系列", sort_order=2, is_active=False)
    db.add_all([ser_active, ser_off])
    db.flush()

    st_a1 = models.StickerConfig(id=201, series_id=101, name="在售款", image_url="/static/1.webp", exchange_price=20, is_active=True)
    st_a2 = models.StickerConfig(id=202, series_id=101, name="原停用款", image_url="/static/2.webp", exchange_price=20, is_active=False)
    st_b1 = models.StickerConfig(id=203, series_id=102, name="停系款", image_url="/static/3.webp", exchange_price=20, is_active=True)
    db.add_all([st_a1, st_a2, st_b1])
    db.commit()
    migrate_shop_items(db)

    # 先让 kid 购买 st_a1
    r_buy = client.post("/api/stickers/exchange", json={"sticker_id": 201}, headers=kid_headers)
    assert r_buy.status_code == 200

    # 停用整个 8002 合集
    r_off = client.post("/api/admin/collections/8002/toggle-active", json={"is_active": False}, headers=admin_headers)
    assert r_off.status_code == 200

    # 商城不可见、统一商城与直接兑换均拒绝
    assert client.get("/api/stickers/config").json() == []
    assert client.get("/api/collections?asset_type=STICKER").json() == []
    assert client.get("/api/shop/items?item_type=STICKER").json() == []
    assert client.post("/api/stickers/exchange", json={"sticker_id": 201}, headers=kid_headers).status_code == 400

    # 策略 B：已购用户在选择器模式仍可见 8002 及已购停用款 201
    picker_series = client.get("/api/stickers/config?include_owned_inactive=true", headers=kid_headers).json()
    assert len(picker_series) == 1
    assert [s["id"] for s in picker_series[0]["stickers"]] == [201]
    picker_cols = client.get("/api/collections?asset_type=STICKER&include_owned_inactive=true", headers=kid_headers).json()
    assert [c["id"] for c in picker_cols] == [8002]

    # 重启 8002 合集：仅原本启用的 ser_active + st_a1 上架，ser_off 与 st_a2 保持停用不被误复活
    r_on = client.post("/api/admin/collections/8002/toggle-active", json={"is_active": True}, headers=admin_headers)
    assert r_on.status_code == 200

    shop_items = client.get("/api/shop/items?item_type=STICKER").json()
    assert [i["target_id"] for i in shop_items] == [201]
    db.expire_all()
    assert db.query(models.StickerSeries).filter(models.StickerSeries.id == 102).first().is_active is False
    assert db.query(models.StickerConfig).filter(models.StickerConfig.id == 202).first().is_active is False


def test_move_collection_unique_names_and_sort_compaction(collections_env):
    """验证同合集名称唯一性、跨合集同名放行、跨合集迁移末尾追加与源合集紧凑重排。"""
    db = collections_env["db"]
    client = collections_env["client"]
    admin_headers = collections_env["admin_headers"]

    ensure_collections_migrated(db)

    # 在 8002 与 8003 各自创建同名系列 "角色精选" -> 允许
    r1 = client.post("/api/stickers/admin/series", json={"collection_id": 8002, "name": "角色精选"}, headers=admin_headers)
    r2 = client.post("/api/stickers/admin/series", json={"collection_id": 8003, "name": "角色精选"}, headers=admin_headers)
    r3 = client.post("/api/stickers/admin/series", json={"collection_id": 8002, "name": "道具包"}, headers=admin_headers)
    assert r1.status_code == 200 and r2.status_code == 200 and r3.status_code == 200
    s1_id, s2_id, s3_id = r1.json()["id"], r2.json()["id"], r3.json()["id"]

    # 在 8002 下再次建 "角色精选" -> 400
    r_dup = client.post("/api/stickers/admin/series", json={"collection_id": 8002, "name": "角色精选"}, headers=admin_headers)
    assert r_dup.status_code == 400

    # 将 8003 的同名 "角色精选" 移入 8002 -> 重名拦截 400
    r_move_dup = client.post(f"/api/stickers/admin/series/{s2_id}/move-collection", json={"target_collection_id": 8002}, headers=admin_headers)
    assert r_move_dup.status_code == 400

    # 停用 8003 后将 8002 的 "道具包"（含1张贴纸）移入 8003：成功且源合集重排 + 贴纸自动下架
    st = models.StickerConfig(id=301, series_id=s3_id, name="竹笛", image_url="/static/flute.webp", exchange_price=20, is_active=True)
    db.add(st)
    db.commit()
    sync_asset_shop_item(db, "STICKER", 301, 20, 1, True)
    db.commit()

    client.post("/api/admin/collections/8003/toggle-active", json={"is_active": False}, headers=admin_headers)
    r_move_ok = client.post(
        "/api/stickers/admin/series/batch-move-collection",
        json={"series_ids": [s3_id], "target_collection_id": 8003},
        headers=admin_headers,
    )
    assert r_move_ok.status_code == 200
    db.expire_all()
    s3 = db.query(models.StickerSeries).filter(models.StickerSeries.id == s3_id).first()
    assert s3.collection_id == 8003 and s3.sort_order == 2
    s1 = db.query(models.StickerSeries).filter(models.StickerSeries.id == s1_id).first()
    assert s1.sort_order == 1
    assert db.query(models.ShopItem).filter(models.ShopItem.item_type == "STICKER", models.ShopItem.target_id == 301).first().is_active is False


def test_collection_promotions_pricing_and_banner_filtering(collections_env):
    """验证 COLLECTION 三态促销（ALL/STICKER/CANVAS_SET）计算与停用合集横幅过滤。"""
    db = collections_env["db"]
    client = collections_env["client"]
    admin_headers = collections_env["admin_headers"]

    ensure_collections_migrated(db)
    s_8002 = models.StickerSeries(id=101, collection_id=8002, name="仙剑贴纸", sort_order=1, is_active=True)
    c_8002 = models.CanvasSeries(id=10, collection_id=8002, name="仙剑画布", sort_order=1, is_active=True)
    s_8003 = models.StickerSeries(id=102, collection_id=8003, name="仙二贴纸", sort_order=1, is_active=True)
    db.add_all([s_8002, c_8002, s_8003])
    db.flush()

    st2 = models.StickerConfig(id=201, series_id=101, name="灵儿", image_url="/static/1.webp", exchange_price=35, is_active=True)
    st3 = models.StickerConfig(id=202, series_id=102, name="小虎", image_url="/static/2.webp", exchange_price=35, is_active=True)
    cset2 = models.CanvasSet(id=3010, series_id=10, name="锁妖塔", exchange_price=100, is_active=True)
    db.add_all([st2, st3, cset2])
    db.flush()
    db.add(models.CanvasInstance(id=4010, canvas_set_id=3010, aspect_ratio="16:9", image_url="/static/c.jpg", width=1600, height=900, is_active=True))
    db.commit()
    migrate_shop_items(db)

    # 创建仅针对 8002 贴纸 5 折的规则
    now = datetime.datetime.now()
    r_p1 = client.post(
        "/api/admin/promotions",
        json={
            "name": "新仙剑贴纸半价",
            "start_time": (now - datetime.timedelta(hours=1)).isoformat(),
            "end_time": (now + datetime.timedelta(days=1)).isoformat(),
            "targets": [{"target_scope": "COLLECTION", "target_type": "STICKER", "target_id": 8002, "discount_rate": 0.5}],
        },
        headers=admin_headers,
    )
    assert r_p1.status_code == 201

    st_cfg = {s["id"]: s for s in client.get("/api/stickers/config").json()}
    # 35 * 0.5 = 17.5 -> floor 17
    assert st_cfg[101]["stickers"][0]["exchange_price"] == 17
    assert st_cfg[101]["stickers"][0]["is_on_sale"] is True
    # 8003 不受影响
    assert st_cfg[102]["stickers"][0]["exchange_price"] == 35
    # 8002 画布不受 STICKER 规则影响
    cv_cfg = client.get("/api/canvases/config").json()
    assert cv_cfg[0]["sets"][0]["exchange_price"] == 100

    # has_active_promo 精准区分品类
    cols_st = {c["id"]: c for c in client.get("/api/collections?asset_type=STICKER").json()}
    cols_cv = {c["id"]: c for c in client.get("/api/collections?asset_type=CANVAS_SET").json()}
    assert cols_st[8002]["has_active_promo"] is True
    assert cols_st[8003]["has_active_promo"] is False
    assert cols_cv[8002]["has_active_promo"] is False

    # 停用 8002 后，active-summary 自动过滤该规则
    client.post("/api/admin/collections/8002/toggle-active", json={"is_active": False}, headers=admin_headers)
    summary = client.get("/api/promotions/active-summary").json()
    assert summary == []


def test_zip_v2_roundtrip_and_v1_requires_collection_and_orphan_cleanup(collections_env):
    """验证 ZIP 2.0 带合集/封面回导、ZIP 1.0 未选合集 400 拦截、以及孤儿封面清理保护。"""
    db = collections_env["db"]
    client = collections_env["client"]
    admin_headers = collections_env["admin_headers"]

    ensure_collections_migrated(db)
    col_8005 = models.AssetCollection(
        id=8005,
        name="山海经奇兽",
        description="神兽主题",
        cover_image_url="/static/uploads/collections/custom_shanhai.webp",
        sort_order=5,
        is_active=True,
    )
    db.add(col_8005)
    col_dir = collections_env["upload_dir"] / "collections"
    col_dir.mkdir(parents=True, exist_ok=True)
    (col_dir / "custom_shanhai.webp").write_bytes(_make_png_bytes())
    orphan_file = col_dir / "stale_orphan_cover.webp"
    orphan_file.write_bytes(b"stale")
    db.flush()

    ser = models.StickerSeries(id=201, collection_id=8005, name="九尾狐系列", sort_order=1, is_active=True)
    db.add(ser)
    db.flush()
    st_file_dir = collections_env["upload_dir"] / "stickers" / "series_201"
    st_file_dir.mkdir(parents=True, exist_ok=True)
    (st_file_dir / "fox.png").write_bytes(_make_png_bytes((255, 100, 100, 255), (120, 120)))
    db.add(models.StickerConfig(id=501, series_id=201, name="小白", image_url="/static/uploads/stickers/series_201/fox.png", exchange_price=20, is_active=True))
    db.commit()

    # 校验孤儿清扫保留 custom_shanhai.webp，删除 stale_orphan_cover.webp
    clean_res = perform_orphan_cleanup(db)
    assert any("stale_orphan_cover.webp" in f for f in clean_res["deleted_files"])
    assert (col_dir / "custom_shanhai.webp").exists()

    # 导出 2.0 ZIP 包
    r_exp = client.post("/api/stickers/admin/export", json={"series_ids": [201]}, headers=admin_headers)
    assert r_exp.status_code == 200
    with zipfile.ZipFile(io.BytesIO(r_exp.content), "r") as zf:
        pack_info = json.loads(zf.read("pack_info.json").decode("utf-8"))
        assert pack_info["spec_version"] == "2.0"
        assert pack_info["collections"][0]["name"] == "山海经奇兽"
        assert pack_info["collections"][0]["cover_file"] in zf.namelist()

    # 删除原合集（先删贴纸和系列），测试 2.0 预览与自动新建合集回导
    db.query(models.StickerConfig).filter(models.StickerConfig.series_id == 201).delete()
    db.query(models.StickerSeries).filter(models.StickerSeries.id == 201).delete()
    db.query(models.AssetCollection).filter(models.AssetCollection.id == 8005).delete()
    db.commit()

    r_prev2 = client.post(
        "/api/stickers/admin/import/preview",
        files={"file": ("v2.zip", r_exp.content, "application/zip")},
        headers=admin_headers,
    )
    assert r_prev2.status_code == 200
    prev2 = r_prev2.json()
    assert prev2["spec_version"] == "2.0"
    assert prev2["collections"][0]["name"] == "山海经奇兽"

    r_conf2 = client.post(
        "/api/stickers/admin/import/confirm",
        json={
            "temp_token": prev2["temp_token"],
            "selected_series_names": ["九尾狐系列"],
            "conflict_resolution": "rename",
            "use_pack_collections": True,
        },
        headers=admin_headers,
    )
    assert r_conf2.status_code == 200, r_conf2.text
    restored_col = db.query(models.AssetCollection).filter(models.AssetCollection.name == "山海经奇兽", models.AssetCollection.is_deleted == False).first()
    assert restored_col is not None
    assert restored_col.cover_image_url.startswith("/static/uploads/collections/")

    # 构造 1.0 老格式 ZIP 包（无 collection_name）
    v1_buf = io.BytesIO()
    with zipfile.ZipFile(v1_buf, "w") as zf:
        zf.writestr("pack_info.json", json.dumps({"spec_version": "1.0", "series_list": [{"dir_name": "001_老系列", "series_name": "老系列"}]}))
        zf.writestr("001_老系列/series.json", json.dumps({"series_name": "老系列", "stickers": [{"name": "贴纸A", "file_name": "a.png", "exchange_price": 20}]}))
        zf.writestr("001_老系列/a.png", _make_png_bytes((10, 200, 10, 255), (100, 100)))

    prev1 = client.post(
        "/api/stickers/admin/import/preview",
        files={"file": ("v1.zip", v1_buf.getvalue(), "application/zip")},
        headers=admin_headers,
    ).json()
    assert prev1["spec_version"] == "1.0"

    # 不指定目标合集确认 -> 拦截 400
    r_v1_fail = client.post(
        "/api/stickers/admin/import/confirm",
        json={"temp_token": prev1["temp_token"], "selected_series_names": ["老系列"], "conflict_resolution": "rename"},
        headers=admin_headers,
    )
    assert r_v1_fail.status_code == 400

    # 指定 target_collection_id=8001 -> 成功导入
    r_v1_ok = client.post(
        "/api/stickers/admin/import/confirm",
        json={"temp_token": prev1["temp_token"], "selected_series_names": ["老系列"], "conflict_resolution": "rename", "target_collection_id": 8001},
        headers=admin_headers,
    )
    assert r_v1_ok.status_code == 200
    imported_v1 = db.query(models.StickerSeries).filter(models.StickerSeries.name == "老系列").first()
    assert imported_v1 is not None and imported_v1.collection_id == 8001


def test_collection_sort_order_linkage_on_create_edit_delete(collections_env):
    """验证主题合集新建插队、编辑修改排序权重及删除空合集时其余合集排序字段联动维持连续 1..N。"""
    db = collections_env["db"]
    client = collections_env["client"]
    admin_headers = collections_env["admin_headers"]

    ensure_collections_migrated(db)

    # 新建合集并指定顺位 2（原 1..4 应联动重排为 1..5，且新建合集排第 2）
    r_ins = client.post(
        "/api/admin/collections",
        data={"name": "插队新合集", "sort_order": "2"},
        headers=admin_headers,
    )
    assert r_ins.status_code == 200, r_ins.text
    new_id = r_ins.json()["id"]

    cols = client.get("/api/admin/collections", headers=admin_headers).json()
    assert [(c["id"], c["sort_order"]) for c in cols] == [
        (8001, 1),
        (new_id, 2),
        (8002, 3),
        (8003, 4),
        (8004, 5),
    ]

    # 将 8004 (当前 5) 编辑改权重为 1 -> 顺延为 1..5 连续
    r_up = client.put(
        "/api/admin/collections/8004",
        data={"name": "泡泡马特", "sort_order": "1"},
        headers=admin_headers,
    )
    assert r_up.status_code == 200
    cols2 = client.get("/api/admin/collections", headers=admin_headers).json()
    assert [(c["id"], c["sort_order"]) for c in cols2] == [
        (8004, 1),
        (8001, 2),
        (new_id, 3),
        (8002, 4),
        (8003, 5),
    ]

    # 向后移动：将 8004 (当前 1) 改为 4 -> 其余前移补位为连续 1..5
    r_down = client.put(
        "/api/admin/collections/8004",
        data={"name": "泡泡马特", "sort_order": "4"},
        headers=admin_headers,
    )
    assert r_down.status_code == 200
    cols3 = client.get("/api/admin/collections", headers=admin_headers).json()
    assert [(c["id"], c["sort_order"]) for c in cols3] == [
        (8001, 1),
        (new_id, 2),
        (8002, 3),
        (8004, 4),
        (8003, 5),
    ]

    # 删除空合集 new_id -> 其余合集紧凑补位 1..4
    r_del = client.delete(f"/api/admin/collections/{new_id}", headers=admin_headers)
    assert r_del.status_code == 200
    cols4 = client.get("/api/admin/collections", headers=admin_headers).json()
    assert [(c["id"], c["sort_order"]) for c in cols4] == [
        (8001, 1),
        (8002, 2),
        (8004, 3),
        (8003, 4),
    ]


def test_atomic_series_edit_name_collection_and_sort_order(collections_env):
    """验证贴纸与画布单系列 PUT 接口单事务支持改名、跨合集迁移、顺位联动及三层商城联动。"""
    db = collections_env["db"]
    client = collections_env["client"]
    admin_headers = collections_env["admin_headers"]

    ensure_collections_migrated(db)

    # 停用合集 8004，测试迁入停用合集联动下架
    client.post("/api/admin/collections/8004/toggle-active", json={"is_active": False}, headers=admin_headers)

    # 给 8002 建 2 个贴纸系列 (s1, s2)，8004 建 1 个同名系列 "重复系列" 与 "原系列"
    s1 = client.post("/api/stickers/admin/series", json={"collection_id": 8002, "name": "重复系列"}, headers=admin_headers).json()
    s2 = client.post("/api/stickers/admin/series", json={"collection_id": 8002, "name": "后续系列"}, headers=admin_headers).json()
    s_target = client.post("/api/stickers/admin/series", json={"collection_id": 8004, "name": "重复系列"}, headers=admin_headers).json()
    db.add(models.StickerConfig(id=501, series_id=s1["id"], name="飞剑", image_url="/static/k.webp", exchange_price=30, is_active=True))
    db.commit()
    sync_asset_shop_item(db, "STICKER", 501, 30, 1, True)
    db.commit()

    # 若仅改合集不改名 -> 因目标 8004 已存在 "重复系列" 被 400 拒绝
    r_fail = client.put(
        f"/api/stickers/admin/series/{s1['id']}",
        json={"name": "重复系列", "collection_id": 8004, "sort_order": 1},
        headers=admin_headers,
    )
    assert r_fail.status_code == 400

    # 同弹窗一次请求同时改名为 "全新飞剑系列" + 迁入 8004 第 1 位 -> 成功，源 8002 紧凑重排、8004 顺延、商品下架
    r_ok = client.put(
        f"/api/stickers/admin/series/{s1['id']}",
        json={"name": "全新飞剑系列", "collection_id": 8004, "sort_order": 1},
        headers=admin_headers,
    )
    assert r_ok.status_code == 200, r_ok.text
    res_json = r_ok.json()
    assert res_json["collection_id"] == 8004
    assert res_json["sort_order"] == 1

    db.expire_all()
    assert db.query(models.StickerSeries).filter(models.StickerSeries.id == s_target["id"]).first().sort_order == 2
    assert db.query(models.StickerSeries).filter(models.StickerSeries.id == s2["id"]).first().sort_order == 1
    assert db.query(models.ShopItem).filter(models.ShopItem.item_type == "STICKER", models.ShopItem.target_id == 501).first().is_active is False

    # 画布系列同样支持单事务改名+迁移+顺位联动+三层商城联动
    c1 = client.post("/api/canvases/admin/series", json={"collection_id": 8002, "name": "蜀山场景"}, headers=admin_headers).json()
    c2 = client.post("/api/canvases/admin/series", json={"collection_id": 8003, "name": "杭州夜景"}, headers=admin_headers).json()
    db.add(models.CanvasSet(id=3501, series_id=c1["id"], name="蜀山云海", exchange_price=60, is_active=True))
    db.commit()
    sync_asset_shop_item(db, "CANVAS_SET", 3501, 60, 1, True)
    db.commit()

    r_cv = client.put(
        f"/api/canvases/admin/series/{c1['id']}",
        json={"name": "迁入场景", "collection_id": 8004, "sort_order": 1},
        headers=admin_headers,
    )
    assert r_cv.status_code == 200, r_cv.text
    cv_res = r_cv.json()
    assert cv_res["collection_id"] == 8004 and cv_res["name"] == "迁入场景" and cv_res["sort_order"] == 1
    db.expire_all()
    assert db.query(models.ShopItem).filter(models.ShopItem.item_type == "CANVAS_SET", models.ShopItem.target_id == 3501).first().is_active is False
    assert db.query(models.CanvasSeries).filter(models.CanvasSeries.id == c2["id"]).first().collection_id == 8003


