"""管理端首页看板聚合接口、自然周期趋势与隐私安全边界单元测试。"""

import datetime
import json
import os
import sys

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

# 确保 backend 目录在导入路径中
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app.auth import create_access_token, get_password_hash
from app.config import settings
from app.database import Base, get_db
from app.models import (
    Attachment,
    CanvasInstance,
    CanvasSeries,
    CanvasSet,
    CheckInConfig,
    CheckInRecord,
    DinoConfig,
    EggEnergyEventType,
    EggEnergyTargetType,
    EggEnergyTransaction,
    Log,
    Promotion,
    PromotionTarget,
    ShopItem,
    StickerConfig,
    StickerSeries,
    User,
)
from app.routers import admin_dashboard as admin_dashboard_router
from app.services.admin_dashboard_service import invalidate_dashboard_storage_cache
from app.services.server_identity import get_server_id, invalidate_server_id_cache


def _recursive_keys(obj) -> set[str]:
    keys: set[str] = set()
    if isinstance(obj, dict):
        for k, v in obj.items():
            keys.add(k)
            keys.update(_recursive_keys(v))
    elif isinstance(obj, list):
        for item in obj:
            keys.update(_recursive_keys(item))
    return keys


@pytest.fixture
def dashboard_test_env(tmp_path, monkeypatch):
    """构造隔离的 SQLite 内存库与测试夹具（刻意不写入 DailySummary，验证权威表直查）。"""
    data_dir = tmp_path / "data"
    upload_dir = tmp_path / "uploads"
    data_dir.mkdir(parents=True, exist_ok=True)
    upload_dir.mkdir(parents=True, exist_ok=True)
    (upload_dir / "sample.bin").write_bytes(b"x" * 2048)

    monkeypatch.setattr(settings, "data_dir", str(data_dir))
    monkeypatch.setattr(settings, "upload_dir", str(upload_dir))
    monkeypatch.setattr(settings, "server_instance_id", "test-dashboard-server-001")
    monkeypatch.setattr(settings, "stt_enabled", False)
    invalidate_server_id_cache()
    invalidate_dashboard_storage_cache()

    engine = create_engine(
        "sqlite:///:memory:",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)

    db = TestingSessionLocal()
    now = datetime.datetime.now()
    today = now.date()
    today_str = today.strftime("%Y-%m-%d")
    week_start = today - datetime.timedelta(days=today.weekday())
    last_week_dt = datetime.datetime.combine(week_start - datetime.timedelta(days=2), datetime.time(12, 0))
    last_month_dt = datetime.datetime.combine(today.replace(day=1) - datetime.timedelta(days=10), datetime.time(12, 0))

    admin = User(
        username="admin",
        nickname="爸爸",
        hashed_password=get_password_hash("admin_123"),
        is_admin=True,
        is_active=True,
    )
    kid1 = User(
        username="kid_one",
        nickname="大恐龙",
        hashed_password=get_password_hash("kid123"),
        is_admin=False,
        is_active=True,
        egg_energy=180,
        sticker_inventory="1001:2,1002:1",
        canvas_inventory="3001,3002",
        lock_pattern="1,4,5",
        lock_reset_flag="default_requested",
    )
    kid2 = User(
        username="kid_two",
        nickname="小恐龙",
        hashed_password=get_password_hash("kid456"),
        is_admin=False,
        is_active=False,
        egg_energy=60,
        sticker_inventory="",
        canvas_inventory="3001",
        lock_pattern="1,2,3",
        lock_reset_flag="none",
    )
    db.add_all([admin, kid1, kid2])
    db.flush()

    dino = DinoConfig(
        id=1,
        legacy_key="top_secret_mood_key",
        name="TOP_SECRET_MOOD_DINO",
        mood_label="开心",
        image_url="top_secret_mood_dino.png",
        mood_score=8,
        sort_order=1,
        is_active=True,
    )
    db.add(dino)
    db.flush()

    # 含敏感标记的孩子日记与管理员测试日记（均不得泄露内容或混入统计）
    log_today = Log(
        user_id=kid1.id,
        uuid="log-uuid-today",
        title="TOP_SECRET_TITLE_TODAY",
        incident_date=now,
        mood_dino_id=dino.id,
        content="TOP_SECRET_DIARY_BODY_XYZ_999",
        own_thoughts="TOP_SECRET_THOUGHT_XYZ_888",
        is_deleted=False,
    )
    log_last_week = Log(
        user_id=kid2.id,
        uuid="log-uuid-last-week",
        title="TOP_SECRET_TITLE_LAST_WEEK",
        incident_date=last_week_dt,
        mood_dino_id=dino.id,
        content="TOP_SECRET_SECOND_DIARY_ABC",
        own_thoughts="TOP_SECRET_SECOND_THOUGHT_ABC",
        is_deleted=False,
    )
    log_last_month = Log(
        user_id=kid1.id,
        uuid="log-uuid-last-month",
        title="TOP_SECRET_TITLE_LAST_MONTH",
        incident_date=last_month_dt,
        mood_dino_id=dino.id,
        content="TOP_SECRET_LAST_MONTH_BODY",
        own_thoughts="TOP_SECRET_LAST_MONTH_THOUGHT",
        is_deleted=False,
    )
    log_deleted = Log(
        user_id=kid1.id,
        uuid="log-uuid-deleted",
        title="DELETED_LOG_TITLE",
        incident_date=now,
        mood_dino_id=dino.id,
        content="DELETED_LOG_BODY",
        is_deleted=True,
    )
    log_admin = Log(
        user_id=admin.id,
        uuid="log-uuid-admin",
        title="ADMIN_TEST_LOG_TITLE",
        incident_date=now,
        mood_dino_id=dino.id,
        content="ADMIN_TEST_LOG_BODY",
        is_deleted=False,
    )
    db.add_all([log_today, log_last_week, log_last_month, log_deleted, log_admin])
    db.flush()

    # 3 类多媒体附件（包含仅 log_uuid 关联的延迟记录、已软删日记附件和管理员附件）
    db.add_all([
        Attachment(
            log_id=log_today.id,
            log_uuid=log_today.uuid,
            uuid="att-img-1",
            file_path="/uploads/a.jpg",
            file_name="a.jpg",
            mime_type="image/jpeg",
            file_size=100,
        ),
        Attachment(
            log_id=None,
            log_uuid=log_last_week.uuid,
            uuid="att-aud-1",
            file_path="/uploads/b.m4a",
            file_name="b.m4a",
            mime_type="audio/m4a",
            file_size=200,
        ),
        Attachment(
            log_id=log_today.id,
            log_uuid=log_today.uuid,
            uuid="att-vid-1",
            file_path="/uploads/c.mp4",
            file_name="c.mp4",
            mime_type="video/mp4",
            file_size=300,
        ),
        Attachment(
            log_id=log_deleted.id,
            log_uuid=log_deleted.uuid,
            uuid="att-deleted-img",
            file_path="/uploads/del.png",
            file_name="del.png",
            mime_type="image/png",
            file_size=400,
        ),
        Attachment(
            log_id=log_admin.id,
            log_uuid=log_admin.uuid,
            uuid="att-admin-img",
            file_path="/uploads/adm.png",
            file_name="adm.png",
            mime_type="image/png",
            file_size=500,
        ),
    ])

    checkin = CheckInRecord(
        user_id=kid1.id,
        check_in_date=today_str,
        energy_reward=12,
        streak_bonus=5,
        is_crit=False,
        streak_days=4,
    )
    checkin_admin = CheckInRecord(
        user_id=admin.id,
        check_in_date=today_str,
        energy_reward=10,
        streak_bonus=0,
        is_crit=False,
        streak_days=1,
    )
    db.add_all([checkin, checkin_admin])
    db.add(CheckInConfig(base_min=5, base_max=15, crit_rate=0.15, crit_min=30, crit_max=66, streak_enabled=True))
    db.flush()

    # 贴纸与画布资产（含已停用未软删系列及已软删父系列下的残留子项验证联表过滤）
    s_series = StickerSeries(id=1, name="经典恐龙", sort_order=1, is_active=True, is_deleted=False)
    s_series_deleted = StickerSeries(id=2, name="已删贴纸系列", sort_order=2, is_active=True, is_deleted=True)
    s_series_disabled = StickerSeries(id=3, name="停用贴纸系列", sort_order=3, is_active=False, is_deleted=False)
    db.add_all([s_series, s_series_deleted, s_series_disabled])
    db.flush()
    db.add_all([
        StickerConfig(id=1001, series_id=1, name="小暴龙", image_url="/static/s1.png", exchange_price=20, is_active=True),
        StickerConfig(id=1002, series_id=1, name="三角龙", image_url="/static/s2.png", exchange_price=20, is_active=False),
        StickerConfig(id=1003, series_id=2, name="残留龙", image_url="/static/s3.png", exchange_price=20, is_active=True),
    ])

    c_series = CanvasSeries(id=1, name="默认画布", sort_order=1, is_active=True, is_deleted=False)
    c_series_deleted = CanvasSeries(id=2, name="已删画布系列", sort_order=2, is_active=True, is_deleted=True)
    c_series_disabled = CanvasSeries(id=3, name="停用画布系列", sort_order=3, is_active=False, is_deleted=False)
    db.add_all([c_series, c_series_deleted, c_series_disabled])
    db.flush()
    c_set1 = CanvasSet(id=3001, series_id=1, name="森林家园", sort_order=1, exchange_price=50, is_active=True)
    c_set2 = CanvasSet(id=3002, series_id=1, name="下架星空", sort_order=2, exchange_price=80, is_active=False)
    c_set_orphan = CanvasSet(id=3003, series_id=2, name="残留画布", sort_order=1, exchange_price=50, is_active=True)
    db.add_all([c_set1, c_set2, c_set_orphan])
    db.flush()
    db.add_all([
        CanvasInstance(
            id=4001,
            canvas_set_id=3001,
            aspect_ratio="16:9",
            image_url="/static/images/canvases/canvas_fallback_16_9.jpg",
            width=1440,
            height=810,
        ),
        CanvasInstance(
            id=4002,
            canvas_set_id=3003,
            aspect_ratio="16:9",
            image_url="/static/images/canvases/canvas_fallback_16_9.jpg",
            width=1440,
            height=810,
        ),
    ])

    shop_item_sticker = ShopItem(
        id=7001,
        item_type="STICKER",
        target_id=1001,
        original_price=20,
        sort_order=1,
        is_active=True,
        is_deleted=False,
    )
    db.add(shop_item_sticker)
    db.flush()

    promo_active = Promotion(
        id=5001,
        name="单品特惠周",
        start_time=now - datetime.timedelta(hours=2),
        end_time=now + datetime.timedelta(days=2),
        is_active=True,
    )
    promo_upcoming = Promotion(
        id=5002,
        name="下周上新折扣",
        start_time=now + datetime.timedelta(days=1),
        end_time=now + datetime.timedelta(days=5),
        is_active=True,
    )
    db.add_all([promo_active, promo_upcoming])
    db.flush()
    db.add_all([
        PromotionTarget(id=6001, promotion_id=5001, target_scope="SHOP_ITEM", target_type="STICKER", target_id=7001, fixed_price=12),
        PromotionTarget(id=6002, promotion_id=5001, target_scope="SERIES", target_type="STICKER", target_id=2, discount_rate=0.5),
        PromotionTarget(id=6003, promotion_id=5002, target_scope="ALL", discount_rate=0.8),
    ])

    db.add_all([
        EggEnergyTargetType(target_type_id=1, target_code="SHOP_ITEM", table_name="shop_items", pk_column="id", title_column="id", badge_label="手账商品"),
        EggEnergyTargetType(target_type_id=2, target_code="CHECK_IN", table_name="check_in_records", pk_column="id", title_column="check_in_date", badge_label="每日签到"),
        EggEnergyTargetType(target_type_id=3, target_code="LOG", table_name="logs", pk_column="id", title_column="title", badge_label="手账日记"),
    ])
    db.add_all([
        EggEnergyEventType(event_type_id=101, event_code="DAILY_CHECKIN", target_type_id=2, direction="EARN", display_name="每日敲蛋签到"),
        EggEnergyEventType(event_type_id=201, event_code="LOG_REWARD", target_type_id=3, direction="EARN", display_name="手账日记奖励"),
        EggEnergyEventType(event_type_id=301, event_code="SHOP_EXCHANGE", target_type_id=1, direction="SPEND", display_name="手账商城兑换"),
    ])
    db.flush()

    # 真实事实流水（与 DailySummary 无关）
    db.add_all([
        EggEnergyTransaction(
            user_id=kid1.id,
            event_type_id=101,
            change_amount=17,
            balance_after=170,
            target_type_id=2,
            target_id=checkin.id,
            request_uuid="tx-uuid-001",
            created_at=now,
        ),
        EggEnergyTransaction(
            user_id=kid1.id,
            event_type_id=201,
            change_amount=30,
            balance_after=200,
            target_type_id=3,
            target_id=log_today.id,
            request_uuid="tx-uuid-002",
            created_at=now,
        ),
        EggEnergyTransaction(
            user_id=kid1.id,
            event_type_id=301,
            change_amount=-20,
            balance_after=180,
            target_type_id=1,
            target_id=shop_item_sticker.id,
            request_uuid="tx-uuid-003",
            created_at=now,
        ),
        EggEnergyTransaction(
            user_id=kid2.id,
            event_type_id=201,
            change_amount=10,
            balance_after=60,
            target_type_id=3,
            target_id=log_last_week.id,
            request_uuid="tx-uuid-004",
            created_at=last_week_dt,
        ),
        EggEnergyTransaction(
            user_id=kid1.id,
            event_type_id=301,
            change_amount=-50,
            balance_after=153,
            target_type_id=1,
            target_id=shop_item_sticker.id,
            request_uuid="tx-uuid-005",
            created_at=last_month_dt,
        ),
    ])
    db.commit()
    kid1_id = kid1.id
    kid2_id = kid2.id
    admin_id = admin.id
    db.close()

    test_app = FastAPI()
    test_app.include_router(admin_dashboard_router.router)

    def override_get_db():
        session = TestingSessionLocal()
        try:
            yield session
        finally:
            session.close()

    test_app.dependency_overrides[get_db] = override_get_db

    server_id = get_server_id()
    admin_token = create_access_token({"sub": "admin", "iss": server_id})
    kid_token = create_access_token({"sub": "kid_one", "iss": server_id})
    return {
        "client": TestClient(test_app),
        "admin_token": admin_token,
        "kid_token": kid_token,
        "kid1_id": kid1_id,
        "kid2_id": kid2_id,
        "admin_id": admin_id,
        "upload_dir": upload_dir,
        "today": today,
        "last_month_dt": last_month_dt,
    }


