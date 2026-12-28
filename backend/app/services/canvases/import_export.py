"""
背景画布系列压缩包 ZIP 导出与导入服务。
支持动态体积上限、流式磁盘解压、ZIP 2.0 主题合集以及提取 collection_bundle 综合包内的画布子域。
"""

import io
import os
import json
import uuid
import shutil
from pathlib import Path
from typing import Dict, List, Optional, Tuple
from sqlalchemy.orm import Session

from ...models import AssetCollection, CanvasSeries, CanvasSet, CanvasInstance
from ...config import settings
from ..asset_io_config import get_import_limit_bytes
from ..collections.pack_io import (
    parse_preview_collections,
    resolve_import_target_collection,
)
from ..sort_utils import get_next_collection_series_sort_order
from ..pack_io_utils import (
    clean_stale_temp_imports as _clean_stale_temp,
    cancel_import_temp as _cancel_temp,
    normalize_pack_type,
    safe_extract_pack_zip,
    safe_extract_pack_zip_file,
    generate_thumbnail_b64,
    order_parsed_series,
    resolve_series_conflict,
)
from ..shop.items import compute_effective_asset_active, sync_asset_shop_item
from .export_writer import (
    STATIC_DIR,
    estimate_canvas_export_bytes,
    export_canvas_series_zip_to_path as _export_to_path,
    resolve_canvas_file_path,
    write_canvas_series_into_zip,
)
from .import_helpers import import_canvas_set_instances as _import_canvas_set_instances

CANVASES_UPLOAD_DIR = Path(settings.upload_dir) / "canvases"
TEMP_IMPORT_DIR = Path(settings.upload_dir) / "temp" / "canvases"


def get_series_upload_dir(series_id: int) -> Path:
    d = CANVASES_UPLOAD_DIR / f"series_{series_id}"
    d.mkdir(parents=True, exist_ok=True)
    return d


def clean_stale_temp_imports(max_age_seconds: int = 1800):
    """清理临时导入目录中超过 30 分钟未处理的陈旧临时文件夹"""
    _clean_stale_temp(TEMP_IMPORT_DIR, max_age_seconds=max_age_seconds)


def cancel_import_temp(temp_token: str):
    """取消画布包导入并立即清理对应的临时解压目录"""
    _cancel_temp(TEMP_IMPORT_DIR, temp_token)


def generate_canvas_thumbnail_b64(img_path: Path, max_width: int = 240) -> str:
    """为前端卡片网格生成轻量级缩略图 Base64 (240px)，大幅缩减 JSON 大小"""
    return generate_thumbnail_b64(img_path, max_dim=max_width, preserve_jpeg=True)


def _resolve_canvas_file_path(series_id: int, image_url: str, img_name: str) -> Optional[Path]:
    return resolve_canvas_file_path(series_id, image_url, img_name, CANVASES_UPLOAD_DIR)


def export_canvas_series_zip_to_path(
    db: Session,
    series_ids: list,
    out_zip_path: Path,
    check_limit: bool = True,
) -> dict:
    """流式落盘导出画布系列 ZIP 包（兼容测试 monkeypatch CANVASES_UPLOAD_DIR）。"""
    return _export_to_path(
        db=db,
        series_ids=series_ids,
        out_zip_path=out_zip_path,
        canvases_upload_dir=CANVASES_UPLOAD_DIR,
        check_limit=check_limit,
    )


def export_canvas_series_zip(db: Session, series_ids: list) -> io.BytesIO:
    """向后兼容内存流导出入口：内部经临时磁盘打包后返回 BytesIO。"""
    TEMP_IMPORT_DIR.mkdir(parents=True, exist_ok=True)
    tmp_zip = TEMP_IMPORT_DIR / f".compat_export_{uuid.uuid4().hex}.zip"
    try:
        export_canvas_series_zip_to_path(db, series_ids, tmp_zip, check_limit=True)
        return io.BytesIO(tmp_zip.read_bytes())
    finally:
        tmp_zip.unlink(missing_ok=True)


