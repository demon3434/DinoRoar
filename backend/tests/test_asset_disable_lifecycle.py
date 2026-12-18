"""贴纸与背景画布全生命周期（停用下架、单贴纸启停、策略 B 已购保权、纯正 3001 与渲染解耦）集成测试。"""

import datetime
import os
import sys

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models, schemas
from app.auth import create_access_token, get_password_hash
from app.config import settings
from app.database import Base, get_db
from app.routers import admin_canvases, admin_dashboard, admin_stickers, admin_users, canvases, shop, stickers
from app.services.admin_dashboard_service import invalidate_dashboard_storage_cache
from app.services.log_service import sync_logs_service
from app.services.shop.migration import migrate_shop_items
from app.services.system_init import seed_default_canvases, seed_energy_and_checkin_defaults


@pytest.fixture
def lifecycle_env(tmp_path, monkeypatch):
    """构造完整测试环境：包含管理员、老/新孩子用户、3D恐龙与普通贴纸系列、3001 与普通画布及促销配置。"""
    data_dir = tmp_path / "data"
    upload_dir = tmp_path / "uploads"
    data_dir.mkdir(parents=True, exist_ok=True)
    upload_dir.mkdir(parents=True, exist_ok=True)
    monkeypatch.setattr(settings, "data_dir", str(data_dir))
    monkeypatch.setattr(settings, "upload_dir", str(upload_dir))
    invalidate_dashboard_storage_cache()

    engine = create_engine(
        "sqlite:///:memory:",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)
    db = TestingSessionLocal()
    seed_energy_and_checkin_defaults(db)

    admin = models.User(
        id=1,
        username="admin",
        nickname="爸爸",
        hashed_password=get_password_hash("admin123"),
        is_admin=True,
        is_active=True,
    )
    old_kid = models.User(
        id=2,
        username="old_kid",
        nickname="老用户",
        hashed_password=get_password_hash("kid123"),
        is_admin=False,
        is_active=True,
        egg_energy=500,
        sticker_inventory="1001:1,1002:2,1003:0,2001:1",
        canvas_inventory="3001,3002",
    )
    new_kid = models.User(
        id=3,
        username="new_kid",
        nickname="新用户",
        hashed_password=get_password_hash("kid123"),
        is_admin=False,
        is_active=True,
        egg_energy=500,
        sticker_inventory="",
        canvas_inventory="",
    )
    dino = models.DinoConfig(
        id=1,
        legacy_key="triceratops",
        name="快乐三角龙",
        mood_label="快乐",
        image_url="/static/images/dinosaurs/triceratops.png",
        is_active=True,
    )
    db.add_all([admin, old_kid, new_kid, dino])
    db.flush()

    # 贴纸：内置 3D恐龙 (1) 与 仙侠系列 (102) 与 全停用系列 (103)
    s_builtin = models.StickerSeries(id=1, name="3D恐龙", sort_order=1, is_active=True)
    s_custom = models.StickerSeries(id=102, name="仙侠世界", sort_order=2, is_active=True)
    s_disabled = models.StickerSeries(id=103, name="下架系列", sort_order=3, is_active=False)
    db.add_all([s_builtin, s_custom, s_disabled])
    db.flush()

    st_builtin = models.StickerConfig(
        id=1001, series_id=1, name="绿恐龙", image_url="/static/s/1001.png",
        sort_order=1, exchange_price=10, is_active=True,
    )
    st_owned_disable = models.StickerConfig(
        id=1002, series_id=102, name="灵儿", image_url="/static/s/1002.webp",
        sort_order=1, exchange_price=20, is_active=True,
    )
    st_depleted_disable = models.StickerConfig(
        id=1003, series_id=102, name="逍遥", image_url="/static/s/1003.webp",
        sort_order=2, exchange_price=20, is_active=True,
    )
    st_soft_deleted = models.StickerConfig(
        id=1004, series_id=102, name="绝版", image_url="/static/s/1004.png",
        sort_order=3, exchange_price=20, is_active=True, is_deleted=True,
    )
    st_in_disabled_series = models.StickerConfig(
        id=2001, series_id=103, name="旧日徽章", image_url="/static/s/2001.png",
        sort_order=1, exchange_price=30, is_active=True,
    )
    st_in_disabled_unowned = models.StickerConfig(
        id=2002, series_id=103, name="旧日未购", image_url="/static/s/2002.png",
        sort_order=2, exchange_price=30, is_active=True,
    )
    db.add_all([
        st_builtin, st_owned_disable, st_depleted_disable,
        st_soft_deleted, st_in_disabled_series, st_in_disabled_unowned,
    ])
    db.flush()

    # 画布：恐龙世界 (1, 含 3001) 与 秘境 (2, 含 3002 + 3003 空实例)
    cs_world = models.CanvasSeries(id=1, name="恐龙世界", sort_order=1, is_active=True)
    cs_realm = models.CanvasSeries(id=2, name="云海秘境", sort_order=2, is_active=True)
    db.add_all([cs_world, cs_realm])
    db.flush()

    cset_3001 = models.CanvasSet(id=3001, series_id=1, name="森林家园", sort_order=1, exchange_price=50, is_active=True)
    cset_3002 = models.CanvasSet(id=3002, series_id=2, name="蜀山云巅", sort_order=1, exchange_price=60, is_active=True)
    cset_empty = models.CanvasSet(id=3003, series_id=2, name="无图画布", sort_order=2, exchange_price=60, is_active=True)
    db.add_all([cset_3001, cset_3002, cset_empty])
    db.flush()

    inst_4001 = models.CanvasInstance(
        id=4001, canvas_set_id=3001, aspect_ratio="16:9",
        image_url="/static/uploads/canvases/series_1/canvas_3001_16_9.jpg", width=1440, height=810, is_active=True,
    )
    inst_4002 = models.CanvasInstance(
        id=4202, canvas_set_id=3002, aspect_ratio="16:9",
        image_url="/static/uploads/canvases/series_2/shushan_16_9.jpg", width=1440, height=810, is_active=True,
    )
    db.add_all([inst_4001, inst_4002])
    db.flush()

    # 促销：专门针对已停用贴纸系列 103
    now = datetime.datetime.now()
    promo = models.Promotion(
        id=1,
        name="旧日特卖",
        description="仅含停用系列",
        start_time=now - datetime.timedelta(days=1),
        end_time=now + datetime.timedelta(days=1),
        is_active=True,
        is_deleted=False,
    )
    db.add(promo)
    db.flush()
    db.add(models.PromotionTarget(
        promotion_id=1, target_scope="SERIES", target_type="STICKER", target_id=103, discount_rate=0.5,
    ))
    db.commit()

    migrate_shop_items(db)

    app = FastAPI()
    for r in (
        stickers.router,
        admin_stickers.router,
        canvases.router,
        admin_canvases.router,
        shop.router,
        admin_users.router,
        admin_dashboard.router,
    ):
        app.include_router(r)
    app.dependency_overrides[get_db] = lambda: db

    yield {
        "client": TestClient(app),
        "db": db,
        "admin_headers": {"Authorization": f"Bearer {create_access_token({'sub': 'admin'})}"},
        "old_headers": {"Authorization": f"Bearer {create_access_token({'sub': 'old_kid'})}"},
        "new_headers": {"Authorization": f"Bearer {create_access_token({'sub': 'new_kid'})}"},
    }
    db.close()


