"""
阶段二端到端业务与权限隐私集成测试：
- 日记同步（含 own_thoughts）/ 贴纸与附件变更不重跑 / 删日记跨库清理 / 原日记绝对不可变
- 单次调用双档案落盘（建议卡 + 十维含金量 + FTS5 + 好词好句 + 通知；历史补跑静默）
- 孩子端单篇手动补跑、仔细阅读领奖（停留不足拦截、达标发奖、幂等防重、每日上限、改日记重跑不重发）
- 作文命题淘金检索（在线精排提纲 + 主机关机降级；动态 companion_name 且不含“AI”字样）
- 权限隔离与 Admin 脱敏看板零日记内容/零明文 Key 泄露断言
"""

import asyncio
import datetime
import json
import os
import sys
import uuid

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import ai_database, models, models_ai
from app.ai_database import create_ai_engine, get_ai_db, init_ai_database
from app.auth import create_access_token, get_password_hash
from app.database import Base, get_db
from app.routers import admin_ai, ai_child, logs
from app.services.ai.gateway import GatewayChatResult
from app.services.ai.worker import AiTaskWorker
from app.services.system_init import seed_energy_and_checkin_defaults, seed_initial_dino_configs


SAMPLE_DUAL_ARCHIVE_JSON = json.dumps(
    {
        "feedback": {
            "summary": "你把比赛从紧张到反转的过程写得真扣人心弦！",
            "issues": [
                {
                    "category": "流水账",
                    "original": "然后我跑了，最后赢了。",
                    "issue": "跳过了最紧张的冲刺瞬间",
                    "suggestion": "风在耳边呼呼吹过，我盯着终点线咬紧牙关，最后一步猛地撞上了红丝带。",
                }
            ],
            "prompts": ["冲过终点那一刻，周围同学都在喊什么？"],
            "deep_discussion": {
                "highlight": "你能注意到“失败也没关系，但不想半途而废”，非常有思考。",
                "questions": ["如果那次真的输了，现在的你会怎么看待那个决定？"],
            },
            "badges": ["故事大王", "真实情感"],
        },
        "material": {
            "event_summary": "接力赛从落后焦虑到咬牙追赶并逆转获胜的经历。",
            "dimension_scores": {
                "literary": 4,
                "storytelling": 5,
                "novelty": 4,
                "fun": 4,
                "life_wisdom": 5,
                "golden_expressions": 4,
                "logic_coherence": 4,
                "emotional_tension": 5,
                "detail_richness": 4,
                "topic_transferability": 5,
            },
            "emotion_arcs": ["跌宕起伏", "先抑后扬"],
            "themes": ["克服困难", "成长感悟", "校园趣事"],
            "key_details": ["握紧接力棒手心冒汗", "撞上红丝带"],
            "skip_fluff_hints": ["跳过早上吃包子等无关开头"],
        },
        "golden_phrases": [
            {
                "phrase": "手心攥出了细密的汗珠",
                "category": "动作细节",
                "source_type": "companion_suggested",
                "explanation": "用具体动作表现紧张，比直接写“我很紧张”更有画面感。",
            }
        ],
    },
    ensure_ascii=False,
)


@pytest.fixture
def ai_e2e_env(tmp_path, monkeypatch):
    main_engine = create_engine(
        f"sqlite:///{(tmp_path / 'main.db').as_posix()}",
        connect_args={"check_same_thread": False},
    )
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_engine)
    Base.metadata.create_all(bind=main_engine)

    ai_engine = create_ai_engine(f"sqlite:///{(tmp_path / 'ai.db').as_posix()}")
    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=ai_engine)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)

    # 让 log_service 跨库钩子指向测试隔离的 AI 库
    monkeypatch.setattr(ai_database, "AISessionLocal", AiSession)

    db = MainSession()
    seed_initial_dino_configs(db)
    seed_energy_and_checkin_defaults(db)
    admin = models.User(username="admin", hashed_password=get_password_hash("Admin123!"), is_admin=True, nickname="家长")
    kid1 = models.User(username="kid1", hashed_password=get_password_hash("Kid123!"), is_admin=False, nickname="大宝", egg_energy=100)
    kid2 = models.User(username="kid2", hashed_password=get_password_hash("Kid123!"), is_admin=False, nickname="二宝", egg_energy=100)
    db.add_all([admin, kid1, kid2])
    db.commit()
    for u in (admin, kid1, kid2):
        db.refresh(u)
    db.close()

    app = FastAPI()
    app.include_router(logs.router)
    app.include_router(admin_ai.router)
    app.include_router(ai_child.router)

    def override_get_db():
        s = MainSession()
        try:
            yield s
        finally:
            s.close()

    def override_get_ai_db():
        s = AiSession()
        try:
            yield s
        finally:
            s.close()

    app.dependency_overrides[get_db] = override_get_db
    app.dependency_overrides[get_ai_db] = override_get_ai_db

    client = TestClient(app)
    headers = {
        "admin": {"Authorization": f"Bearer {create_access_token({'sub': admin.username})}"},
        "kid1": {"Authorization": f"Bearer {create_access_token({'sub': kid1.username})}"},
        "kid2": {"Authorization": f"Bearer {create_access_token({'sub': kid2.username})}"},
    }
    yield {
        "client": client,
        "headers": headers,
        "admin": admin,
        "kid1": kid1,
        "kid2": kid2,
        "MainSession": MainSession,
        "AiSession": AiSession,
    }
    main_engine.dispose()
    ai_engine.dispose()