def parse_canvas_series_from_dir(
    db: Session,
    target_dir: Path,
    scan_dir: Path,
    pack_info: dict,
    series_list_key: str = "series_list",
) -> List[dict]:
    """扫描解压目录中的画布 series.json 并组装前端轻量预览列表。"""
    if not scan_dir.exists():
        return []

    col_id_by_name = {
        c.name.strip(): c.id
        for c in db.query(AssetCollection).filter(AssetCollection.is_deleted == False).all()
    }
    pack_series_col_map = {
        item.get("dir_name"): str(item.get("collection_name") or "").strip()
        for item in (pack_info.get(series_list_key) or [])
        if isinstance(item, dict)
    }

    existing_series_by_col: Dict[Optional[int], set] = {}
    for s in db.query(CanvasSeries).filter(CanvasSeries.is_deleted == False).all():
        existing_series_by_col.setdefault(s.collection_id, set()).add(s.name)

    raw_series_map: Dict[str, dict] = {}
    for root, _, files in os.walk(scan_dir):
        if "series.json" not in files:
            continue
        try:
            with open(Path(root) / "series.json", "r", encoding="utf-8") as sf:
                s_data = json.load(sf)
        except Exception:
            continue

        s_name = s_data.get("series_name", "未命名系列")
        canvas_sets_preview = []
        for cset in s_data.get("canvas_sets", []):
            instances_preview = []
            for inst in cset.get("instances", []):
                img_file = inst.get("image_file", "")
                img_path = Path(root) / img_file
                img_b64 = ""
                rel_file_path = ""
                if img_file and img_path.exists():
                    img_b64 = generate_canvas_thumbnail_b64(img_path, max_width=240)
                    try:
                        rel_file_path = str(img_path.relative_to(target_dir)).replace("\\", "/")
                    except Exception:
                        rel_file_path = img_file

                instances_preview.append({
                    "aspect_ratio": inst.get("aspect_ratio", "16:9"),
                    "image_b64": img_b64,
                    "file_path": rel_file_path,
                    "width": inst.get("width", 1440),
                    "height": inst.get("height", 810),
                })

            canvas_sets_preview.append({
                "name": cset.get("name", ""),
                "description": cset.get("description", ""),
                "exchange_price": cset.get("exchange_price", 50),
                "sort_order": cset.get("sort_order", 0),
                "instances": instances_preview,
            })

        dir_basename = os.path.basename(root)
        src_col_name = str(
            s_data.get("collection_name") or pack_series_col_map.get(dir_basename) or ""
        ).strip()
        matched_col_id = col_id_by_name.get(src_col_name)
        conflict_cids = [
            cid for cid, names in existing_series_by_col.items() if cid is not None and s_name in names
        ]
        is_conflict = (matched_col_id in conflict_cids) if matched_col_id is not None else False

        raw_series_map[dir_basename] = {
            "series_name": s_name,
            "dir_name": dir_basename,
            "sort_order": s_data.get("sort_order", 0),
            "collection_name": src_col_name,
            "source_collection_name": src_col_name,
            "is_name_conflict": is_conflict,
            "conflict_collection_ids": conflict_cids,
            "set_count": len(canvas_sets_preview),
            "canvas_sets": canvas_sets_preview,
        }

    return order_parsed_series(raw_series_map, pack_info, series_list_key=series_list_key)


def preview_import_canvas_zip_from_file(zip_path: Path, db: Session) -> dict:
    """从临时磁盘 ZIP 文件安全解压预检（支持标准画布包与 collection_bundle 综合包）。"""
    max_bytes = get_import_limit_bytes(db, "canvas")
    temp_token, target_dir, pack_info = safe_extract_pack_zip_file(
        zip_path=zip_path,
        temp_dir=TEMP_IMPORT_DIR,
        max_size_bytes=max_bytes,
        label="画布包",
        expected_types=("canvases", "collection_bundle"),
    )

    pack_type = normalize_pack_type(pack_info)
    if pack_type == "collection_bundle":
        scan_dir = target_dir / "canvases"
        series_key = "canvas_series_list"
    else:
        scan_dir = target_dir
        series_key = "series_list"

    collections_preview = parse_preview_collections(db, target_dir, pack_info)
    parsed_series_list = parse_canvas_series_from_dir(
        db=db,
        target_dir=target_dir,
        scan_dir=scan_dir,
        pack_info=pack_info,
        series_list_key=series_key,
    )
    if not parsed_series_list:
        shutil.rmtree(target_dir, ignore_errors=True)
        if pack_type == "collection_bundle":
            raise ValueError("该主题综合包中未包含可导入的画布系列")
        raise ValueError("解压画布包未识别到任何有效的 series.json 系列描述文件")

    return {
        "temp_token": temp_token,
        "pack_type": pack_type,
        "spec_version": str(pack_info.get("spec_version", "1.0")),
        "collections": collections_preview,
        "series_list": parsed_series_list,
    }


