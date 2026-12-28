"""好词好句本升级全链路测试：平滑迁移、受控归类、四维交集分面、同义词检索、全量同步、收藏移除、防重跑保护与策略 B 放行。"""

import datetime
import sys
from pathlib import Path

from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "backend"))

from app import models, models_ai
from app.ai_database import AIBase, get_ai_db, init_ai_database
from app.auth import create_access_token
from app.database import Base, get_db
from app.routers import ai_child
from app.services.ai.material_raw_search import collect_related_phrases
from app.services.ai.phrase_service import refresh_diary_golden_phrases
from app.services.ai.phrase_taxonomy import detect_phrase_kind, normalize_phrase_category
from app.services.system_init import seed_energy_and_checkin_defaults


def _make_env():
    main_engine = create_engine(
        "sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool
    )
    ai_engine = create_engine(
        "sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool
    )
    Base.metadata.create_all(bind=main_engine)
    AIBase.metadata.create_all(bind=ai_engine)
    MainSession = sessionmaker(bind=main_engine, autocommit=False, autoflush=False)
    AiSession = sessionmaker(bind=ai_engine, autocommit=False, autoflush=False)
    init_ai_database(target_engine=ai_engine, session_factory=AiSession)

    mdb = MainSession()
    seed_energy_and_checkin_defaults(mdb)
    kid1 = models.User(
        username="gp_kid1", nickname="小一", hashed_password="x", is_admin=False, is_active=True
    )
    kid2 = models.User(
        username="gp_kid2", nickname="小二", hashed_password="x", is_admin=False, is_active=True
    )
    mdb.add_all([kid1, kid2])
    mdb.commit()
    mdb.refresh(kid1)
    mdb.refresh(kid2)

    dino = mdb.query(models.DinoConfig).first()
    if dino is None:
        dino = models.DinoConfig(
            id=1, legacy_key="happy", name="小乐龙", mood_label="开心", image_url="/static/x.png", mood_score=5
        )
        mdb.add(dino)
        mdb.commit()
    dino_id = dino.id

    log1 = models.Log(
        uuid="gp-log-1",
        user_id=kid1.id,
        title="雨天接力赛",
        content="接力赛很紧张，但我坚持跑完。",
        mood_dino_id=dino_id,
        incident_date=datetime.datetime(2026, 10, 12, 18, 0, 0),
        is_deleted=False,
    )
    log2 = models.Log(
        uuid="gp-log-2",
        user_id=kid1.id,
        title="秋日公园散步",
        content="晚霞很美，微风吹过。",
        mood_dino_id=dino_id,
        incident_date=datetime.datetime(2026, 11, 5, 17, 0, 0),
        is_deleted=False,
    )
    log_deleted = models.Log(
        uuid="gp-log-deleted",
        user_id=kid1.id,
        title="已删除的日记",
        content="测试删除过滤",
        mood_dino_id=dino_id,
        incident_date=datetime.datetime(2026, 12, 1, 12, 0, 0),
        is_deleted=True,
    )
    mdb.add_all([log1, log2, log_deleted])
    mdb.commit()

    adb = AiSession()
    now = datetime.datetime(2026, 12, 20, 10, 0, 0)
    adb.add_all(
        [
            models_ai.AiEssayMaterial(
                log_uuid="gp-log-1",
                user_id=kid1.id,
                event_summary="接力赛坚持跑完",
                themes_json='["克服困难", "校园趣事"]',
                emotion_arcs_json='["紧张转释然"]',
            ),
            models_ai.AiEssayMaterial(
                log_uuid="gp-log-2",
                user_id=kid1.id,
                event_summary="公园赏景",
                themes_json='["自然观察"]',
                emotion_arcs_json='["温暖治愈"]',
            ),
            models_ai.AiGoldenPhrase(
                user_id=kid1.id,
                log_uuid="gp-log-1",
                phrase="心跳得像揣了只乱撞的小兔子。",
                category="比喻修辞",
                source_type="child_original",
                explanation="写出赛前忐忑感",
                created_at=now,
            ),
            models_ai.AiGoldenPhrase(
                user_id=kid1.id,
                log_uuid="gp-log-1",
                phrase="筋疲力尽",
                category="成语积累",
                source_type="companion_suggested",
                explanation="形容跑完后浑身没力气",
                created_at=now,
            ),
            models_ai.AiGoldenPhrase(
                user_id=kid1.id,
                log_uuid="gp-log-2",
                phrase="晚霞把湖面染成了橘子汽水色。",
                category="环境描写",
                source_type="child_original",
                explanation="画面感很强",
                created_at=now - datetime.timedelta(days=10),
            ),
            models_ai.AiGoldenPhrase(
                user_id=kid1.id,
                log_uuid="gp-log-deleted",
                phrase="这句随日记删除应不可见。",
                category="景物描写",
                source_type="child_original",
                explanation="不应返回",
                created_at=now,
            ),
            models_ai.AiGoldenPhrase(
                user_id=kid2.id,
                log_uuid="gp-log-other",
                phrase="别人的句子不能操作",
                category="好词积累",
                source_type="child_original",
                explanation="越权隔离",
                created_at=now,
            ),
        ]
    )
    # 模拟全局关闭与移出白名单（策略 B）
    cfg = adb.query(models_ai.AiServiceConfig).filter(models_ai.AiServiceConfig.id == 1).first()
    cfg.enabled = False
    adb.commit()

    app = FastAPI()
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
    client = TestClient(app)
    h1 = {"Authorization": f"Bearer {create_access_token({'sub': 'gp_kid1'})}"}
    h2 = {"Authorization": f"Bearer {create_access_token({'sub': 'gp_kid2'})}"}
    return client, h1, h2, kid1.id, kid2.id, MainSession, AiSession


