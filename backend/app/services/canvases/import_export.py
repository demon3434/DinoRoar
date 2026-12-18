"""
背景画布系列压缩包 ZIP 导出与导入服务。
"""

import io
import os
import json
import shutil
from pathlib import Path
from typing import Optional
from sqlalchemy import func
from sqlalchemy.orm import Session

from ...models import AssetCollection, CanvasSeries, CanvasSet, CanvasInstance
from ...config import settings
from ..collections.pack_io import (
    collect_export_collections,
    parse_preview_collections,
    resolve_import_target_collection,
)
from ..sort_utils import get_next_collection_series_sort_order
from ..pack_io_utils import (
    make_series_dir_name,
    build_pack_info,
    clean_stale_temp_imports as _clean_stale_temp,
    cancel_import_temp as _cancel_temp,
    safe_extract_pack_zip,
    generate_thumbnail_b64,
    order_parsed_series,
    resolve_series_conflict,
)
from ..shop.items import compute_effective_asset_active, sync_asset_shop_item

STATIC_DIR = Path(os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "static")))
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
    if image_url and image_url.startswith("/static/") and not image_url.startswith("/static/uploads/"):
        rel_path = image_url.replace("/static/", "", 1)
        target_p = STATIC_DIR / rel_path
        if target_p.exists():
            return target_p
    p = CANVASES_UPLOAD_DIR / f"series_{series_id}" / img_name
    return p if p.exists() else None


def export_canvas_series_zip(db: Session, series_ids: list) -> io.BytesIO:
    """打包导出指定的画布系列为符合统一规范标准的 Zip 内存文件流"""
    import zipfile

    series_list = (
        db.query(CanvasSeries)
        .filter(CanvasSeries.id.in_(series_ids), CanvasSeries.is_deleted == False)
        .order_by(CanvasSeries.sort_order.asc(), CanvasSeries.id.asc())
        .all()
    )
    if not series_list:
        raise ValueError("未查找到指定的画布系列")

    memory_file = io.BytesIO()
    with zipfile.ZipFile(memory_file, "w", zipfile.ZIP_DEFLATED) as zf:
        col_name_by_id, collections_meta = collect_export_collections(db, zf, series_list)
        series_info_list = []
        for s in series_list:
            dir_name = make_series_dir_name(s.id, s.name)
            col_name = col_name_by_id.get(s.collection_id, "")
            series_info_list.append({
                "series_name": s.name,
                "dir_name": dir_name,
                "sort_order": s.sort_order,
                "collection_name": col_name,
            })

            sets = (
                db.query(CanvasSet)
                .filter(CanvasSet.series_id == s.id, CanvasSet.is_deleted == False)
                .order_by(CanvasSet.sort_order.asc(), CanvasSet.id.asc())
                .all()
            )

            sets_data = []
            for cset in sets:
                instances = db.query(CanvasInstance).filter(
                    CanvasInstance.canvas_set_id == cset.id,
                    CanvasInstance.is_deleted == False,
                ).all()

                instances_data = []
                for inst in instances:
                    url_clean = inst.image_url.split("?")[0] if inst.image_url else ""
                    img_name = os.path.basename(url_clean) if url_clean else ""
                    real_img_path = _resolve_canvas_file_path(s.id, url_clean, img_name)
                    if img_name and real_img_path and real_img_path.exists():
                        zf.write(real_img_path, f"{dir_name}/{img_name}")

                    instances_data.append({
                        "aspect_ratio": inst.aspect_ratio,
                        "image_file": img_name,
                        "width": inst.width,
                        "height": inst.height,
                    })

                sets_data.append({
                    "name": cset.name,
                    "description": cset.description,
                    "sort_order": cset.sort_order,
                    "exchange_price": cset.exchange_price,
                    "instances": instances_data,
                })

            series_json_data = {
                "series_name": s.name,
                "collection_name": col_name,
                "sort_order": s.sort_order,
                "description": "",
                "canvas_sets": sets_data,
            }
            zf.writestr(
                f"{dir_name}/series.json",
                json.dumps(series_json_data, ensure_ascii=False, indent=2),
            )

        pack_info = build_pack_info(
            series_info_list,
            pack_type="canvases",
            collections=collections_meta,
            spec_version="2.0",
        )
        zf.writestr("pack_info.json", json.dumps(pack_info, ensure_ascii=False, indent=2))

    memory_file.seek(0)
    return memory_file


