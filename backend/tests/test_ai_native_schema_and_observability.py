"""
原生带上限 JSON Schema、三态 json_output_mode、温度防呆、脱敏归因指标（D1）、
随机重试避开已失败模板（D2）、truncated_json 分类（D4）、看板隐性抖动与 7 天模板健康表（D7）
以及关键词/徽章顿号粘连清洗专项测试。
"""

import asyncio
import datetime
import json
import os
import sys

import httpx
import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models, models_ai
from app.ai_database import create_ai_engine, get_ai_db, init_ai_database
from app.auth import create_access_token, get_password_hash
from app.database import Base, get_db
from app.main import app
from app.services.ai.analyzer import analyze_diary_task
from app.services.ai.analyzer_normalizer import normalize_split_str_list, normalize_str_list
from app.services.ai.config_service import get_or_init_config, serialize_service_config
from app.services.ai.gateway import call_chat_completion, run_connection_test
from app.services.ai.gateway_options import (
    InferenceOptions,
    apply_inference_options_to_body,
    normalize_json_output_mode,
    resolve_json_output_mode,
)
from app.services.ai.material_search import search_essay_materials
from app.services.ai.material_taxonomy import normalize_keyword_list
from app.services.ai.metrics_recorder import (
    append_failed_template_id,
    parse_failed_template_ids,
    record_ai_run_metric,
)
from app.services.ai.metrics_service import build_ai_metrics_dashboard
from app.services.ai.output_schemas import (
    build_diary_analysis_schema,
    build_material_search_schema,
    build_photo_play_schema,
)
from app.services.ai.photo_play_service import generate_or_get_photo_play
from app.services.ai.prompt_template_service import pick_random_template

_REAL_ASYNC_CLIENT = httpx.AsyncClient


def _make_client_factory(handler):
    class _FakeAsyncClient:
        def __init__(self, *args, **kwargs):
            self._inner = _REAL_ASYNC_CLIENT(transport=httpx.MockTransport(handler))

        async def __aenter__(self):
            return self._inner

        async def __aexit__(self, exc_type, exc, tb):
            await self._inner.aclose()

    return _FakeAsyncClient


def _assert_bounded_schema(node, seen_ids=None, path="$"):
    """递归校验 Schema 全部对象禁额外键、数组有 maxItems、字符串有 maxLength 且无共享可变 dict。"""
    if seen_ids is None:
        seen_ids = set()
    if isinstance(node, dict):
        assert id(node) not in seen_ids, f"检测到共享可变 dict: {path}"
        seen_ids.add(id(node))
        t = node.get("type")
        if t == "object":
            assert node.get("additionalProperties") is False, f"{path} 缺少 additionalProperties: false"
            props = node.get("properties") or {}
            assert set(node.get("required") or []) == set(props.keys()), f"{path} required 与 properties 不一致"
            for k, v in props.items():
                _assert_bounded_schema(v, seen_ids, f"{path}.{k}")
        elif t == "array":
            assert isinstance(node.get("maxItems"), int) and node["maxItems"] > 0, f"{path} 缺少 maxItems"
            _assert_bounded_schema(node["items"], seen_ids, f"{path}[]")
        elif t == "string":
            assert isinstance(node.get("maxLength"), int) and node["maxLength"] > 0, f"{path} 缺少 maxLength"
        elif "anyOf" in node:
            for idx, branch in enumerate(node["anyOf"]):
                _assert_bounded_schema(branch, seen_ids, f"{path}.anyOf[{idx}]")


def test_output_schemas_all_variants_bounded_and_isolated():
    diary_text = build_diary_analysis_schema(has_images=False)
    assert diary_text["type"] == "json_schema"
    assert diary_text["json_schema"]["name"] == "diary_analysis_text"
    assert "photo_plays" not in diary_text["json_schema"]["schema"]["properties"]
    _assert_bounded_schema(diary_text["json_schema"]["schema"])

    diary_vis = build_diary_analysis_schema(has_images=True)
    assert diary_vis["json_schema"]["name"] == "diary_analysis_vision"
    assert "photo_plays" in diary_vis["json_schema"]["schema"]["required"]
    assert diary_vis["json_schema"]["schema"]["properties"]["photo_plays"]["minItems"] == 1
    assert list(diary_vis["json_schema"]["schema"]["properties"]["photo_plays"]["items"]["properties"].keys())[-1] == "skip_play"
    _assert_bounded_schema(diary_vis["json_schema"]["schema"])

    mat_schema = build_material_search_schema()
    assert mat_schema["json_schema"]["name"] == "material_search"
    _assert_bounded_schema(mat_schema["json_schema"]["schema"])

    for mode, expected_keys in (
        ("voice", {"speaker", "reactions"}),
        ("detective", {"clue", "reactions"}),
        ("encyclopedia", {"card_type", "stars", "fun_fact"}),
        ("mini_story", {"mood_tag"}),
        ("unknown_mode", {"mood_tag"}),
    ):
        pp = build_photo_play_schema(mode)
        assert list(pp["json_schema"]["schema"]["properties"].keys())[-1] == "skip_play"
        extra = pp["json_schema"]["schema"]["properties"]["extra"]
        assert set(extra["properties"].keys()) == expected_keys
        if mode in ("mini_story", "unknown_mode"):
            assert extra["properties"]["mood_tag"]["enum"] == ["日常", "幽默", "温馨", "小吐槽"]
        _assert_bounded_schema(pp["json_schema"]["schema"])