def test_single_sticker_toggle_builtin_protection_and_series_non_resurrection(lifecycle_env):
    client: TestClient = lifecycle_env["client"]
    db = lifecycle_env["db"]
    admin_h = lifecycle_env["admin_headers"]

    # 1. 3D恐龙内置贴纸不可删除，但支持停用与恢复
    res_del = client.delete("/api/stickers/admin/stickers/1001", headers=admin_h)
    assert res_del.status_code == 400
    res_toggle_builtin = client.post(
        "/api/stickers/admin/stickers/1001/toggle-active",
        headers=admin_h,
        json={"is_active": False},
    )
    assert res_toggle_builtin.status_code == 200
    assert res_toggle_builtin.json()["is_active"] is False

    # 恢复 1001，同时单停 1002（灵儿），保持 1003（逍遥）启用
    client.post("/api/stickers/admin/stickers/1001/toggle-active", headers=admin_h, json={"is_active": True})
    res_t1002 = client.post("/api/stickers/1002/toggle-active", headers=admin_h, json={"is_active": False})
    assert res_t1002.status_code == 200
    item_1002 = db.query(models.ShopItem).filter(models.ShopItem.item_type == "STICKER", models.ShopItem.target_id == 1002).first()
    assert item_1002.is_active is False

    # 2. 停用系列 102 再恢复：1003 随系列恢复上架，此前单停的 1002 不得被误复活！
    res_series_off = client.post("/api/stickers/admin/series/102/toggle-active", headers=admin_h, json={"is_active": False})
    assert res_series_off.status_code == 200
    db.expire_all()
    item_1003 = db.query(models.ShopItem).filter(models.ShopItem.item_type == "STICKER", models.ShopItem.target_id == 1003).first()
    assert item_1003.is_active is False

    res_series_on = client.post("/api/stickers/admin/series/102/toggle-active", headers=admin_h, json={"is_active": True})
    assert res_series_on.status_code == 200
    db.expire_all()
    item_1002 = db.query(models.ShopItem).filter(models.ShopItem.item_type == "STICKER", models.ShopItem.target_id == 1002).first()
    item_1003 = db.query(models.ShopItem).filter(models.ShopItem.item_type == "STICKER", models.ShopItem.target_id == 1003).first()
    assert item_1002.is_active is False
    assert item_1003.is_active is True


