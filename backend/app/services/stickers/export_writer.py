"""
贴纸系列 ZIP 导出估算与写入辅助模块。
支持单品类 2.0 贴纸包与主题综合包（subdir_prefix="stickers/"）共用写入逻辑，
贴纸图片采用 ZIP_STORED 免重复压缩以保留原文件并加速打包。
"""

import datetime
import os
import zipfile
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Set
from sqlalchemy.orm import Session

from ...models import AssetCollection, StickerConfig, StickerSeries
from ..asset_io_config import assert_export_within_limit
from ..collections.pack_io import collect_export_collections
from ..collections.storage import resolve_collection_cover_path
from ..pack_io_utils import (
    build_pack_info,
    make_series_dir_name,
    write_file_smart_to_zip,
    write_json_to_zip,
)
from .storage import STATIC_DIR


def resolve_sticker_file_path(
    series_id: int,
    image_url: str,
    img_name: str,
    stickers_upload_dir: Path,
) -> Optional[Path]:
    """解析贴纸图片在磁盘上的真实物理路径。"""
    if image_url and image_url.startswith("/static/"):
        rel_path = image_url.replace("/static/", "", 1)
        if rel_path.startswith("uploads/stickers/"):
            sub_rel = rel_path.replace("uploads/stickers/", "", 1)
            p_override = stickers_upload_dir / sub_rel
            if p_override.exists():
                return p_override
        target_p = STATIC_DIR / rel_path
        if target_p.exists():
            return target_p
    p1 = stickers_upload_dir / f"series_{series_id}" / img_name
    if p1.exists():
        return p1
    p2 = stickers_upload_dir / img_name
    if p2.exists():
        return p2
    return None


def estimate_sticker_export_bytes(
    db: Session,
    series_ids: Sequence[int],
    stickers_upload_dir: Path,
    include_covers: bool = True,
) -> dict:
    """精确累加所选贴纸系列待打包物理文件字节数（含可选合集封面）。"""
    if not series_ids:
        return {
            "series_count": 0,
            "sticker_count": 0,
            "file_count": 0,
            "estimated_bytes": 0,
            "cover_paths": set(),
        }

    series_list = (
        db.query(StickerSeries)
        .filter(StickerSeries.id.in_(list(series_ids)), StickerSeries.is_deleted == False)
        .order_by(StickerSeries.sort_order.asc(), StickerSeries.id.asc())
        .all()
    )
    if not series_list:
        return {
            "series_count": 0,
            "sticker_count": 0,
            "file_count": 0,
            "estimated_bytes": 0,
            "cover_paths": set(),
        }

    total_bytes = 0
    file_count = 0
    cover_paths: Set[str] = set()
    s_ids = [s.id for s in series_list]

    stickers = (
        db.query(StickerConfig)
        .filter(StickerConfig.series_id.in_(s_ids), StickerConfig.is_deleted == False)
        .all()
    )
    for st in stickers:
        img_name = os.path.basename(st.image_url) if st.image_url else ""
        real_path = resolve_sticker_file_path(
            st.series_id, st.image_url or "", img_name, stickers_upload_dir
        )
        if real_path and real_path.is_file():
            total_bytes += real_path.stat().st_size
            file_count += 1

    if include_covers:
        col_ids = sorted({s.collection_id for s in series_list if s.collection_id is not None})
        if col_ids:
            cols = (
                db.query(AssetCollection)
                .filter(AssetCollection.id.in_(col_ids), AssetCollection.is_deleted == False)
                .all()
            )
            for col in cols:
                cp = resolve_collection_cover_path(col.cover_image_url)
                if cp and cp.is_file():
                    resolved = os.path.realpath(cp)
                    if resolved not in cover_paths:
                        cover_paths.add(resolved)
                        total_bytes += cp.stat().st_size
                        file_count += 1

    return {
        "series_count": len(series_list),
        "sticker_count": len(stickers),
        "file_count": file_count,
        "estimated_bytes": total_bytes,
        "cover_paths": cover_paths,
    }


def write_sticker_series_into_zip(
    db: Session,
    zf: zipfile.ZipFile,
    series_list: list,
    col_name_by_id: Dict[int, str],
    stickers_upload_dir: Path,
    subdir_prefix: str = "",
) -> List[dict]:
    """将指定贴纸系列及其图片与 series.json 写入已打开的 ZIP（支持子目录前缀）。"""
    prefix = subdir_prefix.strip("/")
    prefix_path = f"{prefix}/" if prefix else ""
    series_info_list: List[dict] = []

    for s in series_list:
        dir_name = make_series_dir_name(s.id, s.name)
        zip_dir = f"{prefix_path}{dir_name}"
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
            real_img_path = resolve_sticker_file_path(
                s.id, st.image_url or "", img_name, stickers_upload_dir
            )
            if img_name and real_img_path and real_img_path.exists():
                write_file_smart_to_zip(zf, real_img_path, f"{zip_dir}/{img_name}")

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
        write_json_to_zip(zf, f"{zip_dir}/series.json", series_json_data)

    return series_info_list


def export_sticker_series_zip_to_path(
    db: Session,
    series_ids: list,
    out_zip_path: Path,
    stickers_upload_dir: Path,
    check_limit: bool = True,
) -> dict:
    """将指定贴纸系列流式打包落盘为标准 2.0 ZIP 贴纸包。"""
    series_list = (
        db.query(StickerSeries)
        .filter(StickerSeries.id.in_(series_ids), StickerSeries.is_deleted == False)
        .order_by(StickerSeries.sort_order.asc(), StickerSeries.id.asc())
        .all()
    )
    if not series_list:
        raise ValueError("未查找到指定的贴纸系列")

    est = estimate_sticker_export_bytes(
        db, [s.id for s in series_list], stickers_upload_dir, include_covers=True
    )
    if check_limit:
        assert_export_within_limit(db, "sticker", est["estimated_bytes"], label="贴纸包")

    out_zip_path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out_zip_path, "w", allowZip64=True) as zf:
        col_name_by_id, collections_meta = collect_export_collections(db, zf, series_list)
        series_info_list = write_sticker_series_into_zip(
            db, zf, series_list, col_name_by_id, stickers_upload_dir, subdir_prefix=""
        )
        pack_info = build_pack_info(
            series_info_list, collections=collections_meta, spec_version="2.0"
        )
        write_json_to_zip(zf, "pack_info.json", pack_info)

    time_str = datetime.datetime.now().strftime("%Y%m%d%H%M%S")
    return {
        "filename": f"dinoroar_stickers_export_{time_str}.zip",
        "pack_mode": "stickers",
        "estimated_bytes": int(est["estimated_bytes"]),
        "size_bytes": out_zip_path.stat().st_size,
    }

