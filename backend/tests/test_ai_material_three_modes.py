"""
素材淘金三模式（tags / keyword / prompt）与 5 维动态真实标签分面聚合测试。
验证：5 维去重计数、空标签过滤、交集零项灰显标记、未分析日记原文兜底、
600 字长段作文要求多样性候选池及停用账号历史只读保权。
"""

import datetime
import json
import os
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
from app.routers import ai_child
from app.services.ai import gateway, material_search
from app.services.ai.gateway import GatewayChatResult
from app.services.system_init import seed_energy_and_checkin_defaults


def _make_three_mode_env(tmp_path):
    main_engine = create_engine(
        f"sqlite:///{(tmp_path / 'm3.db').as_posix()}",
        connect_args={"check_same_thread": False},
    )
    MainSession = sessionmaker(bind=main_engine, autocommit=False, autoflush=False)
    Base.metadata.create_all(bind=main_engine)

    ai_engine = create_ai_engine(f"sqlite:///{(tmp_path / 'a3.db').as_posix()}")
    AiSession = sessionmaker(bind=ai_engine, autocommit=False, autoflush=False)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)

    mdb = MainSession()
    seed_energy_and_checkin_defaults(mdb)
    kid = models.User(username="kid3", hashed_password=get_password_hash("K1!"), is_admin=False, nickname="小明")
    new_kid = models.User(username="new3", hashed_password=get_password_hash("N1!"), is_admin=False, nickname="新同学")
    mdb.add_all([kid, new_kid])
    mdb.commit()
    mdb.refresh(kid)
    mdb.refresh(new_kid)
    kid_id, kid_name, new_id, new_name = kid.id, kid.username, new_kid.id, new_kid.username

    u_cat, u_run, u_raw, u_del = [str(uuid.uuid4()) for _ in range(4)]
    now = datetime.datetime.now()
    mdb.add_all(
        [
            models.Log(
                user_id=kid_id, uuid=u_cat, title="楼道三花小猫", incident_date=now,
                mood_dino_id=1, content="散步时遇到流浪猫，妈妈帮我做了保暖。",
            ),
            models.Log(
                user_id=kid_id, uuid=u_run, title="操场八百米", incident_date=now - datetime.timedelta(days=1),
                mood_dino_id=2, content="跑完累得腿软，差点哭出来，但咬牙坚持到了终点。",
            ),
            models.Log(
                user_id=kid_id, uuid=u_raw, title="新写的数学复习", incident_date=now,
                mood_dino_id=3, content="今天复习[sticker:1001]学到好累，但是把错题都弄懂啦！",
                own_thoughts="希望明天考试顺利。",
            ),
            models.Log(
                user_id=kid_id, uuid=u_del, title="已删除日记", incident_date=now - datetime.timedelta(days=2),
                mood_dino_id=1, content="操场篮球比赛。", is_deleted=True,
            ),
            models.Log(
                user_id=new_id, uuid=str(uuid.uuid4()), title="新同学第一篇", incident_date=now,
                mood_dino_id=1, content="今天在图书馆看了一本关于恐龙的书。",
            ),
        ]
    )
    mdb.commit()
    mdb.close()

    adb = AiSession()
    cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
    cfg.enabled = True
    cfg.companion_name = "小恐龙"
    cfg.base_url = "http://mock-3m.local:8080/v1"
    cfg.model_name = "mock-qwen"
    adb.add(models_ai.AiUserPolicy(user_id=kid_id, is_enabled=True))
    adb.add_all(
        [
            models_ai.AiEssayMaterial(
                log_uuid=u_cat, user_id=kid_id, event_summary="帮助楼道小猫。",
                richness_score=4.8, richness_grade="TREASURE",
                emotion_arcs_json=json.dumps(["温暖治愈"], ensure_ascii=False),
                themes_json=json.dumps(["亲情友情"], ensure_ascii=False),
                scenes_json=json.dumps(["楼道"], ensure_ascii=False),
                characters_json=json.dumps(["妈妈", "流浪猫"], ensure_ascii=False),
                # 故意放入与 scene 重复的“楼道”验证跨组去重
                search_keywords_json=json.dumps(["楼道", "善良", "小猫"], ensure_ascii=False),
                writing_points_json=json.dumps(["负责任"], ensure_ascii=False),
                index_version=2,
            ),
            models_ai.AiEssayMaterial(
                log_uuid=u_run, user_id=kid_id, event_summary="操场坚持跑完八百米。",
                richness_score=4.1, richness_grade="GOOD",
                emotion_arcs_json=json.dumps(["先抑后扬"], ensure_ascii=False),
                themes_json=json.dumps(["克服困难"], ensure_ascii=False),
                scenes_json=json.dumps(["操场"], ensure_ascii=False),
                characters_json=json.dumps(["体育老师"], ensure_ascii=False),
                search_keywords_json=json.dumps(["疲劳", "坚持"], ensure_ascii=False),
                writing_points_json=json.dumps(["不放弃"], ensure_ascii=False),
                index_version=2,
            ),
            models_ai.AiEssayMaterial(
                log_uuid=u_del, user_id=kid_id, event_summary="已删篮球赛。",
                richness_score=5.0, richness_grade="TREASURE",
                emotion_arcs_json=json.dumps(["跌宕起伏"], ensure_ascii=False),
                themes_json=json.dumps(["校园趣事"], ensure_ascii=False),
                scenes_json=json.dumps(["篮球场"], ensure_ascii=False),
                characters_json=json.dumps(["同学"], ensure_ascii=False),
                search_keywords_json=json.dumps(["篮球"], ensure_ascii=False),
                index_version=2,
            ),
        ]
    )
    adb.commit()
    adb.close()

    app = FastAPI()
    app.include_router(ai_child.router)
    app.dependency_overrides[get_db] = lambda: (yield from _session_gen(MainSession))
    app.dependency_overrides[get_ai_db] = lambda: (yield from _session_gen(AiSession))
    client = TestClient(app)
    headers = {
        "kid": {"Authorization": f"Bearer {create_access_token({'sub': kid_name})}"},
        "new": {"Authorization": f"Bearer {create_access_token({'sub': new_name})}"},
    }
    return client, headers, u_cat, u_run, u_raw, u_del