def preview_import_canvas_zip(zip_bytes: bytes, db: Session) -> dict:
    """解压并安全校验上传的画布包，解析元数据并准备前端轻量级预览数据（支持 2.0 合集与 1.0 兼容）"""
    temp_token, target_dir, pack_info = safe_extract_pack_zip(
        zip_bytes=zip_bytes,
        temp_dir=TEMP_IMPORT_DIR,
        max_size_bytes=500 * 1024 * 1024,
        label="画布包",
        expected_type="canvases",
    )

    collections_preview = parse_preview_collections(db, target_dir, pack_info)
    col_id_by_name = {
        c.name.strip(): c.id
        for c in db.query(AssetCollection).filter(AssetCollection.is_deleted == False).all()
    }
    pack_series_col_map = {
        item.get("dir_name"): str(item.get("collection_name") or "").strip()
        for item in (pack_info.get("series_list") or [])
        if isinstance(item, dict)
    }

    existing_series_by_col = {}
    for s in db.query(CanvasSeries).filter(CanvasSeries.is_deleted == False).all():
        existing_series_by_col.setdefault(s.collection_id, set()).add(s.name)

    raw_series_map = {}
    for root, _, files in os.walk(target_dir):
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
        src_col_name = str(s_data.get("collection_name") or pack_series_col_map.get(dir_basename) or "").strip()
        matched_col_id = col_id_by_name.get(src_col_name)
        conflict_cids = [cid for cid, names in existing_series_by_col.items() if cid is not None and s_name in names]
        is_conflict = (matched_col_id in conflict_cids) if matched_col_id is not None else False

        raw_series_map[dir_basename] = {
            "series_name": s_name,
            "dir_name": dir_basename,
            "sort_order": s_data.get("sort_order", 0),
            "source_collection_name": src_col_name,
            "is_name_conflict": is_conflict,
            "conflict_collection_ids": conflict_cids,
            "set_count": len(canvas_sets_preview),
            "canvas_sets": canvas_sets_preview,
        }

    parsed_series_list = order_parsed_series(raw_series_map, pack_info)
    if not parsed_series_list:
        shutil.rmtree(target_dir, ignore_errors=True)
        raise ValueError("解压画布包未识别到任何有效的 series.json 系列描述文件")

    return {
        "temp_token": temp_token,
        "spec_version": str(pack_info.get("spec_version", "1.0")),
        "collections": collections_preview,
        "series_list": parsed_series_list,
    }


def _import_canvas_set_instances(
    db: Session,
    root: str,
    dest_dir: Path,
    series_id: int,
    cset_id: int,
    instances_raw: list,
    copied_files: list,
) -> None:
    for inst_raw in instances_raw:
        ratio = inst_raw.get("aspect_ratio", "16:9")
        img_file = inst_raw.get("image_file", "")
        src_img_path = Path(root) / img_file
        if not img_file or not src_img_path.exists():
            continue

        ratio_suffix = ratio.replace(":", "_")
        src_ext = src_img_path.suffix.lower()
        dest_file_name = f"canvas_{cset_id}_{ratio_suffix}{src_ext}"
        dest_path = dest_dir / dest_file_name

        # 直接拷贝原图，保留设计师原始质量
        shutil.copy(src_img_path, dest_path)
        copied_files.append(dest_path)

        final_image_url = f"/static/uploads/canvases/series_{series_id}/{dest_file_name}"
        existing_inst = db.query(CanvasInstance).filter(
            CanvasInstance.canvas_set_id == cset_id,
            CanvasInstance.aspect_ratio == ratio,
        ).first()

        if existing_inst:
            existing_inst.image_url = final_image_url
            existing_inst.width = inst_raw.get("width", 1440)
            existing_inst.height = inst_raw.get("height", 810)
            existing_inst.is_deleted = False
            db.flush()
        else:
            max_inst_id = (
                db.query(CanvasInstance.id)
                .filter(CanvasInstance.id >= 4001)
                .order_by(CanvasInstance.id.desc())
                .first()
            )
            next_inst_id = 4001 if not max_inst_id else max_inst_id[0] + 1
            db.add(CanvasInstance(
                id=next_inst_id,
                canvas_set_id=cset_id,
                aspect_ratio=ratio,
                image_url=final_image_url,
                width=inst_raw.get("width", 1440),
                height=inst_raw.get("height", 810),
                is_active=True,
            ))
            db.flush()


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
    """读取解压缓存中的画布包，校验合集归属并按同合集内冲突策略落库及拷贝原图"""
    safe_token = os.path.basename((temp_token or "").strip())
    target_dir = TEMP_IMPORT_DIR / safe_token
    if not safe_token or not target_dir.exists():
        raise ValueError("导入缓存已过期或不存在，请重新上传画布包")

    copied_files = []
    try:
        with open(target_dir / "pack_info.json", "r", encoding="utf-8") as pf:
            pack_info = json.load(pf)

        pack_series_col_map = {
            item.get("dir_name"): str(item.get("collection_name") or "").strip()
            for item in (pack_info.get("series_list") or [])
            if isinstance(item, dict)
        }
        existing_series_by_col = {}
        series_active_map = {}
        for s in db.query(CanvasSeries).filter(CanvasSeries.is_deleted == False).all():
            existing_series_by_col.setdefault(s.collection_id, {})[s.name] = s.id
            series_active_map[s.id] = bool(s.is_active)

        created_col_cache = {}
        imported_series_count = 0
        imported_sets_count = 0

        for root, _, files in os.walk(target_dir):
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
