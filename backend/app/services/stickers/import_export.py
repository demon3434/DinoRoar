"""
贴纸系列压缩包 ZIP 导出与导入服务。
支持动态体积上限、流式磁盘解压、ZIP 2.0 主题合集以及提取 collection_bundle 综合包内的贴纸子域。
"""

import io
import os
import json
import uuid
import shutil
import logging
from pathlib import Path
from typing import Dict, List, Optional
from PIL import Image
from sqlalchemy.orm import Session

from ...models import AssetCollection, StickerSeries, StickerConfig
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
    safe_extract_pack_zip_file,
    generate_thumbnail_b64,
    order_parsed_series,
    resolve_series_conflict,
)
from ..shop.items import compute_effective_asset_active, sync_asset_shop_item
from .animated_builder import is_animated_image
from .export_writer import (
    estimate_sticker_export_bytes,
    export_sticker_series_zip_to_path as _export_to_path,
    resolve_sticker_file_path,
    write_sticker_series_into_zip,
)
from .storage import STATIC_DIR, STICKERS_UPLOAD_DIR, TEMP_IMPORT_DIR, get_series_upload_dir

logger = logging.getLogger("DinoRoar")
MAX_PREVIEW_ANIMATED_BUDGET_BYTES = 12 * 1024 * 1024  # 单次预览动图直出总预算 12MB，超出自动降级为静态缩略图


def clean_stale_temp_imports(max_age_seconds: int = 1800):
    """清理临时导入目录中超过 30 分钟未处理的陈旧临时文件夹"""
    _clean_stale_temp(TEMP_IMPORT_DIR, max_age_seconds=max_age_seconds)


def cancel_import_temp(temp_token: str):
    """取消贴纸包导入并立即清理对应的临时解压目录"""
    _cancel_temp(TEMP_IMPORT_DIR, temp_token)


def generate_sticker_thumbnail_b64(
    img_path: Path,
    max_dim: int = 160,
    allow_animated_passthrough: bool = True,
) -> str:
    """为前端贴纸网格生成轻量级缩略图 Base64，大幅降低内存占用"""
    return generate_thumbnail_b64(
        img_path,
        max_dim=max_dim,
        preserve_jpeg=False,
        allow_animated_passthrough=allow_animated_passthrough,
    )


def _resolve_sticker_file_path(series_id: int, image_url: str, img_name: str) -> Optional[Path]:
    return resolve_sticker_file_path(series_id, image_url, img_name, STICKERS_UPLOAD_DIR)


def export_sticker_series_zip_to_path(
    db: Session,
    series_ids: list,
    out_zip_path: Path,
    check_limit: bool = True,
) -> dict:
    """流式落盘导出贴纸系列 ZIP 包（兼容测试 monkeypatch STICKERS_UPLOAD_DIR）。"""
    return _export_to_path(
        db=db,
        series_ids=series_ids,
        out_zip_path=out_zip_path,
        stickers_upload_dir=STICKERS_UPLOAD_DIR,
        check_limit=check_limit,
    )


def export_sticker_series_zip(db: Session, series_ids: list) -> io.BytesIO:
    """向后兼容内存流导出入口：内部经临时磁盘打包后返回 BytesIO。"""
    TEMP_IMPORT_DIR.mkdir(parents=True, exist_ok=True)
    tmp_zip = TEMP_IMPORT_DIR / f".compat_export_{uuid.uuid4().hex}.zip"
    try:
        export_sticker_series_zip_to_path(db, series_ids, tmp_zip, check_limit=True)
        return io.BytesIO(tmp_zip.read_bytes())
    finally:
        tmp_zip.unlink(missing_ok=True)