def test_legacy_ai_db_migration_adds_columns_without_data_loss(tmp_path):
    db_file = tmp_path / "legacy_ai.db"
    eng = create_engine(f"sqlite:///{db_file.as_posix()}", connect_args={"check_same_thread": False})
    with eng.begin() as conn:
        conn.execute(
            text(
                """
                CREATE TABLE ai_golden_phrases (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL,
                    log_uuid VARCHAR(64) NOT NULL,
                    phrase TEXT NOT NULL,
                    category VARCHAR(32) NOT NULL DEFAULT '好词好句',
                    source_type VARCHAR(32) NOT NULL DEFAULT 'companion_suggested',
                    explanation TEXT NOT NULL DEFAULT '',
                    created_at DATETIME NOT NULL
                )
                """
            )
        )
        conn.execute(
            text(
                "INSERT INTO ai_golden_phrases (user_id, log_uuid, phrase, created_at) "
                "VALUES (1, 'old-1', '春风拂面。', '2026-01-01 00:00:00')"
            )
        )
    init_ai_database(target_engine=eng)
    with eng.connect() as conn:
        cols = {row[1] for row in conn.execute(text("PRAGMA table_info(ai_golden_phrases)")).fetchall()}
        assert {"is_favorite", "favorited_at", "is_hidden"}.issubset(cols)
        rows = conn.execute(text("SELECT phrase, is_favorite, is_hidden FROM ai_golden_phrases")).fetchall()
        assert len(rows) == 1
        assert rows[0][0] == "春风拂面。"
        assert rows[0][1] == 0
        assert rows[0][2] == 0


def test_phrase_taxonomy_mapping_and_kind_detection():
    assert normalize_phrase_category("景物描写", "夕阳西下") == "画面景物"
    assert normalize_phrase_category("心理刻画", "我很紧张") == "心理感受"
    assert normalize_phrase_category("修辞手法-拟人", "风在唱歌") == "修辞比喻"
    assert normalize_phrase_category("动作细节", "他飞奔出去") == "动作神态"
    assert normalize_phrase_category("点睛金句", "坚持就是胜利") == "对话金句"
    assert normalize_phrase_category("成语佳词", "豁然开朗") == "精炼好词"
    assert normalize_phrase_category("未知自造标签", "一段普通描述。") == "表达润色"
    assert normalize_phrase_category("好词好句", "闪闪发光") == "精炼好词"

    assert detect_phrase_kind("筋疲力尽", "精炼好词") == "word"
    assert detect_phrase_kind("“豁然开朗”", "表达润色") == "word"
    assert detect_phrase_kind("风吹过操场，树叶沙沙作响。", "画面景物") == "sentence"
    assert detect_phrase_kind("他咬紧牙关一步一步冲过终点线", "动作神态") == "sentence"


