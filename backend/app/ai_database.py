"""
AI 专属库（dinoroar_ai.db）独立 SQLAlchemy 引擎、会话池与 FTS5 索引底座。
与核心业务主库 dinoroar.db 物理隔离，避免异步队列高频读写与主业务争抢写锁。
"""

import logging
import os
from pathlib import Path
from typing import Dict, Iterable, Optional

from sqlalchemy import create_engine, event, text
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, declarative_base, sessionmaker

from .config import settings

logger = logging.getLogger("DinoRoar.ai_database")

AIBase = declarative_base()

# 11 张独立数字主键业务表的起始基值（写入 sqlite_sequence 后首条自增 ID 为基值 + 1）
AI_TABLE_SEQ_SEEDS: Dict[str, int] = {
    "ai_tasks": 10000,
    "ai_diary_feedbacks": 11000,
    "ai_essay_materials": 12000,
    "ai_golden_phrases": 13000,
    "ai_notifications": 14000,
    "ai_user_policies": 15000,
    "ai_run_metrics": 16000,
    "ai_photo_plays": 17000,
    "ai_prompt_templates": 18000,
    "ai_prompt_overrides": 19000,
    "ai_photo_play_tasks": 20000,
}

# 记录已检测过 FTS5 可用性的引擎 id，避免每次查询重复异常捕获
_FTS5_AVAILABLE_BY_URL: Dict[str, bool] = {}


def resolve_ai_database_url(explicit_url: Optional[str] = None) -> str:
    """解析 AI 专属库连接 URL，未显式配置时默认落盘于 data_dir/dinoroar_ai.db。"""
    candidate = (explicit_url if explicit_url is not None else settings.ai_database_url).strip()
    if candidate:
        return candidate
    ai_db_path = Path(settings.data_dir) / "dinoroar_ai.db"
    os.makedirs(ai_db_path.parent, exist_ok=True)
    return f"sqlite:///{ai_db_path.as_posix()}"


def _attach_sqlite_pragmas(target_engine: Engine) -> None:
    """为 SQLite AI 专属库挂载 WAL、忙等待与 UTF-8 编码参数。"""

    @event.listens_for(target_engine, "connect")
    def _set_ai_sqlite_pragmas(dbapi_connection, connection_record):
        cursor = dbapi_connection.cursor()
        cursor.execute("PRAGMA encoding='UTF-8'")
        cursor.execute("PRAGMA journal_mode=WAL")
        cursor.execute("PRAGMA synchronous=NORMAL")
        cursor.execute("PRAGMA busy_timeout=5000")
        cursor.execute("PRAGMA foreign_keys=ON")
        cursor.close()


def create_ai_engine(db_url: Optional[str] = None) -> Engine:
    """创建独立 AI 数据库引擎（供生产及隔离测试复用）。"""
    resolved_url = resolve_ai_database_url(db_url)
    connect_args = {}
    if resolved_url.startswith("sqlite"):
        connect_args["check_same_thread"] = False
        connect_args["timeout"] = 15
    eng = create_engine(resolved_url, connect_args=connect_args, echo=False)
    if resolved_url.startswith("sqlite"):
        _attach_sqlite_pragmas(eng)
    return eng


ai_engine = create_ai_engine()
AISessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=ai_engine)


def get_ai_db():
    """FastAPI 依赖注入：提供请求级 AI 专属库会话。"""
    db = AISessionLocal()
    try:
        yield db
    finally:
        db.close()


def is_fts5_available(ai_db: Session) -> bool:
    """检查当前会话对应 SQLite 是否已就绪 ai_essay_materials_fts 虚拟表。"""
    bind = ai_db.get_bind()
    url_key = str(getattr(bind, "url", ""))
    cached = _FTS5_AVAILABLE_BY_URL.get(url_key)
    if cached is not None:
        return cached
    try:
        row = ai_db.execute(
            text("SELECT name FROM sqlite_master WHERE type='table' AND name='ai_essay_materials_fts'")
        ).first()
        ok = row is not None
    except Exception:
        ok = False
    _FTS5_AVAILABLE_BY_URL[url_key] = ok
    return ok


