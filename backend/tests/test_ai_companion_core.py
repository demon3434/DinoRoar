"""
阶段一核心底座单元测试：
- 双 SQLite 物理分库隔离、建表幂等与独立主键号段（10001~16001）
- 蛋能量事件类型 202 (AI_FEEDBACK_READ) 幂等播种
- API Key 脱敏掩码与 Pydantic Schema 校验
- OpenAI 兼容网关 Mock HTTP：200 / 401 / 离线 / 思考模式 max_tokens 截断
- 持久化任务队列：文字指纹剥离贴纸、休眠不消耗重试次数、高优插队、暂停/恢复历史补跑
"""

import asyncio
import datetime
import json
import os
import sys
import uuid

import httpx
import pytest
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models, models_ai
from app.ai_database import create_ai_engine, init_ai_database
from app.auth import get_password_hash
from app.database import Base
from app.schemas.ai import AiServiceConfigUpdateRequest
from app.services.ai.config_service import (
    get_or_init_config,
    mask_api_key,
    update_service_config,
)
from app.services.ai.gateway import call_chat_completion, derive_health_url, probe_health
from app.services.ai.task_queue import (
    PRIORITY_HIGH,
    PRIORITY_LOW,
    compute_log_text_hash,
    enqueue_diary_task,
    pause_admin_backfill,
    resume_admin_backfill,
    start_admin_backfill,
)
from app.services.ai.worker import AiTaskWorker
from app.services.system_init import seed_energy_and_checkin_defaults, seed_initial_dino_configs


def _build_dual_dbs(tmp_path):
    main_url = f"sqlite:///{(tmp_path / 'dinoroar.db').as_posix()}"
    ai_url = f"sqlite:///{(tmp_path / 'dinoroar_ai.db').as_posix()}"

    main_engine = create_engine(main_url, connect_args={"check_same_thread": False})
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_engine)
    Base.metadata.create_all(bind=main_engine)

    ai_engine = create_ai_engine(ai_url)
    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=ai_engine)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)
    # 二次调用验证幂等
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)

    return main_engine, MainSession, ai_engine, AiSession


def test_dual_db_isolation_and_id_sequences(tmp_path):
    main_engine, MainSession, ai_engine, AiSession = _build_dual_dbs(tmp_path)
    assert (tmp_path / "dinoroar.db").exists()
    assert (tmp_path / "dinoroar_ai.db").exists()

    # 主库不含 AI 表；AI 库不含主业务表
    with main_engine.connect() as conn:
        main_tables = {r[0] for r in conn.execute(text("SELECT name FROM sqlite_master WHERE type='table'")).fetchall()}
    with ai_engine.connect() as conn:
        ai_tables = {r[0] for r in conn.execute(text("SELECT name FROM sqlite_master WHERE type='table'")).fetchall()}
    assert "ai_tasks" not in main_tables
    assert "logs" in main_tables
    assert "ai_tasks" in ai_tables
    assert "logs" not in ai_tables

    ai_db = AiSession()
    try:
        cfg = get_or_init_config(ai_db)
        assert cfg.id == 1
        assert cfg.enabled is False
        assert cfg.companion_name == "小恐龙"
        assert cfg.base_url == ""
        assert cfg.model_name == ""
        assert cfg.max_tokens == 6144
        assert cfg.request_timeout_seconds == 180

        task = models_ai.AiTask(log_uuid="u-1", user_id=2, content_hash="h1")
        fb = models_ai.AiDiaryFeedback(log_uuid="u-1", user_id=2, summary="很好")
        mat = models_ai.AiEssayMaterial(log_uuid="u-1", user_id=2, event_summary="事件")
        gp = models_ai.AiGoldenPhrase(user_id=2, log_uuid="u-1", phrase="春风拂面")
        nt = models_ai.AiNotification(user_id=2, log_uuid="u-1", feedback_id=11001, title="新建议")
        pol = models_ai.AiUserPolicy(user_id=2, is_enabled=True)
        met = models_ai.AiRunMetric(task_type="diary_analysis", duration_ms=100, success=True)
        ai_db.add_all([task, fb, mat, gp, nt, pol, met])
        ai_db.commit()

        assert task.id == 10001
        assert fb.id == 11001
        assert mat.id == 12001
        assert gp.id == 13001
        assert nt.id == 14001
        assert pol.id == 15001
        assert met.id == 16001
    finally:
        ai_db.close()
        main_engine.dispose()
        ai_engine.dispose()


