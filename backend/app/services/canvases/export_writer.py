"""
背景画布系列 ZIP 导出估算与写入辅助模块。
支持单品类 2.0 画布包与主题综合包（subdir_prefix="canvases/"）共用写入逻辑，
图片文件采用 ZIP_STORED 免重复压缩以降低玩客云等低功耗设备 CPU 耗时。
"""

import datetime
import os
import zipfile
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Set, Tuple
from sqlalchemy.orm import Session

from ...models import AssetCollection, CanvasInstance, CanvasSeries, CanvasSet
from ..asset_io_config import assert_export_within_limit
from ..collections.pack_io import collect_export_collections
from ..collections.storage import resolve_collection_cover_path
from ..pack_io_utils import (
    build_pack_info,
    make_series_dir_name,
    write_file_smart_to_zip,
    write_json_to_zip,
)

STATIC_DIR = Path(os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "static")))


def resolve_canvas_file_path(
    series_id: int,
    image_url: str,
    img_name: str,
    canvases_upload_dir: Path,
) -> Optional[Path]:
    """解析画布实例图片在磁盘上的真实物理路径。"""
    if image_url and image_url.startswith("/static/") and not image_url.startswith("/static/uploads/"):
        rel_path = image_url.replace("/static/", "", 1)
        target_p = STATIC_DIR / rel_path
        if target_p.exists():
            return target_p
    p = canvases_upload_dir / f"series_{series_id}" / img_name
    return p if p.exists() else None


def estimate_canvas_export_bytes(
    db: Session,
    series_ids: Sequence[int],
    canvases_upload_dir: Path,
    include_covers: bool = True,
) -> dict:
    """精确累加所选画布系列待打包物理文件字节数（含可选合集封面）。"""
    if not series_ids:
        return {
            "series_count": 0,
            "set_count": 0,
            "file_count": 0,
            "estimated_bytes": 0,
            "cover_paths": set(),
        }

    series_list = (
        db.query(CanvasSeries)
        .filter(CanvasSeries.id.in_(list(series_ids)), CanvasSeries.is_deleted == False)
        .order_by(CanvasSeries.sort_order.asc(), CanvasSeries.id.asc())
        .all()
    )
    if not series_list:
        return {
            "series_count": 0,
            "set_count": 0,
            "file_count": 0,
            "estimated_bytes": 0,
            "cover_paths": set(),
        }

    total_bytes = 0
    file_count = 0
    set_count = 0
    cover_paths: Set[str] = set()
    s_ids = [s.id for s in series_list]

    sets = (
        db.query(CanvasSet)
        .filter(CanvasSet.series_id.in_(s_ids), CanvasSet.is_deleted == False)
        .all()
    )
    set_count = len(sets)
    set_to_series = {cs.id: cs.series_id for cs in sets}
    if sets:
        instances = (
            db.query(CanvasInstance)
            .filter(
                CanvasInstance.canvas_set_id.in_(list(set_to_series.keys())),
                CanvasInstance.is_deleted == False,
            )
            .all()
        )
        for inst in instances:
            url_clean = inst.image_url.split("?")[0] if inst.image_url else ""
            img_name = os.path.basename(url_clean) if url_clean else ""
            real_path = resolve_canvas_file_path(
                set_to_series[inst.canvas_set_id], url_clean, img_name, canvases_upload_dir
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
        "set_count": set_count,
        "file_count": file_count,
        "estimated_bytes": total_bytes,
        "cover_paths": cover_paths,
    }


def write_canvas_series_into_zip(
    db: Session,
    zf: zipfile.ZipFile,
    series_list: list,
    col_name_by_id: Dict[int, str],
    canvases_upload_dir: Path,
    subdir_prefix: str = "",
) -> List[dict]:
    """将指定画布系列及其图片与 series.json 写入已打开的 ZIP（支持子目录前缀）。"""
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

        sets = (
            db.query(CanvasSet)
            .filter(CanvasSet.series_id == s.id, CanvasSet.is_deleted == False)
            .order_by(CanvasSet.sort_order.asc(), CanvasSet.id.asc())
            .all()
        )
        sets_data = []
        for cset in sets:
            instances = (
                db.query(CanvasInstance)
                .filter(CanvasInstance.canvas_set_id == cset.id, CanvasInstance.is_deleted == False)
                .all()
            )
            instances_data = []
            for inst in instances:
                url_clean = inst.image_url.split("?")[0] if inst.image_url else ""
                img_name = os.path.basename(url_clean) if url_clean else ""
                real_img_path = resolve_canvas_file_path(s.id, url_clean, img_name, canvases_upload_dir)
                if img_name and real_img_path and real_img_path.exists():
                    write_file_smart_to_zip(zf, real_img_path, f"{zip_dir}/{img_name}")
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
        write_json_to_zip(zf, f"{zip_dir}/series.json", series_json_data)

    return series_info_list


def export_canvas_series_zip_to_path(
    db: Session,
    series_ids: list,
    out_zip_path: Path,
    canvases_upload_dir: Path,
    check_limit: bool = True,
) -> dict:
    """将指定画布系列流式打包落盘为标准 2.0 ZIP 画布包。"""
    series_list = (
        db.query(CanvasSeries)
        .filter(CanvasSeries.id.in_(series_ids), CanvasSeries.is_deleted == False)
        .order_by(CanvasSeries.sort_order.asc(), CanvasSeries.id.asc())
        .all()
    )
    if not series_list:
        raise ValueError("未查找到指定的画布系列")

    est = estimate_canvas_export_bytes(
        db, [s.id for s in series_list], canvases_upload_dir, include_covers=True
    )
    if check_limit:
        assert_export_within_limit(db, "canvas", est["estimated_bytes"], label="画布包")

    out_zip_path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out_zip_path, "w", allowZip64=True) as zf:
        col_name_by_id, collections_meta = collect_export_collections(db, zf, series_list)
        series_info_list = write_canvas_series_into_zip(
            db, zf, series_list, col_name_by_id, canvases_upload_dir, subdir_prefix=""
        )
        pack_info = build_pack_info(
            series_info_list,
            pack_type="canvases",
            collections=collections_meta,
            spec_version="2.0",
        )
        write_json_to_zip(zf, "pack_info.json", pack_info)

    time_str = datetime.datetime.now().strftime("%Y%m%d%H%M%S")
    return {
        "filename": f"dinoroar_canvases_export_{time_str}.zip",
        "pack_mode": "canvases",
        "estimated_bytes": int(est["estimated_bytes"]),
        "size_bytes": out_zip_path.stat().st_size,
    }