def test_dashboard_requires_admin_auth(dashboard_test_env):
    client = dashboard_test_env["client"]
    kid_token = dashboard_test_env["kid_token"]

    for url in ("/api/admin/dashboard/overview", "/api/admin/dashboard/trend?period=week"):
        unauth_resp = client.get(url)
        assert unauth_resp.status_code == 401

        kid_resp = client.get(url, headers={"Authorization": f"Bearer {kid_token}"})
        assert kid_resp.status_code == 403


def test_dashboard_overview_aggregation_and_privacy(dashboard_test_env):
    client = dashboard_test_env["client"]
    admin_token = dashboard_test_env["admin_token"]

    resp = client.get(
        "/api/admin/dashboard/overview",
        headers={"Authorization": f"Bearer {admin_token}"},
    )
    assert resp.status_code == 200
    data = resp.json()

    summary = data["summary"]
    assert summary["total_children"] == 2
    assert summary["active_children"] == 1
    assert summary["pending_lock_reset_count"] == 1
    # 仅统计普通孩子未删除日记（log_today + log_last_week + log_last_month = 3），排除管理员和软删
    assert summary["total_diaries"] == 3
    assert summary["today_diaries"] == 1
    assert summary["week_diaries"] == 1
    # 今日签到仅计孩子（排除管理员）
    assert summary["today_checkins"] == 1
    # 全部孩子余额 180+60=240，活跃可兑换仅 kid1=180
    assert summary["total_egg_energy"] == 240
    assert summary["redeemable_egg_energy"] == 180
    # 3 类多媒体附件（排除已软删日记和管理员附件）
    assert summary["image_attachment_count"] == 1
    assert summary["audio_attachment_count"] == 1
    assert summary["video_attachment_count"] == 1
    # 贴纸与画布统计（排除已软删系列残留，且区分启用系列数与未删总系列数）
    assert summary["sticker_series_count"] == 2
    assert summary["sticker_active_series_count"] == 1
    assert summary["sticker_total_count"] == 2
    assert summary["sticker_active_count"] == 1
    assert summary["canvas_series_count"] == 2
    assert summary["canvas_active_series_count"] == 1
    assert summary["canvas_set_count"] == 2
    assert summary["canvas_active_count"] == 1
    assert summary["canvas_instance_count"] == 1
    assert summary["active_promotions_count"] == 1
    assert summary["upcoming_promotions_count"] == 1

    # 默认本周趋势应直接聚合 EggEnergyTransaction，而非空表 DailySummary
    trend = data["period_trend"]
    assert trend["period"] == "week"
    assert trend["granularity"] == "day"
    assert len(trend["points"]) == 7
    assert trend["totals"]["diary_count"] == 1
    assert trend["totals"]["prev_diary_count"] == 1
    assert trend["totals"]["diary_diff"] == 0
    assert trend["totals"]["energy_gained"] == 47
    assert trend["totals"]["prev_energy_gained"] == 10
    assert trend["totals"]["energy_gained_diff"] == 37
    assert trend["totals"]["energy_spent"] == 20
    assert trend["totals"]["checkin_count"] == 1

    # SHOP_ITEM 规则文案与失效系列过滤
    promo_items = {p["id"]: p for p in data["promotions_overview"]["items"]}
    assert "贴纸·小暴龙12能量" in promo_items[5001]["highlight_text"]
    assert "残留" not in promo_items[5001]["highlight_text"]

    # 小朋友守护卡片校验
    children = {c["username"]: c for c in data["children_overview"]}
    assert children["kid_one"]["checked_in_today"] is True
    assert children["kid_one"]["streak_days"] == 4
    assert children["kid_one"]["week_diary_count"] == 1
    assert children["kid_two"]["is_active"] is False

    # 严格隐私边界：全响应不得包含任何日记正文、私密思考、标题、情绪名称、密码哈希或解锁码明文
    raw_text = json.dumps(data, ensure_ascii=False)
    for secret in (
        "TOP_SECRET_DIARY_BODY_XYZ",
        "TOP_SECRET_THOUGHT_XYZ",
        "TOP_SECRET_TITLE_TODAY",
        "TOP_SECRET_LAST_MONTH_BODY",
        "ADMIN_TEST_LOG_TITLE",
        "TOP_SECRET_MOOD_DINO",
        "top_secret_mood_dino.png",
    ):
        assert secret not in raw_text
    all_keys = _recursive_keys(data)
    for forbidden_key in ("content", "own_thoughts", "hashed_password", "lock_pattern", "mood_name", "mood_id"):
        assert forbidden_key not in all_keys