def test_gateway_options_three_states_and_health_temp_guard(monkeypatch):
    assert normalize_json_output_mode("json_schema") == "json_schema"
    assert normalize_json_output_mode("invalid") is None
    assert resolve_json_output_mode("", True) == "json_object"
    assert resolve_json_output_mode("", False) == "off"

    # 向后兼容旧布尔构造
    legacy_opts = InferenceOptions(use_json_format=True)
    assert legacy_opts.json_output_mode == "json_object"
    assert legacy_opts.use_json_format is True

    base = {"model": "m", "messages": [], "max_tokens": 1024, "temperature": 0.35, "stream": False}
    schema = build_material_search_schema()

    # off 不注入
    b_off = apply_inference_options_to_body(base, InferenceOptions(json_output_mode="off"), expect_json=True, response_schema=schema)
    assert "response_format" not in b_off

    # json_schema 有 schema 用 schema，缺省回退 json_object
    b_schema = apply_inference_options_to_body(base, InferenceOptions(json_output_mode="json_schema"), expect_json=True, response_schema=schema)
    assert b_schema["response_format"] == schema
    b_fallback = apply_inference_options_to_body(base, InferenceOptions(json_output_mode="json_schema"), expect_json=True, response_schema=None)
    assert b_fallback["response_format"] == {"type": "json_object"}

    # extra_body.response_format 显式覆盖优先
    custom_rf = {"type": "json_object"}
    b_override = apply_inference_options_to_body(
        base,
        InferenceOptions(json_output_mode="json_schema", extra_body={"response_format": custom_rf}),
        expect_json=True,
        response_schema=schema,
    )
    assert b_override["response_format"] == custom_rf

    # apply_temp_floor=False（健康自检）忽略 extra_body.temperature 覆盖且不注入 response_format
    opts_temp = InferenceOptions(
        json_output_mode="json_schema",
        temperature_min=0.7,
        extra_body={"temperature": 0.9, "repeat_penalty": 1.05},
    )
    b_diag = apply_inference_options_to_body(
        {**base, "temperature": 0.0}, opts_temp, expect_json=False, apply_temp_floor=False, response_schema=schema
    )
    assert "response_format" not in b_diag
    assert b_diag["temperature"] == 0.0
    assert b_diag["repeat_penalty"] == 1.05

    # call_chat_completion 回传实际 effective_temperature（含 temperature_min 保底）
    seen_bodies = []

    def ok_handler(request):
        seen_bodies.append(json.loads(request.content.decode("utf-8")))
        return httpx.Response(
            200,
            json={"choices": [{"finish_reason": "stop", "message": {"content": '{"ok": true}'}}], "usage": {"prompt_tokens": 10, "completion_tokens": 5}},
        )

    monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", _make_client_factory(ok_handler))
    res = asyncio.run(
        call_chat_completion(
            "http://mock-g:8081/v1", "sk-x", "m-qwen", [{"role": "user", "content": "hi"}],
            temperature=0.35, inference_options=InferenceOptions(json_output_mode="json_schema", temperature_min=0.6),
            expect_json=True, response_schema=schema,
        )
    )
    assert res.effective_temperature == 0.6
    assert seen_bodies[0]["response_format"] == schema


def test_legacy_db_migration_and_legacy_profile_json_compat(tmp_path, monkeypatch):
    prof_dir = tmp_path / "profiles"
    prof_dir.mkdir(parents=True, exist_ok=True)
    monkeypatch.setenv("DINOROAR_AI_MODEL_PROFILES_DIR", str(prof_dir))

    # 构造不含 json_output_mode / failed_template_ids / 6 归因列的旧版 AI 库
    ai_file = tmp_path / "legacy_ai.db"
    main_file = tmp_path / "main.db"
    main_eng = create_engine(f"sqlite:///{main_file.as_posix()}", connect_args={"check_same_thread": False})
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_eng)
    Base.metadata.create_all(bind=main_eng)

    eng = create_ai_engine(f"sqlite:///{ai_file.as_posix()}")
    with eng.begin() as conn:
        conn.execute(text(
            """CREATE TABLE ai_service_configs (
                id INTEGER PRIMARY KEY, enabled BOOLEAN NOT NULL DEFAULT 0,
                companion_name VARCHAR(32) NOT NULL DEFAULT '小恐龙',
                base_url VARCHAR(255) NOT NULL DEFAULT 'http://mock:8081/v1',
                api_key VARCHAR(255) NOT NULL DEFAULT '',
                model_name VARCHAR(128) NOT NULL DEFAULT 'old-m',
                image_analysis_enabled BOOLEAN NOT NULL DEFAULT 0,
                default_style_level VARCHAR(32) NOT NULL DEFAULT 'L2_GUIDED',
                read_reward_energy INTEGER NOT NULL DEFAULT 5,
                read_min_seconds INTEGER NOT NULL DEFAULT 15,
                read_daily_limit INTEGER NOT NULL DEFAULT 3,
                max_concurrency INTEGER NOT NULL DEFAULT 1,
                normal_cooldown_seconds INTEGER NOT NULL DEFAULT 5,
                backfill_cooldown_seconds INTEGER NOT NULL DEFAULT 20,
                offline_probe_interval_seconds INTEGER NOT NULL DEFAULT 180,
                max_tokens INTEGER NOT NULL DEFAULT 6144,
                request_timeout_seconds INTEGER NOT NULL DEFAULT 180,
                backfill_paused BOOLEAN NOT NULL DEFAULT 0,
                active_profile_key VARCHAR(128) NOT NULL DEFAULT 'legacy-prof',
                thinking_mode VARCHAR(16) NOT NULL DEFAULT 'default',
                use_json_format BOOLEAN NOT NULL DEFAULT 1,
                temperature_min FLOAT,
                extra_body_json TEXT NOT NULL DEFAULT '{}',
                updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
            )"""
        ))
        conn.execute(text("INSERT INTO ai_service_configs(id, enabled) VALUES (1, 1)"))
        conn.execute(text(
            """CREATE TABLE ai_tasks (
                id INTEGER PRIMARY KEY, log_uuid VARCHAR(64) NOT NULL, user_id INTEGER NOT NULL,
                priority INTEGER NOT NULL DEFAULT 100, source VARCHAR(32) NOT NULL DEFAULT 'new_log',
                content_hash VARCHAR(64) NOT NULL DEFAULT '', status VARCHAR(24) NOT NULL DEFAULT 'pending',
                retry_count INTEGER NOT NULL DEFAULT 0, max_retries INTEGER NOT NULL DEFAULT 3,
                last_error TEXT, next_run_at DATETIME,
                created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                started_at DATETIME, finished_at DATETIME
            )"""
        ))
        conn.execute(text("INSERT INTO ai_tasks(id, log_uuid, user_id) VALUES (10001, 'old-lu', 1)"))
        conn.execute(text(
            """CREATE TABLE ai_run_metrics (
                id INTEGER PRIMARY KEY, task_id INTEGER, user_id INTEGER,
                task_type VARCHAR(32) NOT NULL DEFAULT 'diary_analysis',
                duration_ms INTEGER NOT NULL DEFAULT 0, prompt_tokens INTEGER NOT NULL DEFAULT 0,
                completion_tokens INTEGER NOT NULL DEFAULT 0, reasoning_tokens INTEGER NOT NULL DEFAULT 0,
                is_truncated BOOLEAN NOT NULL DEFAULT 0, http_status INTEGER NOT NULL DEFAULT 0,
                success BOOLEAN NOT NULL DEFAULT 0, error_category VARCHAR(64),
                created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
            )"""
        ))
        conn.execute(text("INSERT INTO ai_run_metrics(id, task_id, success) VALUES (16001, 10001, 1)"))

    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=eng)
    init_ai_database(target_engine=eng, session_factory=AiSession)

    # 写入仅含 use_json_format: true（无 json_output_mode）的旧版模板 JSON
    (prof_dir / "legacy-prof.json").write_text(
        json.dumps({
            "schema_version": 1, "profile_key": "legacy-prof", "profile_name": "旧模板",
            "base_url": "http://mock:8081/v1", "api_key": "", "model_name": "old-m",
            "use_json_format": True,
        }, ensure_ascii=False),
        encoding="utf-8",
    )

    mdb, adb = MainSession(), AiSession()
    try:
        admin = models.User(username="adm_mig", hashed_password=get_password_hash("pw"), is_admin=True)
        mdb.add(admin)
        mdb.commit()
        adm_h = {"Authorization": f"Bearer {create_access_token({'sub': admin.username})}"}

        cfg_dto = serialize_service_config(mdb, adb)
        assert cfg_dto.json_output_mode == "json_object"
        assert cfg_dto.use_json_format is True

        old_task = adb.query(models_ai.AiTask).filter(models_ai.AiTask.id == 10001).first()
        assert old_task is not None and old_task.failed_template_ids is None
        old_metric = adb.query(models_ai.AiRunMetric).filter(models_ai.AiRunMetric.id == 16001).first()
        assert old_metric is not None and old_metric.template_id is None

        app.dependency_overrides[get_db] = lambda: mdb
        app.dependency_overrides[get_ai_db] = lambda: adb
        client = TestClient(app)

        # 旧模板文件兼容推导且无虚假漂移
        lst = client.get("/api/admin/ai/model-profiles", headers=adm_h).json()
        assert lst["active_profile_modified"] is False
        assert lst["active_profile_diff"] == []
        assert lst["items"][0]["json_output_mode"] == "json_object"

        # 切换运行态为 json_schema -> diff 仅含 json_output_mode 一条，不重复报 use_json_format
        assert client.put("/api/admin/ai/config", headers=adm_h, json={"json_output_mode": "json_schema"}).status_code == 200
        lst2 = client.get("/api/admin/ai/model-profiles", headers=adm_h).json()
        diff_fields = [d["field"] for d in lst2["active_profile_diff"]]
        assert diff_fields == ["json_output_mode"]
    finally:
        app.dependency_overrides.clear()
        mdb.close()
        adb.close()
        main_eng.dispose()
        eng.dispose()


