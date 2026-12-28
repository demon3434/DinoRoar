"""
服务器多模型配置模板库（独立 JSON 文件）与网关推理适配/llama-server 503 兼容测试。
覆盖：
1. 模板目录隔离与零预置个人模型；
2. 模板 CRUD、防路径穿越、409 防误覆写、留空保旧/继承 Key、from_current_config 导出；
3. activate 原子切换且不覆盖全局业务策略、运行态未同步修改标记、删除活跃项不中断运行态；
4. 隔离试连严格使用目标模板真实密钥（空密钥不回退线上密钥）；
5. 损坏 JSON 容错与非管理员 401/403 越权拦截；
6. 推理适配参数透传（thinking_mode/use_json_format/temperature_min/extra_body）与保留键拦截；
7. llama-server HTTP 503 Loading model 探活映射、worker 免消耗重试休眠；
8. finish_reason="stop" 空正文与 truncated 区分、脱敏格式诊断日志不含正文；
9. 旧版 dinoroar_ai.db 存量平滑补齐 5 列迁移。
"""

import asyncio
import json
import logging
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
from app.services.ai.analyzer import AnalyzeOutcome
from app.services.ai.config_service import get_or_init_config
from app.services.ai.gateway import GatewayChatResult, call_chat_completion, probe_health
from app.services.ai.gateway_options import (
    InferenceOptions,
    apply_inference_options_to_body,
    build_desanitized_parse_diag,
    is_loading_503_response,
    parse_and_validate_extra_body,
)
from app.services.ai.worker import AiTaskWorker
from app.services.ai.runtime_guard import (
    is_switch_draining,
    reset_runtime_guard_for_tests,
    track_model_call,
)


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


def _build_env(tmp_path, monkeypatch):
    profiles_dir = tmp_path / "profiles"
    monkeypatch.setenv("DINOROAR_AI_MODEL_PROFILES_DIR", str(profiles_dir))

    main_url = f"sqlite:///{(tmp_path / 'dinoroar.db').as_posix()}"
    ai_url = f"sqlite:///{(tmp_path / 'dinoroar_ai.db').as_posix()}"

    main_engine = create_engine(main_url, connect_args={"check_same_thread": False})
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_engine)
    Base.metadata.create_all(bind=main_engine)

    ai_engine = create_ai_engine(ai_url)
    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=ai_engine)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)

    mdb = MainSession()
    admin = models.User(username="adm_prof", hashed_password=get_password_hash("pw"), is_admin=True)
    kid = models.User(username="kid_prof", hashed_password=get_password_hash("pw"), is_admin=False)
    mdb.add_all([admin, kid])
    mdb.commit()
    mdb.refresh(admin)
    mdb.refresh(kid)
    adm_headers = {"Authorization": f"Bearer {create_access_token({'sub': admin.username})}"}
    kid_headers = {"Authorization": f"Bearer {create_access_token({'sub': kid.username})}"}
    mdb.close()

    def override_db():
        s = MainSession()
        try:
            yield s
        finally:
            s.close()

    def override_ai_db():
        s = AiSession()
        try:
            yield s
        finally:
            s.close()

    app.dependency_overrides[get_db] = override_db
    app.dependency_overrides[get_ai_db] = override_ai_db
    client = TestClient(app)

    def cleanup():
        app.dependency_overrides.clear()
        main_engine.dispose()
        ai_engine.dispose()

    return client, MainSession, AiSession, adm_headers, kid_headers, profiles_dir, cleanup