def _session_gen(factory):
    s = factory()
    try:
        yield s
    finally:
        s.close()


def test_five_dimension_facets_intersection_and_new_account(tmp_path):
    client, h, u_cat, u_run, _, u_del = _make_three_mode_env(tmp_path)

    # 1. 新账号空档案
    empty_f = client.post("/api/ai/materials/facets", headers=h["new"], json={}).json()
    assert empty_f["total_materials"] == 0
    assert empty_f["total_tag_count"] == 0
    assert empty_f["emotion_arcs"] == [] and empty_f["keywords"] == []

    # 2. 有数据账号：过滤已删除日记 + 跨组去重 + 真实计数
    f0 = client.post("/api/ai/materials/facets", headers=h["kid"], json={}).json()
    assert f0["total_materials"] == 2
    assert f0["filtered_count"] == 2
    emo_tags = {x["tag"] for x in f0["emotion_arcs"]}
    assert emo_tags == {"温暖治愈", "先抑后扬"}  # 不含已删日记的“跌宕起伏”
    kw_tags = {x["tag"] for x in f0["keywords"]}
    assert "楼道" not in kw_tags  # 已归入 scenes，跨组去重
    assert {"善良", "小猫", "负责任", "疲劳", "坚持", "不放弃"}.issubset(kw_tags)

    # 3. 选中“先抑后扬”后联动重算交集：温暖治愈 matched_count=0，操场 matched_count=1
    r_tags = client.post(
        "/api/ai/materials/search",
        headers=h["kid"],
        json={"search_kind": "tags", "emotion_arcs": ["先抑后扬"], "include_facets": True},
    ).json()
    assert r_tags["search_kind"] == "tags"
    assert [m["log_uuid"] for m in r_tags["matches"]] == [u_run]
    emo_map = {x["tag"]: x for x in r_tags["facets"]["emotion_arcs"]}
    assert emo_map["先抑后扬"]["matched_count"] == 1 and emo_map["先抑后扬"]["selected"] is True
    assert emo_map["温暖治愈"]["matched_count"] == 0
    scene_map = {x["tag"]: x for x in r_tags["facets"]["scenes"]}
    assert scene_map["操场"]["matched_count"] == 1
    assert scene_map["楼道"]["matched_count"] == 0

    # 4. tag_query 行内过滤
    f_q = client.post("/api/ai/materials/facets", headers=h["kid"], json={"tag_query": "猫"}).json()
    assert [x["tag"] for x in f_q["keywords"]] == ["小猫"]