def test_analyzer_d1_d2_d4_photo_play_and_material_search(tmp_path, monkeypatch):
    main_eng = create_engine(f"sqlite:///{(tmp_path / 'm.db').as_posix()}", connect_args={"check_same_thread": False})
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_eng)
    Base.metadata.create_all(bind=main_eng)
    ai_eng = create_ai_engine(f"sqlite:///{(tmp_path / 'a.db').as_posix()}")
    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=ai_eng)
    init_ai_database(target_engine=ai_eng, session_factory=AiSession)

    mdb, adb = MainSession(), AiSession()
    try:
        kid = models.User(username="kid_obs", hashed_password=get_password_hash("pw"), is_admin=False)
        mdb.add(kid)
        mdb.commit()
        mdb.refresh(kid)

        log = models.Log(
            uuid="obs-log-1", user_id=kid.id, title="秘密测试标题XYZ",
            incident_date=datetime.datetime(2026, 12, 27, 15, 0, 0),
            mood_dino_id=1, content="秘密正文内容ABC操场跑步",
            own_thoughts="秘密悄悄话DEF",
        )
        mdb.add(log)
        mdb.flush()
        att = models.Attachment(
            uuid="obs-att-1", log_id=log.id, log_uuid=log.uuid,
            file_path="/static/fake.jpg", file_name="fake.jpg",
            mime_type="image/jpeg", file_size=2048, title="操场",
        )
        mdb.add(att)
        mdb.commit()

        # 仅保留 3 张启用模板以确定性验证 A -> B -> C（防 A->B->A 乒乓）
        all_tpls = adb.query(models_ai.AiPromptTemplate).order_by(models_ai.AiPromptTemplate.id.asc()).all()
        for idx, t in enumerate(all_tpls):
            t.is_enabled = idx < 3
        adb.commit()
        t_a, t_b, t_c = all_tpls[0], all_tpls[1], all_tpls[2]

        # 单测 pick_random_template 多 ID 排除与耗尽回退
        assert pick_random_template(adb, exclude_template_ids=[t_a.id, t_b.id]).id == t_c.id
        assert pick_random_template(adb, exclude_template_ids=[t_a.id, t_b.id, t_c.id]).id in {t_a.id, t_b.id, t_c.id}
        assert parse_failed_template_ids('["1", 2, 2, -3, "bad"]') == [1, 2]
        assert parse_failed_template_ids(append_failed_template_id("[1, 2]", 3, max_items=2)) == [2, 3]

        cfg = get_or_init_config(adb)
        cfg.enabled = True
        cfg.base_url = "http://mock-llm:8081/v1"
        cfg.model_name = "qwen38-test"
        cfg.json_output_mode = "json_schema"
        cfg.use_json_format = True
        cfg.image_analysis_enabled = True
        cfg.temperature_min = 0.5
        adb.add(models_ai.AiUserPolicy(user_id=kid.id, is_enabled=True))
        task = models_ai.AiTask(log_uuid=log.uuid, user_id=kid.id, status="running", source="new_log")
        adb.add(task)
        adb.commit()

        captured = []
        call_no = {"n": 0}

        def handler(request):
            if request.url.path == "/health":
                return httpx.Response(200, json={"status": "ok", "loaded": True, "model": "qwen38-test", "images": True})
            body = json.loads(request.content.decode("utf-8"))
            captured.append(body)
            call_no["n"] += 1
            if call_no["n"] <= 2:
                # 前两次返回有正文但 finish_reason=length 的未闭合 JSON -> truncated_json
                return httpx.Response(200, json={
                    "choices": [{"finish_reason": "length", "message": {"content": '{"feedback": {"summary": "复读未闭合秘密词'}}],
                    "usage": {"prompt_tokens": 100, "completion_tokens": 4096},
                })
            # 第 3 次成功（带顿号粘连关键词与徽章）
            payload = {
                "feedback": {
                    "response_mode": "normal", "comfort_letter": "", "summary": "写得很棒",
                    "issues": [], "prompts": ["下次怎么写？"], "deep_discussion": None,
                    "badges": ["细节捕手、真实情感，画面感小达人、故事大王"],
                },
                "material": {
                    "event_summary": "操场跑步", "dimension_scores": {d: 3 for d in (
                        "literary", "storytelling", "novelty", "fun", "life_wisdom",
                        "golden_expressions", "logic_coherence", "emotional_tension", "detail_richness", "topic_transferability",
                    )},
                    "emotion_arcs": ["开心得意"], "themes": ["校园趣事"],
                    "search_keywords": ["操场、接力赛，紧张;释放", "操场"],
                    "scenes": ["操场"], "characters": [], "writing_points": [],
                    "key_details": ["风吹过"], "skip_fluff_hints": [],
                },
                "golden_phrases": [],
            }
            return httpx.Response(200, json={
                "choices": [{"finish_reason": "stop", "message": {"content": json.dumps(payload, ensure_ascii=False)}}],
                "usage": {"prompt_tokens": 120, "completion_tokens": 800},
            })

        monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", _make_client_factory(handler))
        monkeypatch.setattr(
            "app.services.ai.analyzer.prepare_vision_image",
            lambda *a, **kw: type("R", (), {"clarity_level": "unreadable", "data_url": None, "reason": "skip"})(),
        )

        out1 = asyncio.run(analyze_diary_task(mdb, adb, task, cfg))
        assert out1.ok is False and out1.error_category == "truncated_json"
        assert "思考" not in out1.error_message and "调大 max_tokens" not in out1.error_message
        assert captured[0]["response_format"]["json_schema"]["name"] == "diary_analysis_text"
        f1 = parse_failed_template_ids(task.failed_template_ids)
        assert len(f1) == 1

        out2 = asyncio.run(analyze_diary_task(mdb, adb, task, cfg))
        assert out2.ok is False and out2.error_category == "truncated_json"
        f2 = parse_failed_template_ids(task.failed_template_ids)
        assert len(f2) == 2 and f2[0] != f2[1]

        out3 = asyncio.run(analyze_diary_task(mdb, adb, task, cfg))
        assert out3.ok is True
        metrics = adb.query(models_ai.AiRunMetric).order_by(models_ai.AiRunMetric.id.asc()).all()
        assert len(metrics) == 3
        used_tpl_ids = [m.template_id for m in metrics]
        assert len(set(used_tpl_ids)) == 3  # 3 次分别抽中不同模板
        assert metrics[0].error_category == "truncated_json"
        assert metrics[0].finish_reason == "length"
        assert metrics[0].model_name == "qwen38-test"
        assert metrics[0].temperature == 0.5  # 记录了保底后的实际发送温度
        assert metrics[0].content_len > 0

        # 验证顿号粘连清洗
        fb = adb.query(models_ai.AiDiaryFeedback).filter(models_ai.AiDiaryFeedback.log_uuid == log.uuid).first()
        mat = adb.query(models_ai.AiEssayMaterial).filter(models_ai.AiEssayMaterial.log_uuid == log.uuid).first()
        assert json.loads(fb.badges_json) == ["细节捕手", "真实情感", "画面感小达人"]
        assert json.loads(mat.search_keywords_json) == ["操场", "接力赛", "紧张", "释放"]

        # 固定模板模式失败不污染 failed_template_ids
        fixed_task = models_ai.AiTask(
            log_uuid=log.uuid, user_id=kid.id, status="running",
            source="child_manual_rerun", requested_template_mode="fixed", requested_template_id=t_a.id,
        )
        adb.add(fixed_task)
        adb.commit()
        call_no["n"] = 0
        out_fixed = asyncio.run(analyze_diary_task(mdb, adb, fixed_task, cfg))
        assert out_fixed.ok is False and fixed_task.failed_template_ids is None

        # 验证 photo_play Schema 注入与归因落库
        from types import SimpleNamespace
        monkeypatch.setattr(
            "app.services.ai.photo_play_service.prepare_vision_image",
            lambda *a, **kw: SimpleNamespace(data_url="data:image/jpeg;base64,xx", clarity_level="ok", reason=""),
        )
        def pp_handler(request):
            if request.url.path == "/health":
                return httpx.Response(200, json={"status": "ok", "loaded": True, "model": "qwen38-test", "images": True})
            captured.append(json.loads(request.content.decode("utf-8")))
            return httpx.Response(200, json={
                "choices": [{"finish_reason": "stop", "message": {"content": json.dumps({
                    "clarity": "clear", "skip_play": False, "lens_label": "万物开口说",
                    "headline": "跑道自白", "content_text": "今天真痛快！",
                    "extra": {"speaker": "跑道", "reactions": [{"label": "哈哈", "reply": "没错"}, {"label": "再来", "reply": "好呀"}]},
                }, ensure_ascii=False)}}],
                "usage": {"prompt_tokens": 50, "completion_tokens": 80},
            })
        monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", _make_client_factory(pp_handler))
        pp_res = asyncio.run(generate_or_get_photo_play(mdb, adb, kid.id, att.uuid, "voice"))
        assert pp_res.ok is True
        assert captured[-1]["response_format"]["json_schema"]["name"] == "photo_play_voice"

        # 验证 material_search Schema 注入与归因落库
        def ms_handler(request):
            if request.url.path == "/health":
                return httpx.Response(200, json={"status": "ok", "loaded": True, "model": "qwen38-test", "images": True})
            captured.append(json.loads(request.content.decode("utf-8")))
            return httpx.Response(200, json={
                "choices": [{"finish_reason": "stop", "message": {"content": json.dumps({
                    "matches": [{"log_uuid": log.uuid, "reason": "贴合", "suggested_section": "开头", "skip_fluff": ""}],
                    "outline": ["开头"], "writing_tips": "写出细节",
                }, ensure_ascii=False)}}],
                "usage": {"prompt_tokens": 60, "completion_tokens": 40},
            })
        monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", _make_client_factory(ms_handler))
        ms_res = asyncio.run(search_essay_materials(mdb, adb, kid.id, "关于操场跑步的作文", search_kind="prompt"))
        assert ms_res.search_mode == "ai"
        assert captured[-1]["response_format"]["json_schema"]["name"] == "material_search"

        # 额外插入 1 条近 1h timeout 指标，验证看板隐性波动与 7 天按模板聚合且零敏感正文
        record_ai_run_metric(
            adb, task_type="diary_analysis", task_id=task.id, user_id=kid.id,
            duration_ms=90000, success=False, error_category="timeout",
            template_id=t_a.id, template_name=t_a.name, model_name="qwen38-test", commit=True,
        )
        # 历史无 template_id 行不干扰聚合
        record_ai_run_metric(
            adb, task_type="diary_analysis", user_id=kid.id, duration_ms=1000, success=True, commit=True
        )
        # 模拟任务最终重试成功（未解决 failed 数为 0，但近 1h 隐性波动仍准确告警）
        task.status = "completed"
        adb.commit()

        dash = asyncio.run(build_ai_metrics_dashboard(mdb, adb))
        assert dash.queue_failed == 0
        assert dash.recent_1h_truncated_count >= 2
        assert dash.recent_1h_timeout_count == 1
        assert dash.recent_24h_retry_error_count >= 3
        assert len(dash.template_health_7d) == 3
        dumped = json.dumps(dash.model_dump(), ensure_ascii=False)
        for secret in ("秘密测试标题XYZ", "秘密正文内容ABC", "秘密悄悄话DEF", "复读未闭合秘密词"):
            assert secret not in dumped
    finally:
        mdb.close()
        adb.close()
        main_eng.dispose()
        ai_eng.dispose()