def test_model_profiles_crud_security_and_isolation(tmp_path, monkeypatch):
    client, MainSession, AiSession, adm_h, kid_h, prof_dir, cleanup = _build_env(tmp_path, monkeypatch)
    try:
        # 1. 初始目录为空（零硬编码个人模型）且非管理员 401/403
        assert client.get("/api/admin/ai/model-profiles").status_code == 401
        assert client.get("/api/admin/ai/model-profiles", headers=kid_h).status_code == 403
        r_empty = client.get("/api/admin/ai/model-profiles", headers=adm_h)
        assert r_empty.status_code == 200
        assert r_empty.json()["items"] == []

        # 2. 先配置当前线上运行态参数与业务字段
        r_cfg = client.put(
            "/api/admin/ai/config",
            headers=adm_h,
            json={
                "enabled": True,
                "companion_name": "霸王龙伙伴",
                "base_url": "http://mock-a:8080/v1",
                "api_key": "sk-secret-alpha-12345678",
                "model_name": "model-alpha",
                "image_analysis_enabled": True,
                "max_vision_images": 4,
                "max_tokens": 6144,
                "thinking_mode": "default",
                "use_json_format": False,
                "extra_body": {"presence_penalty": 0.2},
            },
        )
        assert r_cfg.status_code == 200
        assert r_cfg.json()["api_key_masked"] == "sk-sec***5678"

        # 3. 拒绝非法路径字符
        for bad_key in ("../evil", "a/b", "a\\b", ".hidden", "bad:name"):
            r_bad = client.post(
                "/api/admin/ai/model-profiles",
                headers=adm_h,
                json={"profile_key": bad_key, "profile_name": "坏名", "from_current_config": True},
            )
            assert r_bad.status_code == 400

        # 4. 将当前配置一键固化为模板（返回脱敏掩码，文件落盘含真实 Key，不改运行态）
        r_save1 = client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={
                "profile_key": "alpha-stable.json",
                "profile_name": "Alpha 稳态",
                "description": "线上基线",
                "from_current_config": True,
            },
        )
        assert r_save1.status_code == 200
        body1 = r_save1.json()
        assert body1["profile_key"] == "alpha-stable"
        assert body1["api_key_masked"] == "sk-sec***5678"
        assert "sk-secret-alpha-12345678" not in json.dumps(body1)
        disk_alpha = json.loads((prof_dir / "alpha-stable.json").read_text(encoding="utf-8"))
        assert disk_alpha["api_key"] == "sk-secret-alpha-12345678"

        # 5. 同名未传 overwrite 返回 409
        r_dup = client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={"profile_key": "alpha-stable", "profile_name": "Alpha 覆盖", "from_current_config": True},
        )
        assert r_dup.status_code == 409

        # 6. 另存第二个模板（带新 Key 与推理适配参数）
        r_save2 = client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={
                "profile_key": "beta-llamacpp",
                "profile_name": "Beta 新模型",
                "base_url": "http://mock-b:8080/v1",
                "api_key": "sk-beta-999900001111",
                "model_name": "model-beta",
                "image_analysis_enabled": True,
                "max_vision_images": 2,
                "max_tokens": 4096,
                "thinking_mode": "off",
                "use_json_format": True,
                "temperature_min": 0.65,
                "extra_body": {"repeat_penalty": 1.05},
            },
        )
        assert r_save2.status_code == 200

        # 7. 覆写 beta-llamacpp 且留空 api_key -> 保留原模板 Key
        r_ov = client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={
                "profile_key": "beta-llamacpp",
                "profile_name": "Beta 新模型 v2",
                "overwrite": True,
                "base_url": "http://mock-b:8080/v1",
                "model_name": "model-beta-v2",
                "thinking_mode": "low",
            },
        )
        assert r_ov.status_code == 200
        assert r_ov.json()["api_key_masked"] == "sk-bet***1111"

        # 8. 切换加载 beta-llamacpp -> 模型参数与 Key 原子切换，全局业务配置不变
        r_act = client.post("/api/admin/ai/model-profiles/beta-llamacpp/activate", headers=adm_h)
        assert r_act.status_code == 200
        new_cfg = r_act.json()["config"]
        assert new_cfg["active_profile_key"] == "beta-llamacpp"
        assert new_cfg["model_name"] == "model-beta-v2"
        assert new_cfg["api_key_masked"] == "sk-bet***1111"
        assert new_cfg["thinking_mode"] == "low"
        assert new_cfg["enabled"] is True
        assert new_cfg["companion_name"] == "霸王龙伙伴"

        # 9. 交互 A：仅保存当前运行配置 -> active_profile_modified=True，原文件未被改写
        r_mod = client.put("/api/admin/ai/config", headers=adm_h, json={"max_tokens": 7168})
        assert r_mod.status_code == 200
        r_list = client.get("/api/admin/ai/model-profiles", headers=adm_h).json()
        assert r_list["active_profile_key"] == "beta-llamacpp"
        assert r_list["active_profile_modified"] is True
        disk_beta = json.loads((prof_dir / "beta-llamacpp.json").read_text(encoding="utf-8"))
        assert disk_beta["max_tokens"] == 6144

        # 10. 损坏 JSON 容错不影响列表
        (prof_dir / "broken-file.json").write_text("{bad json", encoding="utf-8")
        r_list2 = client.get("/api/admin/ai/model-profiles", headers=adm_h).json()
        broken = [i for i in r_list2["items"] if i["profile_key"] == "broken-file"]
        assert len(broken) == 1 and broken[0]["corrupted"] is True
        assert any(i["profile_key"] == "alpha-stable" and not i["corrupted"] for i in r_list2["items"])

        # 11. 隔离试连空密钥模板时绝不回退线上密钥
        seen_auth = []

        def probe_handler(request):
            if request.url.path == "/health":
                return httpx.Response(200, json={"status": "ok", "loaded": True, "model": "nokey", "images": True})
            seen_auth.append(request.headers.get("authorization"))
            return httpx.Response(200, json={"choices": [{"message": {"content": "正常"}}], "usage": {}})

        monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", _make_client_factory(probe_handler))
        r_nokey = client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={
                "profile_key": "nokey-local",
                "profile_name": "免密钥本地",
                "base_url": "http://mock-c:8080/v1",
                "model_name": "local-m",
                "clear_api_key": True,
                "inherit_current_api_key": False,
            },
        )
        assert r_nokey.status_code == 200 and r_nokey.json()["has_api_key"] is False
        r_test = client.post("/api/admin/ai/model-profiles/nokey-local/test", headers=adm_h, json={"timeout_seconds": 15})
        assert r_test.status_code == 200 and r_test.json()["chat_ok"] is True
        assert seen_auth == [None]

        # 12. 删除活跃模板仅清空 active_profile_key，保留线上参数
        r_del = client.delete("/api/admin/ai/model-profiles/beta-llamacpp", headers=adm_h)
        assert r_del.status_code == 200 and r_del.json()["cleared_active"] is True
        cfg_after = client.get("/api/admin/ai/config", headers=adm_h).json()
        assert cfg_after["active_profile_key"] == ""
        assert cfg_after["model_name"] == "model-beta-v2"
        assert cfg_after["max_tokens"] == 7168

        # 13. 保留键 extra_body 被严格拦截
        r_bad_eb = client.put("/api/admin/ai/config", headers=adm_h, json={"extra_body": {"model": "hack"}})
        assert r_bad_eb.status_code == 400
    finally:
        cleanup()