def preview_import_canvas_zip(zip_bytes: bytes, db: Session) -> dict:
    """向后兼容内存字节预检入口：读取动态上限并落盘后调用文件预检。"""
    max_bytes = get_import_limit_bytes(db, "canvas")
    TEMP_IMPORT_DIR.mkdir(parents=True, exist_ok=True)
    if len(zip_bytes) > max_bytes:
        max_mb = max_bytes // (1024 * 1024)
        raise ValueError(f"上传的画布包不能超过 {max_mb} MB")
    tmp_zip = TEMP_IMPORT_DIR / f".compat_{uuid.uuid4().hex}.zip"
    try:
        tmp_zip.write_bytes(zip_bytes)
        return preview_import_canvas_zip_from_file(tmp_zip, db)
    finally:
        tmp_zip.unlink(missing_ok=True)


def import_canvas_series_in_tx(
    db: Session,
    target_dir: Path,
    scan_dir: Path,
    pack_info: dict,
    selected_series_names: list,
    conflict_resolution: str,
    selected_sets_map: Optional[dict],
    target_collection_id: Optional[int],
    new_collection_name: Optional[str],
    new_collection_description: Optional[str],
    use_pack_collections: bool,
    created_col_cache: Dict[str, AssetCollection],
    copied_files: list,
    series_list_key: str = "series_list",
) -> Tuple[int, int]:
    """在调用方事务内执行画布系列与套件落库（不提前 commit 或清理目录）。"""
    if not scan_dir.exists() or not selected_series_names:
        return 0, 0

    pack_series_col_map = {
        item.get("dir_name"): str(item.get("collection_name") or "").strip()
        for item in (pack_info.get(series_list_key) or [])
        if isinstance(item, dict)
    }
    existing_series_by_col: Dict[Optional[int], Dict[str, int]] = {}
    series_active_map: Dict[int, bool] = {}
    for s in db.query(CanvasSeries).filter(CanvasSeries.is_deleted == False).all():
        existing_series_by_col.setdefault(s.collection_id, {})[s.name] = s.id
        series_active_map[s.id] = bool(s.is_active)

    imported_series_count = 0
    imported_sets_count = 0

    for root, _, files in os.walk(scan_dir):
        if "series.json" not in files:
            continue
        try:
            with open(Path(root) / "series.json", "r", encoding="utf-8") as sf:
                s_data = json.load(sf)
        except Exception:
            continue

        raw_name = s_data.get("series_name", "未命名系列")
        if raw_name not in selected_series_names:
            continue

        canvas_sets_raw = s_data.get("canvas_sets", [])
        if selected_sets_map is not None and raw_name in selected_sets_map:
            target_set_names = set(selected_sets_map[raw_name])
            canvas_sets_raw = [cs for cs in canvas_sets_raw if cs.get("name") in target_set_names]
        if not canvas_sets_raw:
            continue

        dir_basename = os.path.basename(root)
        if not s_data.get("collection_name") and pack_series_col_map.get(dir_basename):
            s_data["collection_name"] = pack_series_col_map[dir_basename]

        target_col = resolve_import_target_collection(
            db=db,
            series_data=s_data,
            pack_info=pack_info,
            target_dir=target_dir,
            target_collection_id=target_collection_id,
            new_collection_name=new_collection_name,
            new_collection_description=new_collection_description,
            use_pack_collections=use_pack_collections,
            created_cache=created_col_cache,
        )
        col_series_map = existing_series_by_col.setdefault(target_col.id, {})

        final_series_name, series_id, should_skip = resolve_series_conflict(
            raw_name, col_series_map, conflict_resolution
        )
        if should_skip:
            continue

        if series_id is None:
            next_sort = get_next_collection_series_sort_order(db, CanvasSeries, target_col.id)
            new_series = CanvasSeries(
                collection_id=target_col.id,
                name=final_series_name,
                sort_order=next_sort,
                is_active=True,
            )
            db.add(new_series)
            db.flush()
            series_id = new_series.id
            col_series_map[final_series_name] = series_id
            series_active_map[series_id] = True

        series_is_active = series_active_map.get(series_id, True)
        dest_dir = get_series_upload_dir(series_id)
        for cset_raw in canvas_sets_raw:
            cset_name = cset_raw.get("name", "画布")
            existing_set = db.query(CanvasSet).filter(
                CanvasSet.series_id == series_id,
                CanvasSet.name == cset_name,
                CanvasSet.is_deleted == False,
            ).first()

            if existing_set:
                cset_id = existing_set.id
                existing_set.description = cset_raw.get("description", existing_set.description)
                existing_set.exchange_price = cset_raw.get("exchange_price", existing_set.exchange_price)
                existing_set.sort_order = cset_raw.get("sort_order", existing_set.sort_order)
                target_is_active = bool(existing_set.is_active)
            else:
                max_set_id = (
                    db.query(CanvasSet.id)
                    .filter(CanvasSet.id >= 3001)
                    .order_by(CanvasSet.id.desc())
                    .first()
                )
                next_set_id = 3001 if not max_set_id else max_set_id[0] + 1
                new_set = CanvasSet(
                    id=next_set_id,
                    series_id=series_id,
                    name=cset_name,
                    description=cset_raw.get("description", ""),
                    exchange_price=cset_raw.get("exchange_price", 50),
                    sort_order=cset_raw.get("sort_order", 0),
                    is_active=True,
                )
                db.add(new_set)
                db.flush()
                cset_id = new_set.id
                target_is_active = True

            _import_canvas_set_instances(
                db, root, dest_dir, series_id, cset_id, cset_raw.get("instances", []), copied_files
            )
            sync_asset_shop_item(
                db=db,
                item_type="CANVAS_SET",
                target_id=cset_id,
                original_price=cset_raw.get("exchange_price", 50),
                sort_order=cset_raw.get("sort_order", 0),
                is_active=compute_effective_asset_active(
                    series_active=series_is_active,
                    series_deleted=False,
                    asset_active=target_is_active,
                    asset_deleted=False,
                    collection_active=bool(target_col.is_active),
                    collection_deleted=bool(target_col.is_deleted),
                ),
            )
            imported_sets_count += 1

        imported_series_count += 1

    return imported_series_count, imported_sets_count