def test_sticker_mall_picker_strategy_b_and_render_map(lifecycle_env):
    client: TestClient = lifecycle_env["client"]
    admin_h = lifecycle_env["admin_headers"]
    old_h = lifecycle_env["old_headers"]
    new_h = lifecycle_env["new_headers"]

    # 先单停 1002（old_kid 拥有 2 张），1003（old_kid 持有 0 张，也单停）
    client.post("/api/stickers/admin/stickers/1002/toggle-active", headers=admin_h, json={"is_active": False})
    client.post("/api/stickers/admin/stickers/1003/toggle-active", headers=admin_h, json={"is_active": False})

    # 1. C端商城默认配置：仅含有效启用贴纸（1001），停用项 1002/1003 及停用系列 103 全隐藏，空系列 102 也过滤
    mall_cfg = client.get("/api/stickers/config", headers=new_h).json()
    mall_ids = [st["id"] for s in mall_cfg for st in s["stickers"]]
    assert mall_ids == [1001]

    # 2. 策略 B 选图（old_kid）：看到 1001(启用)、1002(单停但库存2)、2001(停用系列103但库存1)，看不到 1003 与 2002
    picker_old = client.get("/api/stickers/config?include_owned_inactive=true", headers=old_h).json()
    picker_old_ids = {st["id"] for s in picker_old for st in s["stickers"]}
    assert picker_old_ids == {1001, 1002, 2001}

    # 3. 策略 B 选图（new_kid 空库存）：仅见在售 1001
    picker_new = client.get("/api/stickers/config?include_owned_inactive=true", headers=new_h).json()
    assert [st["id"] for s in picker_new for st in s["stickers"]] == [1001]

    # 4. 管理端 for_admin=true 返回全部未软删项
    admin_cfg = client.get("/api/stickers/config?for_admin=true", headers=admin_h).json()
    admin_ids = {st["id"] for s in admin_cfg for st in s["stickers"]}
    assert admin_ids == {1001, 1002, 1003, 2001, 2002}

    # 5. render-map 返回包含停用及已软删除贴纸 1004
    rmap = client.get("/api/stickers/render-map").json()
    rmap_ids = {x["id"] for x in rmap}
    assert {1001, 1002, 1003, 1004, 2001, 2002}.issubset(rmap_ids)

    # 6. 停用贴纸 / 停用系列严禁购买（直调与统一商城均拦截）
    ex_disabled = client.post("/api/stickers/exchange", headers=old_h, json={"sticker_id": 1002})
    assert ex_disabled.status_code == 400
    ex_series_disabled = client.post("/api/stickers/exchange", headers=old_h, json={"sticker_id": 2001})
    assert ex_series_disabled.status_code == 400