def test_inference_options_and_extra_body_validation():
    with pytest.raises(ValueError):
        parse_and_validate_extra_body({"messages": []})
    with pytest.raises(ValueError):
        parse_and_validate_extra_body(["not-dict"])

    base = {"model": "m", "messages": [], "max_tokens": 2048, "temperature": 0.35, "stream": False}
    opts_off = InferenceOptions(
        thinking_mode="off",
        use_json_format=True,
        temperature_min=0.7,
        extra_body={"presence_penalty": 1.1, "chat_template_kwargs": {"custom_flag": True}},
    )
    b_json = apply_inference_options_to_body(base, opts_off, expect_json=True, apply_temp_floor=True)
    assert b_json["chat_template_kwargs"] == {"enable_thinking": False, "custom_flag": True}
    assert b_json["response_format"] == {"type": "json_object"}
    assert b_json["temperature"] == 0.7
    assert b_json["presence_penalty"] == 1.1

    b_test = apply_inference_options_to_body(base, opts_off, expect_json=False, apply_temp_floor=False)
    assert "response_format" not in b_test
    assert b_test["temperature"] == 0.35

    opts_low = InferenceOptions(thinking_mode="low")
    b_low = apply_inference_options_to_body(base, opts_low, expect_json=True)
    assert b_low["chat_template_kwargs"] == {"enable_thinking": True, "reasoning_effort": "low"}


