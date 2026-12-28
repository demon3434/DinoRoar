"""
写作伙伴「情绪熔断与暖心回信 + 路线 C 看图互动 + 7 条防显傻护栏」单元测试。
采用标准库 unittest，兼容 `python -m unittest` 与 `pytest`。
覆盖：
1. ai_database 平滑加列迁移与 ai_photo_plays 首条主键 17001 号段；
2. gateway trust_env=False、EXIF 方向自动摆正、max_side=768 与纯黑/纯白废片本地拦截；
3. photo_prompts 反套路/防穿帮/分龄约束 & 槽位编号映射越界丢弃 & 最多精选 2 张；
4. 轻晒图 (< 25 字带图) 豁免流水账挑刺；
5. 搞笑夸张过滤不误判低落 & 历史治愈记忆相关性门控；
6. 全图片综合指纹、30s 滑动防抖合并、running 期间换图挂接力 + CAS superseded 丢弃过期结果；
7. 删图 / 同 UUID 覆写清理 ai_photo_plays 与剔除彩蛋，存活图缓存保留；
8. 层 2 单图互动：缓存命中、force_refresh 去重与升温 (0.65)、失败保旧缓存、越权拦截、废片/弃权兜底、离线降级、策略 B 只读与脱敏看板零隐私泄露。
"""

import asyncio
import datetime
import json
import os
import sys
import tempfile
import unittest
import uuid
from pathlib import Path
from unittest.mock import AsyncMock, patch

from PIL import Image, ImageDraw
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models, models_ai
from app.ai_database import create_ai_engine, init_ai_database
from app.auth import get_password_hash
from app.database import Base
from app.services.ai import analyzer as ai_analyzer
from app.services.ai import gateway as ai_gateway
from app.services.ai import photo_play_service
from app.services.ai.analyzer_normalizer import (
    filter_fluff_issues_for_photo_share,
    is_short_photo_diary,
    normalize_diary_photo_plays,
    normalize_response_mode,
)
from app.services.ai.comfort_context import find_related_healing_memories, has_low_mood_signal
from app.services.ai.image_quality import prepare_vision_image
from app.services.ai.metrics_service import build_ai_metrics_dashboard
from app.services.ai.photo_prompts import build_single_photo_play_messages
from app.services.ai.task_queue import (
    PRIORITY_HIGH,
    cleanup_deleted_logs_ai_data,
    compute_log_composite_hash,
    enqueue_diary_task,
)
from app.services.ai.worker import AiTaskWorker


def _make_textured_image(path: Path, size=(1200, 800), exif_orientation: int | None = None) -> Path:
    img = Image.new("RGB", size, (180, 210, 235))
    draw = ImageDraw.Draw(img)
    for i in range(0, size[0], 40):
        draw.line([(i, 0), (i, size[1])], fill=(40, 80, 140), width=4)
    for j in range(0, size[1], 40):
        draw.rectangle([j, 50, j + 28, size[1] - 50], fill=(220, 120, 60))
    if exif_orientation is not None:
        exif = img.getexif()
        exif[274] = exif_orientation
        img.save(path, format="JPEG", exif=exif, quality=90)
    else:
        img.save(path, format="JPEG", quality=90)
    return path


def _make_solid_image(path: Path, color=(0, 0, 0)) -> Path:
    Image.new("RGB", (400, 400), color).save(path, format="JPEG")
    return path


def _build_env(tmp_dir: Path):
    main_engine = create_engine(
        f"sqlite:///{(tmp_dir / 'dinoroar.db').as_posix()}",
        connect_args={"check_same_thread": False},
    )
    MainSession = sessionmaker(autocommit=False, autoflush=False, bind=main_engine)
    Base.metadata.create_all(bind=main_engine)

    ai_engine = create_ai_engine(f"sqlite:///{(tmp_dir / 'dinoroar_ai.db').as_posix()}")
    AiSession = sessionmaker(autocommit=False, autoflush=False, bind=ai_engine)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)

    main_db = MainSession()
    ai_db = AiSession()

    dino_happy = models.DinoConfig(
        id=1, legacy_key="happy", name="翼龙", mood_label="开心", mood_score=5, image_url="/d.png", sort_order=1, is_active=True
    )
    dino_sad = models.DinoConfig(
        id=2, legacy_key="sad", name="棘龙", mood_label="伤心", mood_score=2, image_url="/s.png", sort_order=2, is_active=True
    )
    child = models.User(
        username="kid1", hashed_password=get_password_hash("pw"), is_admin=False, nickname="小朋友"
    )
    other = models.User(
        username="kid2", hashed_password=get_password_hash("pw"), is_admin=False, nickname="另一个"
    )
    main_db.add_all([dino_happy, dino_sad, child, other])
    main_db.commit()
    main_db.refresh(child)
    main_db.refresh(other)

    cfg = ai_db.query(models_ai.AiServiceConfig).filter(models_ai.AiServiceConfig.id == 1).first()
    cfg.enabled = True
    cfg.companion_name = "小恐龙"
    cfg.base_url = "http://192.168.4.30:8080/v1"
    cfg.model_name = "qwen4-35b-a3b-balanced"
    cfg.image_analysis_enabled = True
    cfg.max_vision_images = 4
    cfg.normal_cooldown_seconds = 0
    ai_db.add(models_ai.AiUserPolicy(user_id=child.id, is_enabled=True, style_level_override="L2_GUIDED"))
    ai_db.commit()

    return main_engine, ai_engine, MainSession, AiSession, main_db, ai_db, child, other, dino_happy, dino_sad


