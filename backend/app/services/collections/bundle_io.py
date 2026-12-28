"""
主题合集综合包（collection_bundle）ZIP 导出估算、智能打包、双向兼容预检与单事务落库服务。
- 仅勾选贴纸 -> 产出标准 2.0 贴纸包；
- 仅勾选画布 -> 产出标准 2.0 画布包；
- 同时勾选贴纸与画布 -> 产出 spec_version="2.0", type="collection_bundle" 主题综合包（封面仅存 1 份）；
- 严禁导出当前勾选品类下 0 系列的主题合集；
- 综合包导入兼容单品类贴纸包/画布包，且确认落库在同一事务内共享 created_col_cache。
"""

import datetime
import json
import os
import shutil
import zipfile
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple
from sqlalchemy.orm import Session

from ...config import settings
from ...models import AssetCollection, CanvasSeries, StickerSeries
from ..asset_io_config import (
    assert_export_within_limit,
    get_export_limit_bytes,
    get_export_limit_mb,
    get_import_limit_bytes,
)
from ..canvases import import_export as canvases_ie
from ..canvases.export_writer import (
    estimate_canvas_export_bytes,
    write_canvas_series_into_zip,
)
from ..pack_io_utils import (
    cancel_import_temp as _cancel_temp,
    clean_stale_temp_imports as _clean_stale_temp,
    normalize_pack_type,
    safe_extract_pack_zip_file,
    write_json_to_zip,
)
from ..stickers import import_export as stickers_ie
from ..stickers.export_writer import (
    estimate_sticker_export_bytes,
    write_sticker_series_into_zip,
)
from .pack_io import collect_export_collections, parse_preview_collections
from .storage import resolve_collection_cover_path


def get_bundle_temp_dir() -> Path:
    """动态获取主题合集综合包临时目录（兼容测试 monkeypatch settings.upload_dir）。"""
    d = Path(settings.upload_dir) / "temp" / "collections"
    d.mkdir(parents=True, exist_ok=True)
    return d


def cancel_bundle_import_temp(temp_token: str) -> None:
    """按安全 token 立即清理综合包临时解压目录。"""
    _cancel_temp(get_bundle_temp_dir(), temp_token)


def clean_stale_bundle_temp(max_age_seconds: int = 1800) -> dict:
    """清理过期的综合包临时目录与上传碎片。"""
    return _clean_stale_temp(get_bundle_temp_dir(), max_age_seconds=max_age_seconds)


def _resolve_pack_mode(include_stickers: bool, include_canvases: bool) -> Tuple[str, str, str]:
    if not include_stickers and not include_canvases:
        raise ValueError("请至少勾选「贴纸」或「画布」其中一个品类")
    if include_stickers and include_canvases:
        return "collection_bundle", "collection", "主题合集包"
    if include_stickers:
        return "stickers", "sticker", "贴纸包"
    return "canvases", "canvas", "画布包"


def _load_and_validate_collections_and_series(
    db: Session,
    collection_ids: Sequence[int],
    include_stickers: bool,
    include_canvases: bool,
) -> Tuple[List[AssetCollection], List[StickerSeries], List[CanvasSeries]]:
    unique_ids = []
    seen = set()
    for cid in collection_ids:
        int_cid = int(cid)
        if int_cid not in seen:
            seen.add(int_cid)
            unique_ids.append(int_cid)
    if not unique_ids:
        raise ValueError("请至少选择一个需要导出的主题合集")

    cols = (
        db.query(AssetCollection)
        .filter(AssetCollection.id.in_(unique_ids), AssetCollection.is_deleted == False)
        .order_by(AssetCollection.sort_order.asc(), AssetCollection.id.asc())
        .all()
    )
    found_ids = {c.id for c in cols}
    missing = [cid for cid in unique_ids if cid not in found_ids]
    if missing:
        raise ValueError(f"主题合集不存在或已删除: {missing}")

    sticker_series: List[StickerSeries] = []
    canvas_series: List[CanvasSeries] = []
    sticker_by_col: Dict[int, int] = {}
    canvas_by_col: Dict[int, int] = {}

    if include_stickers:
        sticker_series = (
            db.query(StickerSeries)
            .filter(StickerSeries.collection_id.in_(unique_ids), StickerSeries.is_deleted == False)
            .order_by(StickerSeries.collection_id.asc(), StickerSeries.sort_order.asc(), StickerSeries.id.asc())
            .all()
        )
        for s in sticker_series:
            sticker_by_col[s.collection_id] = sticker_by_col.get(s.collection_id, 0) + 1

    if include_canvases:
        canvas_series = (
            db.query(CanvasSeries)
            .filter(CanvasSeries.collection_id.in_(unique_ids), CanvasSeries.is_deleted == False)
            .order_by(CanvasSeries.collection_id.asc(), CanvasSeries.sort_order.asc(), CanvasSeries.id.asc())
            .all()
        )
        for s in canvas_series:
            canvas_by_col[s.collection_id] = canvas_by_col.get(s.collection_id, 0) + 1

    for col in cols:
        cnt = (sticker_by_col.get(col.id, 0) if include_stickers else 0) + (
            canvas_by_col.get(col.id, 0) if include_canvases else 0
        )
        if cnt <= 0:
            raise ValueError(f"主题合集「{col.name}」在当前所选品类下暂无系列，不允许导出 0 系列合集")

    return cols, sticker_series, canvas_series