def test_canvas_strategy_b_pure_3001_and_exchange_guards(lifecycle_env):
    client: TestClient = lifecycle_env["client"]
    db = lifecycle_env["db"]
    admin_h = lifecycle_env["admin_headers"]
    old_h = lifecycle_env["old_headers"]
    new_h = lifecycle_env["new_headers"]

    # 1. 空实例套件 3003 不会进入在售商城与 C 端配置
    mall_canvases = client.get("/api/canvases/config", headers=new_h).json()
    mall_set_ids = [cs["id"] for ser in mall_canvases for cs in ser["sets"]]
    assert 3003 not in mall_set_ids
    assert set(mall_set_ids) == {3001, 3002}

    # 兑换无实例画布 3003 拦截 400
    assert client.post("/api/canvases/exchange", headers=new_h, json={"canvas_set_id": 3003}).status_code == 400

    # 2. 停用系统内置 3001（森林家园）与系列 2（含 3002）
    assert client.post("/api/canvases/admin/sets/3001/toggle-active", headers=admin_h).status_code == 200
    assert client.post("/api/canvases/admin/series/2/toggle-active", headers=admin_h).status_code == 200

    # 商城彻底隐藏 3001 与 3002；直接兑换或统一商城兑换均被拦
    assert client.get("/api/canvases/config", headers=new_h).json() == []
    assert client.get("/api/shop/items?item_type=CANVAS_SET", headers=new_h).json() == []
    assert client.post("/api/canvases/exchange", headers=new_h, json={"canvas_set_id": 3001}).status_code == 400
    assert client.post("/api/canvases/exchange", headers=new_h, json={"canvas_set_id": 3002}).status_code == 400

    # 3. 纯正策略 B：3001 停用后，新建用户与 seed_default_canvases 均不再自动发放 3001！
    res_create = client.post(
        "/api/admin/users",
        headers=admin_h,
        json={"username": "kid_after_disable", "nickname": "后来者", "password": "pass123"},
    )
    assert res_create.status_code == 200
    created_kid = db.query(models.User).filter(models.User.username == "kid_after_disable").first()
    assert (created_kid.canvas_inventory or "") == ""

    seed_default_canvases(db)
    db.expire_all()
    new_kid = db.query(models.User).filter(models.User.username == "new_kid").first()
    assert "3001" not in (new_kid.canvas_inventory or "")

    # 4. 已持有 3001 与 3002 的老用户仍在策略 B 选图可见，未持有的新用户不可见
    old_picker_canvases = client.get("/api/canvases/config?include_owned_inactive=true", headers=old_h).json()
    assert {cs["id"] for ser in old_picker_canvases for cs in ser["sets"]} == {3001, 3002}
    assert client.get("/api/canvases/config?include_owned_inactive=true", headers=new_h).json() == []


def test_cross_cutting_promotions_log_sync_and_dashboard_stats(lifecycle_env):
    client: TestClient = lifecycle_env["client"]
    db = lifecycle_env["db"]
    admin_h = lifecycle_env["admin_headers"]

    # 1. 促销仅指向已停用贴纸系列 103：摘要必须跳过该失效促销
    assert client.get("/api/promotions/active-summary").json() == []

    # 2. 日记同步：canvas_instance_id = -1 必须规范为 None；有效 canvas_instance_id=4001 哪怕 3001 已停用仍返回 canvas_image_url
    client.post("/api/canvases/admin/sets/3001/toggle-active", headers=admin_h)  # 停用 3001
    new_kid = db.query(models.User).filter(models.User.username == "new_kid").first()

    log_sentinel = schemas.LogCreate(
        uuid="log-sentinel-minus1",
        title="无画布",
        incident_date=datetime.datetime.now(),
        mood_dino_id=1,
        content="正文",
        own_thoughts="",
        updated_at=datetime.datetime.now(),
        version=1,
        canvas_instance_id=-1,
        canvas_aspect_ratio="2:1",
    )
    log_with_disabled_canvas = schemas.LogCreate(
        uuid="log-with-disabled-canvas",
        title="历史画布",
        incident_date=datetime.datetime.now(),
        mood_dino_id=1,
        content="正文2",
        own_thoughts="",
        updated_at=datetime.datetime.now(),
        version=1,
        canvas_instance_id=4001,
        canvas_aspect_ratio="16:9",
    )
    synced_logs = sync_logs_service(
        db,
        new_kid,
        schemas.LogSyncPayload(logs=[log_sentinel, log_with_disabled_canvas], deleted_uuids=[]),
    )
    by_uuid = {l.uuid: l for l in synced_logs}
    assert by_uuid["log-sentinel-minus1"].canvas_instance_id is None
    assert by_uuid["log-with-disabled-canvas"].canvas_instance_id == 4001
    assert by_uuid["log-with-disabled-canvas"].canvas_image_url == "/static/uploads/canvases/series_1/canvas_3001_16_9.jpg"

    # 3. 看板统计：new_kid 无画布应返回 canvas_owned_count == 0（不注入 3001），sticker_active_count 排除停用系列下活跃贴纸 2001/2002
    overview = client.get("/api/admin/dashboard/overview", headers=admin_h).json()
    children_map = {c["username"]: c for c in overview["children_overview"]}
    assert children_map["new_kid"]["canvas_owned_count"] == 0
    assert children_map["old_kid"]["canvas_owned_count"] == 2
    assert overview["summary"]["sticker_active_count"] == 3  # 1001, 1002, 1003（停用系列 103 下的 2001/2002 不计入）
