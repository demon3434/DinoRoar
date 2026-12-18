"""
贴纸系列压缩包 ZIP 导出与导入服务。
"""

import io
import os
import json
import uuid
import shutil
import logging
import zipfile
from pathlib import Path
from PIL import Image
from sqlalchemy import func
from sqlalchemy.orm import Session

from typing import Optional
from ...models import AssetCollection, StickerSeries, StickerConfig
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
from .animated_builder import is_animated_image
from .storage import STATIC_DIR, STICKERS_UPLOAD_DIR, TEMP_IMPORT_DIR, get_series_upload_dir

logger = logging.getLogger("DinoRoar")


def clean_stale_temp_imports(max_age_seconds: int = 1800):
    """清理临时导入目录中超过 30 分钟未处理的陈旧临时文件夹"""
    _clean_stale_temp(TEMP_IMPORT_DIR, max_age_seconds=max_age_seconds)


def cancel_import_temp(temp_token: str):
    """取消贴纸包导入并立即清理对应的临时解压目录"""
    _cancel_temp(TEMP_IMPORT_DIR, temp_token)


def generate_sticker_thumbnail_b64(img_path: Path, max_dim: int = 160) -> str:
    """为前端贴纸网格生成轻量级缩略图 Base64，大幅降低内存占用"""
    return generate_thumbnail_b64(img_path, max_dim=max_dim, preserve_jpeg=False)


def _resolve_sticker_file_path(series_id: int, image_url: str, img_name: str) -> Path | None:
    if image_url and image_url.startswith("/static/"):
        rel_path = image_url.replace("/static/", "", 1)
        target_p = STATIC_DIR / rel_path
        if target_p.exists():
            return target_p
    p1 = STICKERS_UPLOAD_DIR / f"series_{series_id}" / img_name
    if p1.exists():
        return p1
    p2 = STICKERS_UPLOAD_DIR / img_name
    if p2.exists():
        return p2
    return None


def export_sticker_series_zip(db: Session, series_ids: list) -> io.BytesIO:
    """打包导出指定的贴纸系列为符合统一规范标准的 Zip 内存文件流"""
    series_list = (
        db.query(StickerSeries)
        .filter(StickerSeries.id.in_(series_ids), StickerSeries.is_deleted == False)
        .order_by(StickerSeries.sort_order.asc(), StickerSeries.id.asc())
        .all()
    )
    if not series_list:
        raise ValueError("未查找到指定的贴纸系列")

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

            stickers = (
                db.query(StickerConfig)
                .filter(StickerConfig.series_id == s.id, StickerConfig.is_deleted == False)
                .order_by(StickerConfig.sort_order.asc(), StickerConfig.id.asc())
                .all()
            )

            stickers_data = []
            for st in stickers:
                img_name = os.path.basename(st.image_url) if st.image_url else ""
                real_img_path = _resolve_sticker_file_path(s.id, st.image_url or "", img_name)
                if img_name and real_img_path and real_img_path.exists():
                    zf.write(real_img_path, f"{dir_name}/{img_name}")

                stickers_data.append({
                    "name": st.name,
                    "image_file": img_name,
                    "sort_order": st.sort_order,
                    "exchange_price": st.exchange_price,
                    "description": st.description,
                })

            series_json_data = {
                "series_name": s.name,
                "collection_name": col_name,
                "sort_order": s.sort_order,
                "description": "",
                "stickers": stickers_data,
            }
            zf.writestr(
                f"{dir_name}/series.json",
                json.dumps(series_json_data, ensure_ascii=False, indent=2),
            )

        pack_info = build_pack_info(series_info_list, collections=collections_meta, spec_version="2.0")
        zf.writestr("pack_info.json", json.dumps(pack_info, ensure_ascii=False, indent=2))

    memory_file.seek(0)
    return memory_file


