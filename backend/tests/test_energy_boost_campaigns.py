"""蛋能量加倍活动全栈引擎、防刷护栏、两阶段同步、历史修复与双活动生命周期集成测试。"""

import datetime
import io
import os
import sys
import uuid

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models
from app.auth import create_access_token, get_password_hash
from app.database import Base, get_db
from app.routers import admin_dashboard, attachments, checkin, energy, energy_boosts, logs, shop
from app.services.energy_boost import (
    calc_boosted_amount,
    calc_effective_content_length,
    ensure_energy_boost_schema,
)
from app.services.energy_repair import repair_missing_media_reward_transactions
from app.services.log_helpers import get_logs_stats_overview_service
from app.services.system_init import seed_energy_and_checkin_defaults, seed_initial_dino_configs


@pytest.fixture
def boost_env():
    engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)

    db = TestingSessionLocal()
    seed_initial_dino_configs(db)
    seed_energy_and_checkin_defaults(db)
    ensure_energy_boost_schema(db)

    admin = models.User(
        username="admin",
        hashed_password=get_password_hash("Admin123!"),
        is_admin=True,
        nickname="家长",
        egg_energy=0,
    )
    child1 = models.User(
        username="kid1",
        hashed_password=get_password_hash("Kid123!"),
        is_admin=False,
        nickname="大宝",
        egg_energy=100,
    )
    child2 = models.User(
        username="kid2",
        hashed_password=get_password_hash("Kid123!"),
        is_admin=False,
        nickname="二宝",
        egg_energy=100,
    )
    db.add_all([admin, child1, child2])
    db.commit()
    db.refresh(admin)
    db.refresh(child1)
    db.refresh(child2)

    app = FastAPI()
    for r in (shop, checkin, energy, energy_boosts, logs, attachments, admin_dashboard):
        app.include_router(r.router)

    def override_get_db():
        s = TestingSessionLocal()
        try:
            yield s
        finally:
            s.close()

    app.dependency_overrides[get_db] = override_get_db
    client = TestClient(app)

    admin_hdr = {"Authorization": f"Bearer {create_access_token({'sub': admin.username, 'is_admin': True})}"}
    kid1_hdr = {"Authorization": f"Bearer {create_access_token({'sub': child1.username, 'is_admin': False})}"}
    kid2_hdr = {"Authorization": f"Bearer {create_access_token({'sub': child2.username, 'is_admin': False})}"}

    yield {
        "db": db,
        "Session": TestingSessionLocal,
        "client": client,
        "admin_hdr": admin_hdr,
        "kid1_hdr": kid1_hdr,
        "kid2_hdr": kid2_hdr,
        "kid1": child1,
        "kid2": child2,
    }
    db.close()


def _create_log_payload(uid: str, content: str, incident_dt: datetime.datetime, title: str = "测试日记"):
    return {
        "logs": [
            {
                "uuid": uid,
                "title": title,
                "incident_date": incident_dt.isoformat(),
                "mood_dino_id": 1,
                "content": content,
                "own_thoughts": "",
                "updated_at": incident_dt.isoformat(),
                "version": 1,
                "person_uuids": [],
                "canvas_instance_id": None,
                "canvas_aspect_ratio": "2:1",
            }
        ],
        "deleted_uuids": [],
    }


def test_decimal_ceiling_and_sticker_strip():
    assert calc_boosted_amount(10, 1.1) == 11  # 无浮点 11.000000000000002 误向上取整
    assert calc_boosted_amount(10, 1.5) == 15
    assert calc_boosted_amount(30, 1.5) == 45
    assert calc_boosted_amount(10, 1.25) == 13
    raw = "今天真开心[sticker:1001:10.0,20.0,1.00,0.0,0,0]呀[sticker:1002:50.0,60.0]"
    assert calc_effective_content_length(raw) == 6


