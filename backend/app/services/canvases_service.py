"""
背景画布系列、商品套与多比例实例管理服务。
"""

import os
import io
from collections import defaultdict
from PIL import Image
from fastapi import UploadFile, HTTPException
from sqlalchemy.orm import Session
from typing import List, Optional

from ..models import CanvasSeries, CanvasSet, CanvasInstance
from ..config import settings
from .sort_utils import (
    batch_update_sort_order,
    compact_series_sort_order,
    reorder_item_in_series,
)
from .shop.items import (
    get_shop_item_map,
    set_asset_shop_items_active,
    soft_delete_asset_shop_items,
)
from .shop.pricing import calculate_item_price
from .shop.promotions import get_active_promotion_targets

RATIO_ORDER = {"16:9": 0, "4:3": 1, "1:1": 2, "2:1": 3}
RATIO_FLOAT_MAP = {"16:9": 16 / 9, "4:3": 4 / 3, "1:1": 1.0, "2:1": 2.0, "9:16": 9 / 16, "3:4": 3 / 4}


def get_canvases_config(db: Session, only_active: bool = True, apply_promo: bool = True) -> List[dict]:
    """
    获取画布系列分类及其嵌套的商品套、图片列表（批量预取消除 N+1 查询）。
    apply_promo: True 则 exchange_price 为当前促销实付价；False 则为基础原价（供 Admin 端使用）
    """
    active_targets = get_active_promotion_targets(db) if apply_promo else []

    series_query = db.query(CanvasSeries).filter(CanvasSeries.is_deleted == False)
    if only_active:
        series_query = series_query.filter(CanvasSeries.is_active == True)
    series_list = series_query.order_by(CanvasSeries.sort_order.asc(), CanvasSeries.id.asc()).all()
    if not series_list:
        return []

    series_ids = [s.id for s in series_list]
    set_query = db.query(CanvasSet).filter(
        CanvasSet.series_id.in_(series_ids),
        CanvasSet.is_deleted == False,
    )
    if only_active:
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

    shop_item_map = get_shop_item_map(db, "CANVAS_SET", all_set_ids)

    sets_by_series = defaultdict(list)
    for cset in all_sets:
        sorted_instances = sorted(
            instances_by_set.get(cset.id, []),
            key=lambda inst: RATIO_ORDER.get(inst.aspect_ratio, 99),
        )
        shop_item = shop_item_map.get(cset.id)
        orig = shop_item.original_price if shop_item else (cset.exchange_price or 50)
        item_id = shop_item.id if shop_item else 7000 + cset.id
        price, is_sale = calculate_item_price(
            original_price=orig,
            item_type="CANVAS_SET",
            shop_item_id=item_id,
            series_id=cset.series_id,
            active_targets=active_targets,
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

    return [
        {
            "id": series.id,
            "name": series.name,
            "sort_order": series.sort_order,
            "is_active": series.is_active,
            "is_deleted": series.is_deleted,
            "created_at": series.created_at,
            "sets": sets_by_series.get(series.id, []),
        }
        for series in series_list
    ]


def create_canvas_series(db: Session, name: str, sort_order: int = 0) -> CanvasSeries:
    """新建画布分类系列"""
    max_id = db.query(CanvasSeries.id).order_by(CanvasSeries.id.desc()).first()
    next_id = 1 if not max_id else max_id[0] + 1
    series = CanvasSeries(id=next_id, name=name, sort_order=sort_order, is_active=True)
    db.add(series)
    db.commit()
    db.refresh(series)
    series.sets = []
    return series


def update_canvas_series(db: Session, series_id: int, name: str, sort_order: int) -> CanvasSeries:
    """更新画布分类系列基本信息"""
    series = db.query(CanvasSeries).filter(
        CanvasSeries.id == series_id, CanvasSeries.is_deleted == False
    ).first()
    if not series:
        raise HTTPException(status_code=404, detail="画布分类系列不存在")
    series.name = name
    series.sort_order = sort_order
    db.commit()
    db.refresh(series)
    return series


def toggle_canvas_series_active(db: Session, series_id: int) -> CanvasSeries:
    """切换系列启用/停用状态"""
    series = db.query(CanvasSeries).filter(
        CanvasSeries.id == series_id, CanvasSeries.is_deleted == False
    ).first()
    if not series:
        raise HTTPException(status_code=404, detail="画布分类系列不存在")
    series.is_active = not series.is_active
    db.commit()
    db.refresh(series)
    return series


def delete_canvas_series_cascade(db: Session, series_id: int):
    """级联软删除分类系列、下属画布套与图片，并同步下架 ShopItem"""
    series = db.query(CanvasSeries).filter(
        CanvasSeries.id == series_id, CanvasSeries.is_deleted == False
    ).first()
    if not series:
        raise HTTPException(status_code=404, detail="画布分类系列不存在")

    has_builtin_set = db.query(CanvasSet).filter(
        CanvasSet.series_id == series_id,
        CanvasSet.id == 3001,
        CanvasSet.is_deleted == False,
    ).first()
    if series.name == "恐龙世界" or series.id == 1 or has_builtin_set:
        raise HTTPException(status_code=400, detail="系统内置画布系列（恐龙世界）不允许删除，但可以停用")

    series.is_deleted = True
    sets = db.query(CanvasSet).filter(CanvasSet.series_id == series_id).all()
    set_ids = [cset.id for cset in sets]
    if set_ids:
        db.query(CanvasSet).filter(CanvasSet.id.in_(set_ids)).update(
            {"is_deleted": True}, synchronize_session=False
        )
        db.query(CanvasInstance).filter(CanvasInstance.canvas_set_id.in_(set_ids)).update(
            {"is_deleted": True}, synchronize_session=False
        )
        soft_delete_asset_shop_items(db, "CANVAS_SET", set_ids)

    db.commit()


def sort_canvas_series(db: Session, series_ids: List[int]):
    """更新画布分类系列排序顺序"""
    batch_update_sort_order(db, CanvasSeries, series_ids, commit=True)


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
    """切换画布商品套启用/停用状态，并同步更新关联 ShopItem"""
    cset = db.query(CanvasSet).filter(CanvasSet.id == set_id, CanvasSet.is_deleted == False).first()
    if not cset:
        raise HTTPException(status_code=404, detail="商品套件不存在")
    cset.is_active = not cset.is_active
    set_asset_shop_items_active(db, "CANVAS_SET", [set_id], cset.is_active)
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


async def process_and_save_canvas_instance(
    db: Session, canvas_set_id: int, aspect_ratio: str, file: UploadFile
) -> CanvasInstance:
    """处理上传的画布图片重采样并保存为 JPEG（quality=90），然后记录入库"""
    cset = db.query(CanvasSet).filter(
        CanvasSet.id == canvas_set_id, CanvasSet.is_deleted == False
    ).first()
    if not cset:
        raise HTTPException(status_code=404, detail="画布套件不存在")

    try:
        content = await file.read()
        image = Image.open(io.BytesIO(content))
        r_val = RATIO_FLOAT_MAP.get(aspect_ratio, 16 / 9)
        target_width = 1440
        target_height = int(target_width / r_val)
        resized_img = image.resize((target_width, target_height), Image.Resampling.LANCZOS).convert("RGB")
    except Exception as e:
        raise HTTPException(status_code=400, detail=f"图片读取或缩放处理失败: {str(e)}")

    ratio_suffix = aspect_ratio.replace(":", "_")
    relative_dir = f"canvases/series_{cset.series_id}"
    physical_dir = os.path.join(settings.upload_dir, relative_dir)
    os.makedirs(physical_dir, exist_ok=True)

    file_name = f"canvas_{cset.id}_{ratio_suffix}.jpg"
    physical_path = os.path.join(physical_dir, file_name)
    resized_img.save(physical_path, format="JPEG", quality=90)
    image_url = f"/static/uploads/{relative_dir}/{file_name}"

    instance = db.query(CanvasInstance).filter(
        CanvasInstance.canvas_set_id == cset.id,
        CanvasInstance.aspect_ratio == aspect_ratio,
    ).first()

    if not instance:
        max_id = db.query(CanvasInstance.id).filter(CanvasInstance.id >= 4001).order_by(CanvasInstance.id.desc()).first()
        next_id = 4001 if not max_id else max_id[0] + 1
        instance = CanvasInstance(
            id=next_id,
            canvas_set_id=cset.id,
            aspect_ratio=aspect_ratio,
            image_url=image_url,
            width=target_width,
            height=target_height,
            is_active=True,
        )
        db.add(instance)
    else:
        instance.image_url = image_url
        instance.width = target_width
        instance.height = target_height
        instance.is_deleted = False

    db.commit()
    db.refresh(instance)
    return instance


def toggle_canvas_instance_active(db: Session, instance_id: int) -> CanvasInstance:
    """切换单个图片实例的启用/停用状态"""
    instance = db.query(CanvasInstance).filter(
        CanvasInstance.id == instance_id, CanvasInstance.is_deleted == False
    ).first()
    if not instance:
        raise HTTPException(status_code=404, detail="画布图片实例不存在")
    instance.is_active = not instance.is_active
    db.commit()
    db.refresh(instance)
    return instance


def delete_canvas_instance(db: Session, instance_id: int):
    """软删除单个画布图片实例"""
    instance = db.query(CanvasInstance).filter(
        CanvasInstance.id == instance_id, CanvasInstance.is_deleted == False
    ).first()
    if not instance:
        raise HTTPException(status_code=404, detail="画布图片实例不存在")
    instance.is_deleted = True
    db.commit()