def test_event_202_idempotent_seeding(tmp_path):
    main_engine, MainSession, ai_engine, _ = _build_dual_dbs(tmp_path)
    db = MainSession()
    try:
        seed_energy_and_checkin_defaults(db)
        seed_energy_and_checkin_defaults(db)
        rows = db.query(models.EggEnergyEventType).filter(
            models.EggEnergyEventType.event_type_id == 202
        ).all()
        assert len(rows) == 1
        assert rows[0].event_code == "AI_FEEDBACK_READ"
        assert rows[0].target_type_id == 3
        assert "AI" not in rows[0].display_name
    finally:
        db.close()
        main_engine.dispose()
        ai_engine.dispose()


def test_mask_api_key_and_schema_validation():
    assert mask_api_key("") == ""
    assert mask_api_key("short") == "***"
    assert mask_api_key("sk-test-1234567890abcd") == "sk-tes***abcd"
    assert derive_health_url("http://192.168.4.30:8080/v1") == "http://192.168.4.30:8080/health"
    assert derive_health_url("http://192.168.4.30:8080") == "http://192.168.4.30:8080/health"

    # max_tokens 必须 >= 512
    with pytest.raises(Exception):
        AiServiceConfigUpdateRequest(max_tokens=100)


def test_sticker_tags_do_not_change_text_hash():
    h1 = compute_log_text_hash("周末", "今天去了公园玩得很开心。", "有点累")
    h2 = compute_log_text_hash(
        "周末",
        "今天去了公园玩得很开心。[sticker:1001:0.2,0.3][sticker:1002:0.5,0.6]",
        "有点累",
    )
    h3 = compute_log_text_hash("周末", "今天去了公园，看见了天鹅！", "有点累")
    assert h1 == h2
    assert h1 != h3


def test_gateway_mock_scenarios(monkeypatch):
    real_async_client = httpx.AsyncClient

    def make_client_factory(handler):
        class _FakeAsyncClient:
            def __init__(self, *args, **kwargs):
                self._inner = real_async_client(transport=httpx.MockTransport(handler))

            async def __aenter__(self):
                return self._inner

            async def __aexit__(self, exc_type, exc, tb):
                await self._inner.aclose()

        return _FakeAsyncClient

    # 1. 正常 200
    def ok_handler(request):
        if request.url.path == "/health":
            return httpx.Response(200, json={"status": "ok", "loaded": True, "model": "qwen4-test", "images": True})
        return httpx.Response(
            200,
            json={
                "choices": [{"message": {"content": "正常", "reasoning_content": "想了一下"}}],
                "usage": {"prompt_tokens": 12, "completion_tokens": 8, "completion_tokens_details": {"reasoning_tokens": 5}},
            },
        )

    monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", make_client_factory(ok_handler))
    health = asyncio.run(probe_health("http://mock-host:8080/v1"))
    assert health["online"] is True and health["loaded"] is True
    ok_res = asyncio.run(
        call_chat_completion("http://mock-host:8080/v1", "sk-demo-key", "m", [{"role": "user", "content": "hi"}])
    )
    assert ok_res.success is True
    assert ok_res.reasoning_tokens == 5

    # 2. 鉴权失败 401
    def auth_fail_handler(request):
        return httpx.Response(401, json={"error": {"message": "bad key"}})

    monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", make_client_factory(auth_fail_handler))
    res_401 = asyncio.run(
        call_chat_completion("http://mock-host:8080/v1", "sk-bad", "m", [{"role": "user", "content": "hi"}])
    )
    assert res_401.success is False
    assert res_401.error_category == "auth_401"

    # 3. 离线连接失败
    def offline_handler(request):
        raise httpx.ConnectError("connection refused")

    monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", make_client_factory(offline_handler))
    h_off = asyncio.run(probe_health("http://mock-host:8080/v1"))
    assert h_off["online"] is False
    res_off = asyncio.run(
        call_chat_completion("http://mock-host:8080/v1", "sk-demo", "m", [{"role": "user", "content": "hi"}])
    )
    assert res_off.error_category == "offline"

    # 4. 思考模式耗尽 max_tokens 导致正文为空
    def trunc_handler(request):
        return httpx.Response(
            200,
            json={
                "choices": [{"message": {"content": "", "reasoning_content": "长篇思考..."}}],
                "usage": {"prompt_tokens": 50, "completion_tokens": 2048},
            },
        )

    monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", make_client_factory(trunc_handler))
    res_trunc = asyncio.run(
        call_chat_completion("http://mock-host:8080/v1", "sk-demo", "m", [{"role": "user", "content": "hi"}])
    )
    assert res_trunc.success is False
    assert res_trunc.is_truncated is True
    assert res_trunc.error_category == "truncated"

    # 5. 正文非空但 finish_reason=length（半路 JSON 截断标记）
    def half_json_handler(request):
        return httpx.Response(
            200,
            json={
                "choices": [{"finish_reason": "length", "message": {"content": '{"feedback": {"summary": "写到一', "reasoning_content": "思考"}}],
                "usage": {"prompt_tokens": 50, "completion_tokens": 6144},
            },
        )

    monkeypatch.setattr("app.services.ai.gateway.httpx.AsyncClient", make_client_factory(half_json_handler))
    res_half = asyncio.run(
        call_chat_completion("http://mock-host:8080/v1", "sk-demo", "m", [{"role": "user", "content": "hi"}])
    )
    assert res_half.success is True
    assert res_half.is_truncated is True

    # 6. 未配置 base_url / model_name 直接返回 config_missing
    res_no_url = asyncio.run(
        call_chat_completion("", "sk-demo", "m", [{"role": "user", "content": "hi"}])
    )
    assert res_no_url.success is False
    assert res_no_url.error_category == "config_missing"

    res_no_model = asyncio.run(
        call_chat_completion("http://mock-host:8080/v1", "sk-demo", "", [{"role": "user", "content": "hi"}])
    )
    assert res_no_model.success is False
    assert res_no_model.error_category == "config_missing"


