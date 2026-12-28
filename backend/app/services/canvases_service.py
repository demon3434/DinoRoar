"""
背景画布系列、商品套与多比例实例管理服务。
"""

import os
import io
from collections import defaultdict
from PIL import Image
from fastapi import UploadFile, HTTPException
from sqlalchemy.orm import Session
from typing import List, Optional, Set

from ..models import AssetCollection, CanvasSeries, CanvasSet, CanvasInstance
from ..config import settings
from .sort_utils import (
    batch_update_sort_order,
    compact_series_sort_order,
    reorder_item_in_series,
)
from .shop.items import (
    compute_effective_asset_active,
    get_shop_item_map,
    is_canvas_set_purchasable,
    set_asset_shop_items_active,
    soft_delete_asset_shop_items,
)
from .shop.pricing import calculate_item_price
from .shop.promotions import get_active_promotion_targets
from .canvases.crud_helpers import (
    RATIO_FLOAT_MAP,
    process_and_save_canvas_instance,
    toggle_canvas_instance_active,
    delete_canvas_instance,
)
from .canvases.series_crud import (
    _serialize_canvas_series_with_col,
    create_canvas_series,
    update_canvas_series,
    toggle_canvas_series_active,
    delete_canvas_series_cascade,
    sort_canvas_series,
)

RATIO_ORDER = {"16:9": 0, "4:3": 1, "1:1": 2, "2:1": 3}


def parse_owned_canvas_set_ids(raw_inventory: Optional[str]) -> Set[int]:
    """解析用户已购背景画布套件 ID 集合"""
    if not raw_inventory:
        return set()
    result: Set[int] = set()
    for part in str(raw_inventory).split(","):
        cleaned = part.strip()
        if cleaned.isdigit():
            result.add(int(cleaned))
    return result


def is_builtin_canvas_3001_active(db: Session) -> bool:
    """校验系统内置默认画布 3001（森林家园）、所属系列及至少一个可用比例实例是否有效启用"""
    cset = db.query(CanvasSet).filter(CanvasSet.id == 3001).first()
    return is_canvas_set_purchasable(db, cset)


