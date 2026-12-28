"""
单图看图互动异步队列、单花样独立风格记忆、按日记去重防堵限流、三级取消与稳妥提速单元测试。
"""

import asyncio
import datetime
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import AsyncMock, patch

from fastapi import FastAPI
from fastapi.testclient import TestClient
from PIL import Image, ImageDraw
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "backend"))

from app import models, models_ai
from app.ai_database import get_ai_db, init_ai_database
from app.auth import create_access_token
from app.database import Base, get_db
from app.routers import admin_ai, ai_child
from app.services.ai.gateway import GatewayChatResult
from app.services.ai.photo_play_helpers import cleanup_attachment_photo_plays
from app.services.ai.photo_play_queue import execute_single_photo_play_task
from app.services.ai.photo_play_service import build_photo_play_inference_options
from app.services.ai.task_queue import cleanup_deleted_logs_ai_data
from app.services.ai.worker import AiTaskWorker, recover_interrupted_running_tasks


def _make_clear_jpeg(path: Path) -> int:
    img = Image.new("RGB", (640, 480), color=(110, 175, 220))
    draw = ImageDraw.Draw(img)
    for idx in range(0, 640, 32):
        draw.rectangle([idx, (idx * 3) % 360, idx + 22, 460], fill=((idx * 17) % 255, (idx * 29) % 255, 95))
    img.save(path, format="JPEG")
    return path.stat().st_size


def _ok_reply(headline: str = "晚云独白") -> GatewayChatResult:
    return GatewayChatResult(
        success=True,
        content=json.dumps({
            "clarity": "clear",
            "skip_play": False,
            "lens_label": "万物开口说",
            "headline": headline,
            "content_text": "橘光刚铺满操场。",
            "extra": {"speaker": "云朵", "reactions": [{"label": "太像了", "reply": "嘿嘿"}]},
        }, ensure_ascii=False),
        duration_ms=120,
        http_status=200,
        finish_reason="stop",
    )