def test_overlap_max_multiplier_and_checkin_excluded(boost_env):
    client = boost_env["client"]
    now = datetime.datetime.now()
    # 创建 1.5x 与 2.5x 重叠活动，主 ID 从 9001 起步
    r1 = client.post(
        "/api/admin/energy-boosts",
        headers=boost_env["admin_hdr"],
        json={
            "name": "基础1.5倍",
            "multiplier": 1.5,
            "reward_scope": "DIARY_ALL",
            "start_time": (now - datetime.timedelta(hours=2)).isoformat(),
            "end_time": (now + datetime.timedelta(hours=5)).isoformat(),
        },
    )
    assert r1.status_code == 201
    assert r1.json()["id"] >= 9001

    r2 = client.post(
        "/api/admin/energy-boosts",
        headers=boost_env["admin_hdr"],
        json={
            "name": "高倍2.5倍",
            "multiplier": 2.5,
            "reward_scope": "DIARY_ALL",
            "start_time": (now - datetime.timedelta(hours=1)).isoformat(),
            "end_time": (now + datetime.timedelta(hours=3)).isoformat(),
        },
    )
    assert r2.status_code == 201

    # 写一篇纯文字日记：应取 2.5x（10 -> 25），而非连乘 3.75x
    log_uid = str(uuid.uuid4())
    sync_res = client.post(
        "/api/logs/sync",
        headers=boost_env["kid1_hdr"],
        json=_create_log_payload(log_uid, "认真写一篇重叠活动下的日记", now),
    )
    assert sync_res.status_code == 200

    # 每日签到不享受加倍
    chk_res = client.post(
        "/api/checkin",
        headers=boost_env["kid1_hdr"],
        json={"request_uuid": str(uuid.uuid4())},
    )
    assert chk_res.status_code == 200

    tx_res = client.get("/api/energy/transactions", headers=boost_env["kid1_hdr"])
    assert tx_res.status_code == 200
    items = tx_res.json()["items"]
    diary_tx = next(t for t in items if t["target_type_id"] == 3)
    checkin_tx = next(t for t in items if t["target_type_id"] == 2)
    assert diary_tx["change_amount"] == 25
    assert diary_tx["base_amount"] == 10
    assert diary_tx["boost_multiplier"] == 2.5
    assert diary_tx["bonus_amount"] == 15
    assert checkin_tx["boost_campaign_id"] is None

    # 验证 C 端活跃摘要与孩子 Web 看板真实流水统计同步
    summary_res = client.get("/api/energy-boosts/active-summary", headers=boost_env["kid1_hdr"])
    assert summary_res.json()["primary_campaign"]["multiplier"] == 2.5

    db = boost_env["Session"]()
    kid1 = db.query(models.User).filter(models.User.id == boost_env["kid1"].id).first()
    overview = get_logs_stats_overview_service(db, kid1)
    assert overview["egg_energy"]["today"] == 25 + checkin_tx["change_amount"]
    db.close()


