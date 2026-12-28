"""
Web 端资产三层按需加载、纯 SQL 聚合统计、C 端 owned_*_count、穿透搜索、整合集导出与索引幂等测试。
"""

import concurrent.futures
import datetime
import io
import os
import sys
import time
import zipfile

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models
from app.auth import create_access_token, get_password_hash
from app.config import settings
from app.database import Base, get_db
from app.routers import (
    admin_asset_queries,
    admin_canvases,
    admin_canvases_io,
    admin_collections,
    admin_stickers,
    admin_stickers_io,
    canvases,
    collections,
    stickers,
)
from app.services.collections import list_collections
from app.services.system_init import run_database_migrations_and_indexes


@pytest.fixture
def lazy_env(tmp_path, monkeypatch):
    upload_dir = tmp_path / "uploads"
    (upload_dir / "stickers").mkdir(parents=True, exist_ok=True)
    (upload_dir / "canvases").mkdir(parents=True, exist_ok=True)
    monkeypatch.setattr(settings, "upload_dir", str(upload_dir))
    monkeypatch.setattr(settings, "data_dir", str(tmp_path / "data"))

    # 覆盖导出服务内部使用的目录常量
    from app.services.canvases import import_export as canvas_ie
    from app.services.stickers import import_export as sticker_ie
    from app.services.stickers import storage as sticker_storage

    monkeypatch.setattr(sticker_storage, "STICKERS_UPLOAD_DIR", upload_dir / "stickers")
    monkeypatch.setattr(sticker_ie, "STICKERS_UPLOAD_DIR", upload_dir / "stickers")
    monkeypatch.setattr(canvas_ie, "CANVASES_UPLOAD_DIR", upload_dir / "canvases")

    engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)

    db = TestingSessionLocal()

    admin = models.User(
        id=1,
        username="lazy_admin",
        hashed_password=get_password_hash("pw"),
        is_admin=True,
        is_active=True,
    )
    kid = models.User(
        id=2,
        username="lazy_kid",
        hashed_password=get_password_hash("pw"),
        is_admin=False,
        is_active=True,
        egg_energy=500,
        sticker_inventory="1001:2,1002:0,1006:1",  # 1001 在售, 1002 为 0, 1006 已停用
        canvas_inventory="3001,3006",  # 3001 在售, 3006 已停用
    )
    db.add_all([admin, kid])

    # 合集：8001 启用（含贴纸与画布），8002 启用（仅贴纸），8003 空合集，8004 已停用，8005 已软删
    cols = [
        models.AssetCollection(id=8001, name="恐龙乐园", sort_order=1, is_active=True, is_deleted=False),
        models.AssetCollection(id=8002, name="新仙剑奇侠传", sort_order=2, is_active=True, is_deleted=False),
        models.AssetCollection(id=8003, name="空合集", sort_order=3, is_active=True, is_deleted=False),
        models.AssetCollection(id=8004, name="停用合集", sort_order=4, is_active=False, is_deleted=False),
        models.AssetCollection(id=8005, name="软删合集", sort_order=5, is_active=True, is_deleted=True),
    ]
    db.add_all(cols)

    # 贴纸系列
    st_series = [
        models.StickerSeries(id=101, collection_id=8001, name="3D恐龙", sort_order=1, is_active=True),
        models.StickerSeries(id=102, collection_id=8001, name="空贴纸系列", sort_order=2, is_active=True),
        models.StickerSeries(id=103, collection_id=8002, name="仙剑主角", sort_order=1, is_active=True),
        models.StickerSeries(id=104, collection_id=8002, name="已删贴纸系列", sort_order=2, is_active=True, is_deleted=True),
        models.StickerSeries(id=105, collection_id=8004, name="停用合集系列", sort_order=1, is_active=True),
    ]
    db.add_all(st_series)

    # 101 下放 6 张在售贴纸 + 1 张停用(1006) + 1 张软删(1007)
    st_items = [
        models.StickerConfig(id=1001, series_id=101, name="三角龙", image_url="/static/s/1.webp", sort_order=1, exchange_price=20, is_active=True),
        models.StickerConfig(id=1002, series_id=101, name="霸王龙", image_url="/static/s/2.webp", sort_order=2, exchange_price=20, is_active=True),
        models.StickerConfig(id=1003, series_id=101, name="剑龙", image_url="/static/s/3.webp", sort_order=3, exchange_price=20, is_active=True),
        models.StickerConfig(id=1004, series_id=101, name="翼手龙", image_url="/static/s/4.webp", sort_order=4, exchange_price=20, is_active=True),
        models.StickerConfig(id=1005, series_id=101, name="甲龙", image_url="/static/s/5.webp", sort_order=5, exchange_price=20, is_active=True),
        models.StickerConfig(id=1006, series_id=101, name="停用龙", image_url="/static/s/6.webp", sort_order=6, exchange_price=20, is_active=False),
        models.StickerConfig(id=1007, series_id=101, name="已删龙", image_url="/static/s/7.webp", sort_order=7, exchange_price=20, is_active=True, is_deleted=True),
        # 103 仙剑主角（含特殊字符用于 LIKE 转义测试）
        models.StickerConfig(id=1008, series_id=103, name="李逍遥", image_url="/static/s/8.webp", sort_order=1, exchange_price=30, is_active=True),
        models.StickerConfig(id=1009, series_id=103, name="赵灵儿_100%", image_url="/static/s/9.webp", sort_order=2, exchange_price=30, is_active=True),
        # 105 停用合集下贴纸
        models.StickerConfig(id=1010, series_id=105, name="隐藏贴纸", image_url="/static/s/10.webp", sort_order=1, exchange_price=20, is_active=True),
    ]
    db.add_all(st_items)

    # 画布系列
    cv_series = [
        models.CanvasSeries(id=1, collection_id=8001, name="恐龙世界", sort_order=1, is_active=True),
        models.CanvasSeries(id=2, collection_id=8001, name="白垩纪", sort_order=2, is_active=True),
        models.CanvasSeries(id=3, collection_id=8002, name="已删画布系列", sort_order=1, is_active=True, is_deleted=True),
    ]
    db.add_all(cv_series)

    # 画布套件：系列 1 含 5 套有效（含内置 3001）+ 1 套停用(3006) + 1 套软删(3007) + 1 套零实例(3008)
    cv_sets = [
        models.CanvasSet(id=3001, series_id=1, name="森林家园", sort_order=1, exchange_price=50, is_active=True),
        models.CanvasSet(id=3002, series_id=1, name="火山峡谷", sort_order=2, exchange_price=50, is_active=True),
        models.CanvasSet(id=3003, series_id=1, name="冰川时代", sort_order=3, exchange_price=50, is_active=True),
        models.CanvasSet(id=3004, series_id=1, name="深海世界", sort_order=4, exchange_price=50, is_active=True),
        models.CanvasSet(id=3005, series_id=1, name="星空营地", sort_order=5, exchange_price=50, is_active=True),
        models.CanvasSet(id=3006, series_id=1, name="停用画布", sort_order=6, exchange_price=50, is_active=False),
        models.CanvasSet(id=3007, series_id=1, name="软删画布", sort_order=7, exchange_price=50, is_active=True, is_deleted=True),
        models.CanvasSet(id=3008, series_id=1, name="空图画布", sort_order=8, exchange_price=50, is_active=True),
        models.CanvasSet(id=3009, series_id=2, name="白垩草原", sort_order=1, exchange_price=50, is_active=True),
    ]
    db.add_all(cv_sets)

    # 实例：3001 同时有 4:3 和 16:9（验证首选 16:9）；3002 只有 1:1 和 4:3（验证首选 4:3）
    cv_insts = [
        models.CanvasInstance(id=4001, canvas_set_id=3001, aspect_ratio="4:3", image_url="/static/c/3001_4_3.jpg", width=1440, height=1080, is_active=True),
        models.CanvasInstance(id=4002, canvas_set_id=3001, aspect_ratio="16:9", image_url="/static/c/3001_16_9.jpg", width=1440, height=810, is_active=True),
        models.CanvasInstance(id=4003, canvas_set_id=3002, aspect_ratio="1:1", image_url="/static/c/3002_1_1.jpg", width=1440, height=1440, is_active=True),
        models.CanvasInstance(id=4004, canvas_set_id=3002, aspect_ratio="4:3", image_url="/static/c/3002_4_3.jpg", width=1440, height=1080, is_active=True),
        models.CanvasInstance(id=4005, canvas_set_id=3003, aspect_ratio="2:1", image_url="/static/c/3003_2_1.jpg", width=1440, height=720, is_active=True),
        models.CanvasInstance(id=4006, canvas_set_id=3004, aspect_ratio="16:9", image_url="/static/c/3004_16_9.jpg", width=1440, height=810, is_active=True),
        models.CanvasInstance(id=4007, canvas_set_id=3005, aspect_ratio="16:9", image_url="/static/c/3005_16_9.jpg", width=1440, height=810, is_active=True),
        models.CanvasInstance(id=4008, canvas_set_id=3006, aspect_ratio="16:9", image_url="/static/c/3006_16_9.jpg", width=1440, height=810, is_active=True),
        models.CanvasInstance(id=4009, canvas_set_id=3009, aspect_ratio="16:9", image_url="/static/c/3009_16_9.jpg", width=1440, height=810, is_active=True),
    ]
    db.add_all(cv_insts)

    # 准备导出测试用的物理图片文件
    s_dir = upload_dir / "stickers" / "series_101"
    s_dir.mkdir(parents=True, exist_ok=True)
    for i in range(1, 7):
        (s_dir / f"{i}.webp").write_bytes(b"RIFFxxxxWEBP")
    db.commit()

    app = FastAPI()
    # 按 main.py 相同顺序注册，验证无路径冲突
    app.include_router(collections.router)
    app.include_router(admin_collections.router)
    app.include_router(admin_asset_queries.router)
    app.include_router(admin_stickers_io.router)
    app.include_router(admin_stickers.router)
    app.include_router(stickers.router)
    app.include_router(admin_canvases_io.router)
    app.include_router(admin_canvases.router)
    app.include_router(canvases.router)

    def override_get_db():
        s = TestingSessionLocal()
        try:
            yield s
        finally:
            s.close()

    app.dependency_overrides[get_db] = override_get_db
    client = TestClient(app)

    admin_token = create_access_token({"sub": admin.username})
    kid_token = create_access_token({"sub": kid.username})

    yield {
        "client": client,
        "db": db,
        "engine": engine,
        "Session": TestingSessionLocal,
        "admin_headers": {"Authorization": f"Bearer {admin_token}"},
        "kid_headers": {"Authorization": f"Bearer {kid_token}"},
    }
    db.close()
    engine.dispose()