def get_canvases_config(
    db: Session,
    only_active: bool = True,
    apply_promo: bool = True,
    owned_set_ids: Optional[Set[int]] = None,
    collection_id: Optional[int] = None,
) -> List[dict]:
    """
    获取画布系列分类及其嵌套的商品套、图片列表（批量预取消除 N+1 查询）。
    - only_active=False: 管理端返回全部未删除系列、套件与实例（含已停用、空系列）
    - only_active=True & owned_set_ids is None: 商城模式，仅返回系列/套件/实例均有效启用的非空套与非空系列
    - only_active=True & owned_set_ids is not None: 策略 B 模式，返回启用套件 + 用户已购停用套件（均需至少 1 个活跃实例）
    - apply_promo: True 则 exchange_price 为当前促销实付价；False 则为基础原价（供 Admin 端使用）
    - collection_id: 可选仅筛选指定主题合集下的系列
    """
    active_targets = get_active_promotion_targets(db) if apply_promo else []

    col_map = {
        c.id: c
        for c in db.query(AssetCollection).filter(AssetCollection.is_deleted == False).all()
    }

    series_query = db.query(CanvasSeries).filter(CanvasSeries.is_deleted == False)
    if collection_id is not None:
        series_query = series_query.filter(CanvasSeries.collection_id == collection_id)
    if only_active and owned_set_ids is None:
        series_query = series_query.filter(CanvasSeries.is_active == True)
    series_list = series_query.order_by(CanvasSeries.sort_order.asc(), CanvasSeries.id.asc()).all()
    if not series_list:
        return []

    filtered_series_list = []
    for s in series_list:
        col = col_map.get(s.collection_id) if s.collection_id is not None else None
        col_active = True if s.collection_id is None else bool(col and col.is_active and not col.is_deleted)
        if only_active and owned_set_ids is None and not col_active:
            continue
        filtered_series_list.append(s)
    if not filtered_series_list:
        return []

    series_map = {s.id: s for s in filtered_series_list}
    series_ids = list(series_map.keys())
    set_query = db.query(CanvasSet).filter(
        CanvasSet.series_id.in_(series_ids),
        CanvasSet.is_deleted == False,
    )
    if only_active and owned_set_ids is None:
        set_query = set_query.filter(CanvasSet.is_active == True)
    all_sets = set_query.order_by(CanvasSet.sort_order.asc(), CanvasSet.id.asc()).all()

    all_set_ids = [cs.id for cs in all_sets]
    instances_by_set = defaultdict(list)
    if all_set_ids:
        inst_query = db.query(CanvasInstance).filter(
            CanvasInstance.canvas_set_id.in_(all_set_ids),
            CanvasInstance.is_deleted == False,
        )
        if only_active:
            inst_query = inst_query.filter(CanvasInstance.is_active == True)
        for inst in inst_query.all():
            instances_by_set[inst.canvas_set_id].append(inst)

    filtered_sets = []
    for cset in all_sets:
        sorted_instances = sorted(
            instances_by_set.get(cset.id, []),
            key=lambda inst: RATIO_ORDER.get(inst.aspect_ratio, 99),
        )
        if only_active:
            if not sorted_instances:
                continue
            parent_series = series_map.get(cset.series_id)
            col = col_map.get(parent_series.collection_id) if (parent_series and parent_series.collection_id is not None) else None
            col_active = True if (not parent_series or parent_series.collection_id is None) else bool(col and col.is_active and not col.is_deleted)
            effective_active = bool(col_active and parent_series and parent_series.is_active and cset.is_active)
            if not effective_active and not (owned_set_ids and cset.id in owned_set_ids):
                continue
        filtered_sets.append((cset, sorted_instances))

    shop_item_map = get_shop_item_map(db, "CANVAS_SET", [cs.id for cs, _ in filtered_sets])

    sets_by_series = defaultdict(list)
    for cset, sorted_instances in filtered_sets:
        parent_series = series_map.get(cset.series_id)
        col_id = parent_series.collection_id if parent_series else None
        shop_item = shop_item_map.get(cset.id)
        orig = shop_item.original_price if shop_item else (cset.exchange_price if cset.exchange_price is not None else 50)
        item_id = shop_item.id if shop_item else 7000 + cset.id
        price, is_sale = calculate_item_price(
            original_price=orig,
            item_type="CANVAS_SET",
            shop_item_id=item_id,
            series_id=cset.series_id,
            active_targets=active_targets,
            collection_id=col_id,
        )
        sets_by_series[cset.series_id].append({
            "id": cset.id,
            "series_id": cset.series_id,
            "name": cset.name,
            "description": cset.description,
            "sort_order": cset.sort_order,
            "exchange_price": price if apply_promo else orig,
            "original_price": orig,
            "is_on_sale": is_sale,
            "is_active": cset.is_active,
            "is_deleted": cset.is_deleted,
            "created_at": cset.created_at,
            "instances": sorted_instances,
        })

    results = []
    for series in filtered_series_list:
        series_sets = sets_by_series.get(series.id, [])
        if only_active and not series_sets:
            continue
        col = col_map.get(series.collection_id) if series.collection_id is not None else None
        results.append({
            "id": series.id,
            "collection_id": series.collection_id,
            "collection_name": col.name if col else None,
            "collection_sort_order": col.sort_order if col else 0,
            "collection_is_active": bool(col.is_active and not col.is_deleted) if col else True,
            "collection_cover_image_url": col.cover_image_url if col else None,
            "name": series.name,
            "sort_order": series.sort_order,
            "is_active": series.is_active,
            "is_deleted": series.is_deleted,
            "created_at": series.created_at,
            "sets": series_sets,
        })
    results.sort(key=lambda r: (r["collection_sort_order"], r["sort_order"], r["id"]))
    return results


def reorder_sets_in_series(
    db: Session,
    target_series_id: int,
    current_set_id: int,
    desired_sort_order: int,
    old_series_id: Optional[int] = None,
):
    """顺位插入重排画布商品套"""
    reorder_item_in_series(
        db=db,
        model_cls=CanvasSet,
        target_series_id=target_series_id,
        current_item_id=current_set_id,
        desired_sort_order=desired_sort_order,
        old_series_id=old_series_id,
    )


def create_canvas_set(
    db: Session,
    series_id: int,
    name: str,
    description: Optional[str] = None,
    exchange_price: int = 50,
    sort_order: int = 1,
) -> CanvasSet:
    """新建画布商品套（支持顺位插入重排）"""
    series = db.query(CanvasSeries).filter(CanvasSeries.id == series_id).first()
    if not series:
        raise HTTPException(status_code=400, detail="对应的画布分类系列不存在")

    max_id = db.query(CanvasSet.id).filter(CanvasSet.id >= 3001).order_by(CanvasSet.id.desc()).first()
    next_id = 3001 if not max_id else max_id[0] + 1

    cset = CanvasSet(
        id=next_id,
        series_id=series_id,
        name=name,
        description=description,
        sort_order=sort_order,
        exchange_price=exchange_price,
        is_active=True,
    )
    db.add(cset)
    db.flush()

    reorder_sets_in_series(db, target_series_id=series_id, current_set_id=next_id, desired_sort_order=sort_order)
    db.commit()
    db.refresh(cset)
    cset.instances = []
    return cset