def test_worker_sleep_priority_and_backfill_pause(tmp_path, monkeypatch):
    main_engine, MainSession, ai_engine, AiSession = _build_dual_dbs(tmp_path)
    main_db = MainSession()
    ai_db = AiSession()
    try:
        seed_initial_dino_configs(main_db)
        child = models.User(
            username="kid_q",
            hashed_password=get_password_hash("Pass123!"),
            is_admin=False,
            nickname="小宝",
        )
        main_db.add(child)
        main_db.commit()
        main_db.refresh(child)

        old_log = models.Log(
            user_id=child.id,
            uuid=str(uuid.uuid4()),
            title="旧日记",
            incident_date=datetime.datetime.now() - datetime.timedelta(days=5),
            mood_dino_id=1,
            content="很久以前去公园玩。",
        )
        new_log = models.Log(
            user_id=child.id,
            uuid=str(uuid.uuid4()),
            title="新日记",
            incident_date=datetime.datetime.now(),
            mood_dino_id=1,
            content="今天发生了一件特别精彩的事。",
        )
        main_db.add_all([old_log, new_log])
        main_db.commit()

        update_service_config(
            ai_db,
            AiServiceConfigUpdateRequest(
                enabled=True,
                base_url="http://mock-ai.local:8080/v1",
                model_name="mock-model",
                api_key="sk-fake-1234567890",
                offline_probe_interval_seconds=15,
            ),
        )
        ai_db.add(models_ai.AiUserPolicy(user_id=child.id, is_enabled=True))
        ai_db.commit()

        # 先入队低优历史补跑，再入队高优新日记
        bf_res = start_admin_backfill(main_db, ai_db, scope="all")
        assert bf_res["enqueued_count"] == 2
        high_task = enqueue_diary_task(
            ai_db, child.id, new_log.uuid, compute_log_text_hash(new_log.title, new_log.content, None),
            source="new_log", priority=PRIORITY_HIGH, force=True,
        )
        assert high_task.priority == PRIORITY_HIGH

        worker = AiTaskWorker()

        # 1. 主机关机 -> 任务休眠且 retry_count 保持为 0
        async def fake_offline(base_url, timeout=3.0):
            return {"online": False, "loaded": False, "error": "关机"}

        monkeypatch.setattr("app.services.ai.worker.probe_health", fake_offline)
        step1 = asyncio.run(worker.process_once(MainSession, AiSession))
        assert step1 == "sleeping"
        ai_db.expire_all()
        for t in ai_db.query(models_ai.AiTask).all():
            assert t.status == "sleeping"
            assert t.retry_count == 0
            # 将唤醒时间拨回过去模拟下一轮探测
            t.next_run_at = datetime.datetime.now() - datetime.timedelta(seconds=1)
        ai_db.commit()

        # 2. 暂停历史补跑 -> 主机开机后高优任务优先完成，低优历史任务保持暂停不被执行
        pause_admin_backfill(ai_db)
        processed_uuids = []

        async def fake_online(base_url, timeout=3.0):
            return {"online": True, "loaded": True, "busy": False}

        async def fake_analyze(main_db, ai_db, task, cfg):
            processed_uuids.append(task.log_uuid)
            from app.services.ai.analyzer import AnalyzeOutcome
            return AnalyzeOutcome(ok=True)

        monkeypatch.setattr("app.services.ai.worker.probe_health", fake_online)
        monkeypatch.setattr("app.services.ai.analyzer.analyze_diary_task", fake_analyze)

        step2 = asyncio.run(worker.process_once(MainSession, AiSession))
        assert step2 == "completed"
        assert processed_uuids == [new_log.uuid]

        step3 = asyncio.run(worker.process_once(MainSession, AiSession))
        assert step3 == "idle"

        # 3. 恢复历史补跑 -> 剩余低优 old_log 自动完成
        resume_admin_backfill(ai_db)
        step4 = asyncio.run(worker.process_once(MainSession, AiSession))
        assert step4 == "completed"
        assert processed_uuids == [new_log.uuid, old_log.uuid]
    finally:
        main_db.close()
        ai_db.close()
        main_engine.dispose()
        ai_engine.dispose()