def estimate_collection_bundle_export(
    db: Session,
    collection_ids: Sequence[int],
    include_stickers: bool = True,
    include_canvases: bool = True,
) -> dict:
    """精确估算所选主题合集在勾选品类下的导出文件体积与上限比较结果。"""
    pack_mode, limit_kind, _ = _resolve_pack_mode(include_stickers, include_canvases)
    cols, sticker_series, canvas_series = _load_and_validate_collections_and_series(
        db, collection_ids, include_stickers, include_canvases
    )

    sticker_est = estimate_sticker_export_bytes(
        db,
        [s.id for s in sticker_series],
        stickers_ie.STICKERS_UPLOAD_DIR,
        include_covers=False,
    )
    canvas_est = estimate_canvas_export_bytes(
        db,
        [s.id for s in canvas_series],
        canvases_ie.CANVASES_UPLOAD_DIR,
        include_covers=False,
    )

    # 共享合集封面仅计入 1 份
    cover_bytes = 0
    cover_count = 0
    seen_covers = set()
    for col in cols:
        cp = resolve_collection_cover_path(col.cover_image_url)
        if cp and cp.is_file():
            resolved = os.path.realpath(cp)
            if resolved not in seen_covers:
                seen_covers.add(resolved)
                cover_bytes += cp.stat().st_size
                cover_count += 1

    estimated_bytes = int(sticker_est["estimated_bytes"]) + int(canvas_est["estimated_bytes"]) + cover_bytes
    file_count = int(sticker_est["file_count"]) + int(canvas_est["file_count"]) + cover_count
    limit_bytes = get_export_limit_bytes(db, limit_kind)
    limit_mb = get_export_limit_mb(db, limit_kind)
    exceeds_limit = (limit_bytes is not None) and (estimated_bytes > limit_bytes)

    return {
        "collection_count": len(cols),
        "sticker_series_count": int(sticker_est["series_count"]),
        "sticker_count": int(sticker_est["sticker_count"]),
        "canvas_series_count": int(canvas_est["series_count"]),
        "canvas_set_count": int(canvas_est["set_count"]),
        "file_count": file_count,
        "estimated_bytes": estimated_bytes,
        "limit_bytes": limit_bytes,
        "limit_mb": limit_mb,
        "limit_kind": limit_kind,
        "pack_mode": pack_mode,
        "exceeds_limit": exceeds_limit,
    }


