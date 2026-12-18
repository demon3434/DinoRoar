"""
蛋能量加倍活动域数据库表结构幂等迁移与索引自愈模块。
"""

import logging
from sqlalchemy import text
from sqlalchemy.orm import Session

from ...database import Base, engine
from ... import models  # noqa: F401 确保全部模型注册进 Base.metadata
from ...models_boost import EnergyBoostCampaign
from ..campaign_lifecycle import auto_expire_campaigns

logger = logging.getLogger("DinoRoar.energy_boost.schema")


def ensure_energy_boost_schema(db: Session) -> None:
    """
    幂等保障蛋能量加倍活动表、流水扩展列、复合索引与历史逾期活动清理。
    """
    try:
        Base.metadata.create_all(bind=engine)
    except Exception as create_err:
        logger.warning(f"EnergyBoost Schema: create_all warning: {create_err}")

    columns_to_check = [
        ("egg_energy_transactions", "base_amount", "INTEGER"),
        ("egg_energy_transactions", "boost_campaign_id", "INTEGER"),
        ("egg_energy_transactions", "boost_multiplier", "FLOAT"),
        ("energy_boost_campaigns", "auto_expired", "BOOLEAN DEFAULT 0"),
    ]
    for table, col, col_def in columns_to_check:
        try:
            db.execute(text(f"SELECT {col} FROM {table} LIMIT 1"))
        except Exception:
            db.rollback()
            try:
                db.execute(text(f"ALTER TABLE {table} ADD COLUMN {col} {col_def}"))
                db.commit()
                logger.info(f"EnergyBoost Schema: Added missing column '{col}' to '{table}'.")
            except Exception as alt_err:
                db.rollback()
                logger.warning(f"EnergyBoost Schema: Failed adding '{col}' to '{table}': {alt_err}")

    index_sqls = [
        "CREATE INDEX IF NOT EXISTS idx_energy_tx_boost_user_created ON egg_energy_transactions(boost_campaign_id, user_id, created_at)",
        "CREATE INDEX IF NOT EXISTS idx_boost_campaigns_active_time ON energy_boost_campaigns(is_deleted, is_active, start_time, end_time)",
    ]
    for sql in index_sqls:
        try:
            db.execute(text(sql))
            db.commit()
        except Exception as idx_err:
            db.rollback()
            logger.warning(f"EnergyBoost Schema: Index check warning: {idx_err}")

    # 启动时惰性清理历史已逾期的商城优惠活动与蛋能量加倍活动
    try:
        auto_expire_campaigns(db, models.Promotion, mark_auto_expired=False, commit=True)
        auto_expire_campaigns(db, EnergyBoostCampaign, mark_auto_expired=True, commit=True)
    except Exception as exp_err:
        db.rollback()
        logger.warning(f"EnergyBoost Schema: Auto-expire cleanup warning: {exp_err}")