def test_builtin_mood_terms_excluded_from_prompt_and_golden_phrases(tmp_path):
    from app.services.ai.analyzer import _build_diary_context
    from app.services.ai.analyzer_normalizer import collect_builtin_mood_terms, normalize_golden_phrases
    from app.services.ai.prompts import build_dual_archive_messages

    main_engine, MainSession, _, _ = _build_dual_dbs(tmp_path)
    main_db = MainSession()
    try:
        seed_initial_dino_configs(main_db)
        child = models.User(
            username="kid_mood",
            hashed_password=get_password_hash("Pass123!"),
            is_admin=False,
            nickname="小润",
        )
        main_db.add(child)
        main_db.commit()
        main_db.refresh(child)

        log = models.Log(
            user_id=child.id,
            uuid=str(uuid.uuid4()),
            title="接力赛",
            incident_date=datetime.datetime.now(),
            mood_dino_id=3,  # 挺胸霸王龙
            content="晚霞把操场染成橘子汽水色，我拼命冲过了终点。",
            own_thoughts="好开心啊。",
        )
        main_db.add(log)
        main_db.commit()
        main_db.refresh(log)

        ctx, _, _, _ = _build_diary_context(log, include_images=False)
        # 新规：仅传递 mood_score / mood_label 情绪参考信号，不传递内置恐龙名称
        assert "mood_label" in ctx
        assert "mood_score" in ctx
        msgs = build_dual_archive_messages("小恐龙", "L2_GUIDED", ctx)
        prompt_blob = str(msgs)
        assert "挺胸霸王龙" not in prompt_blob

        banned = collect_builtin_mood_terms(main_db)
        assert "挺胸霸王龙" in banned
        filtered = normalize_golden_phrases(
            [
                {"phrase": "挺胸霸王龙", "category": "好词积累", "source_type": "child_original", "explanation": "误收"},
                {"phrase": "像挺胸霸王龙一样神气", "category": "修辞比喻", "source_type": "child_original", "explanation": "含内置名"},
                {"phrase": "橘子汽水色", "category": "景物描写", "source_type": "child_original", "explanation": "生动比喻"},
            ],
            banned_terms=banned,
            child_raw_text=f"{ctx['title']}\n{ctx['content']}\n{ctx['own_thoughts']}",
        )
        assert [item["phrase"] for item in filtered] == ["橘子汽水色"]
    finally:
        main_db.close()
        main_engine.dispose()


def test_json_repair_handles_common_llm_quirks():
    from app.services.ai.json_repair import parse_json_object

    # 1. <think> 残留 + markdown 围栏 + 字符串内真实换行 + 尾逗号
    raw1 = """<think>先仔细读一遍</think>
```json
{
  "feedback": {
    "summary": "第一行点评
第二行点评",
    "badges": ["真实情感",],
  },
}
```"""
    parsed1 = parse_json_object(raw1)
    assert parsed1 is not None
    assert "第二行点评" in parsed1["feedback"]["summary"]
    assert parsed1["feedback"]["badges"] == ["真实情感"]

    # 2. 中文点评内夹杂未转义英文双引号
    raw2 = '{"feedback": {"summary": "你写的"好开心"可以更具体哦！", "issues": []}, "material": {"event_summary": "打扫书桌",},}'
    parsed2 = parse_json_object(raw2)
    assert parsed2 is not None
    assert parsed2["feedback"]["summary"] == '你写的"好开心"可以更具体哦！'
    assert parsed2["material"]["event_summary"] == "打扫书桌"