def test_faceted_search_synonyms_sorting_and_strategy_b():
    client, h1, _, _, _, _, _ = _make_env()

    # 默认按真实日记发生日期倒序（2026-11-05 在 2026-10-12 之前），并自动过滤已删除原日记
    res = client.get("/api/ai/golden-phrases", headers=h1)
    assert res.status_code == 200
    data = res.json()
    assert data["total"] == 3
    assert data["items"][0]["diary_title"] == "秋日公园散步"
    assert data["items"][0]["incident_date"] == "2026-11-05"
    assert data["items"][0]["canonical_category"] == "画面景物"
    assert data["items"][0]["diary_themes"] == ["自然观察"]

    facets = data["facets"]
    assert facets["total_all"] == 3
    assert facets["original_count"] == 2
    assert facets["suggested_count"] == 1
    cat_map = {c["key"]: c for c in facets["categories"]}
    assert set(cat_map.keys()) == {"精炼好词", "画面景物", "修辞比喻"}

    # 儿童同义词扩展检索：“累”应命中“筋疲力尽”
    syn_res = client.get("/api/ai/golden-phrases?query=累", headers=h1).json()
    assert syn_res["total"] == 1
    assert syn_res["items"][0]["phrase"] == "筋疲力尽"
    assert syn_res["items"][0]["matched_terms"]

    # 原日记标题也可检索
    title_res = client.get("/api/ai/golden-phrases?query=接力赛", headers=h1).json()
    assert title_res["total"] == 2

    # 交集联动计数：选中 theme=自然观察 后，精炼好词 matched_count 为 0（保留供前端灰显）
    theme_res = client.get("/api/ai/golden-phrases?theme=自然观察", headers=h1).json()
    assert theme_res["total"] == 1
    theme_cats = {c["key"]: c for c in theme_res["facets"]["categories"]}
    assert theme_cats["画面景物"]["matched_count"] == 1
    assert theme_cats["精炼好词"]["matched_count"] == 0

    # phrase_kind=word 精准过滤短词
    word_res = client.get("/api/ai/golden-phrases?phrase_kind=word", headers=h1).json()
    assert word_res["total"] == 1
    assert word_res["items"][0]["phrase"] == "筋疲力尽"

    # 最早记录排序
    asc_res = client.get("/api/ai/golden-phrases?sort=diary_date_asc", headers=h1).json()
    assert asc_res["items"][0]["incident_date"] == "2026-10-12"


def test_search_tired_does_not_false_match_accumulate_category_or_explanation():
    client, h1, _, kid1_id, _, MainSession, AiSession = _make_env()
    mdb = MainSession()
    dino = mdb.query(models.DinoConfig).first()
    cat_log = models.Log(
        uuid="gp-log-cat",
        user_id=kid1_id,
        title="楼道里的三花小猫",
        content="小猫蜷缩在楼梯角落，温柔地叫了一声。",
        mood_dino_id=dino.id,
        incident_date=datetime.datetime(2026, 11, 18, 17, 0, 0),
        is_deleted=False,
    )
    mdb.add(cat_log)
    mdb.commit()
    mdb.close()

    adb = AiSession()
    adb.add(
        models_ai.AiGoldenPhrase(
            user_id=kid1_id,
            log_uuid="gp-log-cat",
            phrase="蜷缩成一团毛茸茸的小毛球。",
            category="好词积累",
            source_type="child_original",
            explanation="比喻形象，值得日常积累学习。",
            created_at=datetime.datetime(2026, 12, 21, 9, 0, 0),
        )
    )
    adb.commit()
    adb.close()

    res = client.get("/api/ai/golden-phrases?query=累", headers=h1).json()
    titles = [it["diary_title"] for it in res["items"]]
    assert "楼道里的三花小猫" not in titles
    assert any(it["phrase"] == "筋疲力尽" for it in res["items"])