def export_collection_bundle_zip_to_path(
    db: Session,
    collection_ids: Sequence[int],
    include_stickers: bool,
    include_canvases: bool,
    out_zip_path: Path,
) -> dict:
    """按勾选品类智能流式落盘导出单品类 2.0 包或 collection_bundle 主题综合包。"""
    pack_mode, limit_kind, label = _resolve_pack_mode(include_stickers, include_canvases)
    est = estimate_collection_bundle_export(db, collection_ids, include_stickers, include_canvases)
    assert_export_within_limit(db, limit_kind, est["estimated_bytes"], label=label)

    _, sticker_series, canvas_series = _load_and_validate_collections_and_series(
        db, collection_ids, include_stickers, include_canvases
    )

    if pack_mode == "stickers":
        return stickers_ie.export_sticker_series_zip_to_path(
            db, [s.id for s in sticker_series], out_zip_path, check_limit=False
        )
    if pack_mode == "canvases":
        return canvases_ie.export_canvas_series_zip_to_path(
            db, [s.id for s in canvas_series], out_zip_path, check_limit=False
        )

    out_zip_path.parent.mkdir(parents=True, exist_ok=True)
    combined_series = list(sticker_series) + list(canvas_series)
    with zipfile.ZipFile(out_zip_path, "w", allowZip64=True) as zf:
        col_name_by_id, collections_meta = collect_export_collections(db, zf, combined_series)
        sticker_series_info = write_sticker_series_into_zip(
            db,
            zf,
            sticker_series,
            col_name_by_id,
            stickers_ie.STICKERS_UPLOAD_DIR,
            subdir_prefix="stickers",
        )
        canvas_series_info = write_canvas_series_into_zip(
            db,
            zf,
            canvas_series,
            col_name_by_id,
            canvases_ie.CANVASES_UPLOAD_DIR,
            subdir_prefix="canvases",
        )
        included_types = []
        if sticker_series_info:
            included_types.append("stickers")
        if canvas_series_info:
            included_types.append("canvases")

        pack_info = {
            "spec_version": "2.0",
            "app": "DinoRoar",
            "type": "collection_bundle",
            "exported_at": datetime.datetime.utcnow().isoformat() + "Z",
            "included_types": included_types,
            "collections": collections_meta,
            "sticker_series_count": len(sticker_series_info),
            "sticker_series_list": sticker_series_info,
            "canvas_series_count": len(canvas_series_info),
            "canvas_series_list": canvas_series_info,
        }
        write_json_to_zip(zf, "pack_info.json", pack_info)

    time_str = datetime.datetime.now().strftime("%Y%m%d%H%M%S")
    return {
        "filename": f"dinoroar_collections_bundle_{time_str}.zip",
        "pack_mode": "collection_bundle",
        "estimated_bytes": int(est["estimated_bytes"]),
        "size_bytes": out_zip_path.stat().st_size,
    }


def preview_import_collection_bundle_from_file(zip_path: Path, db: Session) -> dict:
    """从磁盘 ZIP 安全预检主题综合包（同时兼容标准单品类贴纸包与画布包）。"""
    max_bytes = get_import_limit_bytes(db, "collection")
    temp_dir = get_bundle_temp_dir()
    temp_token, target_dir, pack_info = safe_extract_pack_zip_file(
        zip_path=zip_path,
        temp_dir=temp_dir,
        max_size_bytes=max_bytes,
        label="主题合集包",
        expected_types=("collection_bundle", "stickers", "canvases"),
    )

    pack_type = normalize_pack_type(pack_info)
    collections_preview = parse_preview_collections(db, target_dir, pack_info)
    sticker_series_list: List[dict] = []
    canvas_series_list: List[dict] = []

    if pack_type == "collection_bundle":
        sticker_series_list = stickers_ie.parse_sticker_series_from_dir(
            db=db,
            scan_dir=target_dir / "stickers",
            pack_info=pack_info,
            series_list_key="sticker_series_list",
        )
        canvas_series_list = canvases_ie.parse_canvas_series_from_dir(
            db=db,
            target_dir=target_dir,
            scan_dir=target_dir / "canvases",
            pack_info=pack_info,
            series_list_key="canvas_series_list",
        )
    elif pack_type == "stickers":
        sticker_series_list = stickers_ie.parse_sticker_series_from_dir(
            db=db,
            scan_dir=target_dir,
            pack_info=pack_info,
            series_list_key="series_list",
        )
    elif pack_type == "canvases":
        canvas_series_list = canvases_ie.parse_canvas_series_from_dir(
            db=db,
            target_dir=target_dir,
            scan_dir=target_dir,
            pack_info=pack_info,
            series_list_key="series_list",
        )

    if not sticker_series_list and not canvas_series_list:
        shutil.rmtree(target_dir, ignore_errors=True)
        raise ValueError("解压主题包未识别到任何有效的贴纸或画布 series.json 系列描述文件")

    return {
        "temp_token": temp_token,
        "pack_type": pack_type,
        "spec_version": str(pack_info.get("spec_version", "1.0")),
        "collections": collections_preview,
        "sticker_series_list": sticker_series_list,
        "canvas_series_list": canvas_series_list,
    }