class PhotoPlayQueueTests(unittest.TestCase):
    def setUp(self):
        self.tmpdir = tempfile.TemporaryDirectory()
        main_path = Path(self.tmpdir.name) / "main.db"
        ai_path = Path(self.tmpdir.name) / "ai.db"
        self.main_engine = create_engine(f"sqlite:///{main_path.as_posix()}", connect_args={"check_same_thread": False})
        self.ai_engine = create_engine(f"sqlite:///{ai_path.as_posix()}", connect_args={"check_same_thread": False})
        Base.metadata.create_all(bind=self.main_engine)
        self.MainSession = sessionmaker(bind=self.main_engine, autocommit=False, autoflush=False)
        self.AiSession = sessionmaker(bind=self.ai_engine, autocommit=False, autoflush=False)
        init_ai_database(target_engine=self.ai_engine, session_factory=self.AiSession)

        self.img_path = Path(self.tmpdir.name) / "clear.jpg"
        sz = _make_clear_jpeg(self.img_path)

        mdb = self.MainSession()
        admin = models.User(username="q_admin", nickname="家长", hashed_password="x", is_admin=True, is_active=True)
        kid = models.User(username="q_kid", nickname="乐乐", hashed_password="x", is_admin=False, is_active=True)
        other = models.User(username="q_other", nickname="天天", hashed_password="x", is_admin=False, is_active=True)
        mdb.add_all([admin, kid, other])
        mdb.commit()
        mdb.refresh(admin)
        mdb.refresh(kid)
        mdb.refresh(other)
        self.admin_id, self.kid_id, self.other_id = admin.id, kid.id, other.id

        for idx in range(1, 7):
            log = models.Log(
                uuid=f"log-q-{idx}", user_id=self.kid_id, mood_dino_id=1,
                title=f"日记第{idx}篇", content="操场晚风很轻快。", incident_date=datetime.datetime.now(),
            )
            mdb.add(log)
            mdb.add(models.Attachment(
                uuid=f"att-q-{idx}a", log_uuid=log.uuid, file_name="a.jpg",
                file_path=str(self.img_path), mime_type="image/jpeg", file_size=sz,
            ))
            if idx == 5:
                mdb.add(models.Attachment(
                    uuid="att-q-5b", log_uuid=log.uuid, file_name="b.jpg",
                    file_path=str(self.img_path), mime_type="image/jpeg", file_size=sz,
                ))
        mdb.commit()
        mdb.close()

        adb = self.AiSession()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        cfg.enabled = True
        cfg.image_analysis_enabled = True
        cfg.base_url = "http://127.0.0.1:9999/v1"
        cfg.model_name = "demo-model"
        cfg.max_queued_photo_play_logs = 5
        cfg.thinking_mode = "default"
        cfg.max_tokens = 8192
        adb.add(models_ai.AiUserPolicy(user_id=self.kid_id, is_enabled=True))
        adb.commit()
        adb.close()

        app = FastAPI()
        app.include_router(admin_ai.router)
        app.include_router(ai_child.router)

        def _get_main():
            s = self.MainSession()
            try:
                yield s
            finally:
                s.close()

        def _get_ai():
            s = self.AiSession()
            try:
                yield s
            finally:
                s.close()

        app.dependency_overrides[get_db] = _get_main
        app.dependency_overrides[get_ai_db] = _get_ai
        self.client = TestClient(app)
        self.admin_headers = {"Authorization": f"Bearer {create_access_token({'sub': 'q_admin'})}"}
        self.kid_headers = {"Authorization": f"Bearer {create_access_token({'sub': 'q_kid'})}"}
        self.other_headers = {"Authorization": f"Bearer {create_access_token({'sub': 'q_other'})}"}

    def tearDown(self):
        self.main_engine.dispose()
        self.ai_engine.dispose()
        self.tmpdir.cleanup()

    def test_01_seq_seed_and_config_bounds(self):
        adb = self.AiSession()
        t = models_ai.AiPhotoPlayTask(
            user_id=self.kid_id, log_uuid="log-q-1", attachment_uuid="att-q-1a", play_mode="voice"
        )
        adb.add(t)
        adb.commit()
        adb.refresh(t)
        self.assertGreaterEqual(t.id, 20001)
        adb.close()

        # 越界校验
        bad = self.client.put("/api/admin/ai/config", headers=self.admin_headers, json={"max_queued_photo_play_logs": 0})
        self.assertEqual(bad.status_code, 422)
        bad2 = self.client.put("/api/admin/ai/config", headers=self.admin_headers, json={"max_queued_photo_play_logs": 51})
        self.assertEqual(bad2.status_code, 422)
        good = self.client.put("/api/admin/ai/config", headers=self.admin_headers, json={"max_queued_photo_play_logs": 3})
        self.assertEqual(good.status_code, 200)
        self.assertEqual(good.json()["max_queued_photo_play_logs"], 3)

    def test_02_quota_by_distinct_log_and_unblock_cancel(self):
        # 前 5 篇不同日记各排 1 个任务
        for idx in range(1, 6):
            r = self.client.post(f"/api/ai/photos/att-q-{idx}a/play", headers=self.kid_headers, json={"play_mode": "voice"})
            self.assertEqual(r.status_code, 200)
            self.assertTrue(r.json()["queued"])
            self.assertEqual(r.json()["active_queued_log_count"], idx)

        # 第 5 篇日记同图加新花样 + 另一张图加花样，仍合算 1 篇放行
        r_5_mode = self.client.post("/api/ai/photos/att-q-5a/play", headers=self.kid_headers, json={"play_mode": "detective"})
        self.assertTrue(r_5_mode.json()["queued"])
        r_5_b = self.client.post("/api/ai/photos/att-q-5b/play", headers=self.kid_headers, json={"play_mode": "voice"})
        self.assertTrue(r_5_b.json()["queued"])
        self.assertEqual(r_5_b.json()["active_queued_log_count"], 5)

        # 重复点击同图同花样幂等复用现有任务
        r_dup = self.client.post("/api/ai/photos/att-q-5a/play", headers=self.kid_headers, json={"play_mode": "voice"})
        self.assertTrue(r_dup.json()["queued"])

        # 第 6 篇不同日记触发限流，并返回 5 篇解堵摘要
        r6 = self.client.post("/api/ai/photos/att-q-6a/play", headers=self.kid_headers, json={"play_mode": "voice"})
        b6 = r6.json()
        self.assertFalse(b6["ok"])
        self.assertTrue(b6["quota_exceeded"])
        self.assertEqual(b6["active_queued_log_count"], 5)
        self.assertEqual(len(b6["queued_logs"]), 5)
        log5_summary = next(it for it in b6["queued_logs"] if it["log_uuid"] == "log-q-5")
        self.assertEqual(log5_summary["total_active_count"], 3)

        # 越权账号无法取消他人任务
        c_other = self.client.delete("/api/ai/photos/logs/log-q-5/play-tasks", headers=self.other_headers)
        self.assertEqual(c_other.json()["cancelled_count"], 0)

        # 停止第 5 篇日记后释放额度，第 6 篇立即恢复放行
        c5 = self.client.delete("/api/ai/photos/logs/log-q-5/play-tasks", headers=self.kid_headers)
        self.assertEqual(c5.json()["cancelled_count"], 3)
        self.assertEqual(c5.json()["active_queued_log_count"], 4)
        r6_ok = self.client.post("/api/ai/photos/att-q-6a/play", headers=self.kid_headers, json={"play_mode": "voice"})
        self.assertTrue(r6_ok.json()["queued"])

    def test_03_independent_style_memory_and_no_repeat_across_modes(self):
        adb = self.AiSession()
        # 给日记级记忆设一个固定作家，验证看图默认随机不受影响
        wzq = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="wang_zengqi").first()
        ls = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="lao_she").first()
        ls_id = int(ls.id)
        pol = adb.query(models_ai.AiUserPolicy).filter_by(user_id=self.kid_id).first()
        pol.child_last_template_mode = "fixed"
        pol.child_last_template_id = wzq.id
        adb.commit()
        adb.close()

        # 4 个花样在同图上默认随机抽取且不重复
        seen_tpl_ids = set()
        for mode in ("voice", "detective", "encyclopedia", "mini_story"):
            rq = self.client.post("/api/ai/photos/att-q-1a/play", headers=self.kid_headers, json={"play_mode": mode})
            tid = rq.json()["task_id"]
            mdb, adb = self.MainSession(), self.AiSession()
            task = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=tid).first()
            cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
            with patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
                 patch("app.services.ai.photo_play_service.call_chat_completion", new=AsyncMock(return_value=_ok_reply(f"标题-{mode}"))):
                rc = asyncio.run(execute_single_photo_play_task(mdb, adb, task, cfg))
            self.assertEqual(rc, "photo_completed")
            item = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-q-1a", play_mode=mode).first()
            self.assertEqual(item.preferred_template_mode, "random")
            seen_tpl_ids.add(item.template_id)
            mdb.close()
            adb.close()
        self.assertEqual(len(seen_tpl_ids), 4)

        # 单独把 detective 固定为老舍 → 换一句保持老舍，不影响 voice
        rf = self.client.post("/api/ai/photos/att-q-1a/play", headers=self.kid_headers, json={"play_mode": "detective", "template_mode": "fixed", "template_id": ls_id})
        mdb, adb = self.MainSession(), self.AiSession()
        task_f = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=rf.json()["task_id"]).first()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        with patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=AsyncMock(return_value=_ok_reply("京味侦探"))):
            asyncio.run(execute_single_photo_play_task(mdb, adb, task_f, cfg))
        det_item = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-q-1a", play_mode="detective").first()
        voice_item = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-q-1a", play_mode="voice").first()
        self.assertEqual(det_item.preferred_template_mode, "fixed")
        self.assertEqual(det_item.preferred_template_id, ls_id)
        self.assertEqual(voice_item.preferred_template_mode, "random")
        mdb.close()
        adb.close()

        # 改回 random
        rr = self.client.post("/api/ai/photos/att-q-1a/play", headers=self.kid_headers, json={"play_mode": "detective", "force_refresh": True, "template_mode": "random"})
        mdb, adb = self.MainSession(), self.AiSession()
        task_r = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=rr.json()["task_id"]).first()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        with patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=AsyncMock(return_value=_ok_reply("随机侦探"))):
            asyncio.run(execute_single_photo_play_task(mdb, adb, task_r, cfg))
        det_after = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-q-1a", play_mode="detective").first()
        self.assertEqual(det_after.preferred_template_mode, "random")
        self.assertIsNone(det_after.preferred_template_id)
        mdb.close()
        adb.close()

    def test_04_cancel_running_prevents_dirty_write_and_thinking_downgrade(self):
        adb = self.AiSession()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        opts = build_photo_play_inference_options(cfg)
        self.assertEqual(opts.thinking_mode, "low")
        # 先预埋一条旧缓存
        adb.add(models_ai.AiPhotoPlay(
            user_id=self.kid_id, log_uuid="log-q-1", attachment_uuid="att-q-1a",
            play_mode="voice", headline="旧标题", content_text="旧内容",
            preferred_template_mode="random",
        ))
        adb.commit()
        adb.close()

        rq = self.client.post("/api/ai/photos/att-q-1a/play", headers=self.kid_headers, json={"play_mode": "voice", "force_refresh": True})
        tid = rq.json()["task_id"]

        async def _slow_and_cancel(*args, **kwargs):
            # 模拟推理途中用户主动停止，DB 状态已变 cancelled
            s = self.AiSession()
            row = s.query(models_ai.AiPhotoPlayTask).filter_by(id=tid).first()
            row.status = "cancelled"
            s.add(row)
            s.commit()
            s.close()
            return _ok_reply("不应覆盖的新标题")

        mdb, adb = self.MainSession(), self.AiSession()
        task = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=tid).first()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        with patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=AsyncMock(side_effect=_slow_and_cancel)):
            rc = asyncio.run(execute_single_photo_play_task(mdb, adb, task, cfg))
        self.assertEqual(rc, "photo_cancelled")
        item = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-q-1a", play_mode="voice").first()
        self.assertEqual(item.headline, "旧标题")
        notif_cnt = adb.query(models_ai.AiNotification).filter_by(attachment_uuid="att-q-1a").count()
        self.assertEqual(notif_cnt, 0)
        mdb.close()
        adb.close()

    def test_05_worker_priority_unreadable_sleep_recovery_and_cleanup(self):
        # 同时插入低优日记任务与看图互动任务 → Worker 必须优先执行看图任务
        adb = self.AiSession()
        adb.add(models_ai.AiTask(user_id=self.kid_id, log_uuid="log-q-2", priority=10, source="admin_backfill", status="pending"))
        adb.commit()
        adb.close()
        rq = self.client.post("/api/ai/photos/att-q-2a/play", headers=self.kid_headers, json={"play_mode": "voice"})
        tid = rq.json()["task_id"]

        worker = AiTaskWorker()
        unreadable_reply = GatewayChatResult(
            success=True,
            content=json.dumps({"clarity": "unclear", "skip_play": True, "lens_label": "万物开口说", "headline": "", "content_text": "", "extra": {}}),
            http_status=200,
        )
        with patch("app.services.ai.worker.probe_health", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=AsyncMock(return_value=unreadable_reply)):
            res1 = asyncio.run(worker.process_once(main_session_factory=self.MainSession, ai_session_factory=self.AiSession))
        # 清晰图首次被模型判 unclear -> 记 model_abstain 并自动换模板重试
        self.assertEqual(res1, "photo_retried")
        adb = self.AiSession()
        t_mid = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=tid).first()
        self.assertEqual(t_mid.status, "pending")
        self.assertEqual(t_mid.retry_count, 1)
        self.assertTrue(t_mid.failed_template_ids)
        t_mid.next_run_at = datetime.datetime.now() - datetime.timedelta(seconds=1)
        adb.commit()
        abstain_m = adb.query(models_ai.AiRunMetric).filter_by(error_category="model_abstain").first()
        self.assertIsNotNone(abstain_m)
        self.assertFalse(abstain_m.success)
        adb.close()

        # 重试耗尽仍 unclear 才落为终态 unreadable
        with patch("app.services.ai.worker.probe_health", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=AsyncMock(return_value=unreadable_reply)):
            res2 = asyncio.run(worker.process_once(main_session_factory=self.MainSession, ai_session_factory=self.AiSession))
        self.assertEqual(res2, "photo_completed")

        adb = self.AiSession()
        t_after = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=tid).first()
        self.assertEqual(t_after.status, "unreadable")
        # unreadable 不落脏缓存、不弹通知
        self.assertIsNone(adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-q-2a").first())
        self.assertEqual(adb.query(models_ai.AiNotification).filter_by(attachment_uuid="att-q-2a").count(), 0)

        # 物理纯黑图本地拦截直接 unreadable 且不消耗重试次数
        black_path = Path(self.tmpdir.name) / "black.jpg"
        Image.new("RGB", (200, 200), (0, 0, 0)).save(black_path, format="JPEG")
        mdb = self.MainSession()
        mdb.add(models.Attachment(uuid="att-q-black", log_uuid="log-q-3", file_name="bk.jpg", file_path=str(black_path), mime_type="image/jpeg", file_size=500))
        mdb.commit()
        t_black = models_ai.AiPhotoPlayTask(user_id=self.kid_id, log_uuid="log-q-3", attachment_uuid="att-q-black", play_mode="voice", status="pending")
        adb.add(t_black)
        adb.commit()
        adb.refresh(t_black)
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        rc_bk = asyncio.run(execute_single_photo_play_task(mdb, adb, t_black, cfg))
        self.assertEqual(rc_bk, "photo_completed")
        adb.refresh(t_black)
        self.assertEqual(t_black.status, "unreadable")
        self.assertEqual(t_black.retry_count, 0)
        mdb.close()

        # 僵尸 running 复位自愈
        t_zombie = models_ai.AiPhotoPlayTask(
            user_id=self.kid_id, log_uuid="log-q-3", attachment_uuid="att-q-3a", play_mode="detective", status="running", retry_count=0
        )
        adb.add(t_zombie)
        adb.commit()
        rec = recover_interrupted_running_tasks(adb)
        self.assertGreaterEqual(rec, 1)
        adb.refresh(t_zombie)
        self.assertEqual(t_zombie.status, "pending")
        self.assertEqual(t_zombie.retry_count, 0)

        # 删图与删日记级联清理
        cleanup_attachment_photo_plays(adb, "att-q-3a", "log-q-3")
        self.assertEqual(adb.query(models_ai.AiPhotoPlayTask).filter_by(attachment_uuid="att-q-3a").count(), 0)

        adb.add(models_ai.AiPhotoPlayTask(
            user_id=self.kid_id, log_uuid="log-q-4", attachment_uuid="att-q-4a", play_mode="voice", status="pending"
        ))
        adb.commit()
        cleanup_deleted_logs_ai_data(adb, ["log-q-4"])
        self.assertEqual(adb.query(models_ai.AiPhotoPlayTask).filter_by(log_uuid="log-q-4").count(), 0)
        adb.close()

    def test_06_false_skip_play_accepted_and_persona_leak_resampled(self):
        adb = self.AiSession()
        su = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="su_shi").first()
        su_id = int(su.id)
        adb.close()

        rq = self.client.post(
            "/api/ai/photos/att-q-1a/play", headers=self.kid_headers,
            json={"play_mode": "encyclopedia", "template_mode": "fixed", "template_id": su_id},
        )
        tid = rq.json()["task_id"]

        # 首次：clarity=partial 且 skip_play=True（应采信），但包含“苏老夫子”（触发纠偏重采样）且末尾粘连 }"
        leak_reply = GatewayChatResult(
            success=True,
            content=json.dumps({
                "clarity": "partial",
                "lens_label": "恐龙图鉴卡",
                "headline": "《认真较劲现场》",
                "content_text": "挺有苏老夫子那股洒脱劲儿。",
                "extra": {"card_type": "学习战报卡", "stars": 4, "fun_fact": "把压力变成风景。 }"},
                "skip_play": True,
            }, ensure_ascii=False),
            http_status=200, finish_reason="stop",
        )
        clean_reply = GatewayChatResult(
            success=True,
            content=json.dumps({
                "clarity": "partial",
                "lens_label": "恐龙图鉴卡",
                "headline": "《认真较劲现场》",
                "content_text": "顶灯亮晃晃，照着稳步向前冲的劲头。",
                "extra": {"card_type": "学习战报卡", "stars": 4, "fun_fact": "把压力变成风景。 }"},
                "skip_play": True,
            }, ensure_ascii=False),
            http_status=200, finish_reason="stop",
        )
        mdb, adb = self.MainSession(), self.AiSession()
        task = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=tid).first()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        mock_llm = AsyncMock(side_effect=[leak_reply, clean_reply])
        with patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=mock_llm):
            rc = asyncio.run(execute_single_photo_play_task(mdb, adb, task, cfg))
        self.assertEqual(rc, "photo_completed")
        self.assertEqual(mock_llm.call_count, 2)
        item = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-q-1a", play_mode="encyclopedia").first()
        self.assertIsNotNone(item)
        self.assertEqual(item.lens_label, "学习战报卡")
        self.assertEqual(item.headline, "认真较劲现场")
        self.assertNotIn("苏老夫子", item.content_text)
        self.assertEqual(json.loads(item.extra_json)["fun_fact"], "把压力变成风景。")
        self.assertEqual(adb.query(models_ai.AiRunMetric).filter_by(error_category="persona_leak", success=False).count(), 1)
        self.assertEqual(adb.query(models_ai.AiRunMetric).filter_by(task_type="photo_play", success=True).count(), 1)
        mdb.close()
        adb.close()

    def test_07_sanitize_photo_extra_artifacts_ellipsis_and_mood_tag(self):
        from app.services.ai.photo_play_service import _sanitize_photo_extra
        from app.services.ai.analyzer_normalizer import (
            normalize_diary_photo_plays,
            normalize_issues,
            normalize_str_list,
        )

        det = _sanitize_photo_extra({
            "clue": "抵住眉心的手指], {",
            "reactions": [
                {"label": "被你猜中", "reply": "..."},
                {"label": "差一点点", "reply": "……"},
                {"label": "这是秘密", "reply": "   "},
            ],
        }, play_mode="detective")
        self.assertEqual(det["clue"], "抵住眉心的手指")
        replies = [r["reply"] for r in det["reactions"]]
        self.assertEqual(len(set(replies)), 3)
        for rpl in replies:
            self.assertNotIn("...", rpl)
            self.assertTrue(rpl)

        voice = _sanitize_photo_extra({
            "speaker": "发丝",
            "reactions": [{"label": "瞎编啦", "reply": '想挡一下再眯会儿神。}],\"'}],
        }, play_mode="voice")
        self.assertEqual(voice["reactions"][0]["reply"], "想挡一下再眯会儿神。")

        story = _sanitize_photo_extra({"mood_tag": "日常/幽默/温馨/小吐槽"}, play_mode="mini_story")
        self.assertIn(story["mood_tag"], ("日常", "幽默", "温馨", "小吐槽"))
        self.assertEqual(story["mood_tag"], "日常")

        # 验证层 1 visual_tags 顿号拆分
        pps, tags = normalize_diary_photo_plays(
            [{"photo_index": 1, "clarity": "clear", "headline": "桌角", "bubble": "好整齐！", "visual_tags": ["窗帘、吊灯、置物架、眯眼、刘海"], "reactions": [{"label": "哈哈戳中", "reply": "被抓到了"}], "skip_play": False}],
            {1: "att-1"},
            is_comfort_mode=False,
        )
        self.assertEqual(len(pps), 1)
        self.assertEqual(tags, ["窗帘", "吊灯", "置物架", "眯眼", "刘海"])

        # 验证 normalize_str_list 过滤键名碎片与占位 "."，normalize_issues 清理 "." 保留有效建议
        cleaned_list = normalize_str_list(["deep_discussion: {,", "highlight: null,", ".", "可以多写一个动作细节。,"], 5)
        self.assertEqual(cleaned_list, ["可以多写一个动作细节。"])
        cleaned_issues = normalize_issues([
            {"category": "流水账", "original": "说了好几遍", "issue": ".", "suggestion": "精简成一句生动的概括。,"},
            {"category": "病句", "original": "x", "issue": "highlight:", "suggestion": "."},
        ])
        self.assertEqual(len(cleaned_issues), 1)
        self.assertEqual(cleaned_issues[0]["issue"], "表达可以更精炼")
        self.assertEqual(cleaned_issues[0]["suggestion"], "精简成一句生动的概括。")

    def test_08_photo_play_metric_task_id_and_duplicate_headline_resample(self):
        adb = self.AiSession()
        adb.add(models_ai.AiPhotoPlay(
            user_id=self.kid_id, log_uuid="log-q-1", attachment_uuid="att-q-1a",
            play_mode="voice", lens_label="万物开口说", headline="发丝下的深呼吸",
            content_text="旧内容", preferred_template_mode="random",
        ))
        adb.commit()
        adb.close()

        rq = self.client.post("/api/ai/photos/att-q-1a/play", headers=self.kid_headers, json={"play_mode": "mini_story"})
        self.assertEqual(rq.status_code, 200)
        tid = rq.json()["task_id"]

        dup_reply = GatewayChatResult(
            success=True,
            content=json.dumps({
                "clarity": "clear", "lens_label": "3句日记小番外",
                "headline": "发丝间的深呼吸", "content_text": "灯光亮晃晃。",
                "extra": {"mood_tag": "小吐槽"}, "skip_play": False,
            }, ensure_ascii=False),
            http_status=200, finish_reason="stop",
        )
        fresh_reply = GatewayChatResult(
            success=True,
            content=json.dumps({
                "clarity": "clear", "lens_label": "3句日记小番外",
                "headline": "灯下单词突围战", "content_text": "嘴上喊着难，心里却笑开了花。",
                "extra": {"mood_tag": "幽默"}, "skip_play": False,
            }, ensure_ascii=False),
            http_status=200, finish_reason="stop",
        )
        mdb, adb = self.MainSession(), self.AiSession()
        task = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=tid).first()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        mock_llm = AsyncMock(side_effect=[dup_reply, fresh_reply])
        with patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=mock_llm):
            rc = asyncio.run(execute_single_photo_play_task(mdb, adb, task, cfg))
        self.assertEqual(rc, "photo_completed")
        self.assertEqual(mock_llm.call_count, 2)
        saved = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-q-1a", play_mode="mini_story").first()
        self.assertEqual(saved.headline, "灯下单词突围战")
        metric = adb.query(models_ai.AiRunMetric).filter_by(task_type="photo_play", task_id=tid).first()
        self.assertIsNotNone(metric)
        self.assertEqual(metric.task_id, tid)
        self.assertTrue(metric.success)
        mdb.close()
        adb.close()


if __name__ == "__main__":
    unittest.main()
