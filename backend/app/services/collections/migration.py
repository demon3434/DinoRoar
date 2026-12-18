"""
存量 4 大主题合集（8001~8004）冷启动播种与无损幂等迁移。
"""

import logging
from collections import defaultdict
from typing import Tuple, List
from sqlalchemy.orm import Session

from ...models import AssetCollection, StickerSeries, CanvasSeries
from .storage import ensure_default_cover_copied

logger = logging.getLogger("DinoRoar.collections_migration")

DEFAULT_COLLECTION_SPECS: List[Tuple[int, str, str, str, int]] = [
    (
        8001,
        "恐龙乐园",
        "温暖远古森林与软萌恐龙伙伴的日常手账基础合集",
        "col_8001_dino_park.webp",
        1,
    ),
    (
        8002,
        "新仙剑奇侠传",
        "少年李逍遥结缘赵灵儿，携手林月如、阿奴闯荡江湖、仗剑除魔，共赴守护苍生的仙侠传奇",
        "col_8002_pal1.webp",
        2,
    ),
    (
        8003,
        "仙剑奇侠传二",
        "少年王小虎怀侠义初心，携苏媚、沈欺霜、李忆如共闯江湖，破魔族阴谋、守挚友安宁",
        "col_8003_pal2.webp",
        3,
    ),
    (
        8004,
        "泡泡马特",
        "多元 IP 潮玩盲盒与百变萌偶收藏合集，持续上新各主题 Q 版可爱手账素材",
        "col_8004_popmart.webp",
        4,
    ),
]


def classify_legacy_series_collection_id(series_name: str) -> int:
    """
    根据存量系列名称判定归属的主题合集 ID：
    - 泡泡马特/泡泡玛特或含仙剑节日/乐器/盲盒关键词 -> 8004（泡泡马特）
    - 仙剑2 / 仙剑二 -> 8003（仙剑奇侠传二）
    - 新仙剑 / 仙剑奇侠传一 -> 8002（新仙剑奇侠传）
    - 3D恐龙 / 恐龙世界 及其他未匹配孤立系列 -> 8001（恐龙乐园）
    """
    name = (series_name or "").strip()
    if (
        "泡泡马特" in name
        or "泡泡玛特" in name
        or ("仙剑" in name and any(k in name for k in ("节日", "乐器", "盲盒")))
    ):
        return 8004
    if "仙剑2" in name or "仙剑二" in name:
        return 8003
    if "新仙剑" in name or "仙剑奇侠传一" in name:
        return 8002
    return 8001


def _ensure_default_collections_seeded(db: Session) -> dict:
    """幂等确保 8001~8004 基础主题合集及默认封面存在，返回 {canonical_id: actual_collection_id} 映射。"""
    id_map = {}
    changed = False

    for cid, cname, desc, cover_file, sort_order in DEFAULT_COLLECTION_SPECS:
        col = db.query(AssetCollection).filter(AssetCollection.id == cid).first()
        if not col:
            col = db.query(AssetCollection).filter(AssetCollection.name == cname).first()
        if not col:
            cover_url = ensure_default_cover_copied(cover_file)
            col = AssetCollection(
                id=cid,
                name=cname,
                description=desc,
                cover_image_url=cover_url,
                sort_order=sort_order,
                is_active=True,
                is_deleted=False,
            )
            db.add(col)
            db.flush()
            changed = True
        else:
            # 仅在缺少封面图时补充默认封面，绝不覆写管理员已修改的名称/启停/排序
            if not col.cover_image_url:
                col.cover_image_url = ensure_default_cover_copied(cover_file)
                changed = True
            else:
                # 若磁盘文件丢失但引用默认封面名，自动补复制一次
                ensure_default_cover_copied(cover_file)
        id_map[cid] = col.id

    if changed:
        db.commit()
    return id_map


def _normalize_newly_migrated_series_sort(db: Session, model_cls, touched_collection_ids: set) -> None:
    """对本次新增迁移绑定了合集的系列，按各合集内部保持原顺序分配连续 sort_order。"""
    for cid in touched_collection_ids:
        rows = (
            db.query(model_cls)
            .filter(model_cls.collection_id == cid, model_cls.is_deleted == False)
            .order_by(model_cls.sort_order.asc(), model_cls.id.asc())
            .all()
        )
        for idx, row in enumerate(rows, start=1):
            row.sort_order = idx


def ensure_collections_migrated(db: Session) -> dict:
    """
    冷启动与运行库无损幂等迁移入口：
    1. 播种 8001~8004 四个标准主题合集及 4:3 默认封面；
    2. 为所有 `collection_id IS NULL` 或指向无效合集的存量贴纸/画布系列自动归类；
    3. 严禁覆写管理员已经手工调整过归属的系列。
    """
    canonical_map = _ensure_default_collections_seeded(db)
    valid_ids = {
        row[0]
        for row in db.query(AssetCollection.id).filter(AssetCollection.is_deleted == False).all()
    }
    fallback_id = canonical_map.get(8001, 8001)

    migrated_stickers = 0
    migrated_canvases = 0
    touched_sticker_cols = set()
    touched_canvas_cols = set()

    for s in db.query(StickerSeries).all():
        if s.collection_id is None or s.collection_id not in valid_ids:
            canonical_cid = classify_legacy_series_collection_id(s.name)
            target_cid = canonical_map.get(canonical_cid, fallback_id)
            s.collection_id = target_cid
            migrated_stickers += 1
            touched_sticker_cols.add(target_cid)

    for c in db.query(CanvasSeries).all():
        if c.collection_id is None or c.collection_id not in valid_ids:
            canonical_cid = classify_legacy_series_collection_id(c.name)
            target_cid = canonical_map.get(canonical_cid, fallback_id)
            c.collection_id = target_cid
            migrated_canvases += 1
            touched_canvas_cols.add(target_cid)

    if touched_sticker_cols:
        _normalize_newly_migrated_series_sort(db, StickerSeries, touched_sticker_cols)
    if touched_canvas_cols:
        _normalize_newly_migrated_series_sort(db, CanvasSeries, touched_canvas_cols)

    if migrated_stickers or migrated_canvases:
        db.commit()
        logger.info(
            f"Collections Migration: Bound {migrated_stickers} sticker series and "
            f"{migrated_canvases} canvas series to asset collections."
        )

    return {
        "migrated_sticker_series": migrated_stickers,
        "migrated_canvas_series": migrated_canvases,
    }