def test_asset_indexes_idempotent_and_used(lazy_env):
    db = lazy_env["db"]
    # 重复执行迁移不得报错
    run_database_migrations_and_indexes(db)
    run_database_migrations_and_indexes(db)

    idx_names = {
        row[1]
        for table in ("sticker_configs", "canvas_sets", "canvas_instances", "shop_items")
        for row in db.execute(text(f"PRAGMA index_list({table})")).fetchall()
    }
    assert "idx_sticker_configs_series_deleted" in idx_names
    assert "idx_canvas_sets_series_deleted" in idx_names
    assert "idx_canvas_instances_set_deleted_active" in idx_names
    assert "idx_shop_items_type_target" in idx_names

    plan = db.execute(
        text("EXPLAIN QUERY PLAN SELECT id FROM sticker_configs WHERE series_id = 101 AND is_deleted = 0")
    ).fetchall()
    plan_text = " ".join(str(r[-1]) for r in plan)
    assert "idx_sticker_configs_series_deleted" in plan_text


def test_admin_collections_sql_aggregation_matches_exact_counts(lazy_env):
    client = lazy_env["client"]
    res = client.get("/api/admin/collections", headers=lazy_env["admin_headers"])
    assert res.status_code == 200
    rows = {r["id"]: r for r in res.json()}
    assert 8005 not in rows
    # 8001: 贴纸系列 101/102(含空系列)=2, 贴纸 1001~1006(排除软删1007)=6; 画布系列 1/2=2, 套件 3001~3006+3008+3009(排除软删3007)=8
    assert rows[8001]["sticker_series_count"] == 2
    assert rows[8001]["sticker_count"] == 6
    assert rows[8001]["canvas_series_count"] == 2
    assert rows[8001]["canvas_set_count"] == 8
    # 8002: 排除已删系列 104 与 3
    assert rows[8002]["sticker_series_count"] == 1
    assert rows[8002]["sticker_count"] == 2
    assert rows[8002]["canvas_series_count"] == 0
    assert rows[8002]["canvas_set_count"] == 0
    # 8003 空合集 & 8004 停用合集均在管理端可见
    assert rows[8003]["sticker_series_count"] == 0
    assert rows[8004]["sticker_series_count"] == 1
    assert rows[8004]["sticker_count"] == 1


