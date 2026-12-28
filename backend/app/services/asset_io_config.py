"""
资产包导入导出文件体积上限配置服务。
支持按贴纸 / 画布 / 主题合集分品类热更新：
- 默认值：贴纸 50MB / 画布 50MB / 合集 100MB；
- 导入上限范围：1 ~ 10240 MB；
- 导出上限范围：0 ~ 10240 MB（0 表示不限制）。
"""

import datetime
from typing import Dict, Optional
from sqlalchemy.orm import Session

from ..models_asset_io import AssetIoConfig

DEFAULT_ASSET_IO_LIMITS: Dict[str, int] = {
    "sticker_import_max_mb": 50,
    "sticker_export_max_mb": 50,
    "canvas_import_max_mb": 50,
    "canvas_export_max_mb": 50,
    "collection_import_max_mb": 100,
    "collection_export_max_mb": 100,
}

MIN_IMPORT_MB = 1
MIN_EXPORT_MB = 0
MAX_LIMIT_MB = 10240

_IMPORT_FIELDS = {
    "sticker": "sticker_import_max_mb",
    "canvas": "canvas_import_max_mb",
    "collection": "collection_import_max_mb",
}
_EXPORT_FIELDS = {
    "sticker": "sticker_export_max_mb",
    "canvas": "canvas_export_max_mb",
    "collection": "collection_export_max_mb",
}


def ensure_asset_io_config_initialized(db: Session) -> AssetIoConfig:
    """幂等确保 asset_io_configs 表及单例默认配置行（id=1）已就绪。"""
    bind = db.get_bind()
    if bind is not None:
        AssetIoConfig.__table__.create(bind=bind, checkfirst=True)
    cfg = db.query(AssetIoConfig).filter(AssetIoConfig.id == 1).first()
    if cfg is None:
        cfg = AssetIoConfig(id=1, **DEFAULT_ASSET_IO_LIMITS, updated_at=datetime.datetime.now())
        db.add(cfg)
        db.commit()
        db.refresh(cfg)
    return cfg


def get_asset_io_config(db: Session) -> AssetIoConfig:
    """读取当前体积上限配置；若表或默认行缺失则自动懒初始化。"""
    try:
        cfg = db.query(AssetIoConfig).filter(AssetIoConfig.id == 1).first()
        if cfg is not None:
            return cfg
    except Exception:
        db.rollback()
    return ensure_asset_io_config_initialized(db)


def serialize_asset_io_config(cfg: AssetIoConfig) -> dict:
    """序列化体积上限配置及前端展示所需的默认值与合法区间。"""
    return {
        "sticker_import_max_mb": int(cfg.sticker_import_max_mb),
        "sticker_export_max_mb": int(cfg.sticker_export_max_mb),
        "canvas_import_max_mb": int(cfg.canvas_import_max_mb),
        "canvas_export_max_mb": int(cfg.canvas_export_max_mb),
        "collection_import_max_mb": int(cfg.collection_import_max_mb),
        "collection_export_max_mb": int(cfg.collection_export_max_mb),
        "updated_at": cfg.updated_at.isoformat() if cfg.updated_at else None,
        "defaults": dict(DEFAULT_ASSET_IO_LIMITS),
        "min_import_mb": MIN_IMPORT_MB,
        "min_export_mb": MIN_EXPORT_MB,
        "max_limit_mb": MAX_LIMIT_MB,
    }


def _validate_mb_value(field: str, value: int) -> int:
    val = int(value)
    is_export = field.endswith("_export_max_mb")
    min_val = MIN_EXPORT_MB if is_export else MIN_IMPORT_MB
    if val < min_val or val > MAX_LIMIT_MB:
        desc = "导出上限（0 表示不限制）" if is_export else "导入上限"
        raise ValueError(f"{field} 的{desc}必须在 {min_val} ~ {MAX_LIMIT_MB} MB 之间")
    return val


def update_asset_io_config(db: Session, payload: dict) -> AssetIoConfig:
    """校验并热更新体积上限配置。"""
    cfg = get_asset_io_config(db)
    for field in DEFAULT_ASSET_IO_LIMITS:
        if field in payload and payload[field] is not None:
            setattr(cfg, field, _validate_mb_value(field, payload[field]))
    cfg.updated_at = datetime.datetime.now()
    db.add(cfg)
    db.commit()
    db.refresh(cfg)
    return cfg


def reset_asset_io_config(db: Session) -> AssetIoConfig:
    """将体积上限配置一键恢复为默认值（贴纸 50 / 画布 50 / 合集 100 MB）。"""
    cfg = get_asset_io_config(db)
    for field, default_val in DEFAULT_ASSET_IO_LIMITS.items():
        setattr(cfg, field, default_val)
    cfg.updated_at = datetime.datetime.now()
    db.add(cfg)
    db.commit()
    db.refresh(cfg)
    return cfg


def get_import_limit_mb(db: Session, kind: str) -> int:
    field = _IMPORT_FIELDS.get(kind)
    if not field:
        raise ValueError(f"未知的资产包类型: {kind}")
    cfg = get_asset_io_config(db)
    return int(getattr(cfg, field))


def get_import_limit_bytes(db: Session, kind: str) -> int:
    return get_import_limit_mb(db, kind) * 1024 * 1024


def get_export_limit_mb(db: Session, kind: str) -> int:
    field = _EXPORT_FIELDS.get(kind)
    if not field:
        raise ValueError(f"未知的资产包类型: {kind}")
    cfg = get_asset_io_config(db)
    return int(getattr(cfg, field))


def get_export_limit_bytes(db: Session, kind: str) -> Optional[int]:
    """返回导出上限字节数；配置为 0 时返回 None 表示不限制。"""
    mb = get_export_limit_mb(db, kind)
    return None if mb <= 0 else mb * 1024 * 1024


def format_bytes_mb(size_bytes: int) -> str:
    return f"{size_bytes / (1024 * 1024):.1f} MB"


def assert_export_within_limit(
    db: Session,
    kind: str,
    estimated_bytes: int,
    label: str = "资源包",
) -> None:
    """打包前预检预计导出体积；若超过配置上限（且上限非 0）则抛 ValueError 阻断。"""
    limit_bytes = get_export_limit_bytes(db, kind)
    if limit_bytes is None:
        return
    if estimated_bytes > limit_bytes:
        limit_mb = limit_bytes // (1024 * 1024)
        raise ValueError(
            f"所选{label}预计体积约 {format_bytes_mb(estimated_bytes)}，"
            f"超过当前导出上限 {limit_mb} MB。"
            f"请减少勾选范围，或前往「系统维护」调高上限（填 0 表示不限制）。"
        )