def test_full_companion_lifecycle_privacy_and_rewards(ai_e2e_env, monkeypatch):
    client = ai_e2e_env["client"]
    h = ai_e2e_env["headers"]
    kid1 = ai_e2e_env["kid1"]
    kid2 = ai_e2e_env["kid2"]
    MainSession = ai_e2e_env["MainSession"]
    AiSession = ai_e2e_env["AiSession"]

    # 1. 权限隔离：普通孩子访问管理端接口必须 403
    assert client.get("/api/admin/ai/config", headers=h["kid1"]).status_code == 403
    assert client.get("/api/admin/ai/metrics", headers=h["kid1"]).status_code == 403

    # 2. 初始未配置 base_url / model_name，且未填时严禁直接开启总开关
    init_cfg = client.get("/api/admin/ai/config", headers=h["admin"]).json()
    assert init_cfg["base_url"] == ""
    assert init_cfg["model_name"] == ""
    assert (
        client.put("/api/admin/ai/config", headers=h["admin"], json={"enabled": True}).status_code == 400
    )

    # 管理员配置并启用 kid1，动态改名伙伴名称，密钥回显必须脱敏
    raw_secret = "sk-demo-never-leak-this-9876"
    put_resp = client.put(
        "/api/admin/ai/config",
        headers=h["admin"],
        json={
            "enabled": True,
            "companion_name": "小霸王龙",
            "base_url": "http://mock-ai.local:8080/v1",
            "model_name": "mock-model",
            "api_key": raw_secret,
            "read_reward_energy": 6,
            "read_min_seconds": 15,
            "read_daily_limit": 1,
        },
    )
    assert put_resp.status_code == 200
    cfg_data = put_resp.json()
    assert raw_secret not in json.dumps(cfg_data)
    assert cfg_data["api_key_masked"] == "sk-dem***9876"
    assert cfg_data["has_api_key"] is True

    pol_resp = client.put(
        "/api/admin/ai/policies",
        headers=h["admin"],
        json={"policies": [{"user_id": kid1.id, "is_enabled": True, "style_level_override": "L3_TEEN"}]},
    )
    assert pol_resp.status_code == 200

    # kid1 已启用，kid2 未启用
    st1 = client.get("/api/ai/status", headers=h["kid1"]).json()
    st2 = client.get("/api/ai/status", headers=h["kid2"]).json()
    assert st1["enabled"] is True and st1["companion_name"] == "小霸王龙"
    assert st2["enabled"] is False

    # 3. 孩子提交日记（含私密悄悄话 own_thoughts）
    secret_content = "今天接力赛我一开始很慌，然后我跑了，最后赢了。"
    secret_thought = "悄悄话：其实我怕拖累全班，但我不想半途而废。"
    log_uuid = str(uuid.uuid4())
    sync_resp = client.post(
        "/api/logs/sync",
        headers=h["kid1"],
        json={
            "logs": [
                {
                    "uuid": log_uuid,
                    "title": "接力赛逆转",
                    "incident_date": datetime.datetime.now().isoformat(),
                    "mood_dino_id": 3,
                    "content": secret_content,
                    "own_thoughts": secret_thought,
                    "version": 1,
                    "person_uuids": [],
                    "canvas_aspect_ratio": "2:1",
                }
            ],
            "deleted_uuids": [],
        },
    )
    assert sync_resp.status_code == 200

    # 断言已入队 1 条高优任务
    ai_db = AiSession()
    assert ai_db.query(models_ai.AiTask).filter(models_ai.AiTask.log_uuid == log_uuid).count() == 1
    ai_db.close()

    # 4. 执行分析，断言 own_thoughts 被送入模型、原日记绝不被篡改
    captured_messages = []

    async def fake_health(base_url, timeout=3.0):
        return {"online": True, "loaded": True, "model": "qwen4-test", "busy": False}

    async def fake_chat(base_url, api_key, model_name, messages, **kwargs):
        captured_messages.append(messages)
        user_msg = str(messages[-1]["content"])
        if "作文需求" in user_msg:
            return GatewayChatResult(
                success=True,
                duration_ms=800,
                prompt_tokens=100,
                completion_tokens=120,
                content=json.dumps(
                    {
                        "matches": [
                            {
                                "log_uuid": log_uuid,
                                "reason": "情绪先抑后扬，非常符合心情跌宕起伏！",
                                "suggested_section": "正文高潮",
                                "skip_fluff": "略去无关早饭",
                            }
                        ],
                        "outline": ["开头点出比赛紧张", "中段波折落后", "高潮咬牙反超", "结尾感悟坚持"],
                        "writing_tips": "抓住手心出汗的细节放大。",
                    },
                    ensure_ascii=False,
                ),
            )
        return GatewayChatResult(
            success=True,
            duration_ms=1200,
            prompt_tokens=200,
            completion_tokens=300,
            reasoning_tokens=80,
            content=SAMPLE_DUAL_ARCHIVE_JSON,
        )

    monkeypatch.setattr("app.services.ai.worker.probe_health", fake_health)
    monkeypatch.setattr("app.services.ai.material_search.probe_health", fake_health)
    monkeypatch.setattr("app.services.ai.analyzer.call_chat_completion", fake_chat)
    monkeypatch.setattr("app.services.ai.material_search.call_chat_completion", fake_chat)

    worker = AiTaskWorker()
    assert asyncio.run(worker.process_once(MainSession, AiSession)) == "completed"
    assert secret_thought in str(captured_messages[0])

    # 原日记零篡改
    mdb = MainSession()
    saved_log = mdb.query(models.Log).filter(models.Log.uuid == log_uuid).first()
    assert saved_log.content == secret_content
    assert saved_log.own_thoughts == secret_thought
    mdb.close()

    # 5. 孩子端查看建议卡、通知、好词好句；kid2 不可越权查看 kid1
    assert client.get(f"/api/ai/feedback/{log_uuid}", headers=h["kid2"]).status_code == 404
    fb = client.get(f"/api/ai/feedback/{log_uuid}", headers=h["kid1"]).json()
    assert fb["has_feedback"] is True
    assert fb["companion_name"] == "小霸王龙"
    assert fb["richness_grade"] == "TREASURE"
    assert len(fb["issues"]) == 1
    assert fb["deep_discussion"] is not None

    notifs = client.get("/api/ai/notifications", headers=h["kid1"]).json()
    assert notifs["unread_count"] == 1
    assert "小霸王龙" in notifs["items"][0]["title"]
    assert "AI" not in notifs["items"][0]["title"]

    phrases = client.get("/api/ai/golden-phrases", headers=h["kid1"]).json()
    assert phrases["total"] == 1

    # 6. 仅加贴纸不触发重跑
    client.post(
        "/api/logs/sync",
        headers=h["kid1"],
        json={
            "logs": [
                {
                    "uuid": log_uuid,
                    "title": "接力赛逆转",
                    "incident_date": datetime.datetime.now().isoformat(),
                    "mood_dino_id": 3,
                    "content": secret_content + "[sticker:1001:0.2,0.3]",
                    "own_thoughts": secret_thought,
                    "version": 3,
                    "updated_at": (datetime.datetime.utcnow() + datetime.timedelta(minutes=5)).isoformat(),
                    "person_uuids": [],
                    "canvas_aspect_ratio": "16:9",
                }
            ],
            "deleted_uuids": [],
        },
    )
    ai_db = AiSession()
    assert ai_db.query(models_ai.AiTask).filter(models_ai.AiTask.log_uuid == log_uuid).count() == 1
    ai_db.close()

    # 7. 仔细阅读奖励校验：写日记已奖励 +10 (余额 110)；停留不足/未滑到底不发奖；达标发奖 +6 (余额 116) 且幂等防重
    r_short = client.post(
        f"/api/ai/feedback/{log_uuid}/claim-read-reward",
        headers=h["kid1"],
        json={"read_seconds": 5, "scrolled_to_bottom": True},
    ).json()
    assert r_short["claimed"] is False

    r_ok = client.post(
        f"/api/ai/feedback/{log_uuid}/claim-read-reward",
        headers=h["kid1"],
        json={"read_seconds": 18, "scrolled_to_bottom": True},
    ).json()
    assert r_ok["claimed"] is True and r_ok["reward_amount"] == 6 and r_ok["new_balance"] == 116

    r_dup = client.post(
        f"/api/ai/feedback/{log_uuid}/claim-read-reward",
        headers=h["kid1"],
        json={"read_seconds": 20, "scrolled_to_bottom": True},
    ).json()
    assert r_dup["claimed"] is False and r_dup["already_claimed"] is True and r_dup["new_balance"] == 116

    # 8. 孩子端单篇手动补跑防连点 & 二次分析不重置领奖态
    rerun1 = client.post(f"/api/ai/feedback/{log_uuid}/rerun", headers=h["kid1"]).json()
    assert rerun1["enqueued"] is True and "小霸王龙" in rerun1["message"]
    rerun2 = client.post(f"/api/ai/feedback/{log_uuid}/rerun", headers=h["kid1"]).json()
    assert rerun2["enqueued"] is False
    assert asyncio.run(worker.process_once(MainSession, AiSession)) == "completed"
    fb_after = client.get(f"/api/ai/feedback/{log_uuid}", headers=h["kid1"]).json()
    assert fb_after["reward_claimed"] is True

    # 9. 作文命题淘金检索：在线精排 + 主机关机降级
    s_on = client.post(
        "/api/ai/materials/search",
        headers=h["kid1"],
        json={"query": "心情跌宕起伏的故事"},
    ).json()
    assert s_on["degraded"] is False
    assert len(s_on["outline"]) == 4
    assert s_on["matches"][0]["log_uuid"] == log_uuid

    async def fake_off(base_url, timeout=2.5):
        return {"online": False, "loaded": False, "error": "关机"}

    monkeypatch.setattr("app.services.ai.material_search.probe_health", fake_off)
    s_off = client.post(
        "/api/ai/materials/search",
        headers=h["kid1"],
        json={"query": "跌宕起伏"},
    ).json()
    assert s_off["degraded"] is True
    assert "小霸王龙" in s_off["degraded_message"]
    assert "AI" not in s_off["degraded_message"]
    assert len(s_off["matches"]) == 1

    # 10. Admin 脱敏运维看板：严禁泄露任何日记正文、标题、悄悄话、建议文案与明文 Key
    metrics_resp = client.get("/api/admin/ai/metrics", headers=h["admin"])
    assert metrics_resp.status_code == 200
    raw_metrics = metrics_resp.text
    assert secret_content not in raw_metrics
    assert secret_thought not in raw_metrics
    assert "接力赛逆转" not in raw_metrics
    assert "手心攥出了细密的汗珠" not in raw_metrics
    assert raw_secret not in raw_metrics
    m_data = metrics_resp.json()
    assert m_data["analyzed_diary_count"] == 1
    assert m_data["read_feedback_count"] == 1
    assert m_data["read_rate"] == 100.0
    assert m_data["material_search_count"] == 2

    # 11. 删除日记后跨库同步清理 AI 专属库全部衍生记录
    del_resp = client.post(
        "/api/logs/sync",
        headers=h["kid1"],
        json={"logs": [], "deleted_uuids": [log_uuid]},
    )
    assert del_resp.status_code == 200
    ai_db = AiSession()
    assert ai_db.query(models_ai.AiDiaryFeedback).filter(models_ai.AiDiaryFeedback.log_uuid == log_uuid).count() == 0
    assert ai_db.query(models_ai.AiEssayMaterial).filter(models_ai.AiEssayMaterial.log_uuid == log_uuid).count() == 0
    assert ai_db.query(models_ai.AiGoldenPhrase).filter(models_ai.AiGoldenPhrase.log_uuid == log_uuid).count() == 0
    assert ai_db.query(models_ai.AiNotification).filter(models_ai.AiNotification.log_uuid == log_uuid).count() == 0
    assert ai_db.query(models_ai.AiTask).filter(models_ai.AiTask.log_uuid == log_uuid).count() == 0
    ai_db.close()

    # 12. 验证历史补跑静默（不产生通知）与每日阅读奖励上限（read_daily_limit=1）
    hist_uuid = str(uuid.uuid4())
    mdb = MainSession()
    hist_log = models.Log(
        user_id=kid1.id,
        uuid=hist_uuid,
        title="旧日记静默",
        incident_date=datetime.datetime.now() - datetime.timedelta(days=10),
        mood_dino_id=1,
        content="以前的一次小散步。",
    )
    mdb.add(hist_log)
    mdb.commit()
    mdb.close()

    bf_start = client.post(
        "/api/admin/ai/backfill/start",
        headers=h["admin"],
        json={"scope": "all"},
    ).json()
    assert bf_start["enqueued_count"] == 1
    assert asyncio.run(worker.process_once(MainSession, AiSession)) == "completed"

    ai_db = AiSession()
    assert ai_db.query(models_ai.AiDiaryFeedback).filter(models_ai.AiDiaryFeedback.log_uuid == hist_uuid).count() == 1
    assert ai_db.query(models_ai.AiNotification).filter(models_ai.AiNotification.log_uuid == hist_uuid).count() == 0
    ai_db.close()

    # 今日已领满 1 篇，第二篇阅读达标不再发奖
    r_limit = client.post(
        f"/api/ai/feedback/{hist_uuid}/claim-read-reward",
        headers=h["kid1"],
        json={"read_seconds": 20, "scrolled_to_bottom": True},
    ).json()
    assert r_limit["claimed"] is False
    assert "领满" in r_limit["message"]