def update_canvas_set(
    db: Session,
    set_id: int,
    series_id: int,
    name: str,
    description: Optional[str],
    exchange_price: int,
    sort_order: int,
) -> CanvasSet:
    """修改画布商品套基本信息（支持顺位插入重排）"""
    cset = db.query(CanvasSet).filter(CanvasSet.id == set_id, CanvasSet.is_deleted == False).first()
    if not cset:
        raise HTTPException(status_code=404, detail="商品套件不存在")
    series = db.query(CanvasSeries).filter(CanvasSeries.id == series_id).first()
    if not series:
        raise HTTPException(status_code=400, detail="指定的分类系列不存在")

    old_series_id = cset.series_id
    cset.series_id = series_id
    cset.name = name
    cset.description = description
    cset.exchange_price = exchange_price

    reorder_sets_in_series(
        db,
        target_series_id=series_id,
        current_set_id=set_id,
        desired_sort_order=sort_order,
        old_series_id=old_series_id,
    )
    db.commit()
    db.refresh(cset)
    return cset


def toggle_canvas_set_active(db: Session, set_id: int) -> CanvasSet:
    """切换画布商品套启用/停用状态，结合父系列启用态联动更新 ShopItem"""
    cset = db.query(CanvasSet).filter(CanvasSet.id == set_id, CanvasSet.is_deleted == False).first()
    if not cset:
        raise HTTPException(status_code=404, detail="商品套件不存在")
    cset.is_active = not cset.is_active
    series = db.query(CanvasSeries).filter(CanvasSeries.id == cset.series_id).first()
    col = (
        db.query(AssetCollection).filter(AssetCollection.id == series.collection_id).first()
        if (series and series.collection_id is not None)
        else None
    )
    effective_active = compute_effective_asset_active(
        series_active=bool(series.is_active) if series else True,
        series_deleted=bool(series.is_deleted) if series else False,
        asset_active=bool(cset.is_active),
        asset_deleted=False,
        collection_active=bool(col.is_active) if col else True,
        collection_deleted=bool(col.is_deleted) if col else False,
    )
    set_asset_shop_items_active(db, "CANVAS_SET", [set_id], effective_active)
    db.commit()
    db.refresh(cset)
    return cset


def delete_canvas_set(db: Session, set_id: int):
    """软删除画布商品套件、下架关联 ShopItem 并紧凑重排系列内其余画布"""
    if set_id == 3001:
        raise HTTPException(status_code=400, detail="内置的画布（森林家园）为系统预设底图，不允许删除")
    cset = db.query(CanvasSet).filter(CanvasSet.id == set_id, CanvasSet.is_deleted == False).first()
    if not cset:
        raise HTTPException(status_code=404, detail="商品套件不存在")
    cset.is_deleted = True
    db.query(CanvasInstance).filter(CanvasInstance.canvas_set_id == set_id).update({"is_deleted": True})
    soft_delete_asset_shop_items(db, "CANVAS_SET", [set_id])
    compact_series_sort_order(db, CanvasSet, cset.series_id, exclude_id=set_id)
    db.commit()


def batch_delete_canvas_sets(db: Session, set_ids: List[int]) -> int:
    """批量软删除画布商品套件、下属实例及商城条目，并紧凑重排受影响系列"""
    if not set_ids:
        return 0
    valid_set_ids = [sid for sid in set_ids if sid != 3001]
    if not valid_set_ids:
        return 0

    csets = db.query(CanvasSet).filter(
        CanvasSet.id.in_(valid_set_ids), CanvasSet.is_deleted == False
    ).all()
    if not csets:
        return 0

    affected_series_ids = set()
    deleted_ids = []
    for cset in csets:
        cset.is_deleted = True
        affected_series_ids.add(cset.series_id)
        deleted_ids.append(cset.id)

    db.query(CanvasInstance).filter(CanvasInstance.canvas_set_id.in_(deleted_ids)).update(
        {"is_deleted": True}, synchronize_session=False
    )
    soft_delete_asset_shop_items(db, "CANVAS_SET", deleted_ids)
    db.flush()

    for s_id in affected_series_ids:
        compact_series_sort_order(db, CanvasSet, s_id)

    db.commit()
    return len(deleted_ids)


def sort_canvas_sets(db: Session, set_ids: List[int]):
    """更新商品套排序顺序 (1..N)"""
    batch_update_sort_order(db, CanvasSet, set_ids, commit=True)
