"""
贴纸包与画布包 ZIP 2.0 主题合集元数据、封面打包、预检解析及落库归属公共引擎。
"""

import os
import re
from pathlib import Path
from typing import Dict, List, Optional, Tuple
from sqlalchemy.orm import Session

from ...models import AssetCollection
from ..pack_io_utils import generate_thumbnail_b64, write_file_smart_to_zip
from .crud import get_next_collection_id, get_next_collection_sort_order
from .storage import resolve_collection_cover_path, save_collection_cover_bytes


def _safe_cover_filename(collection_id: int, name: str, suffix: str) -> str:
    safe = re.sub(r"[^\w\u4e00-\u9fa5]", "_", name or "")
    ext = suffix if suffix else ".webp"
    return f"col_{collection_id}_{safe}{ext}"


def collect_export_collections(
    db: Session,
    zf,
    series_list: list,
) -> Tuple[Dict[int, str], List[dict]]:
    """
    收集导出系列关联的去重主题合集元数据，并将合集 4:3 封面图写入 ZIP `collections/` 目录。
    返回 `(collection_name_by_id, collections_meta_list)`。
    """
    col_ids = sorted({s.collection_id for s in series_list if getattr(s, "collection_id", None) is not None})
    if not col_ids:
        return {}, []

    cols = (
        db.query(AssetCollection)
        .filter(AssetCollection.id.in_(col_ids), AssetCollection.is_deleted == False)
        .order_by(AssetCollection.sort_order.asc(), AssetCollection.id.asc())
        .all()
    )

    name_by_id: Dict[int, str] = {}
    meta_list: List[dict] = []
    for col in cols:
        name_by_id[col.id] = col.name
        cover_rel = ""
        cover_path = resolve_collection_cover_path(col.cover_image_url)
        if cover_path and cover_path.exists():
            cover_rel = f"collections/{_safe_cover_filename(col.id, col.name, cover_path.suffix)}"
            write_file_smart_to_zip(zf, cover_path, cover_rel)

        meta_list.append({
            "name": col.name,
            "description": col.description or "",
            "sort_order": col.sort_order,
            "cover_file": cover_rel,
        })

    return name_by_id, meta_list


def _safe_resolve_under(base_dir: Path, rel_path: str) -> Optional[Path]:
    if not rel_path:
        return None
    base_real = os.path.realpath(base_dir)
    target = Path(os.path.realpath(base_dir / rel_path))
    if not str(target).startswith(base_real):
        return None
    return target if target.exists() and target.is_file() else None


def parse_preview_collections(db: Session, target_dir: Path, pack_info: dict) -> List[dict]:
    """解析 ZIP 2.0 包内 `collections` 描述与封面缩略图，并与当前库按名匹配。"""
    raw_cols = pack_info.get("collections") or []
    if not isinstance(raw_cols, list):
        return []

    existing_cols = {
        c.name.strip(): c
        for c in db.query(AssetCollection).filter(AssetCollection.is_deleted == False).all()
    }

    result: List[dict] = []
    for item in raw_cols:
        if not isinstance(item, dict):
            continue
        cname = str(item.get("name") or "").strip()
        if not cname:
            continue
        cover_file = str(item.get("cover_file") or "").strip()
        cover_path = _safe_resolve_under(target_dir, cover_file)
        cover_b64 = (
            generate_thumbnail_b64(cover_path, max_dim=240, preserve_jpeg=True)
            if cover_path is not None
            else ""
        )
        matched = existing_cols.get(cname)
        result.append({
            "name": cname,
            "description": item.get("description") or "",
            "sort_order": item.get("sort_order", 0),
            "cover_file": cover_file,
            "cover_b64": cover_b64,
            "matched_collection_id": matched.id if matched else None,
            "matched_collection_name": matched.name if matched else None,
            "will_create_new": matched is None,
            "will_create": matched is None,
        })
    return result


