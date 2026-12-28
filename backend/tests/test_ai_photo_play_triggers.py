"""
层 2「逗一逗小恐龙」写完日记自动触发、五梯队调度、手动配额隔离、原地提权插队与 Admin 批跑测试。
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
from app.services.ai.analyzer import analyze_diary_task
from app.services.ai.gateway import GatewayChatResult
from app.services.ai.photo_play_backfill_service import (
    ALL_PHOTO_PLAY_MODES,
    PHOTO_PRIO_ADMIN_BACKFILL,
    PHOTO_PRIO_AUTO_DIARY,
    PHOTO_PRIO_CHILD_MANUAL,
    enqueue_auto_photo_plays_for_log,
)
from app.services.ai.photo_play_queue import execute_single_photo_play_task
from app.services.ai.photo_play_queue_helpers import select_next_worker_candidate


def _make_clear_jpeg(path: Path) -> int:
    img = Image.new("RGB", (640, 480), color=(90, 165, 220))
    draw = ImageDraw.Draw(img)
    for idx in range(0, 640, 32):
        draw.rectangle([idx, (idx * 3) % 360, idx + 22, 460], fill=((idx * 17) % 255, (idx * 29) % 255, 95))
    img.save(path, format="JPEG")
    return path.stat().st_size


def _make_black_jpeg(path: Path) -> int:
    Image.new("RGB", (320, 240), color=(0, 0, 0)).save(path, format="JPEG")
    return path.stat().st_size


def _ok_diary_reply(response_mode: str = "normal") -> GatewayChatResult:
    payload = {
        "feedback": {
            "response_mode": response_mode,
            "summary": "今天写得很生动！",
            "comfort_letter": "抱抱你，明天会更好。" if response_mode == "comfort" else "",
            "issues": [],
            "prompts": ["可以补一句声音描写。"],
            "deep_discussion": None,
            "badges": ["观察小能手"],
        },
        "photo_plays": [],
        "material": {
            "event_summary": "放学操场散步",
            "richness_score": 7.5,
            "richness_grade": "NORMAL",
            "dimension_scores": {"event": 8, "emotion": 7, "detail": 7},
            "emotion_arcs": ["开心"],
            "themes": ["日常"],
            "key_details": ["晚风"],
            "skip_fluff_hints": [],
            "search_keywords": ["操场"],
            "scenes": ["操场"],
            "characters": ["我"],
            "writing_points": ["细节"],
        },
        "golden_phrases": [],
    }
    return GatewayChatResult(
        success=True,
        content=json.dumps(payload, ensure_ascii=False),
        duration_ms=100,
        http_status=200,
        finish_reason="stop",
    )


def _ok_photo_reply(headline: str = "晚云独白") -> GatewayChatResult:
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
        duration_ms=90,
        http_status=200,
        finish_reason="stop",
    )


class PhotoPlayTriggersTests(unittest.TestCase):
    def setUp(self):
        self.tmpdir = tempfile.TemporaryDirectory()
        self.main_engine = create_engine(
            f"sqlite:///{(Path(self.tmpdir.name) / 'main.db').as_posix()}",
            connect_args={"check_same_thread": False},
        )
        self.ai_engine = create_engine(
            f"sqlite:///{(Path(self.tmpdir.name) / 'ai.db').as_posix()}",
            connect_args={"check_same_thread": False},
        )
        Base.metadata.create_all(bind=self.main_engine)
        self.MainSession = sessionmaker(bind=self.main_engine, autocommit=False, autoflush=False)
        self.AiSession = sessionmaker(bind=self.ai_engine, autocommit=False, autoflush=False)
        init_ai_database(target_engine=self.ai_engine, session_factory=self.AiSession)

        self.clear_img = Path(self.tmpdir.name) / "clear.jpg"
        self.black_img = Path(self.tmpdir.name) / "black.jpg"
        self.clear_sz = _make_clear_jpeg(self.clear_img)
        self.black_sz = _make_black_jpeg(self.black_img)

        mdb = self.MainSession()
        admin = models.User(username="tr_admin", nickname="家长", hashed_password="x", is_admin=True, is_active=True)
        kid = models.User(username="tr_kid", nickname="乐乐", hashed_password="x", is_admin=False, is_active=True)
        mdb.add_all([admin, kid])
        mdb.commit()
        mdb.refresh(admin)
        mdb.refresh(kid)
        self.admin_id, self.kid_id = admin.id, kid.id
        mdb.close()

        adb = self.AiSession()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        cfg.enabled = True
        cfg.image_analysis_enabled = True
        cfg.base_url = "http://127.0.0.1:9999/v1"
        cfg.model_name = "demo-model"
        cfg.max_vision_images = 4
        cfg.max_queued_photo_play_logs = 5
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
        self.admin_headers = {"Authorization": f"Bearer {create_access_token({'sub': 'tr_admin'})}"}
        self.kid_headers = {"Authorization": f"Bearer {create_access_token({'sub': 'tr_kid'})}"}

    def tearDown(self):
        self.main_engine.dispose()
        self.ai_engine.dispose()
        self.tmpdir.cleanup()

    def _add_log_with_photos(self, log_uuid: str, clear_count: int = 1, black_count: int = 0, days_ago: int = 0):
        mdb = self.MainSession()
        inc = datetime.datetime.now() - datetime.timedelta(days=days_ago)
        log = models.Log(
            uuid=log_uuid, user_id=self.kid_id, mood_dino_id=1,
            title=f"测试日记-{log_uuid}", content="操场晚风很轻快，拍了很多照片。", incident_date=inc,
        )
        mdb.add(log)
        for i in range(clear_count):
            mdb.add(models.Attachment(
                uuid=f"{log_uuid}-c{i}", log_uuid=log_uuid, file_name=f"c{i}.jpg",
                file_path=str(self.clear_img), mime_type="image/jpeg", file_size=self.clear_sz,
            ))
        for i in range(black_count):
            mdb.add(models.Attachment(
                uuid=f"{log_uuid}-b{i}", log_uuid=log_uuid, file_name=f"b{i}.jpg",
                file_path=str(self.black_img), mime_type="image/jpeg", file_size=self.black_sz,
            ))
        mdb.commit()
        mdb.close()

    def test_01_legacy_schema_migration_idempotent(self):
        leg_path = Path(self.tmpdir.name) / "legacy_ai.db"
        eng = create_engine(f"sqlite:///{leg_path.as_posix()}", connect_args={"check_same_thread": False})
        try:
            with eng.begin() as conn:
                conn.execute(text(
                    "CREATE TABLE ai_service_configs ("
                    "id INTEGER PRIMARY KEY, enabled BOOLEAN NOT NULL DEFAULT 0, "
                    "companion_name VARCHAR(32) NOT NULL DEFAULT '小恐龙', base_url VARCHAR(255) NOT NULL DEFAULT '', "
                    "api_key VARCHAR(255) NOT NULL DEFAULT '', model_name VARCHAR(128) NOT NULL DEFAULT '', "
                    "image_analysis_enabled BOOLEAN NOT NULL DEFAULT 0, default_style_level VARCHAR(32) NOT NULL DEFAULT 'L2_GUIDED', "
                    "read_reward_energy INTEGER NOT NULL DEFAULT 5, read_min_seconds INTEGER NOT NULL DEFAULT 15, "
                    "read_daily_limit INTEGER NOT NULL DEFAULT 3, max_concurrency INTEGER NOT NULL DEFAULT 1, "
                    "normal_cooldown_seconds INTEGER NOT NULL DEFAULT 5, backfill_cooldown_seconds INTEGER NOT NULL DEFAULT 20, "
                    "offline_probe_interval_seconds INTEGER NOT NULL DEFAULT 180, max_tokens INTEGER NOT NULL DEFAULT 6144, "
                    "request_timeout_seconds INTEGER NOT NULL DEFAULT 180, backfill_paused BOOLEAN NOT NULL DEFAULT 0, "
                    "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)"
                ))
                conn.execute(text("INSERT INTO ai_service_configs (id, enabled) VALUES (1, 1)"))
                conn.execute(text(
                    "CREATE TABLE ai_photo_play_tasks ("
                    "id INTEGER PRIMARY KEY, user_id INTEGER NOT NULL, log_uuid VARCHAR(64) NOT NULL, "
                    "attachment_uuid VARCHAR(64) NOT NULL, play_mode VARCHAR(24) NOT NULL DEFAULT 'voice', "
                    "status VARCHAR(24) NOT NULL DEFAULT 'pending', next_run_at DATETIME)"
                ))
                conn.execute(text(
                    "INSERT INTO ai_photo_play_tasks (id, user_id, log_uuid, attachment_uuid) VALUES (20001, 1, 'l1', 'a1')"
                ))
            sf = sessionmaker(bind=eng, autocommit=False, autoflush=False)
            init_ai_database(target_engine=eng, session_factory=sf)
            init_ai_database(target_engine=eng, session_factory=sf)
            with eng.connect() as conn:
                cfg_cols = {r[1] for r in conn.execute(text("PRAGMA table_info(ai_service_configs)")).fetchall()}
                pt_cols = {r[1] for r in conn.execute(text("PRAGMA table_info(ai_photo_play_tasks)")).fetchall()}
                idxs = {r[1] for r in conn.execute(text("PRAGMA index_list(ai_photo_play_tasks)")).fetchall()}
                row = conn.execute(text("SELECT source, priority FROM ai_photo_play_tasks WHERE id=20001")).first()
            self.assertTrue({"auto_photo_play_on_diary", "auto_photo_play_modes_json", "auto_photo_play_skip_comfort", "photo_backfill_paused"} <= cfg_cols)
            self.assertTrue({"source", "priority"} <= pt_cols)
            self.assertIn("idx_ai_photo_tasks_status_prio_next", idxs)
            self.assertEqual(tuple(row), ("child_manual", 200))
        finally:
            eng.dispose()

    def test_02_auto_trigger_all_clear_photos_and_skip_backfill_and_comfort(self):
        self._add_log_with_photos("log-auto-5", clear_count=5, black_count=1)
        self._add_log_with_photos("log-bf-noauto", clear_count=1)
        self._add_log_with_photos("log-comfort", clear_count=1)
        mdb, adb = self.MainSession(), self.AiSession()
        try:
            # 预置 1 个已有缓存，验证不会重复入队
            adb.add(models_ai.AiPhotoPlay(
                user_id=self.kid_id, log_uuid="log-auto-5", attachment_uuid="log-auto-5-c0",
                play_mode="voice", lens_label="万物开口说", headline="旧", content_text="旧文",
            ))
            t_new = models_ai.AiTask(
                log_uuid="log-auto-5", user_id=self.kid_id, priority=100, source="new_log", status="running"
            )
            t_bf = models_ai.AiTask(
                log_uuid="log-bf-noauto", user_id=self.kid_id, priority=10, source="admin_backfill", status="running"
            )
            t_cf = models_ai.AiTask(
                log_uuid="log-comfort", user_id=self.kid_id, priority=100, source="new_log", status="running"
            )
            adb.add_all([t_new, t_bf, t_cf])
            adb.commit()
            cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()

            with patch("app.services.ai.analyzer.call_chat_completion", new=AsyncMock(return_value=_ok_diary_reply("normal"))), \
                 patch("app.services.ai.worker.notify_ai_worker") as mock_wake:
                out1 = asyncio.run(analyze_diary_task(mdb, adb, t_new, cfg))
                self.assertTrue(out1.ok)
                mock_wake.assert_called()

            rows = adb.query(models_ai.AiPhotoPlayTask).filter_by(log_uuid="log-auto-5").all()
            # 5 张清晰图 × 4 花样 - 1 已缓存 = 19 条；黑屏废片 log-auto-5-b0 须被跳过
            self.assertEqual(len(rows), 19)
            self.assertTrue(all(r.source == "auto_diary" and r.priority == PHOTO_PRIO_AUTO_DIARY for r in rows))
            self.assertFalse(any(r.attachment_uuid == "log-auto-5-b0" for r in rows))

            # admin_backfill 不自动级联层 2
            with patch("app.services.ai.analyzer.call_chat_completion", new=AsyncMock(return_value=_ok_diary_reply("normal"))):
                asyncio.run(analyze_diary_task(mdb, adb, t_bf, cfg))
            self.assertEqual(adb.query(models_ai.AiPhotoPlayTask).filter_by(log_uuid="log-bf-noauto").count(), 0)

            # comfort 日记在 skip_comfort=True 时跳过；关闭后正常入队
            with patch("app.services.ai.analyzer.call_chat_completion", new=AsyncMock(return_value=_ok_diary_reply("comfort"))):
                asyncio.run(analyze_diary_task(mdb, adb, t_cf, cfg))
            self.assertEqual(adb.query(models_ai.AiPhotoPlayTask).filter_by(log_uuid="log-comfort").count(), 0)

            cfg.auto_photo_play_skip_comfort = False
            adb.commit()
            cnt = enqueue_auto_photo_plays_for_log(mdb, adb, self.kid_id, "log-comfort", "comfort", "new_log")
            self.assertEqual(cnt, len(ALL_PHOTO_PLAY_MODES))
        finally:
            mdb.close()
            adb.close()

    def test_03_five_tier_priority_scheduling(self):
        now = datetime.datetime.now()
        adb = self.AiSession()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        t5 = models_ai.AiPhotoPlayTask(user_id=self.kid_id, log_uuid="l5", attachment_uuid="a5", play_mode="voice", source="admin_backfill", priority=PHOTO_PRIO_ADMIN_BACKFILL, status="pending", next_run_at=now)
        t4 = models_ai.AiTask(user_id=self.kid_id, log_uuid="l4", source="admin_backfill", priority=10, status="pending", next_run_at=now)
        t3 = models_ai.AiPhotoPlayTask(user_id=self.kid_id, log_uuid="l3", attachment_uuid="a3", play_mode="voice", source="auto_diary", priority=PHOTO_PRIO_AUTO_DIARY, status="pending", next_run_at=now)
        t2 = models_ai.AiTask(user_id=self.kid_id, log_uuid="l2", source="new_log", priority=100, status="pending", next_run_at=now)
        t1 = models_ai.AiPhotoPlayTask(user_id=self.kid_id, log_uuid="l1", attachment_uuid="a1", play_mode="voice", source="child_manual", priority=PHOTO_PRIO_CHILD_MANUAL, status="pending", next_run_at=now)
        adb.add_all([t5, t4, t3, t2, t1])
        adb.commit()

        order = []
        for _ in range(5):
            p, d = select_next_worker_candidate(adb, cfg, now)
            if p is not None:
                order.append(f"photo:{p.source}:{p.priority}")
                p.status = "completed"
            else:
                order.append(f"diary:{d.source}:{d.priority}")
                d.status = "completed"
            adb.commit()

        self.assertEqual(order, [
            "photo:child_manual:200",
            "diary:new_log:100",
            "photo:auto_diary:60",
            "diary:admin_backfill:10",
            "photo:admin_backfill:5",
        ])
        adb.close()

    def test_04_quota_isolation_in_place_promotion_and_silent_notifications(self):
        for idx in range(1, 7):
            self._add_log_with_photos(f"log-qi-{idx}", clear_count=1)
        adb = self.AiSession()
        for idx in range(1, 7):
            adb.add(models_ai.AiPhotoPlayTask(
                user_id=self.kid_id, log_uuid=f"log-qi-{idx}", attachment_uuid=f"log-qi-{idx}-c0",
                play_mode="voice", source="auto_diary" if idx <= 3 else "admin_backfill",
                priority=PHOTO_PRIO_AUTO_DIARY if idx <= 3 else PHOTO_PRIO_ADMIN_BACKFILL,
                status="pending",
            ))
        adb.commit()
        adb.close()

        # 6 篇低优任务不占孩子 5 篇手动限额；点中已在 auto_diary 排队的项原地提权不翻倍
        resp = self.client.post(
            "/api/ai/photos/log-qi-1-c0/play",
            headers=self.kid_headers,
            json={"play_mode": "voice"},
        )
        self.assertEqual(resp.status_code, 200)
        body = resp.json()
        self.assertTrue(body["ok"] and body["queued"])
        self.assertFalse(body["quota_exceeded"])
        self.assertEqual(body["active_queued_log_count"], 1)

        adb = self.AiSession()
        all_rows = adb.query(models_ai.AiPhotoPlayTask).filter_by(attachment_uuid="log-qi-1-c0", play_mode="voice").all()
        self.assertEqual(len(all_rows), 1)
        self.assertEqual(all_rows[0].source, "child_manual")
        self.assertEqual(all_rows[0].priority, PHOTO_PRIO_CHILD_MANUAL)

        # 执行 auto_diary 与 admin_backfill 静默零通知；执行 child_manual 写 1 条通知
        mdb = self.MainSession()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        t_auto = adb.query(models_ai.AiPhotoPlayTask).filter_by(attachment_uuid="log-qi-2-c0").first()
        t_bf = adb.query(models_ai.AiPhotoPlayTask).filter_by(attachment_uuid="log-qi-4-c0").first()
        t_man = all_rows[0]
        with patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=AsyncMock(return_value=_ok_photo_reply())):
            asyncio.run(execute_single_photo_play_task(mdb, adb, t_auto, cfg))
            asyncio.run(execute_single_photo_play_task(mdb, adb, t_bf, cfg))
            self.assertEqual(adb.query(models_ai.AiNotification).count(), 0)
            asyncio.run(execute_single_photo_play_task(mdb, adb, t_man, cfg))
            self.assertEqual(adb.query(models_ai.AiNotification).count(), 1)
        mdb.close()
        adb.close()

    def test_05_admin_backfill_lifecycle_config_and_metrics(self):
        self._add_log_with_photos("log-adm-1", clear_count=1, days_ago=1)
        self._add_log_with_photos("log-adm-2", clear_count=1, days_ago=2)
        adb = self.AiSession()
        adb.add(models_ai.AiDiaryFeedback(log_uuid="log-adm-2", user_id=self.kid_id, response_mode="comfort", summary="抱抱"))
        adb.add(models_ai.AiPhotoPlay(
            user_id=self.kid_id, log_uuid="log-adm-1", attachment_uuid="log-adm-1-c0",
            play_mode="voice", lens_label="万物开口说", headline="已有", content_text="旧文",
        ))
        # 同时塞入 1 条孩子手动任务，验证 cancel 批跑绝不误杀它
        adb.add(models_ai.AiPhotoPlayTask(
            user_id=self.kid_id, log_uuid="log-adm-2", attachment_uuid="log-adm-2-c0",
            play_mode="detective", source="child_manual", priority=PHOTO_PRIO_CHILD_MANUAL, status="pending",
        ))
        adb.commit()
        adb.close()

        # 更新自动触发配置
        cfg_resp = self.client.put(
            "/api/admin/ai/config",
            headers=self.admin_headers,
            json={"auto_photo_play_on_diary": True, "auto_photo_play_modes": ["voice", "encyclopedia"], "auto_photo_play_skip_comfort": True},
        )
        self.assertEqual(cfg_resp.status_code, 200)
        self.assertEqual(cfg_resp.json()["auto_photo_play_modes"], ["voice", "encyclopedia"])

        # 启动 Admin 批跑（仅补缺 + 跳过 comfort + 选 2 花样）→ 命中 log-adm-1 的 encyclopedia 共 1 条
        r_start = self.client.post(
            "/api/admin/ai/photo-plays/backfill/start",
            headers=self.admin_headers,
            json={"mode": "missing_only", "play_modes": ["voice", "encyclopedia"], "template_mode": "random", "skip_comfort": True},
        )
        self.assertEqual(r_start.status_code, 200)
        b_start = r_start.json()
        self.assertEqual(b_start["enqueued_count"], 1)
        self.assertEqual(b_start["skipped_cached_count"], 1)
        self.assertEqual(b_start["skipped_comfort_count"], 1)

        # 跨浏览器互斥 409
        r_dup = self.client.post(
            "/api/admin/ai/photo-plays/backfill/start",
            headers=self.admin_headers,
            json={"mode": "missing_only", "play_modes": ["voice"], "template_mode": "random", "skip_comfort": True},
        )
        self.assertEqual(r_dup.status_code, 409)

        # 看板精准统计
        m = self.client.get("/api/admin/ai/metrics", headers=self.admin_headers).json()
        pm = m["photo_play_metrics"]
        self.assertEqual(pm["total_photo_count"], 2)
        self.assertEqual(pm["total_slot_count"], 8)
        self.assertEqual(pm["cached_slot_count"], 1)
        self.assertEqual(pm["child_manual_active"], 1)
        self.assertEqual(pm["admin_backfill_active"], 1)

        # pause 后选单跳过 T5 但仍能选到 T1
        self.assertTrue(self.client.post("/api/admin/ai/photo-plays/backfill/pause", headers=self.admin_headers).json()["photo_backfill_paused"])
        adb = self.AiSession()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        p_picked, _ = select_next_worker_candidate(adb, cfg, datetime.datetime.now())
        self.assertEqual(p_picked.source, "child_manual")
        p_picked.status = "completed"
        adb.commit()
        p_none, _ = select_next_worker_candidate(adb, cfg, datetime.datetime.now())
        self.assertIsNone(p_none)
        adb.close()

        # resume 后恢复可见；cancel 仅终止 admin_backfill 不误杀其他任务
        self.assertFalse(self.client.post("/api/admin/ai/photo-plays/backfill/resume", headers=self.admin_headers).json()["photo_backfill_paused"])
        r_cancel = self.client.post("/api/admin/ai/photo-plays/backfill/cancel", headers=self.admin_headers)
        self.assertEqual(r_cancel.json()["cancelled_count"], 1)

    def test_06_modified_files_under_500_lines(self):
        files = (
            "backend/app/models_ai.py",
            "backend/app/ai_database.py",
            "backend/app/schemas/ai_photo.py",
            "backend/app/schemas/ai.py",
            "backend/app/services/ai/photo_play_backfill_service.py",
            "backend/app/services/ai/photo_play_metrics.py",
            "backend/app/services/ai/config_service.py",
            "backend/app/services/ai/photo_play_queue_helpers.py",
            "backend/app/services/ai/photo_play_queue.py",
            "backend/app/services/ai/photo_play_service.py",
            "backend/app/services/ai/analyzer.py",
            "backend/app/services/ai/worker.py",
            "backend/app/services/ai/metrics_service.py",
            "backend/app/routers/admin_ai.py",
            "frontend/src/api/aiAdmin.ts",
            "frontend/src/views/ai/components/AiPhotoPlayBackfillCard.vue",
            "frontend/src/views/ai/AiAssistantView.vue",
            "frontend/src/views/ai/components/AiMetricsDashboardCard.vue",
        )
        for rel in files:
            line_cnt = len((REPO_ROOT / rel).read_text(encoding="utf-8").splitlines())
            self.assertLessEqual(line_cnt, 500, f"{rel} 行数为 {line_cnt}，超过 500 行上限")


if __name__ == "__main__":
    unittest.main()