def test_llama_server_503_stop_empty_and_worker_sleep(tmp_path, monkeypatch):
    assert is_loading_503_response(503, '{"error":{"message":"Loading model","type":"unavailable_error"}}') is True
    assert is_loading_503_response(503, "Service unavailable") is False

    def handler_503(request):
        return httpx.Response(503, json={"error": {"message": "Loading model", "type": "unavailable_error", "code": 503}})

    monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", _make_client_factory(handler_503))
    h = asyncio.run(probe_health("http://mock-llama:8080/v1"))
    assert h["online"] is True and h["loaded"] is False
    r503 = asyncio.run(call_chat_completion("http://mock-llama:8080/v1", "", "m", [{"role": "user", "content": "hi"}]))
    assert r503.success is False and r503.error_category == "loading"

    # finish_reason="stop" 且 content=""、reasoning 非空 -> empty_content（非 truncated）
    def handler_stop_empty(request):
        return httpx.Response(
            200,
            json={
                "choices": [{"finish_reason": "stop", "message": {"content": "", "reasoning_content": "想了一堆没闭合"}}],
                "usage": {"prompt_tokens": 100, "completion_tokens": 300},
            },
        )

    monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", _make_client_factory(handler_stop_empty))
    r_stop = asyncio.run(call_chat_completion("http://mock-llama:8080/v1", "", "m", [{"role": "user", "content": "hi"}]))
    assert r_stop.error_category == "empty_content" and r_stop.is_truncated is False

    # 脱敏诊断不得包含模型正文内容
    diag = build_desanitized_parse_diag(
        GatewayChatResult(success=True, content='{"secret_body": "秘密日记内容"}', reasoning_content="秘密思考", finish_reason="stop")
    )
    assert "秘密" not in diag and "finish=stop" in diag and "has_brace=True" in diag

    # worker 遇到 loading 不消耗重试次数且回到 sleeping
    main_engine = create_engine(f"sqlite:///{(tmp_path / 'm.db').as_posix()}", connect_args={"check_same_thread": False})
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_engine)
    Base.metadata.create_all(bind=main_engine)
    ai_engine = create_ai_engine(f"sqlite:///{(tmp_path / 'a.db').as_posix()}")
    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=ai_engine)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)
    try:
        mdb, adb = MainSession(), AiSession()
        kid = models.User(username="wk_kid", hashed_password=get_password_hash("pw"), is_admin=False)
        mdb.add(kid)
        mdb.commit()
        cfg = get_or_init_config(adb)
        cfg.enabled = True
        cfg.base_url = "http://mock-llama:8080/v1"
        cfg.model_name = "m"
        adb.add(models_ai.AiUserPolicy(user_id=kid.id, is_enabled=True))
        t = models_ai.AiTask(log_uuid="lu-1", user_id=kid.id, status="pending", retry_count=0)
        adb.add(t)
        adb.commit()
        tid = t.id
        mdb.close()
        adb.close()

        async def ok_probe(url, timeout=3.0):
            return {"online": True, "loaded": True, "busy": False}

        async def loading_analyze(main_db, ai_db, task, cfg):
            return AnalyzeOutcome(ok=False, error_category="loading", error_message="模型正在加载中")

        monkeypatch.setattr("app.services.ai.worker.probe_health", ok_probe)
        monkeypatch.setattr("app.services.ai.analyzer.analyze_diary_task", loading_analyze)
        worker = AiTaskWorker()
        assert asyncio.run(worker.process_once(MainSession, AiSession)) == "sleeping"

        adb2 = AiSession()
        t_after = adb2.query(models_ai.AiTask).filter(models_ai.AiTask.id == tid).first()
        assert t_after.status == "sleeping" and t_after.retry_count == 0
        adb2.close()
    finally:
        main_engine.dispose()
        ai_engine.dispose()


def test_legacy_ai_service_configs_migration(tmp_path):
    db_file = tmp_path / "legacy_ai.db"
    eng = create_ai_engine(f"sqlite:///{db_file.as_posix()}")
    with eng.begin() as conn:
        conn.execute(
            text(
                """
                CREATE TABLE ai_service_configs (
                    id INTEGER PRIMARY KEY,
                    enabled BOOLEAN NOT NULL DEFAULT 0,
                    companion_name VARCHAR(32) NOT NULL DEFAULT '小恐龙',
                    base_url VARCHAR(255) NOT NULL DEFAULT '',
                    api_key VARCHAR(255) NOT NULL DEFAULT '',
                    model_name VARCHAR(128) NOT NULL DEFAULT '',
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
                    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """
            )
        )
        conn.execute(text("INSERT INTO ai_service_configs(id, enabled, model_name) VALUES (1, 1, 'old-m')"))

    SF = sessionmaker(autocommit=False, autoflush=False, bind=eng)
    init_ai_database(target_engine=eng, session_factory=SF)
    s = SF()
    try:
        cfg = s.query(models_ai.AiServiceConfig).filter(models_ai.AiServiceConfig.id == 1).first()
        assert cfg.model_name == "old-m"
        assert cfg.active_profile_key == ""
        assert cfg.thinking_mode == "default"
        assert cfg.use_json_format is False
        assert cfg.temperature_min is None
        assert cfg.extra_body_json == "{}"
    finally:
        s.close()
        eng.dispose()


