"""
账号移出白名单与全局关闭场景下的历史资产只读保权（策略 B）与任务隔离测试。
验证：状态接口 has_history_data、积压任务自动 paused、调度器白名单二次兜底、
local 历史速查放行、ai 深度大模型调用拦截、历史好词好句与建议卡完整可读。
"""

import asyncio
import datetime
import json
import os
import re
import sys
import uuid

from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models, models_ai
from app.ai_database import create_ai_engine, get_ai_db, init_ai_database
from app.auth import create_access_token, get_password_hash
from app.database import Base, get_db
from app.routers import admin_ai, ai_child
from app.services.ai import material_search
from app.services.ai.worker import AiTaskWorker
from app.services.system_init import seed_energy_and_checkin_defaults


def test_removed_whitelist_account_keeps_history_readonly_and_blocks_llm(tmp_path, monkeypatch):
    main_engine = create_engine(
        f"sqlite:///{(tmp_path / 'm.db').as_posix()}",
        connect_args={"check_same_thread": False},
    )
    MainSession = sessionmaker(bind=main_engine, autocommit=False, autoflush=False)
    Base.metadata.create_all(bind=main_engine)

    ai_engine = create_ai_engine(f"sqlite:///{(tmp_path / 'a.db').as_posix()}")
    AiSession = sessionmaker(bind=ai_engine, autocommit=False, autoflush=False)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)

    mdb = MainSession()
    seed_energy_and_checkin_defaults(mdb)
    admin = models.User(username="adm_r", hashed_password=get_password_hash("A1!"), is_admin=True, nickname="家长")
    kid = models.User(username="kid_r", hashed_password=get_password_hash("K1!"), is_admin=False, nickname="小红")
    fresh = models.User(username="fresh_r", hashed_password=get_password_hash("F1!"), is_admin=False, nickname="新同学")
    mdb.add_all([admin, kid, fresh])
    mdb.commit()
    mdb.refresh(admin)
    mdb.refresh(kid)
    mdb.refresh(fresh)
    kid_id, kid_name = kid.id, kid.username
    adm_name, fresh_name = admin.username, fresh.username

    log_uuid = str(uuid.uuid4())
    mdb.add(
        models.Log(
            user_id=kid_id,
            uuid=log_uuid,
            title="操场奔跑记",
            incident_date=datetime.datetime.now(),
            mood_dino_id=1,
            content="跑完八百米累得腿软，但终于坚持到了终点。",
        )
    )
    mdb.commit()
    mdb.close()

    adb = AiSession()
    cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
    cfg.enabled = True
    cfg.companion_name = "小恐龙"
    cfg.base_url = "http://mock-ret.local:8080/v1"
    cfg.model_name = "mock-model"
    adb.add_all(
        [
            models_ai.AiUserPolicy(user_id=kid_id, is_enabled=True),
            models_ai.AiDiaryFeedback(log_uuid=log_uuid, user_id=kid_id, summary="坚持真棒！", is_read=True, reward_claimed=True, reward_amount=5),
            models_ai.AiEssayMaterial(
                log_uuid=log_uuid,
                user_id=kid_id,
                event_summary="体育课坚持跑完八百米。",
                richness_score=4.2,
                richness_grade="GOOD",
                emotion_arcs_json=json.dumps(["先抑后扬"], ensure_ascii=False),
                themes_json=json.dumps(["克服困难"], ensure_ascii=False),
                search_keywords_json=json.dumps(["疲劳", "坚持"], ensure_ascii=False),
                index_version=2,
            ),
            models_ai.AiGoldenPhrase(
                user_id=kid_id,
                log_uuid=log_uuid,
                phrase="终点线在汗水尽头闪光",
                category="励志描写",
                source_type="companion_suggested",
                explanation="画面感很强",
            ),
            models_ai.AiTask(
                log_uuid=log_uuid,
                user_id=kid_id,
                priority=10,
                source="admin_backfill",
                content_hash="old-h",
                status="pending",
            ),
            models_ai.AiTask(
                log_uuid="sleep-uuid",
                user_id=kid_id,
                priority=10,
                source="admin_backfill",
                content_hash="old-s",
                status="sleeping",
            ),
        ]
    )
    adb.commit()
    adb.close()

    app = FastAPI()
    app.include_router(ai_child.router)
    app.include_router(admin_ai.router)

    def _main():
        s = MainSession()
        try:
            yield s
        finally:
            s.close()

    def _ai():
        s = AiSession()
        try:
            yield s
        finally:
            s.close()

    app.dependency_overrides[get_db] = _main
    app.dependency_overrides[get_ai_db] = _ai
    client = TestClient(app)

    h_admin = {"Authorization": f"Bearer {create_access_token({'sub': adm_name})}"}
    h_kid = {"Authorization": f"Bearer {create_access_token({'sub': kid_name})}"}
    h_fresh = {"Authorization": f"Bearer {create_access_token({'sub': fresh_name})}"}

    # 管理员将 kid 移出白名单
    upd = client.put(
        "/api/admin/ai/policies",
        headers=h_admin,
        json={"policies": [{"user_id": kid_id, "is_enabled": False, "style_level_override": None}]},
    )
    assert upd.status_code == 200

    # 积压 pending/sleeping 任务必须全部自动转为 paused，且 Worker 巡检为 idle
    adb = AiSession()
    statuses = {t.log_uuid: t.status for t in adb.query(models_ai.AiTask).filter_by(user_id=kid_id).all()}
    assert statuses == {log_uuid: "paused", "sleep-uuid": "paused"}
    adb.close()
    assert asyncio.run(AiTaskWorker().process_once(MainSession, AiSession)) == "idle"

    # 从未纳入且无历史的账号 status
    st_fresh = client.get("/api/ai/status", headers=h_fresh).json()
    assert st_fresh["enabled"] is False
    assert st_fresh["has_history_data"] is False
    assert st_fresh["ai_search_available"] is False

    # 曾启用但已移出白名单账号 status
    st_kid = client.get("/api/ai/status", headers=h_kid).json()
    assert st_kid["enabled"] is False
    assert st_kid["has_history_data"] is True
    assert st_kid["ai_search_available"] is False
    assert not re.search(r"(?<![A-Za-z0-9_])AI(?![A-Za-z0-9_])", st_kid["ai_unavailable_hint"] or "")

    # 严禁调用探活与大模型
    async def forbid_call(*args, **kwargs):
        raise AssertionError("未启用账号绝不能调用大模型或健康探活！")

    monkeypatch.setattr(material_search, "probe_health_cached", forbid_call)
    monkeypatch.setattr(material_search, "call_chat_completion", forbid_call)

    # mode="local" 正常精准命中历史素材
    r_local = client.post("/api/ai/materials/search", headers=h_kid, json={"query": "疲劳", "mode": "local"}).json()
    assert r_local["search_mode"] == "local"
    assert [m["log_uuid"] for m in r_local["matches"]] == [log_uuid]

    # mode="ai" 必须温和降级且禁止调用大模型
    r_ai = client.post("/api/ai/materials/search", headers=h_kid, json={"query": "疲劳", "mode": "ai"}).json()
    assert r_ai["search_mode"] == "local"
    assert r_ai["degraded"] is True
    assert r_ai["ai_search_available"] is False
    assert [m["log_uuid"] for m in r_ai["matches"]] == [log_uuid]
    assert not re.search(r"(?<![A-Za-z0-9_])AI(?![A-Za-z0-9_])", r_ai["degraded_message"] or "")

    # 历史好词好句与建议卡保持完整可读
    phrases = client.get("/api/ai/golden-phrases", headers=h_kid).json()
    assert phrases["total"] == 1
    assert phrases["items"][0]["phrase"] == "终点线在汗水尽头闪光"

    fb = client.get(f"/api/ai/feedback/{log_uuid}", headers=h_kid).json()
    assert fb["has_feedback"] is True
    assert fb["summary"] == "坚持真棒！"