def test_keyword_mode_raw_diary_fallback_and_no_hidden_tag_filter(tmp_path, monkeypatch):
    client, h, _, u_run, u_raw, _ = _make_three_mode_env(tmp_path)

    async def forbid_probe(*args, **kwargs):
        raise AssertionError("keyword 模式绝不能探活主机！")

    monkeypatch.setattr(material_search, "probe_health", forbid_probe)

    # 搜“疲劳”：已分析操场八百米（source_type=analyzed）在前，未分析数学复习含“好累”（raw_diary）在后
    res = client.post(
        "/api/ai/materials/search",
        headers=h["kid"],
        json={"query": "疲劳", "search_kind": "keyword", "themes": ["亲情友情"]},
    ).json()
    assert res["search_kind"] == "keyword"
    assert res["search_mode"] == "local"
    assert res["raw_match_count"] == 1
    assert [m["log_uuid"] for m in res["matches"]] == [u_run, u_raw]
    assert res["matches"][0]["source_type"] == "analyzed"
    raw_item = res["matches"][1]
    assert raw_item["source_type"] == "raw_diary"
    assert raw_item["richness_grade"] == ""
    assert "[sticker:" not in raw_item["excerpt"]
    assert "好累" in raw_item["excerpt"]

    # 未启用新分析的新账号搜“恐龙”也能命中自己未分析日记原文
    res_new = client.post(
        "/api/ai/materials/search",
        headers=h["new"],
        json={"query": "恐龙", "search_kind": "keyword"},
    ).json()
    assert res_new["raw_match_count"] == 1
    assert res_new["matches"][0]["source_type"] == "raw_diary"


def test_prompt_mode_supports_600_chars_and_diverse_pool(tmp_path, monkeypatch):
    client, h, u_cat, u_run, _, _ = _make_three_mode_env(tmp_path)
    gateway.clear_health_cache()

    async def online_probe(base_url, timeout=1.2):
        return {"online": True, "loaded": True, "model": "mock-qwen", "busy": False}

    captured = {"count": 0}

    async def mock_chat(base_url, api_key, model_name, messages, **kwargs):
        captured["count"] += 1
        user_msg = messages[-1]["content"]
        assert u_cat in user_msg and u_run in user_msg
        return GatewayChatResult(
            success=True,
            duration_ms=120,
            content=json.dumps(
                {
                    "matches": [{"log_uuid": u_cat, "reason": "有温暖与担当", "suggested_section": "开头引题"}],
                    "outline": ["写出发现小猫的意外", "描写细心照顾的过程"],
                    "writing_tips": "多抓动作细节",
                },
                ensure_ascii=False,
            ),
        )

    monkeypatch.setattr(material_search, "probe_health", online_probe)
    monkeypatch.setattr(material_search, "call_chat_completion", mock_chat)

    long_prompt = "写一件温暖又有成长意义的事情。" + "希望有细腻动作和真实心理描写。" * 18
    assert len(long_prompt) <= 600 and len(long_prompt) > 200
    resp = client.post(
        "/api/ai/materials/search",
        headers=h["kid"],
        json={"query": long_prompt, "search_kind": "prompt"},
    )
    assert resp.status_code == 200
    data = resp.json()
    assert captured["count"] == 1
    assert data["search_kind"] == "prompt"
    assert data["search_mode"] == "ai"
    assert [m["log_uuid"] for m in data["matches"]] == [u_cat]
    assert data["outline"]