def test_model_profiles_lifecycle_rename_clone_draft_diff_and_pin(tmp_path, monkeypatch):
    client, MainSession, AiSession, adm_h, kid_h, prof_dir, cleanup = _build_env(tmp_path, monkeypatch)
    try:
        # 1. 准备线上激活模型 A（带密钥 A）
        assert client.put(
            "/api/admin/ai/config",
            headers=adm_h,
            json={
                "enabled": True,
                "companion_name": "小恐龙",
                "base_url": "http://mock-a:8080/v1",
                "api_key": "sk-alpha-live-key-111111",
                "model_name": "model-a",
                "max_tokens": 8192,
                "thinking_mode": "default",
            },
        ).status_code == 200
        assert client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={"profile_key": "model-a", "profile_name": "模型A", "from_current_config": True, "apply_immediately": True},
        ).status_code == 200

        # 2. 新建未激活模型 B（带密钥 B、tags 与 pinned=False）
        r_b = client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={
                "profile_key": "model-b",
                "profile_name": "模型B",
                "base_url": "http://mock-b:8081/v1",
                "api_key": "sk-beta-isolated-222222",
                "model_name": "model-b-id",
                "max_tokens": 4096,
                "thinking_mode": "off",
                "tags": ["实验", "视觉", "实验", "  "],
                "pinned": False,
                "inherit_current_api_key": False,
            },
        )
        assert r_b.status_code == 200
        assert r_b.json()["tags"] == ["实验", "视觉"]
        assert r_b.json()["api_key_masked"] == "sk-bet***2222"

        # 3. 权限校验：非管理员与未登录访问新接口均 401/403
        assert client.put("/api/admin/ai/model-profiles/model-b", json={"profile_name": "x"}).status_code == 401
        assert client.put("/api/admin/ai/model-profiles/model-b", headers=kid_h, json={"profile_name": "x"}).status_code == 403
        assert client.patch("/api/admin/ai/model-profiles/model-b/pin", json={"pinned": True}).status_code == 401
        assert client.patch("/api/admin/ai/model-profiles/model-b/pin", headers=kid_h, json={"pinned": True}).status_code == 403
        assert client.post("/api/admin/ai/model-profiles/test-draft", json={"base_url": "http://mock-b:8081/v1"}).status_code == 401
        assert client.post("/api/admin/ai/model-profiles/test-draft", headers=kid_h, json={"base_url": "http://mock-b:8081/v1"}).status_code == 403

        # 4. 直接编辑未激活模板 B（含重命名 + 保留密钥），线上 A 不受任何影响
        r_dup = client.put(
            "/api/admin/ai/model-profiles/model-b",
            headers=adm_h,
            json={"new_profile_key": "model-a"},
        )
        assert r_dup.status_code == 409

        r_edit_b = client.put(
            "/api/admin/ai/model-profiles/model-b",
            headers=adm_h,
            json={
                "new_profile_key": "model-b-v2",
                "profile_name": "模型B增强版",
                "description": "已编辑备注",
                "max_tokens": 12288,
                "thinking_mode": "low",
                "apply_immediately": False,
            },
        )
        assert r_edit_b.status_code == 200
        eb = r_edit_b.json()
        assert eb["profile_key"] == "model-b-v2"
        assert eb["api_key_masked"] == "sk-bet***2222"
        assert eb["max_tokens"] == 12288
        assert not (prof_dir / "model-b.json").exists()
        assert (prof_dir / "model-b-v2.json").exists()
        # 确认线上仍为 model-a
        cfg_now = client.get("/api/admin/ai/config", headers=adm_h).json()
        assert cfg_now["active_profile_key"] == "model-a"
        assert cfg_now["model_name"] == "model-a"
        assert cfg_now["max_tokens"] == 8192

        # 5. 服务端安全克隆密钥（前端零明文接触）
        assert client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={"profile_key": "bad-clone", "profile_name": "坏克隆", "copy_api_key_from": "missing-src"},
        ).status_code == 404
        r_clone = client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={
                "profile_key": "model-b-clone",
                "profile_name": "模型B副本",
                "base_url": "http://mock-b:8081/v1",
                "model_name": "model-b-clone-id",
                "copy_api_key_from": "model-b-v2",
                "inherit_current_api_key": False,
            },
        )
        assert r_clone.status_code == 200
        assert r_clone.json()["api_key_masked"] == "sk-bet***2222"
        assert "sk-beta-isolated-222222" not in json.dumps(r_clone.json())
        disk_clone = json.loads((prof_dir / "model-b-clone.json").read_text(encoding="utf-8"))
        assert disk_clone["api_key"] == "sk-beta-isolated-222222"

        # 6. 置顶排序与不误报运行态漂移
        assert client.patch("/api/admin/ai/model-profiles/model-a/pin", headers=adm_h, json={"pinned": True}).status_code == 200
        assert client.patch("/api/admin/ai/model-profiles/model-b-v2/pin", headers=adm_h, json={"pinned": True}).status_code == 200
        r_lst = client.get("/api/admin/ai/model-profiles", headers=adm_h).json()
        assert r_lst["active_profile_modified"] is False
        assert r_lst["active_profile_diff"] == []
        keys_order = [i["profile_key"] for i in r_lst["items"]]
        assert keys_order == ["model-a", "model-b-v2", "model-b-clone"]

        # 仅修改激活模板 tags 同样不触发漂移
        assert client.put("/api/admin/ai/model-profiles/model-a", headers=adm_h, json={"tags": ["主力"]}).status_code == 200
        r_lst_tag = client.get("/api/admin/ai/model-profiles", headers=adm_h).json()
        assert r_lst_tag["active_profile_modified"] is False
        assert r_lst_tag["active_profile_diff"] == []

        # 7. 重命名当前激活模板同步更新 active_profile_key
        r_ren_a = client.put(
            "/api/admin/ai/model-profiles/model-a",
            headers=adm_h,
            json={"new_profile_key": "model-a-renamed"},
        )
        assert r_ren_a.status_code == 200 and r_ren_a.json()["is_active"] is True
        assert client.get("/api/admin/ai/config", headers=adm_h).json()["active_profile_key"] == "model-a-renamed"

        # 8. 运行态字段级脱敏差异对比（调整 max_tokens 与 api_key）
        assert client.put(
            "/api/admin/ai/config",
            headers=adm_h,
            json={"max_tokens": 6144, "api_key": "sk-changed-runtime-999999"},
        ).status_code == 200
        r_diff = client.get("/api/admin/ai/model-profiles", headers=adm_h).json()
        assert r_diff["active_profile_modified"] is True
        diff_map = {d["field"]: d for d in r_diff["active_profile_diff"]}
        assert set(diff_map.keys()) == {"max_tokens", "api_key"}
        assert diff_map["max_tokens"]["profile_value"] == "8192"
        assert diff_map["max_tokens"]["runtime_value"] == "6144"
        assert "sk-changed-runtime-999999" not in json.dumps(r_diff)
        assert "sk-alpha-live-key-111111" not in json.dumps(r_diff)

        # 9. 编辑激活模板并勾选 apply_immediately=True + clear_api_key=True 原子生效且消除漂移
        r_apply = client.put(
            "/api/admin/ai/model-profiles/model-a-renamed",
            headers=adm_h,
            json={"max_tokens": 6144, "clear_api_key": True, "apply_immediately": True},
        )
        assert r_apply.status_code == 200
        assert r_apply.json()["has_api_key"] is False
        cfg_applied = client.get("/api/admin/ai/config", headers=adm_h).json()
        assert cfg_applied["has_api_key"] is False
        assert cfg_applied["max_tokens"] == 6144
        r_diff_after = client.get("/api/admin/ai/model-profiles", headers=adm_h).json()
        assert r_diff_after["active_profile_modified"] is False
        assert r_diff_after["active_profile_diff"] == []

        # 10. 草稿隔离试连 test-draft（四种密钥场景 + 空 model_name 不借用线上模型）
        seen = []

        def draft_handler(request):
            if request.url.path == "/health":
                return httpx.Response(200, json={"status": "ok", "loaded": True, "model": "probe-m", "images": True})
            body = json.loads(request.content.decode("utf-8"))
            seen.append((request.headers.get("authorization"), body.get("model")))
            return httpx.Response(200, json={"choices": [{"message": {"content": "正常"}}], "usage": {}})

        monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", _make_client_factory(draft_handler))
        # (a) 空白草稿不传 source_profile_key -> 空密钥
        assert client.post(
            "/api/admin/ai/model-profiles/test-draft",
            headers=adm_h,
            json={"base_url": "http://mock-b:8081/v1", "model_name": "m-draft"},
        ).json()["chat_ok"] is True
        # (b) 传入 source_profile_key=model-b-v2 且留空 Key -> 仅用 B 密钥
        assert client.post(
            "/api/admin/ai/model-profiles/test-draft",
            headers=adm_h,
            json={"base_url": "http://mock-b:8081/v1", "model_name": "m-draft", "source_profile_key": "model-b-v2"},
        ).json()["chat_ok"] is True
        # (c) 显式输入新 Key 优先覆盖
        assert client.post(
            "/api/admin/ai/model-profiles/test-draft",
            headers=adm_h,
            json={"base_url": "http://mock-b:8081/v1", "model_name": "m-draft", "api_key": "sk-override-777", "source_profile_key": "model-b-v2"},
        ).json()["chat_ok"] is True
        # (d) clear_api_key=True 强制空密钥
        assert client.post(
            "/api/admin/ai/model-profiles/test-draft",
            headers=adm_h,
            json={"base_url": "http://mock-b:8081/v1", "model_name": "m-draft", "clear_api_key": True, "source_profile_key": "model-b-v2"},
        ).json()["chat_ok"] is True
        # (e) model_name 为空绝不回退线上 model-a
        r_nomodel = client.post(
            "/api/admin/ai/model-profiles/test-draft",
            headers=adm_h,
            json={"base_url": "http://mock-b:8081/v1", "model_name": ""},
        ).json()
        assert r_nomodel["chat_ok"] is False and r_nomodel["error_category"] == "config_missing"
        assert seen == [
            (None, "m-draft"),
            ("Bearer sk-beta-isolated-222222", "m-draft"),
            ("Bearer sk-override-777", "m-draft"),
            (None, "m-draft"),
        ]
    finally:
        cleanup()