def test_two_phase_sync_and_repair_safety(boost_env):
    client = boost_env["client"]
    now = datetime.datetime.now()
    # 创建一个 2x DIARY_ALL 活动，在 2 秒后结束也可通过锁定继续补发
    camp = client.post(
        "/api/admin/energy-boosts",
        headers=boost_env["admin_hdr"],
        json={
            "name": "两阶段测试双倍",
            "multiplier": 2.0,
            "reward_scope": "DIARY_ALL",
            "start_time": (now - datetime.timedelta(hours=1)).isoformat(),
            "end_time": (now + datetime.timedelta(hours=1)).isoformat(),
        },
    ).json()

    # 阶段二：同步正文（先拿 20）
    uid = str(uuid.uuid4())
    client.post("/api/logs/sync", headers=boost_env["kid1_hdr"], json=_create_log_payload(uid, "有照片的日记", now))

    # 人工把活动改成刚刚结束且设为人工停用，验证阶段三仍继承阶段二锁定倍率补齐 40（总 60）
    db = boost_env["Session"]()
    c_row = db.query(models.EnergyBoostCampaign).filter(models.EnergyBoostCampaign.id == camp["id"]).first()
    c_row.end_time = now - datetime.timedelta(seconds=5)
    c_row.is_active = False
    c_row.auto_expired = False
    db.commit()
    db.close()

    # 阶段三：上传首个附件
    att_uid = str(uuid.uuid4())
    up_res = client.post(
        "/api/attachments/upload",
        headers=boost_env["kid1_hdr"],
        data={"uuid": att_uid, "log_uuid": uid, "md5": "abc123"},
        files={"file": ("test.png", io.BytesIO(b"fake_png_bytes"), "image/png")},
    )
    assert up_res.status_code == 200

    # 验证单阶段新建带已有附件的日记同样拿 60 且重启自愈不误补发 +20
    db = boost_env["Session"]()
    kid1 = db.query(models.User).filter(models.User.id == boost_env["kid1"].id).first()
    assert kid1.egg_energy == 100 + 20 + 40

    # 再直接测试一次合并同步 2x 拿单笔 +60 后执行重启自愈检查
    c_row = db.query(models.EnergyBoostCampaign).filter(models.EnergyBoostCampaign.id == camp["id"]).first()
    c_row.end_time = now + datetime.timedelta(hours=2)
    c_row.is_active = True
    db.commit()

    uid2 = str(uuid.uuid4())
    att_uid2 = str(uuid.uuid4())
    client.post(
        "/api/attachments/upload",
        headers=boost_env["kid1_hdr"],
        data={"uuid": att_uid2, "log_uuid": uid2, "md5": "def456"},
        files={"file": ("test2.png", io.BytesIO(b"fake_png_2"), "image/png")},
    )
    client.post("/api/logs/sync", headers=boost_env["kid1_hdr"], json=_create_log_payload(uid2, "单阶段合并同步图文", now))

    kid1_before = db.query(models.User).filter(models.User.id == boost_env["kid1"].id).first().egg_energy
    assert kid1_before == 160 + 60
    repair_res = repair_missing_media_reward_transactions(db)
    assert repair_res["missing_rewards_found"] == 0
    kid1_after = db.query(models.User).filter(models.User.id == boost_env["kid1"].id).first().egg_energy
    assert kid1_after == kid1_before

    # 验证战报统计（2 篇日记，累计额外加赠 (20-10)+(40-20)+(60-30) = 60）
    list_res = client.get("/api/admin/energy-boosts", headers=boost_env["admin_hdr"]).json()
    item = next(i for i in list_res["items"] if i["id"] == camp["id"])
    assert item["triggered_diary_count"] == 2
    assert item["bonus_energy_granted"] == 60
    db.close()


def test_media_only_two_phase_and_old_log_anti_exploit(boost_env):
    client = boost_env["client"]
    now = datetime.datetime.now()

    # 先在无活动期间写一篇历史纯文字老日记
    old_uid = str(uuid.uuid4())
    client.post(
        "/api/logs/sync",
        headers=boost_env["kid1_hdr"],
        json=_create_log_payload(old_uid, "老日记正文", now - datetime.timedelta(days=5)),
    )

    # 创建仅图文 2x 活动
    client.post(
        "/api/admin/energy-boosts",
        headers=boost_env["admin_hdr"],
        json={
            "name": "图文专享双倍",
            "multiplier": 2.0,
            "reward_scope": "DIARY_MEDIA_ONLY",
            "start_time": (now - datetime.timedelta(minutes=30)).isoformat(),
            "end_time": (now + datetime.timedelta(hours=2)).isoformat(),
        },
    )

    # 给老日记补传附件 -> 封堵套利，仅补 +20
    client.post(
        "/api/attachments/upload",
        headers=boost_env["kid1_hdr"],
        data={"uuid": str(uuid.uuid4()), "log_uuid": old_uid, "md5": "old1"},
        files={"file": ("old.png", io.BytesIO(b"123"), "image/png")},
    )

    # 活动期内新写图文日记（两阶段：先正文 +10，后传图补 50 -> 共 60）
    new_uid = str(uuid.uuid4())
    client.post("/api/logs/sync", headers=boost_env["kid1_hdr"], json=_create_log_payload(new_uid, "活动期图文两阶段", now))
    client.post(
        "/api/attachments/upload",
        headers=boost_env["kid1_hdr"],
        data={"uuid": str(uuid.uuid4()), "log_uuid": new_uid, "md5": "new1"},
        files={"file": ("new.png", io.BytesIO(b"456"), "image/png")},
    )

    db = boost_env["Session"]()
    kid1 = db.query(models.User).filter(models.User.id == boost_env["kid1"].id).first()
    # 初始 100 + 老日记(10+20) + 新日记(10+50) = 190
    assert kid1.egg_energy == 190
    db.close()


