"""阶段 6 孩子端 Web 页面路由、来源筛选及全端红线静态门禁测试。"""

import datetime
import re
import sys
from pathlib import Path

from fastapi import FastAPI
from fastapi.staticfiles import StaticFiles
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "backend"))

from app import models, models_ai
from app.ai_database import AIBase, get_ai_db, init_ai_database
from app.auth import create_access_token
from app.database import Base, get_db
from app.routers import ai_child, pages
from app.services.system_init import seed_energy_and_checkin_defaults


def _make_client():
    main_engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    ai_engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    Base.metadata.create_all(bind=main_engine)
    AIBase.metadata.create_all(bind=ai_engine)
    MainSession = sessionmaker(bind=main_engine, autocommit=False, autoflush=False)
    AiSession = sessionmaker(bind=ai_engine, autocommit=False, autoflush=False)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)

    mdb = MainSession()
    seed_energy_and_checkin_defaults(mdb)
    kid = models.User(
        username="web_kid",
        nickname="小恐龙同学",
        hashed_password="x",
        is_admin=False,
        is_active=True,
        egg_energy=50,
    )
    mdb.add(kid)
    mdb.commit()
    mdb.refresh(kid)
    kid_id = kid.id
    mdb.close()

    adb = AiSession()
    now = datetime.datetime.now()
    adb.add_all(
        [
            models_ai.AiGoldenPhrase(
                user_id=kid_id,
                log_uuid="log-web-1",
                phrase="晚霞把操场染成温暖的橘子汽水色",
                category="景物描写",
                source_type="child_original",
                explanation="比喻新鲜有画面感",
                created_at=now,
            ),
            models_ai.AiGoldenPhrase(
                user_id=kid_id,
                log_uuid="log-web-1",
                phrase="心跳像敲响了小鼓",
                category="心理描写",
                source_type="companion_suggested",
                explanation="用声音写出紧张感",
                created_at=now,
            ),
        ]
    )
    adb.commit()
    adb.close()

    app = FastAPI()
    static_dir = REPO_ROOT / "backend" / "app" / "static"
    app.mount("/static", StaticFiles(directory=str(static_dir)), name="static")
    app.include_router(pages.router)
    app.include_router(ai_child.router)

    def _override_main():
        db = MainSession()
        try:
            yield db
        finally:
            db.close()

    def _override_ai():
        db = AiSession()
        try:
            yield db
        finally:
            db.close()

    app.dependency_overrides[get_db] = _override_main
    app.dependency_overrides[get_ai_db] = _override_ai
    token = create_access_token({"sub": "web_kid"})
    return TestClient(app), {"Authorization": f"Bearer {token}"}


def test_child_web_pages_return_html_200():
    client, _ = _make_client()
    for path in ("/companion/materials", "/companion/phrases", "/diary/detail"):
        res = client.get(path)
        assert res.status_code == 200, path
        assert "text/html" in res.headers.get("content-type", "")
        if path == "/companion/materials":
            assert "素材淘金" in res.text
            assert "作文素材淘金" not in res.text
            assert "companion_materials.css" in res.text
            assert "materialSearchBubble" in res.text
            assert "materialHostStatusIcon" in res.text
            assert "materialTagBrowserModal" in res.text
            assert "matTabPaneTags" in res.text
            assert "matTabPaneKeyword" in res.text
            assert "matTabPanePrompt" in res.text
            assert "pinyin_initials.js" in res.text
            assert "描述需求" in res.text
            assert "materialOfflineGuideCard" in res.text
            assert "materialKeywordClearBtn" in res.text
            assert "tagModalClearBtn" in res.text
            assert "materialsPageTitle" in res.text
            assert "materialEmotionSelect" not in res.text
        if path == "/companion/phrases":
            assert "好词好句本" in res.text
            assert "去素材淘金" in res.text
            assert "去作文素材淘金" not in res.text
            assert "companion_phrases.css" in res.text
            assert "companion_phrases_lucky.js" in res.text
            assert "phraseLuckyModal" in res.text
            assert "phraseAdvToggleBtn" in res.text
        if path == "/diary/detail":
            assert "lightbox.css" in res.text
            assert "companion_photo_play.css" in res.text
            assert "lightbox-toolbar" in res.text
            assert "lightboxPhotoPlayHost" in res.text
            assert "companion_photo_play.js" in res.text
            assert "companion_style_picker.js" in res.text