def test_safe_drain_and_switch_guard(tmp_path, monkeypatch):
    from types import SimpleNamespace
    from app.services.ai.material_search import search_essay_materials
    from app.services.ai.photo_play_service import generate_or_get_photo_play

    reset_runtime_guard_for_tests()
    client, MainSession, AiSession, adm_h, kid_h, prof_dir, cleanup = _build_env(tmp_path, monkeypatch)
    try:
        # 1. 准备 A（激活）与 B（待切换）两份模板及启用孩子账号
        assert client.put(
            "/api/admin/ai/config",
            headers=adm_h,
            json={
                "enabled": True,
                "companion_name": "小霸王",
                "base_url": "http://mock-a:8080/v1",
                "api_key": "sk-alpha-guard-111111",
                "model_name": "model-a",
                "image_analysis_enabled": True,
            },
        ).status_code == 200
        assert client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={"profile_key": "tpl-a", "profile_name": "模板A", "from_current_config": True, "apply_immediately": True},
        ).status_code == 200
        assert client.post(
            "/api/admin/ai/model-profiles",
            headers=adm_h,
            json={
                "profile_key": "tpl-b",
                "profile_name": "模板B",
                "base_url": "http://mock-b:8081/v1",
                "api_key": "sk-beta-guard-222222",
                "model_name": "model-b",
                "inherit_current_api_key": False,
            },
        ).status_code == 200

        # 2. 新端点未授权/非管理员拦截
        assert client.get("/api/admin/ai/model-profiles/runtime-status").status_code == 401
        assert client.get("/api/admin/ai/model-profiles/runtime-status", headers=kid_h).status_code == 403
        assert client.delete("/api/admin/ai/model-profiles/pending-switch").status_code == 401
        assert client.delete("/api/admin/ai/model-profiles/pending-switch", headers=kid_h).status_code == 403

        mdb, adb = MainSession(), AiSession()
        kid = mdb.query(models.User).filter(models.User.username == "kid_prof").first()
        kid_id = kid.id
        adb.add(models_ai.AiUserPolicy(user_id=kid_id, is_enabled=True))
        import datetime as _dt
        log = models.Log(
            uuid="guard-log-1", user_id=kid_id, title="测试日记",
            incident_date=_dt.datetime(2026, 12, 27, 10, 0, 0),
            mood_dino_id=1,
            content="今天天气很好，去了公园玩秋千",
        )
        mdb.add(log)
        mdb.flush()
        att = models.Attachment(
            uuid="guard-att-1", log_id=log.id, log_uuid="guard-log-1",
            file_path="/static/nonexist.jpg", file_name="nonexist.jpg",
            mime_type="image/jpeg", file_size=1024, title="公园",
        )
        mat = models_ai.AiEssayMaterial(
            log_uuid="guard-log-1", user_id=kid_id, event_summary="去公园玩秋千很开心",
            richness_score=80.0, richness_grade="TREASURE", emotion_arcs_json='["开心"]',
            themes_json='["校园生活"]', search_keywords_json='["公园","秋千"]',
            scenes_json='["公园"]', characters_json='[]', key_details_json='["玩秋千"]',
            skip_fluff_hints_json='[]',
        )
        mdb.add(att)
        adb.add(mat)
        mdb.commit()
        adb.commit()
        mdb.close()
        adb.close()

        # 3. 模拟在途调用：strict 拦截返回 409 MODEL_BUSY
        with track_model_call("diary_analysis", "model-a", session_factory=AiSession):
            st = client.get("/api/admin/ai/model-profiles/runtime-status", headers=adm_h).json()
            assert st["busy"] is True and st["active_call_count"] == 1
            assert st["active_calls"][0]["purpose"] == "diary_analysis"

            r_strict = client.post(
                "/api/admin/ai/model-profiles/tpl-b/activate",
                headers=adm_h,
                json={"switch_mode": "strict"},
            )
            assert r_strict.status_code == 409
            assert r_strict.json()["detail"]["code"] == "MODEL_BUSY"
            assert "msg" in r_strict.json()["detail"]

            # PUT apply_immediately strict 忙碌拦截且不破坏原文件
            r_put_busy = client.put(
                "/api/admin/ai/model-profiles/tpl-b",
                headers=adm_h,
                json={"max_tokens": 12288, "apply_immediately": True, "apply_mode": "strict"},
            )
            assert r_put_busy.status_code == 409
            assert json.loads((prof_dir / "tpl-b.json").read_text(encoding="utf-8"))["max_tokens"] != 12288

            # 4. 切换为 queue 排空等待模式：停接新单且可验证 worker/photo_play/material_search
            r_queue = client.post(
                "/api/admin/ai/model-profiles/tpl-b/activate",
                headers=adm_h,
                json={"switch_mode": "queue"},
            )
            assert r_queue.status_code == 200
            assert r_queue.json()["switch_status"] == "queued"
            assert is_switch_draining() is True
            assert client.get("/api/admin/ai/config", headers=adm_h).json()["active_profile_key"] == "tpl-a"

            # Worker 排空态返回 draining 不领新任务
            worker = AiTaskWorker()
            assert asyncio.run(worker.process_once(MainSession, AiSession)) == "draining"

            # 孩子端看图互动在排空期间温和提示 busy=True（不出现“AI”字样）
            monkeypatch.setattr(
                "app.services.ai.photo_play_service.prepare_vision_image",
                lambda *a, **kw: SimpleNamespace(data_url="data:image/jpeg;base64,xx", clarity_level="ok", reason=""),
            )
            mdb, adb = MainSession(), AiSession()
            try:
                pp_res = asyncio.run(
                    generate_or_get_photo_play(
                        main_db=mdb, ai_db=adb, user_id=kid_id,
                        attachment_uuid="guard-att-1", play_mode="roast",
                    )
                )
                assert pp_res.ok is False and pp_res.busy is True
                assert "AI" not in pp_res.message

                # 素材淘金排空期间平滑降级返回本地结果
                ms_res = asyncio.run(
                    search_essay_materials(
                        main_db=mdb, ai_db=adb, user_id=kid_id,
                        query="帮我找公园的写作素材", search_kind="prompt",
                    )
                )
                assert ms_res.search_mode == "local" and ms_res.degraded is True
            finally:
                mdb.close()
                adb.close()

            # 重命名待切换目标应同步更新 pending_switch 目标键
            r_ren_b = client.put("/api/admin/ai/model-profiles/tpl-b", headers=adm_h, json={"new_profile_key": "tpl-b-v2"})
            assert r_ren_b.status_code == 200
            st_ren = client.get("/api/admin/ai/model-profiles/runtime-status", headers=adm_h).json()
            assert st_ren["pending_switch"]["target_profile_key"] == "tpl-b-v2"

        # 5. 退出最后一个 track_model_call 后，应自动完成原子切换并清空 pending_switch
        assert is_switch_draining() is False
        cfg_done = client.get("/api/admin/ai/config", headers=adm_h).json()
        assert cfg_done["active_profile_key"] == "tpl-b-v2"
        assert cfg_done["model_name"] == "model-b"
        st_done = client.get("/api/admin/ai/model-profiles/runtime-status", headers=adm_h).json()
        assert st_done["busy"] is False and st_done["pending_switch"] is None

        # 6. 仅 DB 存在 running 任务时同样触发忙碌拦截，且支持 DELETE /pending-switch 取消与删模板取消
        adb = AiSession()
        t_run = models_ai.AiTask(log_uuid="guard-log-1", user_id=kid_id, status="running", retry_count=0)
        adb.add(t_run)
        adb.commit()
        tid = t_run.id
        adb.close()

        r_db_busy = client.post("/api/admin/ai/model-profiles/tpl-a/activate", headers=adm_h, json={"switch_mode": "strict"})
        assert r_db_busy.status_code == 409 and r_db_busy.json()["detail"]["code"] == "MODEL_BUSY"

        # PUT apply_mode='queue' 允许先安全落盘再挂入排空队列
        r_put_q = client.put(
            "/api/admin/ai/model-profiles/tpl-a",
            headers=adm_h,
            json={"max_tokens": 10240, "apply_immediately": True, "apply_mode": "queue"},
        )
        assert r_put_q.status_code == 200 and r_put_q.json()["pending_switch_queued"] is True
        assert json.loads((prof_dir / "tpl-a.json").read_text(encoding="utf-8"))["max_tokens"] == 10240

        r_cancel = client.delete("/api/admin/ai/model-profiles/pending-switch", headers=adm_h)
        assert r_cancel.status_code == 200 and r_cancel.json()["cancelled"] is True
        assert is_switch_draining() is False

        # 删除待切换目标模板自动解除排空
        assert client.post("/api/admin/ai/model-profiles/tpl-a/activate", headers=adm_h, json={"switch_mode": "queue"}).json()["switch_status"] == "queued"
        assert client.delete("/api/admin/ai/model-profiles/tpl-a", headers=adm_h).status_code == 200
        assert is_switch_draining() is False

        # 清理 running 行
        adb = AiSession()
        adb.query(models_ai.AiTask).filter(models_ai.AiTask.id == tid).delete()
        adb.commit()
        adb.close()
    finally:
        reset_runtime_guard_for_tests()
        cleanup()



