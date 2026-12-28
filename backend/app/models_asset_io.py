"""
资产包导入导出体积上限配置 ORM 模型。
"""

import datetime
from sqlalchemy import Column, DateTime, Integer

from .database import Base


class AssetIoConfig(Base):
    """
    手账资产（贴纸 / 画布 / 主题合集）导入导出文件体积上限配置表。
    使用独立自增整数主键 id（固定单例行 id=1），导入单位 MB（>=1），导出单位 MB（0 表示不限制）。
    """

    __tablename__ = "asset_io_configs"

    id = Column(Integer, primary_key=True, index=True)
    sticker_import_max_mb = Column(Integer, nullable=False, default=50)
    sticker_export_max_mb = Column(Integer, nullable=False, default=50)
    canvas_import_max_mb = Column(Integer, nullable=False, default=50)
    canvas_export_max_mb = Column(Integer, nullable=False, default=50)
    collection_import_max_mb = Column(Integer, nullable=False, default=100)
    collection_export_max_mb = Column(Integer, nullable=False, default=100)
    updated_at = Column(
        DateTime,
        default=datetime.datetime.now,
        onupdate=datetime.datetime.now,
        nullable=False,
    )