def preview_import_zip(zip_bytes: bytes, db: Session) -> dict:
    """解压并安全校验上传的贴纸包，解析元数据并准备前端预览数据（支持 2.0 合集与 1.0 兼容）"""
    temp_token, target_dir, pack_info = safe_extract_pack_zip(
        zip_bytes=zip_bytes,
        temp_dir=TEMP_IMPORT_DIR,
        max_size_bytes=100 * 1024 * 1024,
        label="贴纸包",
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
    for s in db.query(StickerSeries).filter(StickerSeries.is_deleted == False).all():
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
        stickers_preview = []
        for st in s_data.get("stickers", []):
            img_file = st.get("image_file", "")
            img_path = Path(root) / img_file
            img_b64 = generate_sticker_thumbnail_b64(img_path, max_dim=160) if (img_file and img_path.exists()) else ""
            stickers_preview.append({
                "name": st.get("name", ""),
                "image_b64": img_b64,
                "exchange_price": st.get("exchange_price", 20),
                "sort_order": st.get("sort_order", 0),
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
            "sticker_count": len(stickers_preview),
            "stickers": stickers_preview,
        }

    parsed_series_list = order_parsed_series(raw_series_map, pack_info)
    if not parsed_series_list:
        shutil.rmtree(target_dir, ignore_errors=True)
        raise ValueError("解压贴纸包未识别到任何有效的 series.json 系列描述文件")

    return {
        "temp_token": temp_token,
        "spec_version": str(pack_info.get("spec_version", "1.0")),
        "collections": collections_preview,
        "series_list": parsed_series_list,
    }


def _remove_replaced_sticker_image(sticker: StickerConfig) -> None:
    if not sticker.image_url:
        return
    filename = os.path.basename(sticker.image_url)
    old_img_path = get_series_upload_dir(sticker.series_id) / filename
    if not old_img_path.exists():
        old_img_path = STICKERS_UPLOAD_DIR / filename
    if old_img_path.exists():
        try:
            os.remove(old_img_path)
            logger.info(f"confirm_import_stickers: old physical image deleted: {old_img_path}")
        except Exception as ex:
            logger.error(f"confirm_import_stickers: failed to delete old physical image {old_img_path}: {ex}")


def confirm_import_stickers(
    temp_token: str,
    selected_series_names: list,
    conflict_resolution: str,
    db: Session,
    target_collection_id: Optional[int] = None,
    new_collection_name: Optional[str] = None,
    new_collection_description: Optional[str] = None,
    use_pack_collections: bool = True,
) -> dict:
    """读取解压缓存中的贴纸包，校验合集归属并按同合集内冲突策略将贴纸系列及图片落库"""
    logger.info(
        f"confirm_import_stickers triggered: temp_token={temp_token}, "
        f"selected_series_names={selected_series_names}, conflict_resolution={conflict_resolution}"
    )
    safe_token = os.path.basename((temp_token or "").strip())
    target_dir = TEMP_IMPORT_DIR / safe_token
    if not safe_token or not target_dir.exists():
        logger.error(f"confirm_import_stickers failed: target_dir={target_dir} not exists")
        raise ValueError("导入缓存已过期或不存在，请重新上传贴纸包")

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
        for s in db.query(StickerSeries).filter(StickerSeries.is_deleted == False).all():
            existing_series_by_col.setdefault(s.collection_id, {})[s.name] = s.id
            series_active_map[s.id] = bool(s.is_active)

        created_col_cache = {}
        imported_count = 0

        for root, _, files in os.walk(target_dir):
            if "series.json" not in files:
                continue
            try:
                with open(Path(root) / "series.json", "r", encoding="utf-8") as sf:
                    s_data = json.load(sf)
            except Exception as e:
                logger.error(f"confirm_import_stickers: failed to parse series.json: {e}")
                continue

            raw_name = s_data.get("series_name", "未命名系列")
            if raw_name not in selected_series_names:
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
                next_sort = get_next_collection_series_sort_order(db, StickerSeries, target_col.id)
                new_series = StickerSeries(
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
            for st in s_data.get("stickers", []):
                st_name = st.get("name", "贴纸")[:6]
                existing_sticker = db.query(StickerConfig).filter(
                    StickerConfig.series_id == series_id,
                    StickerConfig.name == st_name,
                    StickerConfig.is_deleted == False,
                ).first()

                img_file = st.get("image_file", "")
                src_img_path = Path(root) / img_file
                final_image_url = ""
                if img_file and src_img_path.exists():
                    dest_file_name = f"{uuid.uuid4().hex}{src_img_path.suffix or '.png'}"
                    dest_path = dest_dir / dest_file_name
                    if is_animated_image(src_img_path):
                        shutil.copy2(src_img_path, dest_path)
                    else:
                        try:
                            with Image.open(src_img_path) as img:
                                img.save(dest_path, format=img.format, optimize=True)
                        except Exception:
                            shutil.copy(src_img_path, dest_path)
                    final_image_url = f"/static/uploads/stickers/series_{series_id}/{dest_file_name}"

                if existing_sticker:
                    if final_image_url:
                        _remove_replaced_sticker_image(existing_sticker)
                        existing_sticker.image_url = final_image_url
                    if st.get("description") is not None:
                        existing_sticker.description = st.get("description")
                    if st.get("exchange_price") is not None:
                        existing_sticker.exchange_price = st.get("exchange_price", 20)
                    db.flush()
                    target_sticker_id = existing_sticker.id
                    target_is_active = bool(existing_sticker.is_active)
                else:
                    sticker_cfg = StickerConfig(
                        series_id=series_id,
                        name=st_name,
                        image_url=final_image_url,
                        description=st.get("description"),
                        sort_order=st.get("sort_order", 0),
                        exchange_price=st.get("exchange_price", 20),
                        is_active=True,
                    )
                    db.add(sticker_cfg)
                    db.flush()
                    target_sticker_id = sticker_cfg.id
                    target_is_active = True

                sync_asset_shop_item(
                    db=db,
                    item_type="STICKER",
                    target_id=target_sticker_id,
                    original_price=st.get("exchange_price", 20),
                    sort_order=st.get("sort_order", 0),
                    is_active=compute_effective_asset_active(
                        series_active=series_is_active,
                        series_deleted=False,
                        asset_active=target_is_active,
                        asset_deleted=False,
                        collection_active=bool(target_col.is_active),
                        collection_deleted=bool(target_col.is_deleted),
                    ),
                )

            imported_count += 1

        db.commit()
        if target_dir.exists():
            shutil.rmtree(target_dir, ignore_errors=True)
        return {
            "imported_count": imported_count,
            "imported_series_count": imported_count,
            "message": f"已成功导入 {imported_count} 个贴纸系列",
        }
    except Exception as exc:
        db.rollback()
        raise ValueError(str(exc))