def test_split_helpers_do_not_break_sentence_lists():
    assert normalize_keyword_list(["#操场、接力赛，紧张;释放", "操场", "  "], max_items=10) == [
        "操场", "接力赛", "紧张", "释放",
    ]
    assert normalize_split_str_list(["细节捕手、真实情感、画面感小达人、故事大王"], max_items=3) == [
        "细节捕手", "真实情感", "画面感小达人",
    ]
    # 自然语言句子列表仍保留原有逗号/分号语义
    assert normalize_str_list(["如果下次再遇到，你会怎么做？"], max_items=3) == ["如果下次再遇到，你会怎么做？"]


def test_force_all_backfill_clear_photo_plays_option(tmp_path):
    main_eng = create_engine(f"sqlite:///{(tmp_path / 'm_bf.db').as_posix()}", connect_args={"check_same_thread": False})
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_eng)
    Base.metadata.create_all(bind=main_eng)
    ai_eng = create_ai_engine(f"sqlite:///{(tmp_path / 'a_bf.db').as_posix()}")
    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=ai_eng)
    init_ai_database(target_engine=ai_eng, session_factory=AiSession)

    mdb, adb = MainSession(), AiSession()
    try:
        admin = models.User(username="adm_bf", hashed_password=get_password_hash("pw"), is_admin=True)
        kid_on = models.User(username="kid_bf_on", hashed_password=get_password_hash("pw"), is_admin=False)
        kid_off = models.User(username="kid_bf_off", hashed_password=get_password_hash("pw"), is_admin=False)
        mdb.add_all([admin, kid_on, kid_off])
        mdb.commit()
        for u in (admin, kid_on, kid_off):
            mdb.refresh(u)

        now = datetime.datetime.now()
        log_recent = models.Log(
            uuid="recent-pp-log", user_id=kid_on.id, title="近期日记",
            incident_date=now - datetime.timedelta(days=1), mood_dino_id=1, content="内容1",
        )
        log_old = models.Log(
            uuid="old-pp-log", user_id=kid_on.id, title="历史日记",
            incident_date=now - datetime.timedelta(days=20), mood_dino_id=1, content="内容2",
        )
        log_off = models.Log(
            uuid="disabled-pp-log", user_id=kid_off.id, title="未启用账号日记",
            incident_date=now - datetime.timedelta(days=1), mood_dino_id=1, content="内容3",
        )
        mdb.add_all([log_recent, log_old, log_off])
        mdb.flush()
        for idx, lg in enumerate((log_recent, log_old, log_off), start=1):
            mdb.add(models.Attachment(
                uuid=f"bf-att-{idx}", log_id=lg.id, log_uuid=lg.uuid,
                file_path=f"/static/bf_{idx}.jpg", file_name=f"bf_{idx}.jpg",
                mime_type="image/jpeg", file_size=1024, title="照片",
            ))
        mdb.commit()

        adb.add_all([
            models_ai.AiUserPolicy(user_id=kid_on.id, is_enabled=True),
            models_ai.AiUserPolicy(user_id=kid_off.id, is_enabled=False),
            models_ai.AiPhotoPlay(
                user_id=kid_on.id, log_uuid=log_recent.uuid, attachment_uuid="bf-att-1",
                play_mode="voice", lens_label="万物开口说", headline="近", content_text="台词1",
            ),
            models_ai.AiPhotoPlay(
                user_id=kid_on.id, log_uuid=log_old.uuid, attachment_uuid="bf-att-2",
                play_mode="detective", lens_label="大侦探猜谜", headline="旧", content_text="线索2",
            ),
            models_ai.AiPhotoPlay(
                user_id=kid_off.id, log_uuid=log_off.uuid, attachment_uuid="bf-att-3",
                play_mode="mini_story", lens_label="3句日记小番外", headline="禁", content_text="番外3",
            ),
        ])
        adb.commit()

        def _release_mutex():
            adb.query(models_ai.AiTask).update({"status": "completed"})
            adb.commit()

        def _remaining_logs():
            return {r[0] for r in adb.query(models_ai.AiPhotoPlay.log_uuid).all()}

        adm_h = {"Authorization": f"Bearer {create_access_token({'sub': admin.username})}"}
        app.dependency_overrides[get_db] = lambda: mdb
        app.dependency_overrides[get_ai_db] = lambda: adb
        client = TestClient(app)

        # 场景 1：force_all 默认不传 clear_photo_plays -> 保留全部缓存
        r1 = client.post("/api/admin/ai/backfill/start", headers=adm_h, json={"scope": "force_all"})
        assert r1.status_code == 200
        assert r1.json()["cleared_photo_plays_count"] == 0
        assert _remaining_logs() == {"recent-pp-log", "old-pp-log", "disabled-pp-log"}

        # 场景 2：force_all + days=5 + clear_photo_plays=True -> 仅清近 5 天白名单日记
        _release_mutex()
        r2 = client.post(
            "/api/admin/ai/backfill/start", headers=adm_h,
            json={"scope": "force_all", "days": 5, "clear_photo_plays": True},
        )
        assert r2.status_code == 200
        assert r2.json()["cleared_photo_plays_count"] == 1
        assert "已清空 1 条大图「逗一逗」缓存" in r2.json()["message"]
        assert _remaining_logs() == {"old-pp-log", "disabled-pp-log"}

        # 场景 3：非全量 scope（all）即使传 clear_photo_plays=True 也忽略防误清
        _release_mutex()
        r3 = client.post(
            "/api/admin/ai/backfill/start", headers=adm_h,
            json={"scope": "all", "clear_photo_plays": True},
        )
        assert r3.status_code == 200
        assert r3.json()["cleared_photo_plays_count"] == 0
        assert _remaining_logs() == {"old-pp-log", "disabled-pp-log"}

        # 场景 4：force_all 不限天数 + clear_photo_plays=True -> 清空剩余白名单记录，非白名单仍保留
        _release_mutex()
        r4 = client.post(
            "/api/admin/ai/backfill/start", headers=adm_h,
            json={"scope": "force_all", "clear_photo_plays": True},
        )
        assert r4.status_code == 200
        assert r4.json()["cleared_photo_plays_count"] == 1
        assert _remaining_logs() == {"disabled-pp-log"}
    finally:
        app.dependency_overrides.clear()
        mdb.close()
        adb.close()
        main_eng.dispose()
        ai_eng.dispose()


