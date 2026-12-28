"""
写作伙伴提示词工坊、内置文学名家模板（5 大分类每类 ≥ 5 位作家）、4 级解析与孩子记忆、智能防连抽及 force_all 补跑单元测试。
"""

import datetime
import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import AsyncMock, patch

from fastapi import FastAPI
from fastapi.testclient import TestClient
from PIL import Image
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

import sys

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "backend"))

from app import models, models_ai
from app.ai_database import AIBase, get_ai_db, init_ai_database
from app.auth import create_access_token
from app.database import Base, get_db
from app.routers import admin_ai, admin_ai_prompts, ai_child
from app.services.ai.gateway import GatewayChatResult
from app.services.ai.photo_prompts import PLAY_MODE_LABELS, build_single_photo_play_messages
from app.services.ai.prompt_registry import bump_prompt_registry_version, get_prompt_text
from app.services.ai.prompt_template_service import (
    pick_random_template,
    resolve_effective_template,
    resolve_user_style_preference,
    save_child_style_memory,
    seed_builtin_templates,
)
from app.services.ai.prompts import build_dual_archive_messages
from app.services.ai.task_queue import start_admin_backfill


class PromptWorkshopTests(unittest.TestCase):
    def setUp(self):
        self.tmpdir = tempfile.TemporaryDirectory()
        self.main_db_path = Path(self.tmpdir.name) / "main.db"
        self.ai_db_path = Path(self.tmpdir.name) / "ai.db"
        self.override_toml = Path(self.tmpdir.name) / "ai_prompts_override.toml"
        os.environ["DINOROAR_AI_PROMPTS_OVERRIDE_PATH"] = str(self.override_toml)

        self.main_engine = create_engine(f"sqlite:///{self.main_db_path.as_posix()}", connect_args={"check_same_thread": False})
        self.ai_engine = create_engine(f"sqlite:///{self.ai_db_path.as_posix()}", connect_args={"check_same_thread": False})
        Base.metadata.create_all(bind=self.main_engine)
        self.MainSession = sessionmaker(bind=self.main_engine, autocommit=False, autoflush=False)
        self.AiSession = sessionmaker(bind=self.ai_engine, autocommit=False, autoflush=False)
        init_ai_database(target_engine=self.ai_engine, session_factory=self.AiSession)

        mdb = self.MainSession()
        self.admin = models.User(username="pw_admin", nickname="家长", hashed_password="x", is_admin=True, is_active=True)
        self.kid = models.User(username="pw_kid", nickname="乐乐", hashed_password="x", is_admin=False, is_active=True)
        mdb.add_all([self.admin, self.kid])
        mdb.commit()
        mdb.refresh(self.admin)
        mdb.refresh(self.kid)
        self.admin_id = self.admin.id
        self.kid_id = self.kid.id

        from PIL import ImageDraw
        self.img_path = Path(self.tmpdir.name) / "sample.jpg"
        demo_img = Image.new("RGB", (640, 480), color=(120, 180, 210))
        drawer = ImageDraw.Draw(demo_img)
        for idx in range(0, 640, 32):
            drawer.rectangle([idx, (idx * 3) % 360, idx + 22, 460], fill=((idx * 17) % 255, (idx * 29) % 255, 90))
        demo_img.save(self.img_path, format="JPEG")
        self.log = models.Log(
            uuid="log-pw-1",
            user_id=self.kid_id,
            mood_dino_id=1,
            title="夕阳下的操场",
            content="今天放学在操场跑完步，抬头看见云边亮起一道橘色光芒。",
            own_thoughts="跑完虽然累，但心里很敞亮。",
            incident_date=datetime.datetime.now(),
        )
        self.att = models.Attachment(
            uuid="att-pw-1",
            log_uuid="log-pw-1",
            file_name="sample.jpg",
            file_path=str(self.img_path),
            mime_type="image/jpeg",
            file_size=self.img_path.stat().st_size,
            md5="md5-pw-1",
        )
        try:
            mdb.add_all([self.log, self.att])
            mdb.commit()
        finally:
            mdb.close()

        adb = self.AiSession()
        cfg = adb.query(models_ai.AiServiceConfig).filter(models_ai.AiServiceConfig.id == 1).first()
        cfg.enabled = True
        cfg.base_url = "http://127.0.0.1:9999/v1"
        cfg.model_name = "test-model"
        cfg.image_analysis_enabled = True
        cfg.allow_child_template_switch = True
        adb.add(cfg)
        adb.add(models_ai.AiUserPolicy(user_id=self.kid_id, is_enabled=True))
        adb.commit()
        adb.close()

        app = FastAPI()
        app.include_router(admin_ai.router)
        app.include_router(admin_ai_prompts.router)
        app.include_router(ai_child.router)

        def _get_m():
            db = self.MainSession()
            try:
                yield db
            finally:
                db.close()

        def _get_a():
            db = self.AiSession()
            try:
                yield db
            finally:
                db.close()

        app.dependency_overrides[get_db] = _get_m
        app.dependency_overrides[get_ai_db] = _get_a
        self.client = TestClient(app)
        self.admin_headers = {"Authorization": f"Bearer {create_access_token({'sub': 'pw_admin'})}"}
        self.kid_headers = {"Authorization": f"Bearer {create_access_token({'sub': 'pw_kid'})}"}

    def tearDown(self):
        os.environ.pop("DINOROAR_AI_PROMPTS_OVERRIDE_PATH", None)
        self.main_engine.dispose()
        self.ai_engine.dispose()
        self.tmpdir.cleanup()

    def test_01_seed_builtin_templates_seq_and_no_feng_suffix(self):
        adb = self.AiSession()
        tpls = adb.query(models_ai.AiPromptTemplate).order_by(models_ai.AiPromptTemplate.id.asc()).all()
        self.assertEqual(len(tpls), 33)
        self.assertGreaterEqual(tpls[0].id, 18001)
        by_key = {t.template_key: t for t in tpls}
        for must_have in (
            "chekhov", "lao_she", "o_henry", "mark_twain", "qian_zhongshu", "zheng_yuanjie",
            "li_bai", "su_shi", "xin_qiji", "zhuang_zi", "qu_yuan", "lu_you", "victor_hugo",
            "shi_tiesheng", "lu_xun", "yang_jiang", "hemingway", "tagore", "wang_zengqi",
            "feng_zikai", "liang_shiqiu", "feng_jicai", "huang_beijia", "bing_xin",
            "cao_wenxuan", "lin_qingxuan", "liang_xiaosheng", "zhu_ziqing", "shen_congwen",
            "wang_wei", "liu_zongyuan", "fabre", "thoreau",
        ):
            self.assertIn(must_have, by_key)
        for retired_key in ("humor_default", "wu_chengen", "zhu_kezhen", "ye_shengtao", "jules_verne", "ba_jin", "ji_xianlin", "saint_exupery", "xiao_hong", "li_juan", "seton", "xu_xiake"):
            self.assertNotIn(retired_key, by_key)
        expected_counts = {"幽默机趣": 6, "豪放浪漫": 7, "哲思叩心": 5, "烟火白描": 4, "细腻温情": 5, "写景诗画": 4, "自然博物": 2}
        cat_counts = {c: 0 for c in expected_counts}
        emojis = []
        for t in tpls:
            self.assertIn(t.category, expected_counts)
            cat_counts[t.category] += 1
            emojis.append(t.badge_emoji)
            self.assertFalse(t.badge_label.endswith("风"), f"印章不应含风字: {t.badge_label}")
            self.assertNotIn("风 ·", t.name, f"名称不应含风字: {t.name}")
            self.assertTrue(t.comfort_guardrail.strip())
            for fv in (t.name, t.badge_label, t.category, t.author_intro, t.core_persona, t.diary_style_rule, t.photo_style_rule, t.comfort_guardrail, t.sample_preview, t.avoid_words):
                self.assertNotIn("AI", (fv or "").upper(), f"模板 {t.template_key} 不得含 AI 字样")
        self.assertEqual(len(emojis), len(set(emojis)), "内置模板 badge_emoji 必须互不重复")
        self.assertEqual(cat_counts, expected_counts)

        # 验证 Admin 与 Child DTO 均下发与 TOML 一致的 category_icon（及 Admin category_desc）
        from app.services.ai.prompt_registry import load_builtin_categories
        cat_meta_map = {c["name"]: c for c in load_builtin_categories()}
        admin_tpls = self.client.get("/api/admin/ai/templates", headers=self.admin_headers).json()
        self.assertEqual(len(admin_tpls), 33)
        for item in admin_tpls:
            expected_meta = cat_meta_map[item["category"]]
            self.assertEqual(item["category_icon"], expected_meta["icon"])
            self.assertEqual(item["category_desc"], expected_meta["description"])
        child_status = self.client.get("/api/ai/status", headers=self.kid_headers).json()
        self.assertEqual(child_status["active_template_mode"], "random")
        self.assertEqual(child_status["default_template_badge"], "🎲 随机风格")
        self.assertEqual(len(child_status["available_templates"]), 33)
        for opt in child_status["available_templates"]:
            self.assertEqual(opt["category_icon"], cat_meta_map[opt["category"]]["icon"])

        # 修改汪曾祺后再次播种不得覆盖管理员修改
        wzq = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="wang_zengqi").first()
        wzq.author_intro = "管理员定制简介"
        adb.commit()
        self.assertEqual(seed_builtin_templates(adb), 0)
        adb.refresh(wzq)
        self.assertEqual(wzq.author_intro, "管理员定制简介")
        adb.close()

    def test_02_prompt_hot_reload_validation_and_corrupt_toml_fallback(self):
        # 1. 孩子端访问管理接口一律 403
        self.assertEqual(self.client.get("/api/admin/ai/prompts", headers=self.kid_headers).status_code, 403)
        self.assertEqual(self.client.get("/api/admin/ai/templates", headers=self.kid_headers).status_code, 403)

        # 2. 损坏宿主机 TOML 自动回退内置默认不抛错
        self.override_toml.write_text("[[[broken toml", encoding="utf-8")
        self.assertIn("万物开口说", get_prompt_text("photo.mode_voice"))

        # 3. 合法 L2 TOML 文件覆盖热生效
        self.override_toml.write_text(
            '[prompts."photo.mode_voice"]\ncontent = "FILE_OVERRIDE_VOICE_MARKER"\n',
            encoding="utf-8",
        )
        self.assertEqual(get_prompt_text("photo.mode_voice"), "FILE_OVERRIDE_VOICE_MARKER")

        # 4. DB 覆盖缺失占位符返回 400
        bad = self.client.put(
            "/api/admin/ai/prompts/photo.shared_rules",
            headers=self.admin_headers,
            json={"content": "删掉了占位符"},
        )
        self.assertEqual(bad.status_code, 400)

        # 5. DB 覆盖（19001+）优先级高于 L2 文件，恢复默认后回退 L2
        ok = self.client.put(
            "/api/admin/ai/prompts/photo.mode_voice",
            headers=self.admin_headers,
            json={"content": "DB_OVERRIDE_VOICE_MARKER"},
        )
        self.assertEqual(ok.status_code, 200)
        self.assertEqual(ok.json()["source"], "db")
        adb = self.AiSession()
        ov = adb.query(models_ai.AiPromptOverride).first()
        self.assertGreaterEqual(ov.id, 19001)
        self.assertEqual(get_prompt_text("photo.mode_voice", ai_db=adb), "DB_OVERRIDE_VOICE_MARKER")
        adb.close()

        rst = self.client.delete("/api/admin/ai/prompts/photo.mode_voice", headers=self.admin_headers)
        self.assertEqual(rst.status_code, 200)
        self.assertEqual(rst.json()["source"], "file")
        bump_prompt_registry_version()

    def test_03_all_scene_photo_prompts_and_comfort_guardrail(self):
        self.assertEqual(PLAY_MODE_LABELS["mini_story"], "3句日记小番外")
        voice_msg = build_single_photo_play_messages("乐乐龙", "L3_TEEN", "voice", {"title": "运动会"}, "", False, "", [], "data:image/jpeg;base64,x")
        ency_msg = build_single_photo_play_messages("乐乐龙", "L3_TEEN", "encyclopedia", {"title": "舞台演出"}, "", False, "", [], "data:image/jpeg;base64,x")
        story_msg = build_single_photo_play_messages("乐乐龙", "L3_TEEN", "mini_story", {"title": "操场晚霞"}, "", False, "", [], "data:image/jpeg;base64,x")
        self.assertIn("球鞋", voice_msg[0]["content"])
        self.assertIn("舞台表演", voice_msg[0]["content"])
        for card_type in ("展品铭牌", "博物卡", "风景纪念卡", "运动高光卡", "舞台星光卡", "学习战报卡"):
            self.assertIn(card_type, ency_msg[0]["content"])
        self.assertIn("3句日记小番外", story_msg[0]["content"])

        adb = self.AiSession()
        mt = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="mark_twain").first()
        diary_msgs = build_dual_archive_messages(
            "乐乐龙", "L3_TEEN", {"title": "委屈", "content": "今天很委屈"}, ai_db=adb, template=mt
        )
        self.assertIn("马克·吐温", diary_msgs[0]["content"])
        self.assertIn("情绪熔断专属温柔护栏", diary_msgs[0]["content"])
        self.assertIn("完全收起反语与玩笑", diary_msgs[0]["content"])
        adb.close()

    def test_04_memory_4_level_priority_anti_repeat_and_switch_disabled(self):
        adb = self.AiSession()
        zy = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="zheng_yuanjie").first()
        wzq = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="wang_zengqi").first()
        # 智能防连抽 20 次均不得抽中排除项
        for _ in range(20):
            picked = pick_random_template(adb, exclude_template_id=wzq.id)
            self.assertNotEqual(picked.id, wzq.id)

        # 孩子选择随机记忆 → 新日记自动延续随机
        self.assertTrue(save_child_style_memory(adb, self.kid_id, "random", None))
        pref = resolve_user_style_preference(adb, self.kid_id)
        self.assertEqual(pref.active_template_mode, "random")
        self.assertEqual(pref.style_preference_source, "child_memory")

        # 孩子选择固定郑渊洁 → 下次默认郑渊洁
        self.assertTrue(save_child_style_memory(adb, self.kid_id, "fixed", zy.id))
        tpl = resolve_effective_template(adb, self.kid_id)
        self.assertEqual(tpl.id, zy.id)

        # 关闭自选总开关 → 暂停记忆并忽略临时参数，回退家长/全局默认
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        cfg.allow_child_template_switch = False
        cfg.default_template_mode = "fixed"
        cfg.default_template_id = wzq.id
        adb.commit()
        tpl_off = resolve_effective_template(adb, self.kid_id, requested_mode="random")
        self.assertEqual(tpl_off.id, wzq.id)

        # 重新打开并 follow_default 清空记忆
        cfg.allow_child_template_switch = True
        adb.commit()
        save_child_style_memory(adb, self.kid_id, "follow_default", None)
        pref_rst = resolve_user_style_preference(adb, self.kid_id)
        self.assertEqual(pref_rst.style_preference_source, "global_default")
        self.assertEqual(pref_rst.active_template_id, wzq.id)
        adb.close()

    def test_05_photo_play_switch_failure_preserves_cache_and_memory(self):
        import asyncio
        from app.services.ai.photo_play_queue import execute_single_photo_play_task

        adb = self.AiSession()
        wzq = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="wang_zengqi").first()
        ls = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="lao_she").first()
        wzq_id, ls_id = wzq.id, ls.id
        adb.close()

        ok_reply = GatewayChatResult(
            success=True,
            content=json.dumps({
                "clarity": "clear",
                "skip_play": False,
                "lens_label": "万物开口说",
                "headline": "晚云小独白",
                "content_text": "橘光刚铺满操场。",
                "extra": {"speaker": "云朵", "reactions": []},
            }, ensure_ascii=False),
            duration_ms=100,
            http_status=200,
        )
        fail_reply = GatewayChatResult(success=False, error_category="offline", error_message="offline", http_status=0)

        # 异步入队 → Worker 执行成功 → 单图单花样偏好记住汪曾祺（与日记级记忆解耦）
        r1 = self.client.post(
            "/api/ai/photos/att-pw-1/play",
            headers=self.kid_headers,
            json={"play_mode": "voice", "template_mode": "fixed", "template_id": wzq_id},
        )
        self.assertEqual(r1.status_code, 200)
        b1 = r1.json()
        self.assertTrue(b1["ok"])
        self.assertTrue(b1["queued"])
        tid1 = b1["task_id"]

        mdb, adb = self.MainSession(), self.AiSession()
        t1 = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=tid1).first()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        with patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=AsyncMock(return_value=ok_reply)):
            res_code = asyncio.run(execute_single_photo_play_task(mdb, adb, t1, cfg))
        self.assertEqual(res_code, "photo_completed")
        saved = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-pw-1", play_mode="voice").first()
        self.assertEqual(saved.template_badge_snapshot, "🍵 汪曾祺")
        self.assertTrue(saved.template_intro_snapshot)
        self.assertEqual(saved.preferred_template_mode, "fixed")
        self.assertEqual(saved.preferred_template_id, wzq_id)
        mdb.close()
        adb.close()

        # 切换到老舍时模型离线 → 转 sleeping 保旧缓存与原花样偏好不被脏写
        r2 = self.client.post(
            "/api/ai/photos/att-pw-1/play",
            headers=self.kid_headers,
            json={"play_mode": "voice", "template_mode": "fixed", "template_id": ls_id},
        )
        self.assertEqual(r2.status_code, 200)
        tid2 = r2.json()["task_id"]
        mdb, adb = self.MainSession(), self.AiSession()
        t2 = adb.query(models_ai.AiPhotoPlayTask).filter_by(id=tid2).first()
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        with patch("app.services.ai.photo_play_service.probe_health_cached", new=AsyncMock(return_value={"online": True, "loaded": True, "busy": False})), \
             patch("app.services.ai.photo_play_service.call_chat_completion", new=AsyncMock(return_value=fail_reply)):
            res_code2 = asyncio.run(execute_single_photo_play_task(mdb, adb, t2, cfg))
        self.assertEqual(res_code2, "photo_sleeping")
        saved_after = adb.query(models_ai.AiPhotoPlay).filter_by(attachment_uuid="att-pw-1", play_mode="voice").first()
        self.assertEqual(saved_after.template_badge_snapshot, "🍵 汪曾祺")
        self.assertEqual(saved_after.preferred_template_id, wzq_id)
        mdb.close()
        adb.close()

    def test_06_clone_delete_cleanup_and_force_all_backfill(self):
        adb = self.AiSession()
        wzq = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="wang_zengqi").first()
        wzq_id = wzq.id
        adb.close()

        cloned = self.client.post(
            f"/api/admin/ai/templates/{wzq_id}/clone",
            headers=self.admin_headers,
            json={"new_name": "史铁生 · 沉思抒情"},
        )
        self.assertEqual(cloned.status_code, 200)
        cid = cloned.json()["id"]
        self.assertGreaterEqual(cid, 18001)

        # 设为孩子记忆并删除自定义模板 → 自动清空引用
        adb = self.AiSession()
        save_child_style_memory(adb, self.kid_id, "fixed", cid)
        adb.close()

        deleted = self.client.delete(f"/api/admin/ai/templates/{cid}", headers=self.admin_headers)
        self.assertEqual(deleted.status_code, 200)
        adb = self.AiSession()
        pol = adb.query(models_ai.AiUserPolicy).filter_by(user_id=self.kid_id).first()
        self.assertIsNone(pol.child_last_template_mode)
        self.assertIsNone(pol.child_last_template_id)

        # 写入已有 feedback 后，force_all 依然能全量强制入队，且显式风格透传与校验生效
        adb.add(models_ai.AiDiaryFeedback(log_uuid="log-pw-1", user_id=self.kid_id, summary="old"))
        adb.commit()
        mdb = self.MainSession()
        res = start_admin_backfill(mdb, adb, scope="force_all", template_mode="random")
        self.assertEqual(res["enqueued_count"], 1)
        self.assertIn("随机风格", res["message"])
        t_rand = adb.query(models_ai.AiTask).filter_by(log_uuid="log-pw-1", source="admin_backfill").order_by(models_ai.AiTask.id.desc()).first()
        self.assertEqual(t_rand.requested_template_mode, "random")
        self.assertIsNone(t_rand.requested_template_id)

        # 关闭孩子端切换开关后，管理员补跑 force_requested=True 仍严格生效指定作家
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        cfg.allow_child_template_switch = False
        adb.commit()
        lb = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="li_bai").first()
        picked_forced = resolve_effective_template(
            adb, self.kid_id, requested_mode="fixed", requested_template_id=lb.id, force_requested=True
        )
        self.assertEqual(picked_forced.id, lb.id)
        adb.delete(t_rand)
        adb.commit()

        # API 层透传指定模板与停用/不存在模板 400 拦截
        ok_fixed = self.client.post(
            "/api/admin/ai/backfill/start",
            headers=self.admin_headers,
            json={"scope": "force_all", "template_mode": "fixed", "template_id": lb.id},
        )
        self.assertEqual(ok_fixed.status_code, 200)
        self.assertEqual(ok_fixed.json()["enqueued_count"], 1)
        self.assertIn("李白", ok_fixed.json()["message"])
        t_fixed = adb.query(models_ai.AiTask).filter_by(log_uuid="log-pw-1", source="admin_backfill").order_by(models_ai.AiTask.id.desc()).first()
        self.assertEqual(t_fixed.requested_template_mode, "fixed")
        self.assertEqual(t_fixed.requested_template_id, lb.id)
        adb.delete(t_fixed)
        adb.commit()

        bad_tpl = self.client.post(
            "/api/admin/ai/backfill/start",
            headers=self.admin_headers,
            json={"scope": "force_all", "template_mode": "fixed", "template_id": 999999},
        )
        self.assertEqual(bad_tpl.status_code, 400)

        # 不传 days（留空=全部）时，不得被默认 180 天截断，须能命中 300 天前的老日记
        old_log = models.Log(
            uuid="log-pw-300d",
            user_id=self.kid_id,
            mood_dino_id=1,
            title="300天前旧日记",
            content="很久以前写的日记也应该能全量重跑。",
            incident_date=datetime.datetime.now() - datetime.timedelta(days=300),
        )
        mdb.add(old_log)
        mdb.commit()
        res_all_hist = self.client.post(
            "/api/admin/ai/backfill/start",
            headers=self.admin_headers,
            json={"scope": "force_all", "template_mode": "random"},
        )
        self.assertEqual(res_all_hist.status_code, 200)
        self.assertEqual(res_all_hist.json()["enqueued_count"], 2)
        mdb.close()
        adb.close()

    def test_07_five_categories_legacy_migration_and_default_badge_fallback(self):
        from app.services.ai.feedback_serializer import serialize_feedback
        from app.services.ai.photo_play_helpers import serialize_photo_play
        from app.services.ai.prompt_template_service import seed_builtin_templates

        valid_cats = {"幽默机趣", "豪放浪漫", "哲思叩心", "烟火白描", "细腻温情", "写景诗画", "自然博物"}
        adb = self.AiSession()
        rows = adb.query(models_ai.AiPromptTemplate).filter_by(is_builtin=True).all()
        self.assertEqual(len(rows), 33)
        self.assertTrue(all(r.category in valid_cats for r in rows), [r.category for r in rows])

        # 模拟旧分类名、跨类归位与管理员自定义分类共存 → 仅迁移旧默认分类，不动自定义
        fzk = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="feng_zikai").first()
        fb_tpl = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="fabre").first()
        ss = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="su_shi").first()
        lx = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="lu_xun").first()
        ls = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="lao_she").first()
        fzk.category = "轻快趣谈"
        fb_tpl.category = "博物奇观"
        ss.category = "写景诗画"
        lx.category = "烟火白描"
        ls.category = "家长自定义"
        adb.commit()
        seed_builtin_templates(adb)
        for obj in (fzk, fb_tpl, ss, lx, ls):
            adb.refresh(obj)
        self.assertEqual(fzk.category, "幽默机趣")
        self.assertEqual(fb_tpl.category, "自然博物")
        self.assertEqual(ss.category, "豪放浪漫")
        self.assertEqual(lx.category, "哲思叩心")
        self.assertEqual(ls.category, "家长自定义")

        # 默认配置一律走 random（不硬编码任何具体作家）
        cfg = adb.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        self.assertEqual(cfg.default_template_mode, "random")
        self.assertIsNone(cfg.default_template_id)
        init_pref = resolve_user_style_preference(adb, self.kid_id)
        self.assertEqual(init_pref.active_template_mode, "random")
        self.assertEqual(init_pref.default_template_badge, "🎲 随机风格")

        # 模拟旧默认 humor_default 与 wu_chengen 退场 → 自动清空并切回 random，且保留管理员自定义模板
        old_builtin = models_ai.AiPromptTemplate(template_key="humor_default", name="轻快幽默伙伴", badge_emoji="🦕", badge_label="轻快伙伴", category="幽默机趣", is_builtin=True, is_enabled=True, sort_order=10)
        old_wce = models_ai.AiPromptTemplate(template_key="wu_chengen", name="吴承恩 · 机灵奇趣", badge_emoji="🐒", badge_label="吴承恩", category="幽默机趣", is_builtin=True, is_enabled=True, sort_order=15)
        custom_tpl = models_ai.AiPromptTemplate(template_key="parent_custom_x", name="家长自创", badge_emoji="🍀", badge_label="自创", category="家长自定义", is_builtin=False, is_enabled=True, sort_order=300)
        adb.add_all([old_builtin, old_wce, custom_tpl])
        adb.commit()
        adb.refresh(old_builtin)
        adb.refresh(old_wce)
        cfg.default_template_mode = "fixed"
        cfg.default_template_id = old_wce.id
        adb.commit()
        save_child_style_memory(adb, self.kid_id, "fixed", old_builtin.id)
        seed_builtin_templates(adb)
        adb.refresh(cfg)
        self.assertIsNone(adb.query(models_ai.AiPromptTemplate).filter_by(template_key="humor_default").first())
        self.assertIsNone(adb.query(models_ai.AiPromptTemplate).filter_by(template_key="wu_chengen").first())
        self.assertIsNone(cfg.default_template_id)
        self.assertEqual(cfg.default_template_mode, "random")
        self.assertIsNotNone(adb.query(models_ai.AiPromptTemplate).filter_by(template_key="parent_custom_x").first())
        pol = adb.query(models_ai.AiUserPolicy).filter_by(user_id=self.kid_id).first()
        self.assertIsNone(pol.child_last_template_mode)
        self.assertIsNone(pol.child_last_template_id)

        # 空快照反馈与看图互动记录自动兜底中性经典文风（不强安具体作家名）
        fb = models_ai.AiDiaryFeedback(log_uuid="log-fallback", user_id=self.kid_id, summary="s")
        pp = models_ai.AiPhotoPlay(id=17099, user_id=self.kid_id, log_uuid="log-fallback", attachment_uuid="att-fb", play_mode="voice", lens_label="万物开口说", headline="h", content_text="c")
        fb_dto = serialize_feedback("log-fallback", "乐乐龙", 5, 15, fb, None, None)
        pp_dto = serialize_photo_play(pp)
        self.assertEqual(fb_dto.template_badge, "📖 经典文风")
        self.assertEqual(pp_dto.template_badge, "📖 经典文风")
        self.assertTrue(fb_dto.template_intro and pp_dto.template_intro)
        adb.close()

    def test_08_zero_hardcoding_gate(self):
        targets = (
            "backend/app/services/ai/prompt_template_service.py",
            "backend/app/services/ai/persona_guard.py",
            "backend/app/services/ai/feedback_serializer.py",
            "frontend/src/views/ai/components/AiPolicyStyleCard.vue",
            "frontend/src/views/ai/components/AiTemplateManagerCard.vue",
            "frontend/src/views/ai/components/AiTemplateEditModal.vue",
            "frontend/src/views/ai/components/AiStyleHierarchyPicker.vue",
            "backend/app/static/js/shared/companion_style_picker.js",
            "android/app/src/main/java/com/example/dinoroar/ui/common/AiStyleBadgeComponents.kt",
            "android/app/src/main/java/com/example/dinoroar/ui/common/AiStylePickerSheetDialog.kt",
        )
        forbidden = (
            "DEFAULT_TEMPLATE_KEY", "STANDARD_CATS", "STANDARD_CATEGORY_OPTIONS",
            "STANDARD_STYLE_CATEGORIES", "styleCategoryIcon",
            "wu_chengen", "吴承恩", "chekhov", "契诃夫", "humor_default",
            "幽默机趣", "豪放浪漫", "哲思叩心", "烟火白描", "细腻温情", "写景诗画", "自然博物",
        )
        for rel in targets:
            text = (REPO_ROOT / rel).read_text(encoding="utf-8")
            for token in forbidden:
                self.assertNotIn(token, text, f"检测到禁止硬编码字面量 {token!r} 于 {rel}")

    def test_09_builtin_spec_hash_upgrade_and_persona_leak_guard(self):
        from app.services.ai.persona_guard import (
            clean_generated_text_artifact,
            detect_author_persona_leak,
            find_duplicate_headline,
            is_copied_prompt_demo,
            is_schema_key_leak,
            strip_outer_book_quotes,
        )
        from app.services.ai.prompt_template_service import reset_builtin_template, seed_builtin_templates

        adb = self.AiSession()
        # 1. 模拟存量旧库（builtin_spec_hash 为空且仍位于内置标准分类）启动自动升级
        thoreau = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="thoreau").first()
        thoreau.name = "梭罗 · 瓦尔登湖笔记"
        thoreau.builtin_spec_hash = ""
        # 2. 模拟管理员手工定制过某内置模板（有 hash 但正文被改）→ 升级时必须保留
        wzq = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="wang_zengqi").first()
        wzq.author_intro = "家长手改定制简介"
        adb.commit()

        seed_builtin_templates(adb)
        adb.refresh(thoreau)
        adb.refresh(wzq)
        self.assertEqual(thoreau.name, "梭罗 · 瓦尔登湖")
        self.assertTrue(thoreau.builtin_spec_hash)
        self.assertEqual(wzq.author_intro, "家长手改定制简介")

        # 恢复出厂默认同步重置 builtin_spec_hash
        reset_builtin_template(adb, wzq.id)
        adb.refresh(wzq)
        self.assertNotEqual(wzq.author_intro, "家长手改定制简介")
        self.assertTrue(wzq.builtin_spec_hash)

        # 3. 作家名号穿帮检测与孩子原文词汇豁免
        su = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="su_shi").first()
        oh = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="o_henry").first()
        fb = adb.query(models_ai.AiPromptTemplate).filter_by(template_key="fabre").first()
        self.assertEqual(detect_author_persona_leak(su, ["颇有苏老夫子的豪气"]), "苏老夫子")
        self.assertEqual(detect_author_persona_leak(su, ["一句一蓑烟雨任平生"]), "一蓑烟雨任平生")
        self.assertEqual(detect_author_persona_leak(oh, ["很有欧·亨利式的反转"]), "欧·亨利式")
        self.assertIsNone(detect_author_persona_leak(su, ["风雨拍窗也稳稳走在自己节奏里"]))
        self.assertIsNone(detect_author_persona_leak(fb, ["读了法布尔的《昆虫记》很有收获"], child_raw_text="今天我读了法布尔的昆虫记"))

        # 4. 受控解码碎字符、合法括号保留、外层书名号与占位词清洗
        self.assertEqual(clean_generated_text_artifact("就像电脑过热时需要强制冷却一样。 }"), "就像电脑过热时需要强制冷却一样。")
        self.assertEqual(clean_generated_text_artifact("其实它是在给旁边的纸巾盒做按摩呢}],"), "其实它是在给旁边的纸巾盒做按摩呢")
        self.assertEqual(clean_generated_text_artifact("正在脑内复盘刚才的失误现场呢！], {"), "正在脑内复盘刚才的失误现场呢！")
        self.assertEqual(clean_generated_text_artifact("表情有点严肃？}],] {,"), "表情有点严肃？")
        self.assertEqual(clean_generated_text_artifact("隔着屏幕都感受到了那股倔劲儿！}, {"), "隔着屏幕都感受到了那股倔劲儿！")
        self.assertEqual(clean_generated_text_artifact("看这嘴角都要压不住了！}]],"), "看这嘴角都要压不住了！")
        self.assertEqual(clean_generated_text_artifact("分明在策划一场‘零食突围战’！}], ["), "分明在策划一场‘零食突围战’！")
        self.assertEqual(clean_generated_text_artifact('想挡一下再眯会儿神。}],\"'), "想挡一下再眯会儿神。")
        self.assertEqual(clean_generated_text_artifact("测试[1]]"), "测试[1]")
        self.assertEqual(clean_generated_text_artifact("好开心！ }"), "好开心！")
        self.assertEqual(clean_generated_text_artifact("很有生活趣味。,"), "很有生活趣味。")
        self.assertEqual(clean_generated_text_artifact("拉钩上吊100年不许变,"), "拉钩上吊100年不许变")
        # 合法括号与中文右引号不得误伤
        self.assertEqual(clean_generated_text_artifact("测试[1]"), "测试[1]")
        self.assertEqual(clean_generated_text_artifact("结果{a:1}"), "结果{a:1}")
        self.assertEqual(clean_generated_text_artifact("他说：“好！”"), "他说：“好！”")
        # 句首英文角色前缀剥离（不误伤正常英文词前缀）
        self.assertEqual(clean_generated_text_artifact("Don: 爸爸嘴上说着……"), "爸爸嘴上说着……")
        self.assertEqual(clean_generated_text_artifact("Tip: 试试加个动作"), "试试加个动作")
        self.assertEqual(clean_generated_text_artifact("Apple: 苹果"), "Apple: 苹果")
        self.assertEqual(clean_generated_text_artifact("English: 怎么表达更地道？"), "English: 怎么表达更地道？")
        # 同图标题防撞车判定
        self.assertEqual(find_duplicate_headline("发丝间的深呼吸", ["发丝下的深呼吸"]), "发丝下的深呼吸")
        self.assertIsNone(find_duplicate_headline("期末考前渡劫现场", ["发丝下的深呼吸"]))
        # JSON Schema 键名碎片拦截（不误伤中英混排整句）
        self.assertTrue(is_schema_key_leak("deep_discussion: {,"))
        self.assertTrue(is_schema_key_leak("highlight: null,"))
        self.assertTrue(is_schema_key_leak("badges: [,"))
        self.assertTrue(is_schema_key_leak("golden_exphs]: [,"))
        self.assertFalse(is_schema_key_leak("English: 怎么表达更地道？"))
        self.assertFalse(is_schema_key_leak("今天和爸爸拉钩啦！"))
        # 占位词/省略号拦截
        self.assertTrue(is_copied_prompt_demo("..."))
        self.assertTrue(is_copied_prompt_demo("……"))
        self.assertTrue(is_copied_prompt_demo("日常/幽默/温馨/小吐槽"))
        self.assertTrue(is_copied_prompt_demo("1句贴合台词的俏皮回应"))
        self.assertTrue(is_copied_prompt_demo("1句贴合线索的俏皮回应"))
        self.assertTrue(is_copied_prompt_demo("说话主角名"))
        self.assertTrue(is_copied_prompt_demo("你盯上的真实线索"))
        self.assertTrue(is_copied_prompt_demo("1句短小知识或接地气点评"))
        self.assertTrue(is_copied_prompt_demo("画面里开口说话的真实具体对象（严禁照抄占位词）"))
        self.assertFalse(is_copied_prompt_demo("白炽灯"))
        self.assertFalse(is_copied_prompt_demo("作业本右下角画了只小猫"))
        self.assertFalse(is_copied_prompt_demo("橡皮擦能粘走铅笔石墨"))
        self.assertFalse(is_copied_prompt_demo("哈哈，这也被你看穿啦！"))

        from app.services.ai.photo_play_helpers import _sanitize_photo_extra

        cleaned_voice = _sanitize_photo_extra(
            {
                "speaker": "说话主角名",
                "reactions": [{"label": "太像了", "reply": "灯管晃了两下偷笑！"}],
            },
            "voice",
        )
        self.assertEqual(cleaned_voice["speaker"], "")
        self.assertEqual(cleaned_voice["reactions"], [{"label": "太像了", "reply": "灯管晃了两下偷笑！"}])
        cleaned_detective = _sanitize_photo_extra({"clue": "你盯上的真实线索"}, "detective")
        self.assertEqual(cleaned_detective["clue"], "")
        cleaned_enc = _sanitize_photo_extra({"fun_fact": "1句短小知识或接地气点评"}, "encyclopedia")
        self.assertEqual(cleaned_enc["fun_fact"], "")
        cleaned_real = _sanitize_photo_extra(
            {"speaker": "白炽灯", "clue": "作业本右下角画了只小猫", "fun_fact": "橡皮擦能粘走铅笔石墨"},
            "encyclopedia",
        )
        self.assertEqual(cleaned_real["speaker"], "白炽灯")
        self.assertEqual(cleaned_real["clue"], "作业本右下角画了只小猫")
        self.assertEqual(cleaned_real["fun_fact"], "橡皮擦能粘走铅笔石墨")
        self.assertEqual(strip_outer_book_quotes("《《天花板观测站》》"), "天花板观测站")
        self.assertEqual(strip_outer_book_quotes("《甲》和《乙》"), "《甲》和《乙》")
        adb.close()


if __name__ == "__main__":
    unittest.main()