def parse_sticker_series_from_dir(
    db: Session,
    scan_dir: Path,
    pack_info: dict,
    series_list_key: str = "series_list",
) -> List[dict]:
    """扫描解压目录中的贴纸 series.json 并组装预览数据。"""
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
    for s in db.query(StickerSeries).filter(StickerSeries.is_deleted == False).all():
        existing_series_by_col.setdefault(s.collection_id, set()).add(s.name)

    raw_series_map: Dict[str, dict] = {}
    animated_budget_used = 0
    for root, _, files in os.walk(scan_dir):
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
            img_b64 = ""
            if img_file and img_path.exists():
                allow_anim = animated_budget_used < MAX_PREVIEW_ANIMATED_BUDGET_BYTES
                img_b64 = generate_sticker_thumbnail_b64(
                    img_path,
                    max_dim=160,
                    allow_animated_passthrough=allow_anim,
                )
                if allow_anim and img_b64.startswith(("data:image/webp;base64,", "data:image/gif;base64,")):
                    try:
                        animated_budget_used += img_path.stat().st_size
                    except Exception:
                        pass
            stickers_preview.append({
                "name": st.get("name", ""),
                "image_b64": img_b64,
                "exchange_price": st.get("exchange_price", 20),
                "sort_order": st.get("sort_order", 0),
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
            "sticker_count": len(stickers_preview),
            "stickers": stickers_preview,
        }

    return order_parsed_series(raw_series_map, pack_info, series_list_key=series_list_key)


def preview_import_zip_from_file(zip_path: Path, db: Session) -> dict:
    """从临时磁盘 ZIP 文件安全解压预检（支持标准贴纸包与 collection_bundle 综合包）。"""
    max_bytes = get_import_limit_bytes(db, "sticker")
    temp_token, target_dir, pack_info = safe_extract_pack_zip_file(
        zip_path=zip_path,
        temp_dir=TEMP_IMPORT_DIR,
        max_size_bytes=max_bytes,
        label="贴纸包",
        expected_types=("stickers", "collection_bundle"),
    )

    pack_type = normalize_pack_type(pack_info)
    if pack_type == "collection_bundle":
        scan_dir = target_dir / "stickers"
        series_key = "sticker_series_list"
    else:
        scan_dir = target_dir
        series_key = "series_list"

    collections_preview = parse_preview_collections(db, target_dir, pack_info)
    parsed_series_list = parse_sticker_series_from_dir(
        db=db,
        scan_dir=scan_dir,
        pack_info=pack_info,
        series_list_key=series_key,
    )
    if not parsed_series_list:
        shutil.rmtree(target_dir, ignore_errors=True)
        if pack_type == "collection_bundle":
            raise ValueError("该主题综合包中未包含可导入的贴纸系列")
        raise ValueError("解压贴纸包未识别到任何有效的 series.json 系列描述文件")

    return {
        "temp_token": temp_token,
        "pack_type": pack_type,
        "spec_version": str(pack_info.get("spec_version", "1.0")),
        "collections": collections_preview,
        "series_list": parsed_series_list,
    }


def preview_import_zip(zip_bytes: bytes, db: Session) -> dict:
    """向后兼容内存字节预检入口：读取动态上限并落盘后调用文件预检。"""
    max_bytes = get_import_limit_bytes(db, "sticker")
    TEMP_IMPORT_DIR.mkdir(parents=True, exist_ok=True)
    if len(zip_bytes) > max_bytes:
        max_mb = max_bytes // (1024 * 1024)
        raise ValueError(f"上传的贴纸包不能超过 {max_mb} MB")
    tmp_zip = TEMP_IMPORT_DIR / f".compat_{uuid.uuid4().hex}.zip"
    try:
        tmp_zip.write_bytes(zip_bytes)
        return preview_import_zip_from_file(tmp_zip, db)
    finally:
        tmp_zip.unlink(missing_ok=True)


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


def import_sticker_series_in_tx(
    db: Session,
    target_dir: Path,
    scan_dir: Path,
    pack_info: dict,
    selected_series_names: list,
    conflict_resolution: str,
    target_collection_id: Optional[int],
    new_collection_name: Optional[str],
    new_collection_description: Optional[str],
    use_pack_collections: bool,
    created_col_cache: Dict[str, AssetCollection],
    copied_files: list,
    series_list_key: str = "series_list",
) -> int:
    """在调用方事务内执行贴纸系列与贴纸条目落库（不提前 commit 或清理目录）。"""
    if not scan_dir.exists() or not selected_series_names:
        return 0

    pack_series_col_map = {
        item.get("dir_name"): str(item.get("collection_name") or "").strip()
        for item in (pack_info.get(series_list_key) or [])
        if isinstance(item, dict)
    }
    existing_series_by_col: Dict[Optional[int], Dict[str, int]] = {}
    series_active_map: Dict[int, bool] = {}
    for s in db.query(StickerSeries).filter(StickerSeries.is_deleted == False).all():
        existing_series_by_col.setdefault(s.collection_id, {})[s.name] = s.id
        series_active_map[s.id] = bool(s.is_active)

    imported_count = 0
    for root, _, files in os.walk(scan_dir):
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
                if is_animated_image(src_img_path) or src_img_path.suffix.lower() == ".webp":
                    shutil.copy2(src_img_path, dest_path)
                else:
                    try:
                        with Image.open(src_img_path) as img:
                            img.save(dest_path, format=img.format, optimize=True)
                    except Exception:
                        shutil.copy2(src_img_path, dest_path)
                copied_files.append(dest_path)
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

    return imported_count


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
    """读取解压缓存中的贴纸包或综合包贴纸子域，校验合集归属并单事务落库。"""
    logger.info(
        f"confirm_import_stickers triggered: temp_token={temp_token}, "
        f"selected_series_names={selected_series_names}, conflict_resolution={conflict_resolution}"
    )
    safe_token = os.path.basename((temp_token or "").strip())
    target_dir = TEMP_IMPORT_DIR / safe_token
    if not safe_token or not target_dir.exists():
        logger.error(f"confirm_import_stickers failed: target_dir={target_dir} not exists")
        raise ValueError("导入缓存已过期或不存在，请重新上传贴纸包")

    copied_files: List[Path] = []
    try:
        with open(target_dir / "pack_info.json", "r", encoding="utf-8") as pf:
            pack_info = json.load(pf)

        pack_type = normalize_pack_type(pack_info)
        scan_dir = target_dir / "stickers" if pack_type == "collection_bundle" else target_dir
        series_key = "sticker_series_list" if pack_type == "collection_bundle" else "series_list"
        created_col_cache: Dict[str, AssetCollection] = {}

        imported_count = import_sticker_series_in_tx(
            db=db,
            target_dir=target_dir,
            scan_dir=scan_dir,
            pack_info=pack_info,
            selected_series_names=selected_series_names,
            conflict_resolution=conflict_resolution,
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
            "imported_count": imported_count,
            "imported_series_count": imported_count,
            "message": f"已成功导入 {imported_count} 个贴纸系列",
        }
    except Exception as exc:
        db.rollback()
        for f in copied_files:
            try:
                if f.exists():
                    f.unlink()
            except Exception:
                pass
        raise ValueError(str(exc))