def test_recover_interrupted_running_tasks(tmp_path):
    from app.services.ai.worker import recover_interrupted_running_tasks

    main_engine, _, ai_engine, AiSession = _build_dual_dbs(tmp_path)
    ai_db = AiSession()
    try:
        t_running = models_ai.AiTask(
            log_uuid="u-run",
            user_id=2,
            content_hash="h1",
            status="running",
            retry_count=0,
            started_at=datetime.datetime.now(),
        )
        t_done = models_ai.AiTask(
            log_uuid="u-done",
            user_id=2,
            content_hash="h2",
            status="completed",
            retry_count=1,
        )
        ai_db.add_all([t_running, t_done])
        ai_db.commit()

        recovered = recover_interrupted_running_tasks(ai_db)
        assert recovered == 1
        ai_db.expire_all()
        reloaded_run = ai_db.query(models_ai.AiTask).filter(models_ai.AiTask.log_uuid == "u-run").first()
        reloaded_done = ai_db.query(models_ai.AiTask).filter(models_ai.AiTask.log_uuid == "u-done").first()
        assert reloaded_run.status == "pending"
        assert reloaded_run.retry_count == 0
        assert reloaded_run.started_at is None
        assert reloaded_run.last_error == "服务重启自动恢复排队"
        assert reloaded_done.status == "completed"
    finally:
        ai_db.close()
        main_engine.dispose()
        ai_engine.dispose()


def test_metrics_only_count_unresolved_failed_tasks(tmp_path, monkeypatch):
    from app.services.ai.metrics_service import build_ai_metrics_dashboard

    main_engine, MainSession, ai_engine, AiSession = _build_dual_dbs(tmp_path)
    main_db = MainSession()
    ai_db = AiSession()
    try:
        async def fake_online(base_url, timeout=2.5):
            return {"online": True, "loaded": True, "model": "mock-model", "error": None}

        monkeypatch.setattr("app.services.ai.metrics_service.probe_health", fake_online)

        # 1. 自动重试后成功的任务（历史失败流水保留，但不计入看板未解决异常）
        t_retried_ok = models_ai.AiTask(
            log_uuid="u-retry-ok", user_id=2, content_hash="h1", status="completed", retry_count=1
        )
        # 2. 曾经彻底失败但后来补跑成功的日记（同 log_uuid 新任务已 completed）
        t_old_failed = models_ai.AiTask(
            log_uuid="u-rerun-ok", user_id=2, content_hash="h2", status="failed", retry_count=3
        )
        # 3. 真正未解决的失败任务（最新任务仍为 failed 且触发截断）
        t_real_failed = models_ai.AiTask(
            log_uuid="u-still-fail", user_id=2, content_hash="h3", status="failed", retry_count=3
        )
        ai_db.add_all([t_retried_ok, t_old_failed, t_real_failed])
        ai_db.flush()

        t_rerun_ok = models_ai.AiTask(
            log_uuid="u-rerun-ok", user_id=2, content_hash="h2", status="completed", retry_count=0
        )
        ai_db.add(t_rerun_ok)
        ai_db.flush()

        ai_db.add_all([
            models_ai.AiRunMetric(
                task_id=t_retried_ok.id, user_id=2, task_type="diary_analysis",
                duration_ms=1000, success=False, error_category="json_parse_error",
            ),
            models_ai.AiRunMetric(
                task_id=t_retried_ok.id, user_id=2, task_type="diary_analysis",
                duration_ms=1200, success=True,
            ),
            models_ai.AiRunMetric(
                task_id=t_old_failed.id, user_id=2, task_type="diary_analysis",
                duration_ms=2000, success=False, is_truncated=True, error_category="truncated",
            ),
            models_ai.AiRunMetric(
                task_id=t_rerun_ok.id, user_id=2, task_type="diary_analysis",
                duration_ms=1100, success=True,
            ),
            models_ai.AiRunMetric(
                task_id=None, user_id=2, task_type="material_search",
                duration_ms=0, success=False, error_category="degraded_offline",
            ),
            models_ai.AiRunMetric(
                task_id=t_real_failed.id, user_id=2, task_type="diary_analysis",
                duration_ms=2500, success=False, is_truncated=True, error_category="truncated",
            ),
        ])
        ai_db.commit()

        metrics = asyncio.run(build_ai_metrics_dashboard(main_db, ai_db))
        assert metrics.queue_failed == 1
        assert metrics.error_category_counts == {"truncated": 1}
        assert metrics.truncated_alert_count == 1
        # 确认底层原始失败流水仍完整保留供排障
        raw_fail_count = (
            ai_db.query(models_ai.AiRunMetric)
            .filter(models_ai.AiRunMetric.error_category == "json_parse_error")
            .count()
        )
        assert raw_fail_count == 1
    finally:
        main_db.close()
        ai_db.close()
        main_engine.dispose()
        ai_engine.dispose()
