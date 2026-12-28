"""
素材淘金精准检索 v2、平滑迁移、受控主标签与扩展词库、探活短缓存、并发互斥锁、
以及旧索引静默升级重跑与终身单次阅读蛋能量奖励红线测试。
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
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models, models_ai
from app.ai_database import create_ai_engine, get_ai_db, init_ai_database
from app.auth import create_access_token, get_password_hash
from app.database import Base, get_db
from app.routers import admin_ai, ai_child
from app.services.ai import gateway, material_search
from app.services.ai.gateway import GatewayChatResult
from app.services.ai.material_taxonomy import (
    STANDARD_EMOTION_ARCS,
    STANDARD_THEMES,
    extract_search_terms,
    normalize_emotion_arcs,
    normalize_themes,
    score_material_candidate,
)
from app.services.ai.task_queue import start_admin_backfill
from app.services.ai.worker import AiTaskWorker
from app.services.system_init import seed_energy_and_checkin_defaults


def test_legacy_ai_db_schema_migration_is_idempotent(tmp_path):
    ai_url = f"sqlite:///{(tmp_path / 'legacy_ai.db').as_posix()}"
    eng = create_ai_engine(ai_url)
    # 模拟旧版无 search_keywords_json / index_version 的表结构并预置 1 条旧数据
    with eng.begin() as conn:
        conn.execute(
            text(
                """
                CREATE TABLE ai_essay_materials (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    log_uuid VARCHAR(64) UNIQUE NOT NULL,
                    user_id INTEGER NOT NULL,
                    event_summary TEXT NOT NULL DEFAULT '',
                    richness_score FLOAT NOT NULL DEFAULT 0.0,
                    richness_grade VARCHAR(16) NOT NULL DEFAULT 'NORMAL',
                    dimension_scores_json TEXT NOT NULL DEFAULT '{}',
                    emotion_arcs_json TEXT NOT NULL DEFAULT '[]',
                    themes_json TEXT NOT NULL DEFAULT '[]',
                    key_details_json TEXT NOT NULL DEFAULT '[]',
                    skip_fluff_hints_json TEXT NOT NULL DEFAULT '[]',
                    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """
            )
        )
        conn.execute(
            text(
                "INSERT INTO ai_essay_materials (log_uuid, user_id, event_summary, richness_score, richness_grade) "
                "VALUES ('old-log-1', 1, '旧版摘要', 4.2, 'TREASURE')"
            )
        )

    SF = sessionmaker(autocommit=False, autoflush=False, bind=eng)
    init_ai_database(target_engine=eng, session_factory=SF)
    init_ai_database(target_engine=eng, session_factory=SF)

    db = SF()
    row = db.query(models_ai.AiEssayMaterial).filter_by(log_uuid="old-log-1").first()
    assert row is not None
    assert row.event_summary == "旧版摘要"
    assert row.search_keywords_json == "[]"
    assert row.scenes_json == "[]"
    assert row.characters_json == "[]"
    assert row.writing_points_json == "[]"
    assert row.index_version == 1
    db.close()
    eng.dispose()


def test_taxonomy_normalization_segmentation_and_zero_miss_gate():
    arcs = normalize_emotion_arcs(["一波三折", "暖心感动", "跌宕起伏", "随意乱编标签"])
    assert set(arcs).issubset(set(STANDARD_EMOTION_ARCS))
    assert "跌宕起伏" in arcs
    assert "温暖治愈" in arcs

    themes = normalize_themes(["生命教育", "校园", "友谊", "完全不存在的主题"])
    assert set(themes).issubset(set(STANDARD_THEMES))
    assert "成长感悟" in themes
    assert "校园趣事" in themes
    assert "亲情友情" in themes

    primary, synonyms = extract_search_terms("心情跌宕起伏的故事")
    assert "跌宕起伏" in primary

    primary_tired, syn_tired = extract_search_terms("疲劳")
    assert "疲劳" in primary_tired
    assert "累" in syn_tired or "疲惫" in syn_tired

    # 无关高分日记必须被淘汰（返回 None）
    miss_score, miss_terms = score_material_candidate(
        primary_terms=primary_tired,
        synonym_terms=syn_tired,
        fts_hit=False,
        richness_score=5.0,
        emotion_arcs=["温暖治愈"],
        themes=["亲情友情"],
        search_keywords=["小猫", "善良"],
        scenes=["楼道"],
        characters=["流浪猫"],
        writing_points=["负责任"],
        event_summary="楼道里的三花小猫得到了照顾。",
        key_details=["给小猫保暖"],
        log_title="楼道里的三花小猫",
        clean_content="散步时发现一只小猫。",
        own_thoughts="想养它。",
        theme_filter=None,
        emotion_filter=None,
    )
    assert miss_score is None
    assert miss_terms == []

    # 同义词命中正文中的“累得腿软”必须成功召回
    hit_score, hit_terms = score_material_candidate(
        primary_terms=primary_tired,
        synonym_terms=syn_tired,
        fts_hit=False,
        richness_score=3.5,
        emotion_arcs=["先抑后扬"],
        themes=["克服困难"],
        search_keywords=[],
        scenes=[],
        characters=[],
        writing_points=[],
        event_summary="体育课跑完了八百米。",
        key_details=[],
        log_title="操场上的奔跑",
        clean_content="跑完八百米累得腿软。",
        own_thoughts="",
        theme_filter=None,
        emotion_filter=None,
    )
    assert hit_score is not None and hit_score > 0
    assert hit_terms


def test_probe_health_cache_and_force_refresh(monkeypatch):
    gateway.clear_health_cache()
    calls = {"n": 0}

    async def fake_probe(base_url, timeout=1.2):
        calls["n"] += 1
        snap = {"online": True, "loaded": True, "model": f"m-{calls['n']}", "busy": False, "error": None}
        gateway.record_health_snapshot(base_url, snap)
        return snap

    monkeypatch.setattr(gateway, "probe_health", fake_probe)

    res1 = asyncio.run(gateway.probe_health_cached("http://cache-test.local:8080/v1", ttl_seconds=15.0))
    res2 = asyncio.run(gateway.probe_health_cached("http://cache-test.local:8080/v1", ttl_seconds=15.0))
    assert calls["n"] == 1
    assert res1["model"] == "m-1" and res2["model"] == "m-1"

    res3 = asyncio.run(
        gateway.probe_health_cached("http://cache-test.local:8080/v1", ttl_seconds=15.0, force_refresh=True)
    )
    assert calls["n"] == 2
    assert res3["model"] == "m-2"
    gateway.clear_health_cache()


def _make_v2_env(tmp_path):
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
    admin = models.User(username="adm", hashed_password=get_password_hash("A1!"), is_admin=True, nickname="家长")
    kid = models.User(username="kid", hashed_password=get_password_hash("K1!"), is_admin=False, nickname="小明", egg_energy=50)
    mdb.add_all([admin, kid])
    mdb.commit()
    mdb.refresh(admin)
    mdb.refresh(kid)
    kid_id = kid.id
    kid_username = kid.username
    admin_username = admin.username

    cat_uuid = str(uuid.uuid4())
    run_uuid = str(uuid.uuid4())
    v2_uuid = str(uuid.uuid4())
    now = datetime.datetime.now()
    mdb.add_all(
        [
            models.Log(
                user_id=kid_id,
                uuid=cat_uuid,
                title="楼道里的三花小猫",
                incident_date=now,
                mood_dino_id=1,
                content="散步时发现一只流浪小猫，为它做了保暖。",
            ),
            models.Log(
                user_id=kid_id,
                uuid=run_uuid,
                title="八百米测试",
                incident_date=now - datetime.timedelta(days=1),
                mood_dino_id=2,
                content="跑完以后我累得腿软，差点坐在操场地上。",
                own_thoughts="虽然太累了但还是坚持下来了。",
            ),
            models.Log(
                user_id=kid_id,
                uuid=v2_uuid,
                title="已经是新版索引",
                incident_date=now - datetime.timedelta(days=2),
                mood_dino_id=3,
                content="开心的一天。",
            ),
        ]
    )
    mdb.commit()
    mdb.close()

    adb = AiSession()
    cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
    cfg.enabled = True
    cfg.companion_name = "小恐龙"
    cfg.base_url = "http://mock-v2.local:8080/v1"
    cfg.model_name = "mock-qwen4"
    cfg.read_reward_energy = 5
    cfg.read_min_seconds = 10
    cfg.read_daily_limit = 5
    adb.add(models_ai.AiUserPolicy(user_id=kid_id, is_enabled=True))
    adb.add_all(
        [
            models_ai.AiDiaryFeedback(log_uuid=cat_uuid, user_id=kid_id, summary="温暖", is_read=True, reward_claimed=True, reward_amount=5),
            models_ai.AiDiaryFeedback(log_uuid=run_uuid, user_id=kid_id, summary="坚持", is_read=True, reward_claimed=True, reward_amount=5),
            models_ai.AiDiaryFeedback(log_uuid=v2_uuid, user_id=kid_id, summary="开心", is_read=True, reward_claimed=True, reward_amount=5),
            models_ai.AiEssayMaterial(
                log_uuid=cat_uuid,
                user_id=kid_id,
                event_summary="散步帮助流浪小猫。",
                richness_score=4.9,
                richness_grade="TREASURE",
                emotion_arcs_json=json.dumps(["温暖治愈"], ensure_ascii=False),
                themes_json=json.dumps(["亲情友情"], ensure_ascii=False),
                index_version=1,
            ),
            models_ai.AiEssayMaterial(
                log_uuid=run_uuid,
                user_id=kid_id,
                event_summary="体育课完成了测试。",
                richness_score=3.2,
                richness_grade="NORMAL",
                emotion_arcs_json=json.dumps(["先抑后扬"], ensure_ascii=False),
                themes_json=json.dumps(["克服困难"], ensure_ascii=False),
                index_version=1,
            ),
            models_ai.AiEssayMaterial(
                log_uuid=v2_uuid,
                user_id=kid_id,
                event_summary="开心的一天。",
                richness_score=3.0,
                richness_grade="NORMAL",
                emotion_arcs_json=json.dumps(["开心得意"], ensure_ascii=False),
                themes_json=json.dumps(["生活感悟"], ensure_ascii=False),
                search_keywords_json=json.dumps(["快乐", "开心"], ensure_ascii=False),
                index_version=2,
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
    headers = {
        "admin": {"Authorization": f"Bearer {create_access_token({'sub': admin_username})}"},
        "kid": {"Authorization": f"Bearer {create_access_token({'sub': kid_username})}"},
    }
    return client, headers, kid_id, cat_uuid, run_uuid, v2_uuid, MainSession, AiSession


def test_dual_mode_search_precision_and_no_irrelevant_backfill(tmp_path, monkeypatch):
    client, h, kid_id, cat_uuid, run_uuid, v2_uuid, MainSession, AiSession = _make_v2_env(tmp_path)
    gateway.clear_health_cache()

    # 1. local 模式绝不触发探活
    probe_called = {"n": 0}

    async def fail_if_called(base_url, timeout=1.2):
        probe_called["n"] += 1
        return {"online": False, "loaded": False}

    monkeypatch.setattr(material_search, "probe_health", fail_if_called)

    # 搜“疲劳”应命中原文含“累得腿软”的八百米测试，绝不吐出三花小猫
    r_tired = client.post("/api/ai/materials/search", headers=h["kid"], json={"query": "疲劳", "mode": "local"})
    assert r_tired.status_code == 200
    d_tired = r_tired.json()
    assert probe_called["n"] == 0
    assert d_tired["search_mode"] == "local"
    assert [m["log_uuid"] for m in d_tired["matches"]] == [run_uuid]
    assert d_tired["matches"][0]["matched_terms"]

    # 搜无关乱码词必须返回空数组，绝不吐出高分三花小猫
    r_miss = client.post("/api/ai/materials/search", headers=h["kid"], json={"query": "外星飞船宇宙战舰", "mode": "local"})
    assert r_miss.status_code == 200
    d_miss = r_miss.json()
    assert d_miss["matches"] == []
    assert d_miss["degraded_message"]

    # 无关键词纯受控主标签筛选
    r_tag = client.post("/api/ai/materials/search", headers=h["kid"], json={"query": "", "emotion_arc": "温暖治愈", "mode": "local"})
    assert r_tag.status_code == 200
    assert [m["log_uuid"] for m in r_tag.json()["matches"]] == [cat_uuid]

    # 既无关键词也无标签 返回 400
    assert client.post("/api/ai/materials/search", headers=h["kid"], json={"query": "   ", "mode": "local"}).status_code == 400

    # 2. 状态接口离线感知与去“AI”文案校验
    async def offline_probe(base_url, timeout=1.2):
        return {"online": False, "loaded": False, "error": "offline"}

    monkeypatch.setattr(gateway, "probe_health", offline_probe)
    st_off = client.get("/api/ai/status?refresh_host=true", headers=h["kid"]).json()
    assert st_off["ai_search_available"] is False
    assert st_off["host_online"] is False
    assert not re.search(r"(?<![A-Za-z0-9_])AI(?![A-Za-z0-9_])", st_off["ai_unavailable_hint"] or "")

    # 3. ai 模式：模型诚实返回空 matches 时禁止回填 local_top
    async def online_probe(base_url, timeout=1.2):
        return {"online": True, "loaded": True, "model": "mock-qwen4", "busy": False}

    async def empty_llm_chat(base_url, api_key, model_name, messages, **kwargs):
        return GatewayChatResult(
            success=True,
            duration_ms=200,
            content=json.dumps({"matches": [], "outline": [], "writing_tips": "试试换个词找找吧！"}, ensure_ascii=False),
        )

    monkeypatch.setattr(material_search, "probe_health", online_probe)
    monkeypatch.setattr(material_search, "call_chat_completion", empty_llm_chat)

    r_ai_empty = client.post("/api/ai/materials/search", headers=h["kid"], json={"query": "疲劳", "mode": "ai"}).json()
    assert r_ai_empty["search_mode"] == "ai"
    assert r_ai_empty["matches"] == []
    assert "换个词" in (r_ai_empty["degraded_message"] or "")

    # 4. 单用户深度并发锁：正在进行中时阻止重复请求
    material_search._IN_FLIGHT_AI_SEARCH_USERS.add(kid_id)
    try:
        r_dup = client.post("/api/ai/materials/search", headers=h["kid"], json={"query": "疲劳", "mode": "ai"}).json()
        assert r_dup["degraded"] is True
        assert "稍等" in (r_dup["degraded_message"] or "")
    finally:
        material_search._IN_FLIGHT_AI_SEARCH_USERS.discard(kid_id)

    # 5. outdated_index 仅入队 index_version < 2 的 2 篇老日记，重跑后不发通知、不重置领奖态、不二次发奖
    mdb = MainSession()
    adb = AiSession()
    bf_res = start_admin_backfill(mdb, adb, scope="outdated_index")
    assert bf_res["enqueued_count"] == 2
    assert bf_res["skipped_count"] == 1
    queued_uuids = {t.log_uuid for t in adb.query(models_ai.AiTask).all()}
    assert queued_uuids == {cat_uuid, run_uuid}
    assert v2_uuid not in queued_uuids
    mdb.close()
    adb.close()

    async def upgrade_chat(base_url, api_key, model_name, messages, **kwargs):
        return GatewayChatResult(
            success=True,
            duration_ms=100,
            content=json.dumps(
                {
                    "feedback": {"summary": "升级摘要", "issues": [], "prompts": [], "deep_discussion": None, "badges": []},
                    "material": {
                        "event_summary": "升级后梗概",
                        "dimension_scores": {k: 4 for k in ("literary", "storytelling", "novelty", "fun", "life_wisdom", "golden_expressions", "logic_coherence", "emotional_tension", "detail_richness", "topic_transferability")},
                        "emotion_arcs": ["先抑后扬"],
                        "themes": ["克服困难"],
                        "search_keywords": ["疲劳", "疲惫", "累坏了"],
                        "scenes": ["操场"],
                        "characters": ["我"],
                        "writing_points": ["坚持"],
                        "key_details": ["腿软"],
                        "skip_fluff_hints": [],
                    },
                    "golden_phrases": [],
                },
                ensure_ascii=False,
            ),
        )

    monkeypatch.setattr("app.services.ai.worker.probe_health", online_probe)
    monkeypatch.setattr("app.services.ai.analyzer.call_chat_completion", upgrade_chat)

    worker = AiTaskWorker()
    assert asyncio.run(worker.process_once(MainSession, AiSession)) == "completed"
    assert asyncio.run(worker.process_once(MainSession, AiSession)) == "completed"

    adb = AiSession()
    assert adb.query(models_ai.AiNotification).count() == 0
    upgraded_run = adb.query(models_ai.AiEssayMaterial).filter_by(log_uuid=run_uuid).first()
    assert upgraded_run.index_version == 2
    assert "疲劳" in upgraded_run.search_keywords_json
    fb_run = adb.query(models_ai.AiDiaryFeedback).filter_by(log_uuid=run_uuid).first()
    assert fb_run.is_read is True and fb_run.reward_claimed is True and fb_run.reward_amount == 5
    adb.close()

    # 再次阅读领奖必须被拒绝（终身最多 1 次）
    claim_again = client.post(
        f"/api/ai/feedback/{run_uuid}/claim-read-reward",
        headers=h["kid"],
        json={"read_seconds": 30, "scrolled_to_bottom": True},
    ).json()
    assert claim_again["claimed"] is False
    assert claim_again["already_claimed"] is True

    # 6. 管理端脱敏看板：验证已定稿/再次分析过/运行队列中统计口径与零内容泄露
    adb = AiSession()
    # 给 run_uuid 再补一条历史 completed 记录，验证其被统计为“再次分析过”
    adb.add_all(
        [
            models_ai.AiTask(
                log_uuid=run_uuid,
                user_id=kid_id,
                priority=100,
                source="new_log",
                content_hash="h-old",
                status="completed",
            ),
            models_ai.AiTask(
                log_uuid=v2_uuid,
                user_id=kid_id,
                priority=10,
                source="admin_backfill",
                content_hash="h-running",
                status="running",
                started_at=datetime.datetime.now() - datetime.timedelta(seconds=12),
            ),
        ]
    )
    adb.commit()
    adb.close()

    m_resp = client.get("/api/admin/ai/metrics", headers=h["admin"])
    assert m_resp.status_code == 200
    raw_m = m_resp.text
    assert "楼道里的三花小猫" not in raw_m
    assert "跑完以后我累得腿软" not in raw_m
    m = m_resp.json()
    assert m["analyzed_diary_count"] == 3
    assert m["upgraded_index_count"] == 3
    assert m["outdated_index_count"] == 0
    assert m["finalized_diary_count"] == 2
    assert m["reanalyzed_diary_count"] == 1
    assert m["in_queue_diary_count"] == 1
    assert m["queue_running"] == 1
    assert m["running_task_source"] == "admin_backfill"
    assert m["running_elapsed_seconds"] >= 10