def test_sync_over_100_phrases():
    client, h1, _, kid1_id, _, _, AiSession = _make_env()
    adb = AiSession()
    now = datetime.datetime(2026, 12, 22, 9, 0, 0)
    adb.add_all(
        [
            models_ai.AiGoldenPhrase(
                user_id=kid1_id,
                log_uuid="gp-log-1",
                phrase=f"第{i}条积累的好词",
                category="好词积累",
                source_type="companion_suggested",
                explanation="测试全量同步",
                created_at=now,
            )
            for i in range(120)
        ]
    )
    adb.commit()
    adb.close()

    sync_res = client.get("/api/ai/golden-phrases/sync", headers=h1)
    assert sync_res.status_code == 200
    payload = sync_res.json()
    assert payload["total"] == 123
    assert len(payload["items"]) == 123


def test_favorite_remove_isolation_and_rerun_merge_protection():
    client, h1, h2, kid1_id, _, _, AiSession = _make_env()
    all_items = client.get("/api/ai/golden-phrases/sync", headers=h1).json()["items"]
    fav_item = next(x for x in all_items if "小兔子" in x["phrase"])
    hide_item = next(x for x in all_items if x["phrase"] == "筋疲力尽")

    other_items = client.get("/api/ai/golden-phrases/sync", headers=h2).json()["items"]
    other_id = other_items[0]["id"]

    # 越权访问必须返回 404
    assert client.patch(
        f"/api/ai/golden-phrases/{other_id}/favorite", json={"is_favorite": True}, headers=h1
    ).status_code == 404
    assert client.delete(f"/api/ai/golden-phrases/{other_id}", headers=h1).status_code == 404

    # 收藏标星 + favorite_first 排序置顶
    fav_res = client.patch(
        f"/api/ai/golden-phrases/{fav_item['id']}/favorite",
        json={"is_favorite": True},
        headers=h1,
    )
    assert fav_res.status_code == 200
    assert fav_res.json()["is_favorite"] is True
    assert fav_res.json()["favorited_at"]

    fav_list = client.get("/api/ai/golden-phrases?source_type=favorite", headers=h1).json()
    assert fav_list["total"] == 1
    assert fav_list["items"][0]["id"] == fav_item["id"]

    fav_sorted = client.get("/api/ai/golden-phrases?sort=favorite_first", headers=h1).json()
    assert fav_sorted["items"][0]["id"] == fav_item["id"]

    # 软移除词句：好词好句本与素材淘金关联区同步过滤
    del_res = client.delete(f"/api/ai/golden-phrases/{hide_item['id']}", headers=h1)
    assert del_res.status_code == 200
    assert del_res.json()["removed"] is True

    adb = AiSession()
    related = collect_related_phrases(adb, kid1_id, ["gp-log-1"])
    assert all(r.phrase != "筋疲力尽" for r in related)

    # 模拟重新分析同篇日记：已收藏句子保留且不重复，已移除句子不复现，全新句子正常新增
    refresh_diary_golden_phrases(
        ai_db=adb,
        user_id=kid1_id,
        log_uuid="gp-log-1",
        golden_phrases=[
            {
                "phrase": "心跳得像揣了只乱撞的小兔子。",
                "category": "修辞比喻",
                "source_type": "child_original",
                "explanation": "新赏析文案",
            },
            {
                "phrase": "筋疲力尽",
                "category": "精炼好词",
                "source_type": "companion_suggested",
                "explanation": "不应复现",
            },
            {
                "phrase": "咬紧牙关冲向终点。",
                "category": "动作神态",
                "source_type": "companion_suggested",
                "explanation": "新提取动作句",
            },
        ],
        now=datetime.datetime(2026, 12, 23, 12, 0, 0),
    )
    adb.commit()
    adb.close()

    after_items = client.get("/api/ai/golden-phrases/sync", headers=h1).json()["items"]
    gp1_items = [x for x in after_items if x["log_uuid"] == "gp-log-1"]
    phrases_text = [x["phrase"] for x in gp1_items]
    assert phrases_text.count("心跳得像揣了只乱撞的小兔子。") == 1
    assert "筋疲力尽" not in phrases_text
    assert "咬紧牙关冲向终点。" in phrases_text
    kept_fav = next(x for x in gp1_items if "小兔子" in x["phrase"])
    assert kept_fav["id"] == fav_item["id"]
    assert kept_fav["is_favorite"] is True
    assert kept_fav["explanation"] == "新赏析文案"