def confirm_import_collection_bundle(
    temp_token: str,
    selected_sticker_series_names: list,
    selected_canvas_series_names: list,
    selected_canvas_sets_map: Optional[dict],
    conflict_resolution: str,
    db: Session,
    target_collection_id: Optional[int] = None,
    new_collection_name: Optional[str] = None,
    new_collection_description: Optional[str] = None,
    use_pack_collections: bool = True,
) -> dict:
    """单事务确认导入主题综合包或单品类包，共享 created_col_cache 防止同名合集重复创建。"""
    if not selected_sticker_series_names and not selected_canvas_series_names:
        raise ValueError("请至少勾选一个需要导入的贴纸系列或画布套件")

    safe_token = os.path.basename((temp_token or "").strip())
    target_dir = get_bundle_temp_dir() / safe_token
    if not safe_token or not target_dir.exists():
        raise ValueError("导入缓存已过期或不存在，请重新上传主题包")

    copied_files: List[Path] = []
    try:
        with open(target_dir / "pack_info.json", "r", encoding="utf-8") as pf:
            pack_info = json.load(pf)

        pack_type = normalize_pack_type(pack_info)
        created_col_cache: Dict[str, AssetCollection] = {}
        imported_sticker_series = 0
        imported_canvas_series = 0
        imported_canvas_sets = 0

        if selected_sticker_series_names and pack_type in ("collection_bundle", "stickers"):
            st_scan = target_dir / "stickers" if pack_type == "collection_bundle" else target_dir
            st_key = "sticker_series_list" if pack_type == "collection_bundle" else "series_list"
            imported_sticker_series = stickers_ie.import_sticker_series_in_tx(
                db=db,
                target_dir=target_dir,
                scan_dir=st_scan,
                pack_info=pack_info,
                selected_series_names=selected_sticker_series_names,
                conflict_resolution=conflict_resolution,
                target_collection_id=target_collection_id,
                new_collection_name=new_collection_name,
                new_collection_description=new_collection_description,
                use_pack_collections=use_pack_collections,
                created_col_cache=created_col_cache,
                copied_files=copied_files,
                series_list_key=st_key,
            )

        if selected_canvas_series_names and pack_type in ("collection_bundle", "canvases"):
            cv_scan = target_dir / "canvases" if pack_type == "collection_bundle" else target_dir
            cv_key = "canvas_series_list" if pack_type == "collection_bundle" else "series_list"
            imported_canvas_series, imported_canvas_sets = canvases_ie.import_canvas_series_in_tx(
                db=db,
                target_dir=target_dir,
                scan_dir=cv_scan,
                pack_info=pack_info,
                selected_series_names=selected_canvas_series_names,
                conflict_resolution=conflict_resolution,
                selected_sets_map=selected_canvas_sets_map,
                target_collection_id=target_collection_id,
                new_collection_name=new_collection_name,
                new_collection_description=new_collection_description,
                use_pack_collections=use_pack_collections,
                created_col_cache=created_col_cache,
                copied_files=copied_files,
                series_list_key=cv_key,
            )

        db.commit()
        if target_dir.exists():
            shutil.rmtree(target_dir, ignore_errors=True)
        return {
            "imported_sticker_series_count": imported_sticker_series,
            "imported_canvas_series_count": imported_canvas_series,
            "imported_canvas_sets_count": imported_canvas_sets,
            "created_collection_count": len(created_col_cache),
            "message": (
                f"导入成功：{imported_sticker_series} 个贴纸系列、"
                f"{imported_canvas_series} 个画布系列（共 {imported_canvas_sets} 套画布）"
            ),
        }
    except Exception as exc:
        db.rollback()
        for f in copied_files:
            try:
                if f.exists():
                    f.unlink()
            except Exception:
                pass
        raise ValueError(f"主题包确认导入失败: {str(exc)}")