def resolve_import_target_collection(
    db: Session,
    series_data: dict,
    pack_info: dict,
    target_dir: Path,
    target_collection_id: Optional[int],
    new_collection_name: Optional[str],
    new_collection_description: Optional[str],
    use_pack_collections: bool,
    created_cache: Dict[str, AssetCollection],
) -> AssetCollection:
    """
    统一解析导入系列的最终目标主题合集（事务内调用，不做提前 commit）：
    1. 若显式指定 `target_collection_id` 或 `new_collection_name`（含 1.0 老包及管理员覆写 2.0），优先使用；
    2. 否则若为 2.0 包且开启 `use_pack_collections` 并在 `series.json` 携带 `collection_name`，按名匹配或自动新建合集（带随包封面）。
    3. 若均无法确定目标合集，抛出 ValueError 阻断导入并返回 HTTP 400。
    """
    spec_ver = str(pack_info.get("spec_version") or "1.0").strip()
    pack_cols_by_name = {
        str(c.get("name") or "").strip(): c
        for c in (pack_info.get("collections") or [])
        if isinstance(c, dict) and str(c.get("name") or "").strip()
    }

    clean_new_name = (new_collection_name or "").strip()
    src_col_name = str(series_data.get("collection_name") or "").strip()

    # 1) 显式选择覆盖，或 1.0 老包，或未携带 collection_name
    should_use_override = (
        (not use_pack_collections)
        or (not src_col_name)
        or spec_ver.startswith("1.")
        or (target_collection_id is not None and not use_pack_collections)
    )
    if should_use_override:
        if target_collection_id is not None:
            col = db.query(AssetCollection).filter(
                AssetCollection.id == target_collection_id,
                AssetCollection.is_deleted == False,
            ).first()
            if not col:
                raise ValueError(f"指定的目标主题合集不存在 (#{target_collection_id})")
            return col
        if clean_new_name:
            return _get_or_create_collection_in_tx(
                db=db,
                col_name=clean_new_name,
                description=new_collection_description,
                pack_col_meta=pack_cols_by_name.get(clean_new_name),
                target_dir=target_dir,
                created_cache=created_cache,
            )
        raise ValueError("请先选择已有主题合集或输入名称新建主题合集后再执行导入")

    # 2) 2.0 自动按包内 collection_name 匹配或自动新建（若管理员传入了 target_collection_id 作为兜底但开启了按包匹配，则仍按包内匹配）
    if target_collection_id is not None and not src_col_name:
        col = db.query(AssetCollection).filter(
            AssetCollection.id == target_collection_id,
            AssetCollection.is_deleted == False,
        ).first()
        if col:
            return col

    return _get_or_create_collection_in_tx(
        db=db,
        col_name=src_col_name,
        description=(pack_cols_by_name.get(src_col_name) or {}).get("description"),
        pack_col_meta=pack_cols_by_name.get(src_col_name),
        target_dir=target_dir,
        created_cache=created_cache,
    )


def _get_or_create_collection_in_tx(
    db: Session,
    col_name: str,
    description: Optional[str],
    pack_col_meta: Optional[dict],
    target_dir: Path,
    created_cache: Dict[str, AssetCollection],
) -> AssetCollection:
    if col_name in created_cache:
        return created_cache[col_name]

    existing = db.query(AssetCollection).filter(
        AssetCollection.name == col_name,
        AssetCollection.is_deleted == False,
    ).first()
    if existing:
        created_cache[col_name] = existing
        return existing

    new_id = get_next_collection_id(db)
    new_sort = get_next_collection_sort_order(db)
    cover_url = None
    if pack_col_meta:
        cover_file = str(pack_col_meta.get("cover_file") or "").strip()
        cover_path = _safe_resolve_under(target_dir, cover_file)
        if cover_path is not None:
            cover_url = save_collection_cover_bytes(new_id, cover_path.read_bytes())

    new_col = AssetCollection(
        id=new_id,
        name=col_name,
        description=(description or "").strip() or None,
        cover_image_url=cover_url,
        sort_order=new_sort,
        is_active=True,
        is_deleted=False,
    )
    db.add(new_col)
    db.flush()
    created_cache[col_name] = new_col
    return new_col