def test_anti_spam_daily_limit_word_count_and_delete_resubmit(boost_env):
    client = boost_env["client"]
    now = datetime.datetime.now()
    client.post(
        "/api/admin/energy-boosts",
        headers=boost_env["admin_hdr"],
        json={
            "name": "每日限1篇且10字门槛",
            "multiplier": 3.0,
            "reward_scope": "DIARY_ALL",
            "start_time": (now - datetime.timedelta(hours=1)).isoformat(),
            "end_time": (now + datetime.timedelta(hours=2)).isoformat(),
            "daily_limit_per_user": 1,
            "min_content_length": 10,
            "target_user_scope": "SPECIFIC",
            "target_user_ids": [boost_env["kid1"].id],
        },
    )

    # 1. 纯贴纸 + 短文本（有效字数 < 10）-> 温和降级发基础 +10
    u_short = str(uuid.uuid4())
    client.post(
        "/api/logs/sync",
        headers=boost_env["kid1_hdr"],
        json=_create_log_payload(u_short, "今天好 [sticker:1001:10.0,10.0,1.00,0.0,0,0]", now),
    )

    # 2. 达标 10 字 -> 命中 3x 拿 +30
    u_ok = str(uuid.uuid4())
    client.post(
        "/api/logs/sync",
        headers=boost_env["kid1_hdr"],
        json=_create_log_payload(u_ok, "今天在学校认真完成了作业真棒呀", now),
    )

    # 3. 删掉第 2 篇再新写一篇 -> 当日限额仍已被流水表占用，只能拿基础 +10
    client.post("/api/logs/sync", headers=boost_env["kid1_hdr"], json={"logs": [], "deleted_uuids": [u_ok]})
    u_retry = str(uuid.uuid4())
    client.post(
        "/api/logs/sync",
        headers=boost_env["kid1_hdr"],
        json=_create_log_payload(u_retry, "删除再写一次希望能刷到三倍奖励", now),
    )

    # 4. 非定向用户 kid2 -> 仅得基础 +10
    u_kid2 = str(uuid.uuid4())
    client.post(
        "/api/logs/sync",
        headers=boost_env["kid2_hdr"],
        json=_create_log_payload(u_kid2, "我不是定向用户也写满十个字以上", now),
    )

    db = boost_env["Session"]()
    kid1 = db.query(models.User).filter(models.User.id == boost_env["kid1"].id).first()
    kid2 = db.query(models.User).filter(models.User.id == boost_env["kid2"].id).first()
    assert kid1.egg_energy == 100 + 10 + 30 + 10
    assert kid2.egg_energy == 100 + 10
    db.close()