def test_batch_backfill_default_preserves_last_template_or_random_for_first_run(tmp_path):
    from app.services.ai.prompt_template_service import resolve_effective_template

    main_eng = create_engine(f"sqlite:///{(tmp_path / 'm_pr.db').as_posix()}", connect_args={"check_same_thread": False})
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_eng)
    Base.metadata.create_all(bind=main_eng)
    ai_eng = create_ai_engine(f"sqlite:///{(tmp_path / 'a_pr.db').as_posix()}")
    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=ai_eng)
    init_ai_database(target_engine=ai_eng, session_factory=AiSession)

    mdb, adb = MainSession(), AiSession()
    try:
        admin = models.User(username="adm_pr", hashed_password=get_password_hash("pw"), is_admin=True)
        kid = models.User(username="kid_pr", hashed_password=get_password_hash("pw"), is_admin=False)
        mdb.add_all([admin, kid])
        mdb.commit()
        mdb.refresh(admin)
        mdb.refresh(kid)

        tpls = adb.query(models_ai.AiPromptTemplate).filter(models_ai.AiPromptTemplate.is_enabled == True).order_by(models_ai.AiPromptTemplate.id.asc()).all()
        t_child, t_prev, t_photo, t_disabled = tpls[0], tpls[1], tpls[2], tpls[3]
        t_disabled.is_enabled = False
        adb.commit()

        cfg = get_or_init_config(adb)
        cfg.enabled = True
        cfg.image_analysis_enabled = True
        cfg.default_template_mode = "random"
        adb.add(models_ai.AiUserPolicy(
            user_id=kid.id, is_enabled=True,
            child_last_template_mode="fixed", child_last_template_id=t_child.id,
        ))

        now = datetime.datetime.now()
        l1 = models.Log(uuid="pr-log-fb", user_id=kid.id, title="已分析日记", incident_date=now, mood_dino_id=1, content="A")
        l2 = models.Log(uuid="pr-log-new", user_id=kid.id, title="首次日记", incident_date=now, mood_dino_id=1, content="B")
        l3 = models.Log(uuid="pr-log-pp", user_id=kid.id, title="仅互动日记", incident_date=now, mood_dino_id=1, content="C")
        mdb.add_all([l1, l2, l3])
        mdb.flush()
        for idx, lg in enumerate((l1, l2, l3), start=1):
            mdb.add(models.Attachment(
                uuid=f"pr-att-{idx}", log_id=lg.id, log_uuid=lg.uuid,
                file_path=f"/static/pr_{idx}.jpg", file_name=f"pr_{idx}.jpg",
                mime_type="image/jpeg", file_size=1024, title="图",
            ))
        mdb.commit()

        adb.add(models_ai.AiDiaryFeedback(log_uuid=l1.uuid, user_id=kid.id, summary="ok", template_id=t_prev.id))
        adb.add(models_ai.AiPhotoPlay(
            user_id=kid.id, log_uuid=l3.uuid, attachment_uuid="pr-att-3",
            play_mode="voice", lens_label="万物开口说", headline="旧", content_text="旧词",
            template_id=t_photo.id, updated_at=now,
        ))
        adb.commit()

        def _check_tasks():
            tasks = {t.log_uuid: t for t in adb.query(models_ai.AiTask).filter(models_ai.AiTask.status == "pending").all()}
            assert (tasks["pr-log-fb"].requested_template_mode, tasks["pr-log-fb"].requested_template_id) == ("fixed", t_prev.id)
            assert (tasks["pr-log-new"].requested_template_mode, tasks["pr-log-new"].requested_template_id) == ("random", None)
            assert (tasks["pr-log-pp"].requested_template_mode, tasks["pr-log-pp"].requested_template_id) == ("fixed", t_photo.id)
            for t in tasks.values():
                assert t.requested_template_id != t_child.id

        adm_h = {"Authorization": f"Bearer {create_access_token({'sub': admin.username})}"}
        app.dependency_overrides[get_db] = lambda: mdb
        app.dependency_overrides[get_ai_db] = lambda: adb
        client = TestClient(app)

        # 测试 1：all_photos 不传 template_mode -> 默认沿用各篇/图片上次风格，首次随机，不被孩子临时记忆劫持
        res1 = client.post("/api/admin/ai/backfill/start", headers=adm_h, json={"scope": "all_photos"})
        assert res1.status_code == 200 and res1.json()["enqueued_count"] == 3
        _check_tasks()

        # 测试 2：force_all + template_mode="preserve" -> 同样遵循沿用/首次随机
        adb.query(models_ai.AiTask).update({"status": "completed"})
        adb.commit()
        res2 = client.post(
            "/api/admin/ai/backfill/start", headers=adm_h,
            json={"scope": "force_all", "template_mode": "preserve"},
        )
        assert res2.status_code == 200 and res2.json()["enqueued_count"] == 3
        assert "沿用各篇上次风格" in res2.json()["message"]
        _check_tasks()

        # 测试 3：force_requested=True 且模板在执行前被停用 -> 直接回退随机，绝不穿透落入孩子记忆 t_child
        picks = {
            resolve_effective_template(
                adb, kid.id, requested_mode="fixed", requested_template_id=t_disabled.id,
                exclude_template_id=t_child.id, force_requested=True,
            ).id
            for _ in range(3)
        }
        assert t_child.id not in picks
        assert t_disabled.id not in picks
    finally:
        app.dependency_overrides.clear()
        mdb.close()
        adb.close()
        main_eng.dispose()
        ai_eng.dispose()


