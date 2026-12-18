"""
蛋能量加倍活动域 SQLAlchemy 模型定义（独立模块，保障 models.py 物理行数 ≤ 500 行）。
主键号段：energy_boost_campaigns 从 9001 起步。
"""

import datetime
from sqlalchemy import Column, Integer, String, Boolean, DateTime, Float, ForeignKey, Index
from sqlalchemy.orm import relationship as orm_relationship

from .database import Base


class EnergyBoostCampaign(Base):
    """
    写日记蛋能量加倍活动主表：自增主键从 9001 起步
    """
    __tablename__ = "energy_boost_campaigns"

    id = Column(Integer, primary_key=True, index=True)  # 9001 起步
    name = Column(String, nullable=False)
    description = Column(String, nullable=True)
    multiplier = Column(Float, nullable=False, default=2.0)  # 倍率，支持 1.1 ~ 10.0（最多 1 位小数）
    reward_scope = Column(String, nullable=False, default="DIARY_ALL")  # "DIARY_ALL" | "DIARY_MEDIA_ONLY"
    start_time = Column(DateTime, nullable=False)  # 生效开始时间（服务器本地时间 Naive）
    end_time = Column(DateTime, nullable=False)    # 生效结束时间（服务器本地时间 Naive）
    weekdays_mask = Column(String, nullable=True)  # 可选星期掩码，如 "6,7"（1=周一..7=周日）
    daily_limit_per_user = Column(Integer, nullable=False, default=0)  # 每人每日上限，0=不限
    min_content_length = Column(Integer, nullable=False, default=0)    # 剥离贴纸后最低字数，0=不限
    target_user_scope = Column(String, nullable=False, default="ALL")  # "ALL" | "SPECIFIC"
    is_active = Column(Boolean, nullable=False, default=True)
    auto_expired = Column(Boolean, nullable=False, default=False)  # 是否因自然逾期被自动停用（区分人工停用）
    is_deleted = Column(Boolean, nullable=False, default=False)
    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)
    updated_at = Column(DateTime, default=datetime.datetime.now, onupdate=datetime.datetime.now, nullable=False)

    target_users = orm_relationship(
        "EnergyBoostTargetUser",
        back_populates="campaign",
        cascade="all, delete-orphan",
    )

    __table_args__ = (
        Index("idx_boost_campaigns_active_time", "is_deleted", "is_active", "start_time", "end_time"),
    )


class EnergyBoostTargetUser(Base):
    """
    蛋能量加倍活动定向孩子账号关联表
    """
    __tablename__ = "energy_boost_target_users"

    campaign_id = Column(
        Integer,
        ForeignKey("energy_boost_campaigns.id", ondelete="CASCADE"),
        primary_key=True,
    )
    user_id = Column(
        Integer,
        ForeignKey("users.id", ondelete="CASCADE"),
        primary_key=True,
        index=True,
    )

    campaign = orm_relationship("EnergyBoostCampaign", back_populates="target_users")
    user = orm_relationship("User")