class TestAiComfortAndPhotoPlay(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp_dir = Path(self._tmp.name)
        (
            self.main_engine,
            self.ai_engine,
            self.MainSession,
            self.AiSession,
            self.main_db,
            self.ai_db,
            self.child,
            self.other,
            self.dino_happy,
            self.dino_sad,
        ) = _build_env(self.tmp_dir)

    def tearDown(self):
        self.main_db.close()
        self.ai_db.close()
        self.main_engine.dispose()
        self.ai_engine.dispose()
        self._tmp.cleanup()

    def test_01_schema_migration_and_17001_seed(self):
        # 首条 ai_photo_plays 记录必须从 17001 起步
        row = models_ai.AiPhotoPlay(
            user_id=self.child.id,
            log_uuid="log-seed",
            attachment_uuid="att-seed",
            play_mode="voice",
            lens_label="万物开口说",
            headline="测试",
            content_text="内容",
        )
        self.ai_db.add(row)
        self.ai_db.commit()
        self.ai_db.refresh(row)
        self.assertEqual(row.id, 17001)

        # 验证 ai_diary_feedbacks 新列存在且默认正确
        cols = {
            r[1] for r in self.ai_db.execute(text("PRAGMA table_info(ai_diary_feedbacks)")).fetchall()
        }
        for col in ("response_mode", "comfort_letter", "photo_plays_json", "analyzed_image_count"):
            self.assertIn(col, cols)

    def test_02_image_quality_exif_768_and_unreadable(self):
        # 1200x800 带 EXIF 旋转 6 (顺时针90°) -> 摆正并缩略后应为竖图且长边 <= 768
        rot_path = _make_textured_image(self.tmp_dir / "rot.jpg", size=(1200, 800), exif_orientation=6)
        res_rot = prepare_vision_image(str(rot_path), max_side=768)
        self.assertIsNotNone(res_rot.data_url)
        self.assertLessEqual(max(res_rot.width, res_rot.height), 768)
        self.assertGreater(res_rot.height, res_rot.width)

        # 纯黑/纯白捂镜头废片直接本地拦截
        black_path = _make_solid_image(self.tmp_dir / "black.jpg", (0, 0, 0))
        white_path = _make_solid_image(self.tmp_dir / "white.jpg", (255, 255, 255))
        self.assertEqual(prepare_vision_image(str(black_path)).clarity_level, "unreadable")
        self.assertIsNone(prepare_vision_image(str(black_path)).data_url)
        self.assertEqual(prepare_vision_image(str(white_path)).clarity_level, "unreadable")

    def test_03_normalizer_slots_skip_play_and_short_share(self):
        slot_map = {1: "uuid-a", 2: "uuid-b", 3: "uuid-c", 4: "uuid-d", 5: "uuid-e"}
        raw = [
            {"photo_index": 99, "clarity": "clear", "bubble": "越界应丢弃", "visual_tags": ["鬼影子"]},
            {"photo_index": 1, "clarity": "unclear", "skip_play": True, "bubble": "糊图弃权", "visual_tags": ["猜错"]},
            {"photo_index": 2, "clarity": "partial", "skip_play": True, "lens": "万物开口说", "headline": "《标题2》", "bubble": "台词2", "reactions": [{"label": "哈哈戳中", "reply": "简短俏皮回应"}], "visual_tags": ["橘猫"]},
            {"photo_index": 3, "clarity": "clear", "lens": "恐龙美术馆", "headline": "标题3", "bubble": "台词3", "visual_tags": ["水彩画"]},
            {"photo_index": 4, "clarity": "clear", "lens": "万物开口说", "headline": "照抄", "bubble": "云层把最后一道橘光留给水面啦，今天沿着湖边走这一圈，风都慢了半拍。", "visual_tags": ["云朵"]},
            {"photo_index": 2, "clarity": "clear", "lens": "大侦探猜谜", "headline": "重复2", "bubble": "重复台词", "visual_tags": ["猫"]},
        ]
        plays, tags = normalize_diary_photo_plays(raw, slot_map, is_comfort_mode=False, max_highlights=2)
        self.assertEqual([p["attachment_uuid"] for p in plays], ["uuid-b", "uuid-c"])
        self.assertEqual(plays[0]["headline"], "标题2")
        self.assertNotEqual(plays[0]["reactions"][0]["reply"], "简短俏皮回应")
        self.assertNotIn("鬼影子", tags)
        self.assertNotIn("猜错", tags)
        self.assertIn("橘猫", tags)

        # comfort 模式必须抑制搞笑彩蛋
        plays_comfort, _ = normalize_diary_photo_plays(raw, slot_map, is_comfort_mode=True, max_highlights=2)
        self.assertEqual(plays_comfort, [])

        # 轻晒图 (< 25字 + 有效图 + normal) 豁免流水账批评
        self.assertTrue(is_short_photo_diary("今天超开心！", "", 2, "normal"))
        self.assertFalse(is_short_photo_diary("今天超开心！", "", 2, "comfort"))
        kept = filter_fluff_issues_for_photo_share(
            [
                {"category": "流水账", "issue": "太简短", "suggestion": "多写点"},
                {"category": "错别字", "issue": "高兴写错", "suggestion": "高兴"},
            ]
        )
        self.assertEqual(len(kept), 1)
        self.assertEqual(kept[0]["category"], "错别字")

        # 空回信自动回退 normal
        self.assertEqual(normalize_response_mode("comfort", ""), ("normal", ""))
        self.assertEqual(normalize_response_mode("comfort", "抱抱你"), ("comfort", "抱抱你"))

    def test_04_comfort_filter_and_healing_memory_relevance(self):
        # 搞笑夸张不应误判为低落
        self.assertFalse(has_low_mood_signal(5, "开心", "今天体育课跑完累死啦哈哈哈！"))
        # 真实委屈即使 mood_score 高也应预判
        self.assertTrue(has_low_mood_signal(4, "平静", "今天被好朋友误会我了，好委屈"))

        self.ai_db.add_all(
            [
                models_ai.AiEssayMaterial(
                    log_uuid="hist-rel",
                    user_id=self.child.id,
                    event_summary="和同桌因为借橡皮误会冷战，后来主动道歉和好如初",
                    emotion_arcs_json=json.dumps(["委屈到理解"], ensure_ascii=False),
                    themes_json=json.dumps(["亲情友情"], ensure_ascii=False),
                    characters_json=json.dumps(["同桌"], ensure_ascii=False),
                    search_keywords_json=json.dumps(["误会", "和好", "同桌"], ensure_ascii=False),
                ),
                models_ai.AiEssayMaterial(
                    log_uuid="hist-other",
                    user_id=self.other.id,
                    event_summary="同桌借橡皮误会后来和好",
                    emotion_arcs_json=json.dumps(["委屈到理解"], ensure_ascii=False),
                    themes_json=json.dumps(["亲情友情"], ensure_ascii=False),
                ),
            ]
        )
        self.ai_db.commit()

        hits = find_related_healing_memories(
            self.ai_db, self.child.id, "curr-1", "今天又和同桌误会了", persons=["同桌（同学）"]
        )
        self.assertEqual(len(hits), 1)
        self.assertIn("借橡皮", hits[0])

        # 无关主题绝不硬塞无关往事
        no_hits = find_related_healing_memories(
            self.ai_db, self.child.id, "curr-2", "下雨天没带雨伞淋湿了", persons=[]
        )
        self.assertEqual(no_hits, [])

    async def test_05_composite_hash_debounce_running_relay_and_cas_superseded(self):
        img1 = _make_textured_image(self.tmp_dir / "img1.jpg")
        img2 = _make_textured_image(self.tmp_dir / "img2.jpg")
        log = models.Log(
            user_id=self.child.id,
            uuid="log-cas",
            title="出门玩",
            incident_date=datetime.datetime.now(),
            mood_dino_id=self.dino_happy.id,
            content="记录一下今天看到的风景。",
        )
        self.main_db.add(log)
        self.main_db.flush()
        att1 = models.Attachment(
            uuid="att-1", log_id=log.id, log_uuid=log.uuid, file_path=str(img1), file_name="1.jpg",
            mime_type="image/jpeg", file_size=1024, md5="aaa111", title="窗外风景",
        )
        self.main_db.add(att1)
        self.main_db.commit()

        h1 = compute_log_composite_hash(self.main_db, log, include_images=True)
        # 滑动防抖合并：连改两次仅维持 1 条 pending
        t1 = enqueue_diary_task(self.ai_db, self.child.id, log.uuid, h1, source="new_log", debounce_seconds=30)
        att1.md5 = "bbb222"
        self.main_db.commit()
        h2 = compute_log_composite_hash(self.main_db, log, include_images=True)
        self.assertNotEqual(h1, h2)
        t2 = enqueue_diary_task(self.ai_db, self.child.id, log.uuid, h2, source="edited_media", debounce_seconds=30)
        self.assertEqual(t1.id, t2.id)
        self.assertEqual(t2.content_hash, h2)

        # 模拟 running 期间孩子又新增第 2 张图 -> 挂入接力 pending，旧任务返回时 CAS 判为 superseded
        t2.status = "running"
        t2.next_run_at = datetime.datetime.now() - datetime.timedelta(seconds=5)
        self.ai_db.commit()

        async def _fake_chat_mutating(**kwargs):
            # 推理中途插入新图片触发接力
            m2 = self.MainSession()
            a2 = self.AiSession()
            try:
                att2 = models.Attachment(
                    uuid="att-2", log_id=log.id, log_uuid=log.uuid, file_path=str(img2), file_name="2.jpg",
                    mime_type="image/jpeg", file_size=1024, md5="ccc333", title="第二张",
                )
                m2.add(att2)
                m2.commit()
                lg2 = m2.query(models.Log).filter(models.Log.uuid == log.uuid).first()
                new_h = compute_log_composite_hash(m2, lg2, include_images=True)
                enqueue_diary_task(a2, self.child.id, log.uuid, new_h, source="edited_media", debounce_seconds=0)
            finally:
                m2.close()
                a2.close()
            return ai_gateway.GatewayChatResult(
                success=True,
                content=json.dumps({"feedback": {"summary": "过期旧结果"}, "material": {"event_summary": "旧"}, "golden_phrases": []}),
                http_status=200,
            )

        with patch.object(ai_analyzer, "call_chat_completion", side_effect=_fake_chat_mutating):
            outcome = await ai_analyzer.analyze_diary_task(
                self.main_db, self.ai_db, t2, self.ai_db.query(models_ai.AiServiceConfig).first()
            )
        self.assertTrue(outcome.superseded)
        self.assertIsNone(
            self.ai_db.query(models_ai.AiDiaryFeedback).filter(models_ai.AiDiaryFeedback.log_uuid == log.uuid).first()
        )
        relay_tasks = (
            self.ai_db.query(models_ai.AiTask)
            .filter(models_ai.AiTask.log_uuid == log.uuid, models_ai.AiTask.status == "pending")
            .all()
        )
        self.assertEqual(len(relay_tasks), 1)

        # 验证 Worker 收到 superseded 不递增重试也不计失败
        self.ai_db.refresh(t2)
        t2.status = "pending"
        t2.next_run_at = datetime.datetime.now() - datetime.timedelta(seconds=1)
        self.ai_db.commit()
        worker = AiTaskWorker()
        online_health = {"online": True, "loaded": True, "busy": False, "model": "qwen4-35b-a3b-balanced"}
        with patch("app.services.ai.worker.probe_health", AsyncMock(return_value=online_health)), \
             patch.object(ai_analyzer, "analyze_diary_task", AsyncMock(return_value=ai_analyzer.AnalyzeOutcome(ok=False, superseded=True, error_message="内容已变"))):
            worker_res = await worker.process_once(
                main_session_factory=self.MainSession,
                ai_session_factory=self.AiSession,
            )
        self.assertEqual(worker_res, "superseded")
        self.ai_db.expire_all()
        t2_after = self.ai_db.query(models_ai.AiTask).filter(models_ai.AiTask.id == t2.id).first()
        self.assertEqual(t2_after.status, "superseded")
        self.assertEqual(t2_after.retry_count, 0)

        # 验证删日记同步清理 ai_photo_plays
        self.ai_db.add(models_ai.AiPhotoPlay(user_id=self.child.id, log_uuid=log.uuid, attachment_uuid="att-1", play_mode="voice"))
        self.ai_db.commit()
        cleanup_deleted_logs_ai_data(self.ai_db, [log.uuid])
        self.assertEqual(self.ai_db.query(models_ai.AiPhotoPlay).filter(models_ai.AiPhotoPlay.log_uuid == log.uuid).count(), 0)

    async def test_06_layer2_photo_play_cache_refresh_unreadable_cleanup_and_metrics(self):
        img_ok = _make_textured_image(self.tmp_dir / "ok.jpg")
        img_bad = _make_solid_image(self.tmp_dir / "bad.jpg", (5, 5, 5))
        log = models.Log(
            user_id=self.child.id,
            uuid="log-l2",
            title="给妈妈过生日",
            incident_date=datetime.datetime.now(),
            mood_dino_id=self.dino_happy.id,
            content="晚上吃了白色奶油蛋糕，吹蜡烛前我还偷偷许了一个愿望。",
            own_thoughts="希望妈妈每天都开开心心的。",
        )
        self.main_db.add(log)
        self.main_db.flush()
        att_ok = models.Attachment(
            uuid="att-ok", log_id=log.id, log_uuid=log.uuid, file_path=str(img_ok), file_name="ok.jpg",
            mime_type="image/jpeg", file_size=2048, md5="m1", title="蝴蝶结蜡烛",
        )
        att_bad = models.Attachment(
            uuid="att-bad", log_id=log.id, log_uuid=log.uuid, file_path=str(img_bad), file_name="bad.jpg",
            mime_type="image/jpeg", file_size=1024, md5="m2", title="黑屏",
        )
        self.main_db.add_all([att_ok, att_bad])
        self.main_db.commit()
        self.main_db.refresh(log)

        # 验证 _build_diary_brief 注入真实正文、悄悄话与情绪词（绝不传内置恐龙名）
        brief = photo_play_service._build_diary_brief(self.ai_db, log)
        self.assertIn("白色奶油蛋糕", brief["content_excerpt"])
        self.assertEqual(brief["own_thoughts"], "希望妈妈每天都开开心心的。")
        self.assertEqual(brief["mood_label"], "开心")
        self.assertNotIn("翼龙", str(brief))

        # 确认提示词包含防穿帮铁律、紧贴日记原文、克制换表达、旧梗去重与方案 A 日记上下文
        msgs = build_single_photo_play_messages(
            "小恐龙", "L2_GUIDED", "voice",
            {"title": "给妈妈过生日", "persons": ["妈妈（母亲）"], "content_excerpt": "晚上吃了白色奶油蛋糕。", "own_thoughts": "希望妈妈开心。", "mood_label": "开心"},
            "蝴蝶结蜡烛", False, "", ["别再聊火苗"], "data:image/jpeg;base64,xx",
        )
        self.assertIn("防穿帮", msgs[0]["content"])
        self.assertIn("紧贴日记原文", msgs[0]["content"])
        self.assertIn("严禁为了避重而跑偏", msgs[0]["content"])
        self.assertIn("别再聊火苗", msgs[0]["content"])
        self.assertIn("妈妈（母亲）", msgs[1]["content"][0]["text"])
        self.assertIn("白色奶油蛋糕", msgs[1]["content"][0]["text"])
        self.assertIn("希望妈妈开心", msgs[1]["content"][0]["text"])

        # 验证 mini_story 提示词已去掉诱发跑偏的奇幻/悬疑标签
        story_msgs = build_single_photo_play_messages(
            "小恐龙", "L2_GUIDED", "mini_story",
            brief, "蝴蝶结蜡烛", False, "", [], "data:image/jpeg;base64,xx",
        )
        self.assertNotIn("奇幻/悬疑", story_msgs[0]["content"])
        self.assertIn("日常|幽默|温馨|小吐槽", story_msgs[0]["content"])

        # 1. 废片本地拦截直接 unreadable=True，不调大模型
        with patch.object(photo_play_service, "call_chat_completion", new_callable=AsyncMock) as mock_llm:
            resp_bad = await photo_play_service.generate_or_get_photo_play(
                self.main_db, self.ai_db, self.child.id, "att-bad", "voice"
            )
            self.assertTrue(resp_bad.unreadable)
            mock_llm.assert_not_called()

        # 2. 固定首个启用模板验证首抽温度、升温刷新与二次命中缓存零调用
        tpl = (
            self.ai_db.query(models_ai.AiPromptTemplate)
            .filter(models_ai.AiPromptTemplate.is_enabled == True)
            .order_by(models_ai.AiPromptTemplate.sort_order.asc(), models_ai.AiPromptTemplate.id.asc())
            .first()
        )
        cfg = self.ai_db.query(models_ai.AiServiceConfig).filter(models_ai.AiServiceConfig.id == 1).first()
        cfg.default_template_mode = "fixed"
        cfg.default_template_id = tpl.id
        self.ai_db.commit()
        self.assertGreater(tpl.temp_photo_refresh, tpl.temp_photo)

        online_health = {"online": True, "loaded": True, "busy": False, "model": "qwen4-35b-a3b-balanced"}
        with patch.object(photo_play_service, "probe_health_cached", AsyncMock(return_value=online_health)), \
             patch.object(photo_play_service, "call_chat_completion", new_callable=AsyncMock) as mock_llm:
            mock_llm.return_value = ai_gateway.GatewayChatResult(
                success=True,
                content=json.dumps({"clarity": "clear", "skip_play": False, "lens_label": "万物开口说", "headline": "蜡烛的自白", "content_text": "快吹我吧", "extra": {}}),
                http_status=200,
                duration_ms=1200,
            )
            r1 = await photo_play_service.generate_or_get_photo_play(
                self.main_db, self.ai_db, self.child.id, "att-ok", "voice",
                template_mode="fixed", template_id=tpl.id,
            )
            self.assertTrue(r1.ok)
            self.assertFalse(r1.cached)
            self.assertAlmostEqual(mock_llm.call_args.kwargs["temperature"], tpl.temp_photo, places=4)

            r2 = await photo_play_service.generate_or_get_photo_play(
                self.main_db, self.ai_db, self.child.id, "att-ok", "voice"
            )
            self.assertTrue(r2.cached)
            self.assertEqual(mock_llm.call_count, 1)

            # 验证 _collect_avoid_repeat_texts 精准短摘要（去双重书名号：当前花样带前28字，其他花样仅取短标题）
            self.ai_db.add(models_ai.AiPhotoPlay(
                user_id=self.child.id, log_uuid=log.uuid, attachment_uuid="att-ok",
                play_mode="detective", lens_label="大侦探猜谜",
                headline="《侦探小标题》", content_text="非常长非常长的其他花样正文绝不应该全部塞进去干扰核心词",
            ))
            self.ai_db.commit()
            avoid = photo_play_service._collect_avoid_repeat_texts(
                self.ai_db, self.child.id, log.uuid, "att-ok", current_play_mode="voice"
            )
            self.assertTrue(avoid[0].startswith("《蜡烛的自白》快吹我吧"))
            self.assertIn("《侦探小标题》", avoid)
            self.assertNotIn("《《侦探小标题》》", avoid)
            self.assertFalse(any("绝不应该全部塞进去" in s for s in avoid))

            # 3. force_refresh 使用该模板升温值，且失败时保留旧缓存不被覆盖
            mock_llm.return_value = ai_gateway.GatewayChatResult(
                success=False, error_category="timeout", error_message="超时"
            )
            r3 = await photo_play_service.generate_or_get_photo_play(
                self.main_db, self.ai_db, self.child.id, "att-ok", "voice", force_refresh=True
            )
            self.assertFalse(r3.ok)
            self.assertAlmostEqual(mock_llm.call_args.kwargs["temperature"], tpl.temp_photo_refresh, places=4)
            self.assertEqual(r3.item.headline, "蜡烛的自白")

        # 4. 策略 B：停用白名单后仍可只读读取历史缓存
        pol = self.ai_db.query(models_ai.AiUserPolicy).filter(models_ai.AiUserPolicy.user_id == self.child.id).first()
        pol.is_enabled = False
        self.ai_db.commit()
        lst = photo_play_service.list_attachment_photo_plays(self.main_db, self.ai_db, self.child.id, "att-ok")
        self.assertEqual(len(lst.items), 2)
        synced = photo_play_service.sync_user_photo_plays(self.main_db, self.ai_db, self.child.id)
        self.assertEqual(len(synced.items), 2)

        # 5. 脱敏看板统计包含看图互动与暖心回信汇总且零隐私文案泄露
        self.ai_db.add(
            models_ai.AiDiaryFeedback(
                log_uuid="log-comfort-1", user_id=self.child.id, response_mode="comfort", comfort_letter="绝密暖心文案"
            )
        )
        self.ai_db.commit()
        with patch("app.services.ai.metrics_service.probe_health", AsyncMock(return_value=online_health)):
            dash = await build_ai_metrics_dashboard(self.main_db, self.ai_db)
        self.assertGreaterEqual(dash.photo_play_count, 1)
        self.assertGreaterEqual(dash.comfort_letter_count, 1)
        dash_json = dash.model_dump_json()
        self.assertNotIn("绝密暖心文案", dash_json)
        self.assertNotIn("蜡烛的自白", dash_json)

        # 6. 删图清理缓存与彩蛋
        self.ai_db.add(
            models_ai.AiDiaryFeedback(
                log_uuid=log.uuid,
                user_id=self.child.id,
                photo_plays_json=json.dumps([{"attachment_uuid": "att-ok", "bubble": "hi"}]),
                analyzed_image_count=1,
            )
        )
        self.ai_db.commit()
        photo_play_service.cleanup_attachment_photo_plays(self.ai_db, "att-ok", log_uuid=log.uuid)
        self.assertEqual(self.ai_db.query(models_ai.AiPhotoPlay).filter(models_ai.AiPhotoPlay.attachment_uuid == "att-ok").count(), 0)
        fb_after = self.ai_db.query(models_ai.AiDiaryFeedback).filter(models_ai.AiDiaryFeedback.log_uuid == log.uuid).first()
        self.assertEqual(json.loads(fb_after.photo_plays_json), [])
        self.assertEqual(fb_after.analyzed_image_count, 0)

    def test_07_gateway_trust_env_false_check(self):
        # 源码回归断言：probe_health 与 call_chat_completion 均显式设置 trust_env=False
        src = Path(ai_gateway.__file__).read_text(encoding="utf-8")
        self.assertGreaterEqual(src.count("trust_env=False"), 2)

    async def test_08_admin_batch_photo_backfill_and_metrics(self):
        from app.services.ai.task_queue import start_admin_backfill

        now = datetime.datetime.now()
        # 造 5 篇日记：纯文字、未分析带图（近）、仅文字分析带图（老）、已分析图片带图（近）、全废片指纹已对齐带图
        l_text = models.Log(user_id=self.child.id, uuid="bf-text", title="纯文字绝密标题", incident_date=now, mood_dino_id=self.dino_happy.id, content="纯文字内容")
        l_un_new = models.Log(user_id=self.child.id, uuid="bf-un-new", title="新带图", incident_date=now - datetime.timedelta(days=5), mood_dino_id=self.dino_happy.id, content="新带图内容")
        l_txt_old = models.Log(user_id=self.child.id, uuid="bf-txt-old", title="旧仅文字分析带图", incident_date=now - datetime.timedelta(days=60), mood_dino_id=self.dino_happy.id, content="旧内容")
        l_done = models.Log(user_id=self.child.id, uuid="bf-done", title="已分析图", incident_date=now - datetime.timedelta(days=3), mood_dino_id=self.dino_happy.id, content="已分析图内容")
        l_bad_same = models.Log(user_id=self.child.id, uuid="bf-bad-same", title="全废片已对齐", incident_date=now - datetime.timedelta(days=2), mood_dino_id=self.dino_happy.id, content="废片内容")
        self.main_db.add_all([l_text, l_un_new, l_txt_old, l_done, l_bad_same])
        self.main_db.flush()

        for idx, lg in enumerate([l_un_new, l_txt_old, l_done, l_bad_same], start=1):
            self.main_db.add(models.Attachment(
                uuid=f"bf-att-{idx}", log_id=lg.id, log_uuid=lg.uuid,
                file_path=f"/tmp/{idx}.jpg", file_name=f"{idx}.jpg",
                mime_type="image/jpeg", file_size=1024, md5=f"md5-{idx}", title=f"图{idx}",
            ))
        self.main_db.commit()

        bad_same_hash = compute_log_composite_hash(self.main_db, l_bad_same, include_images=True)
        self.ai_db.add_all([
            models_ai.AiDiaryFeedback(log_uuid=l_txt_old.uuid, user_id=self.child.id, analyzed_image_count=0, content_hash="old-text-hash"),
            models_ai.AiDiaryFeedback(log_uuid=l_done.uuid, user_id=self.child.id, analyzed_image_count=1, content_hash="done-hash"),
            models_ai.AiDiaryFeedback(log_uuid=l_bad_same.uuid, user_id=self.child.id, analyzed_image_count=0, content_hash=bad_same_hash),
        ])
        self.ai_db.commit()

        # 1. 图片开关关闭时安全拦截
        cfg = self.ai_db.query(models_ai.AiServiceConfig).filter(models_ai.AiServiceConfig.id == 1).first()
        cfg.image_analysis_enabled = False
        self.ai_db.commit()
        blocked = start_admin_backfill(self.main_db, self.ai_db, scope="unanalyzed_photos", days=None)
        self.assertEqual(blocked["enqueued_count"], 0)
        self.assertIn("开启", blocked["message"])

        # 2. 脱敏看板精准统计带图总篇数(4)与已完成图片分析篇数(1)，且绝不泄露标题/正文
        online_health = {"online": True, "loaded": True, "busy": False, "model": "qwen4-35b-a3b-balanced"}
        with patch("app.services.ai.metrics_service.probe_health", AsyncMock(return_value=online_health)):
            dash = await build_ai_metrics_dashboard(self.main_db, self.ai_db)
        self.assertEqual(dash.photo_diary_count, 4)
        self.assertEqual(dash.photo_analyzed_diary_count, 1)
        self.assertNotIn("纯文字绝密标题", dash.model_dump_json())

        # 3. 开启开关后 unanalyzed_photos 仅入队 bf-un-new 与 bf-txt-old（跳过纯文字、已分析图与指纹一致全废片）
        cfg.image_analysis_enabled = True
        self.ai_db.commit()
        res_un = start_admin_backfill(self.main_db, self.ai_db, scope="unanalyzed_photos", days=None)
        self.assertEqual(res_un["enqueued_count"], 2)
        enqueued_uuids = {r[0] for r in self.ai_db.query(models_ai.AiTask.log_uuid).all()}
        self.assertEqual(enqueued_uuids, {"bf-un-new", "bf-txt-old"})
        self.assertEqual(res_un["skipped_count"], 2)

        # 清空排队任务后验证 all_photos + days=30 过滤（仅近 30 天 3 篇带图：bf-un-new, bf-done, bf-bad-same）
        self.ai_db.query(models_ai.AiTask).delete()
        self.ai_db.commit()
        res_all_30 = start_admin_backfill(self.main_db, self.ai_db, scope="all_photos", days=30)
        self.assertEqual(res_all_30["enqueued_count"], 3)
        enqueued_30 = {r[0] for r in self.ai_db.query(models_ai.AiTask.log_uuid).all()}
        self.assertEqual(enqueued_30, {"bf-un-new", "bf-done", "bf-bad-same"})

    async def test_09_admin_backfill_cross_browser_mutex_409(self):
        from fastapi import HTTPException
        from app.routers.admin_ai import post_admin_ai_backfill_start
        from app.schemas.ai import AiBackfillStartRequest
        from app.services.ai.task_queue import (
            AdminBackfillAlreadyRunningError,
            pause_admin_backfill,
            start_admin_backfill,
        )

        now = datetime.datetime.now()
        lg = models.Log(user_id=self.child.id, uuid="mtx-1", title="互斥测试", incident_date=now, mood_dino_id=self.dino_happy.id, content="内容")
        self.main_db.add(lg)
        self.main_db.flush()
        self.main_db.add(models.Attachment(
            uuid="mtx-att-1", log_id=lg.id, log_uuid=lg.uuid,
            file_path="/tmp/m.jpg", file_name="m.jpg", mime_type="image/jpeg", file_size=512, md5="m-md5", title="图",
        ))
        self.main_db.commit()

        # 1. 首次入队成功
        r1 = start_admin_backfill(self.main_db, self.ai_db, scope="unanalyzed_photos", days=None)
        self.assertEqual(r1["enqueued_count"], 1)

        # 2. 脱敏看板准确反映 admin_backfill 活跃数量
        online_health = {"online": True, "loaded": True, "busy": False, "model": "qwen4-35b-a3b-balanced"}
        with patch("app.services.ai.metrics_service.probe_health", AsyncMock(return_value=online_health)):
            dash = await build_ai_metrics_dashboard(self.main_db, self.ai_db)
        self.assertEqual(dash.admin_backfill_active_count, 1)
        self.assertEqual(dash.admin_backfill_running_count, 0)

        # 3. 排队未结束前，跨浏览器重复提交任何 scope 均抛出互斥异常且 API 返回 HTTP 409
        with self.assertRaises(AdminBackfillAlreadyRunningError):
            start_admin_backfill(self.main_db, self.ai_db, scope="all", days=None)
        with self.assertRaises(HTTPException) as ctx:
            post_admin_ai_backfill_start(
                payload=AiBackfillStartRequest(scope="all_photos", days=None),
                admin=self.child,
                main_db=self.main_db,
                ai_db=self.ai_db,
            )
        self.assertEqual(ctx.exception.status_code, 409)
        self.assertEqual(self.ai_db.query(models_ai.AiTask).count(), 1)

        # 4. 暂停态同样拒绝重复提交新批次
        pause_admin_backfill(self.ai_db)
        with self.assertRaises(AdminBackfillAlreadyRunningError) as p_ctx:
            start_admin_backfill(self.main_db, self.ai_db, scope="unanalyzed_photos", days=None)
        self.assertTrue(p_ctx.exception.paused)
        self.assertIn("暂停", p_ctx.exception.message)

        # 5. 完成后自动解锁，允许发起新批次
        t = self.ai_db.query(models_ai.AiTask).first()
        t.status = "completed"
        self.ai_db.commit()
        r2 = start_admin_backfill(self.main_db, self.ai_db, scope="all_photos", days=None)
        self.assertEqual(r2["enqueued_count"], 1)

    async def test_10_analyzer_persona_leak_resample_and_exempt(self):
        su = self.ai_db.query(models_ai.AiPromptTemplate).filter_by(template_key="su_shi").first()
        lg = models.Log(
            user_id=self.child.id, uuid="leak-log-1", title="考试前",
            incident_date=datetime.datetime.now(), mood_dino_id=self.dino_happy.id,
            content="今天复习英语单词感觉有点压力，但还是坚持背完了。",
        )
        self.main_db.add(lg)
        self.main_db.commit()
        task = models_ai.AiTask(
            user_id=self.child.id, log_uuid=lg.uuid, status="running", source="new_log",
            requested_template_mode="fixed", requested_template_id=su.id,
        )
        self.ai_db.add(task)
        self.ai_db.commit()
        self.ai_db.refresh(task)

        def _payload(summary_txt: str) -> str:
            return json.dumps({
                "feedback": {"response_mode": "normal", "comfort_letter": "", "summary": summary_txt, "issues": [], "prompts": [], "deep_discussion": None, "badges": []},
                "material": {"event_summary": "考前复习", "dimension_scores": {}, "emotion_arcs": ["紧张"], "themes": ["校园"], "search_keywords": ["单词"], "scenes": ["书桌"], "characters": [], "writing_points": [], "key_details": [], "skip_fluff_hints": []},
                "golden_phrases": [],
            }, ensure_ascii=False)

        cfg = self.ai_db.query(models_ai.AiServiceConfig).filter_by(id=1).first()
        mock_llm = AsyncMock(side_effect=[
            ai_gateway.GatewayChatResult(success=True, content=_payload("很有苏轼那种豁达劲儿！"), http_status=200, finish_reason="stop"),
            ai_gateway.GatewayChatResult(success=True, content=_payload("面对压力稳稳坚持下来，这份洒脱很棒。 }"), http_status=200, finish_reason="stop"),
        ])
        with patch.object(ai_analyzer, "call_chat_completion", new=mock_llm):
            out = await ai_analyzer.analyze_diary_task(self.main_db, self.ai_db, task, cfg)
        self.assertTrue(out.ok)
        self.assertEqual(mock_llm.call_count, 2)
        fb = self.ai_db.query(models_ai.AiDiaryFeedback).filter_by(log_uuid=lg.uuid).first()
        self.assertEqual(fb.summary, "面对压力稳稳坚持下来，这份洒脱很棒。")
        self.assertEqual(self.ai_db.query(models_ai.AiRunMetric).filter_by(error_category="persona_leak", success=False).count(), 1)


if __name__ == "__main__":
    unittest.main()