def confirm_import_canvases(
    temp_token: str,
    selected_series_names: list,
    conflict_resolution: str,
    selected_sets_map: Optional[dict] = None,
    db: Session = None,
    target_collection_id: Optional[int] = None,
    new_collection_name: Optional[str] = None,
    new_collection_description: Optional[str] = None,
    use_pack_collections: bool = True,
) -> dict:
    """读取解压缓存中的画布包或综合包画布子域，校验合集归属并单事务落库。"""
    safe_token = os.path.basename((temp_token or "").strip())
    target_dir = TEMP_IMPORT_DIR / safe_token
    if not safe_token or not target_dir.exists():
        raise ValueError("导入缓存已过期或不存在，请重新上传画布包")

    copied_files: List[Path] = []
    try:
        with open(target_dir / "pack_info.json", "r", encoding="utf-8") as pf:
            pack_info = json.load(pf)

        pack_type = normalize_pack_type(pack_info)
        scan_dir = target_dir / "canvases" if pack_type == "collection_bundle" else target_dir
        series_key = "canvas_series_list" if pack_type == "collection_bundle" else "series_list"
        created_col_cache: Dict[str, AssetCollection] = {}

        imported_series_count, imported_sets_count = import_canvas_series_in_tx(
            db=db,
            target_dir=target_dir,
            scan_dir=scan_dir,
            pack_info=pack_info,
            selected_series_names=selected_series_names,
            conflict_resolution=conflict_resolution,
            selected_sets_map=selected_sets_map,
            target_collection_id=target_collection_id,
            new_collection_name=new_collection_name,
            new_collection_description=new_collection_description,
            use_pack_collections=use_pack_collections,
            created_col_cache=created_col_cache,
            copied_files=copied_files,
            series_list_key=series_key,
        )

        db.commit()
        if target_dir.exists():
            shutil.rmtree(target_dir, ignore_errors=True)
        return {
            "imported_series_count": imported_series_count,
            "imported_sets_count": imported_sets_count,
            "imported_count": imported_series_count,
            "message": f"已成功导入 {imported_series_count} 个系列（共 {imported_sets_count} 套画布）",
        }
    except Exception as e:
        db.rollback()
        for f in copied_files:
            try:
                if f.exists():
                    f.unlink()
            except Exception:
                pass
        raise ValueError(f"正式导入确认落库失败: {str(e)}")