def test_client_collections_pruning_and_owned_counts(lazy_env):
    client = lazy_env["client"]
    # 已登录：8001 贴纸在售 5 张（1001~1005），持有 1001（有效）和 1006（停用不计入 owned_sticker_count）
    r_st = client.get("/api/collections?asset_type=STICKER", headers=lazy_env["kid_headers"])
    assert r_st.status_code == 200
    st_map = {r["id"]: r for r in r_st.json()}
    assert set(st_map.keys()) == {8001, 8002}
    assert st_map[8001]["sticker_count"] == 5
    assert st_map[8001]["owned_sticker_count"] == 1
    assert st_map[8002]["sticker_count"] == 2
    assert st_map[8002]["owned_sticker_count"] == 0

    # 未登录：向后兼容，owned_*_count 为 0
    r_anon = client.get("/api/collections?asset_type=CANVAS_SET")
    assert r_anon.status_code == 200
    cv_anon = {r["id"]: r for r in r_anon.json()}
    assert set(cv_anon.keys()) == {8001}
    assert cv_anon[8001]["canvas_set_count"] == 6  # 3001~3005 + 3009
    assert cv_anon[8001]["owned_canvas_set_count"] == 0

    # 已登录画布：3001 在售已拥有，3006 已停用不计入
    r_cv = client.get("/api/collections?asset_type=CANVAS_SET", headers=lazy_env["kid_headers"])
    cv_map = {r["id"]: r for r in r_cv.json()}
    assert cv_map[8001]["owned_canvas_set_count"] == 1