def test_golden_phrases_source_type_filter():
    client, headers = _make_client()
    all_res = client.get("/api/ai/golden-phrases", headers=headers).json()
    assert all_res["total"] == 2

    orig_res = client.get(
        "/api/ai/golden-phrases?source_type=child_original", headers=headers
    ).json()
    assert orig_res["total"] == 1
    assert orig_res["items"][0]["source_type"] == "child_original"

    sug_res = client.get(
        "/api/ai/golden-phrases?source_type=companion_suggested", headers=headers
    ).json()
    assert sug_res["total"] == 1
    assert sug_res["items"][0]["source_type"] == "companion_suggested"


def test_child_facing_assets_no_native_dialogs_no_ai_copy_no_secrets():
    web_files = [
        REPO_ROOT / "backend/app/templates/companion_materials.html",
        REPO_ROOT / "backend/app/templates/companion_phrases.html",
        REPO_ROOT / "backend/app/templates/diary_detail.html",
        REPO_ROOT / "backend/app/static/js/shared/companion_nav.js",
        REPO_ROOT / "backend/app/static/js/shared/companion_style_picker.js",
        REPO_ROOT / "backend/app/static/js/shared/pinyin_initials.js",
        REPO_ROOT / "backend/app/static/js/companion_detail.js",
        REPO_ROOT / "backend/app/static/js/companion_photo_play.js",
        REPO_ROOT / "backend/app/static/js/companion_photo_play_ui.js",
        REPO_ROOT / "backend/app/static/js/companion_phrases_render.js",
        REPO_ROOT / "backend/app/static/js/companion_phrases_lucky.js",
        REPO_ROOT / "backend/app/static/js/companion_phrases.js",
        REPO_ROOT / "backend/app/static/js/companion_materials_tags.js",
        REPO_ROOT / "backend/app/static/js/companion_materials.js",
        REPO_ROOT / "backend/app/static/css/companion.css",
        REPO_ROOT / "backend/app/static/css/companion_materials.css",
        REPO_ROOT / "backend/app/static/css/companion_phrases.css",
    ]
    native_dialog_re = re.compile(r"\b(window\.)?(alert|confirm|prompt)\s*\(")
    for fp in web_files:
        text = fp.read_text(encoding="utf-8")
        assert not native_dialog_re.search(text), f"禁止原生弹窗: {fp}"
        assert "sk-strata-" not in text, f"禁止明文密钥: {fp}"
        assert "单卡保护" not in text, f"禁止旧文案单卡保护: {fp}"
        # 剔除 API URL 后检查不得向孩子端展示生硬 AI 字样
        sanitized = text.replace("/api/ai/", "")
        assert not re.search(r"(?<![A-Za-z0-9_])AI(?![A-Za-z0-9_])", sanitized), (
            f"孩子端可见文件禁止出现 AI 字样: {fp}"
        )

    android_ui_files = [
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/diary/components/AiFeedbackSection.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/diary/components/AiFeedbackStatusUi.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/common/AiStyleBadgeComponents.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/common/AiStylePickerSheetDialog.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/common/PhotoCompanionPlayOverlay.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/common/PhotoPlayOverlayCards.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/AiNotificationsScreen.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/GoldenPhrasesScreen.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/GoldenPhraseCardComponents.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/GoldenPhraseGroupCard.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/GoldenPhraseFilterSheet.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/GoldenPhraseLuckyDialog.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/EssayMaterialSearchScreen.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/MaterialSearchComponents.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/MaterialSearchStatusComponents.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/MaterialTagFilterPane.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/MaterialTagBrowserSheet.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/MaterialKeywordSearchPane.kt",
        REPO_ROOT / "android/app/src/main/java/com/example/dinoroar/ui/ai/components/MaterialPromptSearchPane.kt",
    ]
    string_literal_re = re.compile(r'"([^"\\]*(?:\\.[^"\\]*)*)"')
    for fp in android_ui_files:
        text = fp.read_text(encoding="utf-8")
        assert "sk-strata-" not in text, f"禁止明文密钥: {fp}"
        for literal in string_literal_re.findall(text):
            assert not re.search(r"(?<![A-Za-z0-9_])AI(?![A-Za-z0-9_])", literal), (
                f"Android 孩子端 UI 字符串禁止出现 AI 字样 ({fp}): {literal}"
            )