def test_backfill_order_mutex_cancel_and_interactive_preemption(tmp_path, monkeypatch):
    from types import SimpleNamespace
    from app.services.ai import analyzer as ai_analyzer, photo_play_service
    from app.services.ai.gateway import GatewayChatResult
    from app.services.ai.runtime_guard import request_interactive_priority, reset_runtime_guard_for_tests
    from app.services.ai.task_queue import PRIORITY_HIGH, compute_log_text_hash, enqueue_diary_task
    from app.services.ai.worker import AiTaskWorker

    reset_runtime_guard_for_tests()
    main_eng = create_engine(f"sqlite:///{(tmp_path / 'm_ord.db').as_posix()}", connect_args={"check_same_thread": False})
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_eng)
    Base.metadata.create_all(bind=main_eng)
    ai_eng = create_ai_engine(f"sqlite:///{(tmp_path / 'a_ord.db').as_posix()}")
    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=ai_eng)
    init_ai_database(target_engine=ai_eng, session_factory=AiSession)

    mdb, adb = MainSession(), AiSession()
    try:
        admin = models.User(username="adm_ord", hashed_password=get_password_hash("pw"), is_admin=True)
        kid = models.User(username="kid_ord", hashed_password=get_password_hash("pw"), is_admin=False)
        mdb.add_all([admin, kid])
        mdb.commit()
        mdb.refresh(admin)
        mdb.refresh(kid)

        # 旧日记 A 故意把 updated_at 设成今天最新，检验排队仍严格按撰写日期 incident_date 倒序
        log_a = models.Log(
            uuid="ord-log-a", user_id=kid.id, title="旧日记A", mood_dino_id=1, content="A",
            incident_date=datetime.datetime(2026, 12, 20, 20, 0, 0),
            created_at=datetime.datetime(2026, 12, 20, 20, 0, 0),
            updated_at=datetime.datetime(2026, 12, 28, 10, 50, 0),
        )
        log_b = models.Log(
            uuid="ord-log-b", user_id=kid.id, title="最新日记B", mood_dino_id=1, content="B",
            incident_date=datetime.datetime(2026, 12, 27, 20, 0, 0),
            created_at=datetime.datetime(2026, 12, 27, 20, 0, 0),
            updated_at=datetime.datetime(2026, 12, 27, 20, 0, 0),
        )
        log_c = models.Log(
            uuid="ord-log-c", user_id=kid.id, title="中间日记C", mood_dino_id=1, content="C",
            incident_date=datetime.datetime(2026, 12, 24, 20, 0, 0),
            created_at=datetime.datetime(2026, 12, 24, 20, 0, 0),
            updated_at=datetime.datetime(2026, 12, 24, 20, 0, 0),
        )
        mdb.add_all([log_a, log_b, log_c])
        mdb.flush()
        mdb.add(models.Attachment(
            uuid="ord-att-b", log_id=log_b.id, log_uuid=log_b.uuid,
            file_path="/static/fake_b.jpg", file_name="b.jpg",
            mime_type="image/jpeg", file_size=2048, title="图B",
        ))
        mdb.commit()

        cfg = get_or_init_config(adb)
        cfg.enabled = True
        cfg.base_url = "http://mock-ord:8081/v1"
        cfg.model_name = "m-ord"
        cfg.image_analysis_enabled = True
        adb.add(models_ai.AiUserPolicy(user_id=kid.id, is_enabled=True))
        adb.commit()

        adm_h = {"Authorization": f"Bearer {create_access_token({'sub': admin.username})}"}
        app.dependency_overrides[get_db] = lambda: mdb
        app.dependency_overrides[get_ai_db] = lambda: adb
        client = TestClient(app)

        # 1. 存在实时 new_log 任务时，后端必须 409 拦截批量补跑
        rt_task = enqueue_diary_task(
            adb, kid.id, log_a.uuid, compute_log_text_hash(log_a.title, log_a.content, None),
            source="new_log", priority=PRIORITY_HIGH, force=True, debounce_seconds=0,
        )
        r_block = client.post("/api/admin/ai/backfill/start", headers=adm_h, json={"scope": "force_all"})
        assert r_block.status_code == 409
        rt_task.status = "completed"
        adb.commit()

        # 2. 按撰写日期从新往旧入队：[B(12-27), C(12-24), A(12-20)]（不受 A 的 updated_at 干扰）
        r_start = client.post("/api/admin/ai/backfill/start", headers=adm_h, json={"scope": "force_all"})
        assert r_start.status_code == 200 and r_start.json()["enqueued_count"] == 3
        queued = adb.query(models_ai.AiTask).filter(
            models_ai.AiTask.source == "admin_backfill",
            models_ai.AiTask.status == "pending",
        ).order_by(models_ai.AiTask.id.asc()).all()
        assert [t.log_uuid for t in queued] == ["ord-log-b", "ord-log-c", "ord-log-a"]

        # 3. 实时新日记例外并插队队列头部：优先于全部 admin_backfill 执行
        log_new = models.Log(
            uuid="ord-log-live", user_id=kid.id, title="刚写日记", mood_dino_id=1, content="live",
            incident_date=datetime.datetime(2026, 12, 28, 11, 0, 0),
        )
        mdb.add(log_new)
        mdb.commit()
        enqueue_diary_task(
            adb, kid.id, log_new.uuid, compute_log_text_hash(log_new.title, log_new.content, None),
            source="new_log", priority=PRIORITY_HIGH, force=True, debounce_seconds=0,
        )

        worker = AiTaskWorker()
        consumed = []

        async def fake_online(base_url, timeout=3.0):
            return {"online": True, "loaded": True, "busy": False}

        async def fake_analyze(main_db, ai_db, task, cfg):
            consumed.append(task.log_uuid)
            return ai_analyzer.AnalyzeOutcome(ok=True)

        monkeypatch.setattr("app.services.ai.worker.probe_health", fake_online)
        with monkeypatch.context() as mp:
            mp.setattr("app.services.ai.analyzer.analyze_diary_task", fake_analyze)

            # 看图互动优先让路验证
            with request_interactive_priority():
                assert asyncio.run(worker.process_once(MainSession, AiSession)) == "yielding"
            assert consumed == []

            # 依次消费：实时日记 live 插队排第一，随后严格按撰写日期 B -> C -> A
            assert asyncio.run(worker.process_once(MainSession, AiSession)) == "completed"
            assert asyncio.run(worker.process_once(MainSession, AiSession)) == "completed"
            assert asyncio.run(worker.process_once(MainSession, AiSession)) == "completed"
            assert asyncio.run(worker.process_once(MainSession, AiSession)) == "completed"
            assert consumed == ["ord-log-live", "ord-log-b", "ord-log-c", "ord-log-a"]

        # 4. 终止批量补跑：不影响实时任务、复位 backfill_paused、analyzer 丢弃已取消结果不写反馈
        r_start2 = client.post("/api/admin/ai/backfill/start", headers=adm_h, json={"scope": "force_all"})
        assert r_start2.status_code == 200
        bf_tasks = adb.query(models_ai.AiTask).filter(
            models_ai.AiTask.source == "admin_backfill",
            models_ai.AiTask.status == "pending",
        ).order_by(models_ai.AiTask.id.asc()).all()
        bf_tasks[0].status = "running"
        bf_tasks[1].status = "sleeping"
        cfg.backfill_paused = True
        adb.commit()
        live_keep = enqueue_diary_task(
            adb, kid.id, log_new.uuid, "hash-keep", source="new_log",
            priority=PRIORITY_HIGH, force=True, debounce_seconds=0,
        )

        r_cancel = client.post("/api/admin/ai/backfill/cancel", headers=adm_h)
        assert r_cancel.status_code == 200
        assert r_cancel.json()["cancelled_count"] == len(bf_tasks)
        assert r_cancel.json()["backfill_paused"] is False
        adb.expire_all()
        assert all(adb.query(models_ai.AiTask.status).filter_by(id=t.id).scalar() == "cancelled" for t in bf_tasks)
        assert adb.query(models_ai.AiTask.status).filter_by(id=live_keep.id).scalar() == "pending"

        # 模拟被取消任务在途 LLM 返回合法 JSON -> analyzer 拦截丢弃不落盘
        async def fake_llm_ok(**kwargs):
            return GatewayChatResult(
                success=True, http_status=200, duration_ms=10,
                content=json.dumps({"feedback": {"summary": "不应落盘"}, "material": {}, "golden_phrases": []}),
            )

        monkeypatch.setattr("app.services.ai.analyzer.call_chat_completion", fake_llm_ok)
        cancelled_task = adb.query(models_ai.AiTask).filter_by(id=bf_tasks[0].id).first()
        outcome = asyncio.run(ai_analyzer.analyze_diary_task(mdb, adb, cancelled_task, cfg))
        assert outcome.superseded is True and outcome.error_category == "cancelled"
        assert adb.query(models_ai.AiDiaryFeedback).filter_by(log_uuid=cancelled_task.log_uuid).count() == 0

        # 5. 单图「逗一逗」遇短暂 busy 时入队转 sleeping（不扣重试），主机空闲后立即高优完成
        from app.services.ai.photo_play_queue import enqueue_or_get_photo_play, execute_single_photo_play_task

        monkeypatch.setattr(
            photo_play_service, "prepare_vision_image",
            lambda *a, **kw: SimpleNamespace(clarity_level="clear", data_url="data:image/jpeg;base64,xx", reason=""),
        )

        async def cached_busy(*a, **kw):
            return {"online": True, "loaded": True, "busy": True}

        async def cached_ready(*a, **kw):
            return {"online": True, "loaded": True, "busy": False}

        async def pp_llm_ok(**kwargs):
            return GatewayChatResult(
                success=True, http_status=200, duration_ms=50, finish_reason="stop",
                content=json.dumps({
                    "clarity": "clear", "skip_play": False, "lens_label": "万物开口说",
                    "headline": "插队成功", "content_text": "立刻陪你玩！", "extra": {"speaker": "小图", "reactions": []},
                }),
            )

        enq_res = enqueue_or_get_photo_play(mdb, adb, kid.id, "ord-att-b", "voice")
        assert enq_res.queued is True and enq_res.task_id is not None
        pp_task = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=enq_res.task_id).first()

        monkeypatch.setattr(photo_play_service, "probe_health_cached", cached_busy)
        monkeypatch.setattr(photo_play_service, "call_chat_completion", pp_llm_ok)
        rc_busy = asyncio.run(execute_single_photo_play_task(mdb, adb, pp_task, cfg))
        assert rc_busy == "photo_sleeping"
        assert pp_task.status == "sleeping" and pp_task.retry_count == 0

        monkeypatch.setattr(photo_play_service, "probe_health_cached", cached_ready)
        rc_ok = asyncio.run(execute_single_photo_play_task(mdb, adb, pp_task, cfg))
        assert rc_ok == "photo_completed"
        pp_item = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="ord-att-b", play_mode="voice").first()
        assert pp_item is not None and pp_item.headline == "插队成功"
    finally:
        reset_runtime_guard_for_tests()
        app.dependency_overrides.clear()
        mdb.close()
        adb.close()
        main_eng.dispose()
        ai_eng.dispose()