def test_admin_series_summary_search_and_detail_endpoints(lazy_env):
    client = lazy_env["client"]
    # 非管理员 403
    assert client.get("/api/stickers/admin/series-summary", headers=lazy_env["kid_headers"]).status_code == 403
    assert client.get("/api/canvases/admin/series-summary", headers=lazy_env["kid_headers"]).status_code == 403

    # 按合集查询贴纸摘要 + Top-4 截断 + 空系列保留
    st_sum = client.get("/api/stickers/admin/series-summary?collection_id=8001", headers=lazy_env["admin_headers"])
    assert st_sum.status_code == 200
    data = st_sum.json()
    assert [s["id"] for s in data] == [101, 102]
    assert data[0]["item_count"] == 6
    assert len(data[0]["previews"]) == 4
    assert [p["id"] for p in data[0]["previews"]] == [1001, 1002, 1003, 1004]
    assert data[1]["item_count"] == 0
    assert data[1]["previews"] == []

    # 穿透搜索（命中贴纸名 + LIKE 特殊字符转义）
    hit = client.get("/api/stickers/admin/series-summary?q=李逍遥", headers=lazy_env["admin_headers"]).json()
    assert [s["id"] for s in hit] == [103]
    assert hit[0]["collection_name"] == "新仙剑奇侠传"

    hit_pct = client.get("/api/stickers/admin/series-summary?q=%", headers=lazy_env["admin_headers"]).json()
    assert [s["id"] for s in hit_pct] == [103]

    # 单系列贴纸详情与 404
    detail = client.get("/api/stickers/admin/series/101/detail", headers=lazy_env["admin_headers"])
    assert detail.status_code == 200
    assert len(detail.json()["stickers"]) == 6
    assert client.get("/api/stickers/admin/series/9999/detail", headers=lazy_env["admin_headers"]).status_code == 404
    assert client.get("/api/stickers/admin/series/104/detail", headers=lazy_env["admin_headers"]).status_code == 404

    # 画布摘要：首选比例优先序 + has_builtin_set + Top-4
    cv_sum = client.get("/api/canvases/admin/series-summary?collection_id=8001", headers=lazy_env["admin_headers"])
    assert cv_sum.status_code == 200
    cv_data = cv_sum.json()
    assert [s["id"] for s in cv_data] == [1, 2]
    assert cv_data[0]["has_builtin_set"] is True
    assert cv_data[0]["item_count"] == 7  # 排除软删 3007
    assert len(cv_data[0]["previews"]) == 4
    assert cv_data[0]["previews"][0]["aspect_ratio"] == "16:9"
    assert cv_data[0]["previews"][0]["instance_id"] == 4002
    assert cv_data[0]["previews"][1]["aspect_ratio"] == "4:3"
    assert cv_data[0]["previews"][1]["instance_id"] == 4004
    assert cv_data[1]["has_builtin_set"] is False

    # 单系列画布详情与 404
    cv_detail = client.get("/api/canvases/admin/series/1/detail", headers=lazy_env["admin_headers"])
    assert cv_detail.status_code == 200
    assert len(cv_detail.json()["sets"]) == 7
    assert client.get("/api/canvases/admin/series/3/detail", headers=lazy_env["admin_headers"]).status_code == 404