def test_offline_grace_window_and_lifecycle_auto_expire_and_reopen(boost_env):
    client = boost_env["client"]
    now = datetime.datetime.now()

    # 1. 创建一个 10 小时前刚刚自然结束的加倍活动（初始置 is_active=True 模拟尚未触发惰性扫描的逾期状态）
    db = boost_env["Session"]()
    past_boost = models.EnergyBoostCampaign(
        id=9050,
        name="周末双倍活动",
        multiplier=2.0,
        reward_scope="DIARY_ALL",
        start_time=now - datetime.timedelta(hours=30),
        end_time=now - datetime.timedelta(hours=10),
        is_active=True,
        auto_expired=False,
        is_deleted=False,
    )
    past_promo = models.Promotion(
        id=5050,
        name="已结束商城活动",
        start_time=now - datetime.timedelta(days=3),
        end_time=now - datetime.timedelta(hours=2),
        is_active=True,
        is_deleted=False,
    )
    db.add_all([past_boost, past_promo])
    db.commit()

    # 查询列表自动把两者逾期置为 is_active=False，且筛选 ended 仍能查出，disabled 不包含它们
    boost_ended = client.get("/api/admin/energy-boosts?status=ended", headers=boost_env["admin_hdr"]).json()
    promo_ended = client.get("/api/admin/promotions?status=ended", headers=boost_env["admin_hdr"]).json()
    boost_disabled = client.get("/api/admin/energy-boosts?status=disabled", headers=boost_env["admin_hdr"]).json()
    promo_disabled = client.get("/api/admin/promotions?status=disabled", headers=boost_env["admin_hdr"]).json()

    assert any(x["id"] == 9050 and x["is_active"] is False and x["auto_expired"] is True for x in boost_ended["items"])
    assert any(x["id"] == 5050 and x["is_active"] is False for x in promo_ended["items"])
    assert not any(x["id"] == 9050 for x in boost_disabled["items"])
    assert not any(x["id"] == 5050 for x in promo_disabled["items"])

    # 对逾期活动直接点亮启用开关被拦截返回 400
    assert client.patch("/api/admin/energy-boosts/9050/toggle-active", headers=boost_env["admin_hdr"], json={"is_active": True}).status_code == 400
    assert client.patch("/api/admin/promotions/5050/toggle-active", headers=boost_env["admin_hdr"], json={"is_active": True}).status_code == 400

    # 离线宽限窗：活动虽然已自然过期并自动停用（auto_expired=True），12小时前离线写就的日记仍命中 2x
    u_grace = str(uuid.uuid4())
    client.post(
        "/api/logs/sync",
        headers=boost_env["kid1_hdr"],
        json=_create_log_payload(u_grace, "在活动结束前离线写好的日记", now - datetime.timedelta(hours=12)),
    )
    # 超过当前时间 + 10 分钟（未来穿越）不命中；超过 48h 也不命中
    u_future = str(uuid.uuid4())
    client.post(
        "/api/logs/sync",
        headers=boost_env["kid1_hdr"],
        json=_create_log_payload(u_future, "调快未来时间的日记", now + datetime.timedelta(hours=2)),
    )

    # 顺延时间段至未来 -> 自动恢复 is_active=True
    upd_boost = client.put(
        "/api/admin/energy-boosts/9050",
        headers=boost_env["admin_hdr"],
        json={"end_time": (now + datetime.timedelta(days=2)).isoformat()},
    )
    assert upd_boost.status_code == 200
    assert upd_boost.json()["is_active"] is True
    assert upd_boost.json()["auto_expired"] is False

    upd_promo = client.put(
        "/api/admin/promotions/5050",
        headers=boost_env["admin_hdr"],
        json={"end_time": (now + datetime.timedelta(days=2)).isoformat()},
    )
    assert upd_promo.status_code == 200
    assert upd_promo.json()["is_active"] is True

    # 管理员主动停用（auto_expired=False）后：只改名称不改时间段不会误启用；且不会触发离线宽限窗
    client.patch("/api/admin/energy-boosts/9050/toggle-active", headers=boost_env["admin_hdr"], json={"is_active": False})
    client.patch("/api/admin/promotions/5050/toggle-active", headers=boost_env["admin_hdr"], json={"is_active": False})
    keep_boost = client.put("/api/admin/energy-boosts/9050", headers=boost_env["admin_hdr"], json={"name": "仅改名字"}).json()
    keep_promo = client.put("/api/admin/promotions/5050", headers=boost_env["admin_hdr"], json={"name": "仅改名字"}).json()
    assert keep_boost["is_active"] is False
    assert keep_promo["is_active"] is False

    u_manual_off = str(uuid.uuid4())
    client.post(
        "/api/logs/sync",
        headers=boost_env["kid1_hdr"],
        json=_create_log_payload(u_manual_off, "人工停用后再同步不享受加倍", now - datetime.timedelta(minutes=5)),
    )

    db.expire_all()
    kid1 = db.query(models.User).filter(models.User.id == boost_env["kid1"].id).first()
    # 100 + 20(u_grace 2x) + 10(u_future 基础) + 10(u_manual_off 基础) = 140
    assert kid1.egg_energy == 140
    db.close()


def test_auto_expire_skips_write_update_when_nothing_expired(boost_env):
    from sqlalchemy import event
    from app.services.campaign_lifecycle import auto_expire_campaigns

    db = boost_env["Session"]()
    now = datetime.datetime.now()
    db.add(
        models.Promotion(
            id=5099,
            name="进行中的活动",
            start_time=now - datetime.timedelta(hours=1),
            end_time=now + datetime.timedelta(hours=2),
            is_active=True,
            is_deleted=False,
        )
    )
    db.commit()

    sql_statements = []

    def _capture_sql(conn, cursor, statement, parameters, context, executemany):
        sql_statements.append(statement.strip().upper())

    event.listen(db.get_bind(), "before_cursor_execute", _capture_sql)
    try:
        affected = auto_expire_campaigns(db, models.Promotion, now=now)
    finally:
        event.remove(db.get_bind(), "before_cursor_execute", _capture_sql)

    assert affected == 0
    assert not any(stmt.startswith("UPDATE") for stmt in sql_statements)
    db.close()