def test_dashboard_trend_periods_and_child_filter(dashboard_test_env):
    client = dashboard_test_env["client"]
    admin_token = dashboard_test_env["admin_token"]
    kid1_id = dashboard_test_env["kid1_id"]
    kid2_id = dashboard_test_env["kid2_id"]
    admin_id = dashboard_test_env["admin_id"]
    today = dashboard_test_env["today"]
    last_month_dt = dashboard_test_env["last_month_dt"]
    headers = {"Authorization": f"Bearer {admin_token}"}

    # 1. 上月周期
    lm_resp = client.get("/api/admin/dashboard/trend?period=last_month", headers=headers)
    assert lm_resp.status_code == 200
    lm_data = lm_resp.json()
    assert lm_data["granularity"] == "day"
    assert lm_data["totals"]["diary_count"] >= 1
    assert lm_data["totals"]["energy_spent"] >= 50

    # 2. 本年周期（12 个月）
    yr_resp = client.get("/api/admin/dashboard/trend?period=year", headers=headers)
    assert yr_resp.status_code == 200
    yr_data = yr_resp.json()
    assert yr_data["granularity"] == "month"
    assert len(yr_data["points"]) == 12
    expected_year_diaries = 2 + (1 if last_month_dt.year == today.year else 0)
    assert yr_data["totals"]["diary_count"] == expected_year_diaries

    # 3. 本月周期 + 单个孩子过滤
    k1_resp = client.get(f"/api/admin/dashboard/trend?period=week&user_id={kid1_id}", headers=headers)
    assert k1_resp.status_code == 200
    k1_data = k1_resp.json()
    assert k1_data["user_id"] == kid1_id
    assert k1_data["totals"]["diary_count"] == 1
    assert k1_data["totals"]["energy_gained"] == 47
    assert k1_data["totals"]["energy_spent"] == 20

    k2_resp = client.get(f"/api/admin/dashboard/trend?period=week&user_id={kid2_id}", headers=headers)
    assert k2_resp.status_code == 200
    k2_data = k2_resp.json()
    assert k2_data["totals"]["diary_count"] == 0
    assert k2_data["totals"]["prev_diary_count"] == 1
    assert k2_data["totals"]["prev_energy_gained"] == 10

    # 4. 非法入参与不存在/管理员 user_id
    assert client.get(f"/api/admin/dashboard/trend?period=week&user_id={admin_id}", headers=headers).status_code == 404
    assert client.get("/api/admin/dashboard/trend?period=week&user_id=999999", headers=headers).status_code == 404
    assert client.get("/api/admin/dashboard/trend?period=invalid", headers=headers).status_code == 422


def test_dashboard_force_refresh_cache_bypass(dashboard_test_env):
    client = dashboard_test_env["client"]
    admin_token = dashboard_test_env["admin_token"]
    upload_dir = dashboard_test_env["upload_dir"]
    headers = {"Authorization": f"Bearer {admin_token}"}

    r1 = client.get("/api/admin/dashboard/overview", headers=headers)
    assert r1.status_code == 200
    assert r1.json()["system_health"]["storage_uploads_bytes"] == 2048

    # 在 60s 缓存期内新增上传文件
    (upload_dir / "extra.bin").write_bytes(b"y" * 1024)

    r2 = client.get("/api/admin/dashboard/overview", headers=headers)
    assert r2.status_code == 200
    assert r2.json()["system_health"]["storage_uploads_bytes"] == 2048

    r3 = client.get("/api/admin/dashboard/overview?force_refresh=true", headers=headers)
    assert r3.status_code == 200
    assert r3.json()["system_health"]["storage_uploads_bytes"] == 3072