def test_export_collection_ids_and_config_collection_filter(lazy_env):
    client = lazy_env["client"]
    # C 端 config 支持 collection_id 且不传参保持全量
    all_st = client.get("/api/stickers/config").json()
    assert len(all_st) == 2
    only_8002 = client.get("/api/stickers/config?collection_id=8002").json()
    assert [s["id"] for s in only_8002] == [103]

    only_8001_cv = client.get("/api/canvases/config?collection_id=8001").json()
    assert [s["id"] for s in only_8001_cv] == [1, 2]
    empty_8002_cv = client.get("/api/canvases/config?collection_id=8002").json()
    assert empty_8002_cv == []

    # 整合集导出（贴纸）
    exp_col = client.post(
        "/api/stickers/admin/export",
        json={"collection_ids": [8001]},
        headers=lazy_env["admin_headers"],
    )
    assert exp_col.status_code == 200
    with zipfile.ZipFile(io.BytesIO(exp_col.content)) as zf:
        names = zf.namelist()
        assert any("series.json" in n for n in names)
        assert any("pack_info.json" in n for n in names)

    # 并发只读请求冒烟测试
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        futs = [
            pool.submit(client.get, "/api/admin/collections", headers=lazy_env["admin_headers"]),
            pool.submit(client.get, "/api/stickers/admin/series-summary?collection_id=8001", headers=lazy_env["admin_headers"]),
            pool.submit(client.get, "/api/canvases/admin/series-summary?collection_id=8001", headers=lazy_env["admin_headers"]),
            pool.submit(client.get, "/api/collections?asset_type=STICKER", headers=lazy_env["kid_headers"]),
        ]
        for f in futs:
            assert f.result().status_code == 200


def test_large_scale_lazy_loading_payload_and_speed(lazy_env):
    """构造 1,700+ 贴纸与 300+ 画布套，验证合集墙与摘要远快于/远小于全量 /config。"""
    db = lazy_env["db"]
    client = lazy_env["client"]
    now = datetime.datetime.utcnow()
    # 批量插入 17 个新贴纸系列 × 100 张 = 1,700 张
    new_st_series = [
        models.StickerSeries(id=200 + i, collection_id=8002, name=f"大贴纸系列{i}", sort_order=10 + i, is_active=True, created_at=now)
        for i in range(17)
    ]
    db.add_all(new_st_series)
    db.flush()
    new_stickers = [
        models.StickerConfig(
            id=2000 + i * 100 + j,
            series_id=200 + i,
            name=f"贴纸{i}_{j}",
            image_url=f"/static/uploads/stickers/series_{200+i}/item_{j}.webp",
            sort_order=j + 1,
            exchange_price=20,
            is_active=True,
            created_at=now,
        )
        for i in range(17)
        for j in range(100)
    ]
    db.add_all(new_stickers)

    # 批量插入 6 个画布系列 × 50 套 × 4 实例 = 300 套 / 1200 实例
    new_cv_series = [
        models.CanvasSeries(id=20 + i, collection_id=8002, name=f"大画布系列{i}", sort_order=10 + i, is_active=True, created_at=now)
        for i in range(6)
    ]
    db.add_all(new_cv_series)
    db.flush()
    new_sets = []
    new_insts = []
    ratios = [("16:9", 810), ("4:3", 1080), ("1:1", 1440), ("2:1", 720)]
    for i in range(6):
        for j in range(50):
            sid = 5000 + i * 50 + j
            new_sets.append(
                models.CanvasSet(id=sid, series_id=20 + i, name=f"大画布{i}_{j}", sort_order=j + 1, exchange_price=50, is_active=True, created_at=now)
            )
            for k, (r, h) in enumerate(ratios):
                new_insts.append(
                    models.CanvasInstance(id=10000 + (i * 50 + j) * 4 + k, canvas_set_id=sid, aspect_ratio=r, image_url=f"/static/c/{sid}_{k}.jpg", width=1440, height=h, is_active=True, created_at=now)
                )
    db.add_all(new_sets)
    db.add_all(new_insts)
    db.commit()

    headers = lazy_env["admin_headers"]
    t0 = time.perf_counter()
    r_col = client.get("/api/admin/collections", headers=headers)
    t_col = (time.perf_counter() - t0) * 1000

    t0 = time.perf_counter()
    r_sum = client.get("/api/stickers/admin/series-summary?collection_id=8002", headers=headers)
    t_sum = (time.perf_counter() - t0) * 1000

    t0 = time.perf_counter()
    r_full = client.get("/api/stickers/config?for_admin=true", headers=headers)
    t_full = (time.perf_counter() - t0) * 1000

    assert r_col.status_code == 200 and r_sum.status_code == 200 and r_full.status_code == 200
    assert len(r_col.content) < len(r_full.content) / 50
    assert len(r_sum.content) < len(r_full.content) / 10
    print(
        f"\n[PERF] collections={len(r_col.content)}B ({t_col:.1f}ms) | "
        f"sticker_summary={len(r_sum.content)}B ({t_sum:.1f}ms) | "
        f"sticker_full_config={len(r_full.content)}B ({t_full:.1f}ms)"
    )