def _ensure_fts5_table(conn, url_key: str) -> bool:
    """幂等创建作文素材全文检索 FTS5 虚拟表；环境不支持 FTS5 时平滑降级。"""
    try:
        conn.execute(
            text(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS ai_essay_materials_fts USING fts5(
                    log_uuid UNINDEXED,
                    user_id UNINDEXED,
                    event_summary,
                    emotion_arcs,
                    themes,
                    key_details,
                    tokenize='unicode61'
                )
                """
            )
        )
        _FTS5_AVAILABLE_BY_URL[url_key] = True
        return True
    except Exception as fts_err:
        _FTS5_AVAILABLE_BY_URL[url_key] = False
        logger.warning(f"AI 数据库不支持 FTS5 虚拟表，已自动降级为结构化标签检索: {fts_err}")
        return False


def _seed_sqlite_sequences(conn) -> None:
    """为 7 张独立数字主键表在空表状态下播种 sqlite_sequence 起始号段。"""
    has_seq_table = conn.execute(
        text("SELECT name FROM sqlite_master WHERE type='table' AND name='sqlite_sequence'")
    ).first()
    if not has_seq_table:
        return
    for table_name, seed_val in AI_TABLE_SEQ_SEEDS.items():
        row_count = conn.execute(text(f"SELECT COUNT(1) FROM {table_name}")).scalar() or 0
        seq_row = conn.execute(
            text("SELECT seq FROM sqlite_sequence WHERE name = :tbl"),
            {"tbl": table_name},
        ).first()
        if seq_row is None:
            if row_count == 0:
                conn.execute(
                    text("INSERT INTO sqlite_sequence(name, seq) VALUES (:tbl, :seq)"),
                    {"tbl": table_name, "seq": seed_val},
                )
        elif row_count == 0 and int(seq_row[0] or 0) < seed_val:
            conn.execute(
                text("UPDATE sqlite_sequence SET seq = :seq WHERE name = :tbl"),
                {"tbl": table_name, "seq": seed_val},
            )


def _ensure_ai_schema_migrations(conn) -> None:
    """幂等执行 SQLite 存量库平滑加列迁移，确保旧版 dinoroar_ai.db 升级零数据丢失。"""
    columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_essay_materials)")).fetchall()
    }
    if columns:
        migrations = (
            ("search_keywords_json", "TEXT NOT NULL DEFAULT '[]'"),
            ("scenes_json", "TEXT NOT NULL DEFAULT '[]'"),
            ("characters_json", "TEXT NOT NULL DEFAULT '[]'"),
            ("writing_points_json", "TEXT NOT NULL DEFAULT '[]'"),
            ("index_version", "INTEGER NOT NULL DEFAULT 1"),
        )
        for col_name, col_ddl in migrations:
            if col_name not in columns:
                conn.execute(text(f"ALTER TABLE ai_essay_materials ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_essay_materials 补齐列 {col_name}")

    phrase_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_golden_phrases)")).fetchall()
    }
    if phrase_columns:
        phrase_migrations = (
            ("is_favorite", "BOOLEAN NOT NULL DEFAULT 0"),
            ("favorited_at", "DATETIME"),
            ("is_hidden", "BOOLEAN NOT NULL DEFAULT 0"),
        )
        for col_name, col_ddl in phrase_migrations:
            if col_name not in phrase_columns:
                conn.execute(text(f"ALTER TABLE ai_golden_phrases ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_golden_phrases 补齐列 {col_name}")

    cfg_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_service_configs)")).fetchall()
    }
    if cfg_columns:
        cfg_migrations = (
            ("max_vision_images", "INTEGER NOT NULL DEFAULT 4"),
            ("default_template_mode", "VARCHAR(16) NOT NULL DEFAULT 'random'"),
            ("default_template_id", "INTEGER"),
            ("allow_child_template_switch", "BOOLEAN NOT NULL DEFAULT 1"),
            ("active_profile_key", "VARCHAR(128) NOT NULL DEFAULT ''"),
            ("thinking_mode", "VARCHAR(16) NOT NULL DEFAULT 'default'"),
            ("use_json_format", "BOOLEAN NOT NULL DEFAULT 0"),
            ("json_output_mode", "VARCHAR(16) NOT NULL DEFAULT ''"),
            ("temperature_min", "FLOAT"),
            ("extra_body_json", "TEXT NOT NULL DEFAULT '{}'"),
            ("max_queued_photo_play_logs", "INTEGER NOT NULL DEFAULT 5"),
            ("auto_photo_play_on_diary", "BOOLEAN NOT NULL DEFAULT 1"),
            ("auto_photo_play_modes_json", 'TEXT NOT NULL DEFAULT \'["voice","detective","encyclopedia","mini_story"]\''),
            ("auto_photo_play_skip_comfort", "BOOLEAN NOT NULL DEFAULT 1"),
            ("photo_backfill_paused", "BOOLEAN NOT NULL DEFAULT 0"),
        )
        for col_name, col_ddl in cfg_migrations:
            if col_name not in cfg_columns:
                conn.execute(text(f"ALTER TABLE ai_service_configs ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_service_configs 补齐列 {col_name}")

    policy_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_user_policies)")).fetchall()
    }
    if policy_columns:
        policy_migrations = (
            ("template_mode_override", "VARCHAR(16)"),
            ("template_id_override", "INTEGER"),
            ("child_last_template_mode", "VARCHAR(16)"),
            ("child_last_template_id", "INTEGER"),
        )
        for col_name, col_ddl in policy_migrations:
            if col_name not in policy_columns:
                conn.execute(text(f"ALTER TABLE ai_user_policies ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_user_policies 补齐列 {col_name}")

    task_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_tasks)")).fetchall()
    }
    if task_columns:
        task_migrations = (
            ("requested_template_mode", "VARCHAR(16)"),
            ("requested_template_id", "INTEGER"),
            ("failed_template_ids", "TEXT"),
        )
        for col_name, col_ddl in task_migrations:
            if col_name not in task_columns:
                conn.execute(text(f"ALTER TABLE ai_tasks ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_tasks 补齐列 {col_name}")

    metric_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_run_metrics)")).fetchall()
    }
    if metric_columns:
        metric_migrations = (
            ("template_id", "INTEGER"),
            ("template_name", "VARCHAR(48)"),
            ("model_name", "VARCHAR(128)"),
            ("temperature", "FLOAT"),
            ("finish_reason", "VARCHAR(32)"),
            ("content_len", "INTEGER"),
        )
        for col_name, col_ddl in metric_migrations:
            if col_name not in metric_columns:
                conn.execute(text(f"ALTER TABLE ai_run_metrics ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_run_metrics 补齐列 {col_name}")

    feedback_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_diary_feedbacks)")).fetchall()
    }
    if feedback_columns:
        feedback_migrations = (
            ("response_mode", "VARCHAR(16) NOT NULL DEFAULT 'normal'"),
            ("comfort_letter", "TEXT"),
            ("photo_plays_json", "TEXT NOT NULL DEFAULT '[]'"),
            ("analyzed_image_count", "INTEGER NOT NULL DEFAULT 0"),
            ("template_id", "INTEGER"),
            ("template_name_snapshot", "VARCHAR(48) NOT NULL DEFAULT ''"),
            ("template_badge_snapshot", "VARCHAR(32) NOT NULL DEFAULT ''"),
            ("template_intro_snapshot", "VARCHAR(160) NOT NULL DEFAULT ''"),
        )
        for col_name, col_ddl in feedback_migrations:
            if col_name not in feedback_columns:
                conn.execute(text(f"ALTER TABLE ai_diary_feedbacks ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_diary_feedbacks 补齐列 {col_name}")

    photo_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_photo_plays)")).fetchall()
    }
    if photo_columns:
        photo_migrations = (
            ("template_id", "INTEGER"),
            ("template_name_snapshot", "VARCHAR(48) NOT NULL DEFAULT ''"),
            ("template_badge_snapshot", "VARCHAR(32) NOT NULL DEFAULT ''"),
            ("template_intro_snapshot", "VARCHAR(160) NOT NULL DEFAULT ''"),
            ("preferred_template_mode", "VARCHAR(16) NOT NULL DEFAULT 'random'"),
            ("preferred_template_id", "INTEGER"),
        )
        for col_name, col_ddl in photo_migrations:
            if col_name not in photo_columns:
                conn.execute(text(f"ALTER TABLE ai_photo_plays ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_photo_plays 补齐列 {col_name}")

    notif_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_notifications)")).fetchall()
    }
    if notif_columns:
        notif_migrations = (
            ("notif_type", "VARCHAR(24) NOT NULL DEFAULT 'diary_feedback'"),
            ("attachment_uuid", "VARCHAR(64)"),
            ("play_mode", "VARCHAR(24)"),
        )
        for col_name, col_ddl in notif_migrations:
            if col_name not in notif_columns:
                conn.execute(text(f"ALTER TABLE ai_notifications ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_notifications 补齐列 {col_name}")

    tpl_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_prompt_templates)")).fetchall()
    }
    if tpl_columns and "builtin_spec_hash" not in tpl_columns:
        conn.execute(
            text("ALTER TABLE ai_prompt_templates ADD COLUMN builtin_spec_hash VARCHAR(64) NOT NULL DEFAULT ''")
        )
        logger.info("AI 数据库平滑迁移: 已为 ai_prompt_templates 补齐列 builtin_spec_hash")

    photo_task_columns = {
        str(row[1])
        for row in conn.execute(text("PRAGMA table_info(ai_photo_play_tasks)")).fetchall()
    }
    if photo_task_columns:
        photo_task_migrations = (
            ("source", "VARCHAR(24) NOT NULL DEFAULT 'child_manual'"),
            ("priority", "INTEGER NOT NULL DEFAULT 200"),
        )
        for col_name, col_ddl in photo_task_migrations:
            if col_name not in photo_task_columns:
                conn.execute(text(f"ALTER TABLE ai_photo_play_tasks ADD COLUMN {col_name} {col_ddl}"))
                logger.info(f"AI 数据库平滑迁移: 已为 ai_photo_play_tasks 补齐列 {col_name}")
        if "next_run_at" in photo_task_columns:
            conn.execute(
                text(
                    "CREATE INDEX IF NOT EXISTS idx_ai_photo_tasks_status_prio_next "
                    "ON ai_photo_play_tasks(status, priority, next_run_at)"
                )
            )


def init_ai_database(
    target_engine: Optional[Engine] = None,
    session_factory: Optional[sessionmaker] = None,
) -> None:
    """
    幂等初始化 AI 专属库：建表、平滑加列迁移、播种独立主键号段、初始化 FTS5 与单例默认配置。
    """
    from . import models_ai  # noqa: F401 延迟导入确保 ORM 元数据注册

    eng = target_engine or ai_engine
    sf = session_factory or (
        AISessionLocal if target_engine is None else sessionmaker(autocommit=False, autoflush=False, bind=eng)
    )
    url_key = str(getattr(eng, "url", ""))

    AIBase.metadata.create_all(bind=eng)
    if url_key.startswith("sqlite"):
        with eng.begin() as conn:
            _ensure_ai_schema_migrations(conn)
            _seed_sqlite_sequences(conn)
            _ensure_fts5_table(conn, url_key)

    db = sf()
    try:
        cfg = db.query(models_ai.AiServiceConfig).filter(models_ai.AiServiceConfig.id == 1).first()
        if not cfg:
            cfg = models_ai.AiServiceConfig(id=1)
            db.add(cfg)
            db.commit()
            logger.info("AI 数据库: 已初始化单例默认配置 (id=1, 默认关闭, 伙伴名称=小恐龙)。")
        # 幂等播种 14 套内置文学风格模板（不覆盖管理员已修改的内置模板）
        from .services.ai.prompt_template_service import seed_builtin_templates
        seed_builtin_templates(db)
    except Exception:
        db.rollback()
        raise
    finally:
        db.close()


def upsert_material_fts(
    ai_db: Session,
    log_uuid: str,
    user_id: int,
    event_summary: str,
    emotion_arcs_text: str,
    themes_text: str,
    key_details_text: str,
    extra_keywords_text: str = "",
) -> None:
    """同步写入或更新单篇作文素材档案对应的 FTS5 索引行（不支持时静默跳过）。"""
    if not is_fts5_available(ai_db):
        return
    merged_details = " ".join(
        part for part in ((key_details_text or "").strip(), (extra_keywords_text or "").strip()) if part
    )
    try:
        ai_db.execute(
            text("DELETE FROM ai_essay_materials_fts WHERE log_uuid = :luuid"),
            {"luuid": log_uuid},
        )
        ai_db.execute(
            text(
                """
                INSERT INTO ai_essay_materials_fts(
                    log_uuid, user_id, event_summary, emotion_arcs, themes, key_details
                ) VALUES (:luuid, :uid, :summary, :arcs, :themes, :details)
                """
            ),
            {
                "luuid": log_uuid,
                "uid": str(user_id),
                "summary": event_summary or "",
                "arcs": emotion_arcs_text or "",
                "themes": themes_text or "",
                "details": merged_details,
            },
        )
    except Exception as fts_err:
        logger.warning(f"更新 FTS5 素材索引失败 (log_uuid={log_uuid}): {fts_err}")


def delete_material_fts(ai_db: Session, log_uuids: Iterable[str]) -> None:
    """从 FTS5 索引中删除指定 log_uuid 的素材行（不支持时静默跳过）。"""
    uuid_list = [u for u in log_uuids if u]
    if not uuid_list or not is_fts5_available(ai_db):
        return
    try:
        for luuid in uuid_list:
            ai_db.execute(
                text("DELETE FROM ai_essay_materials_fts WHERE log_uuid = :luuid"),
                {"luuid": luuid},
            )
    except Exception as fts_err:
        logger.warning(f"清理 FTS5 素材索引失败: {fts_err}")

