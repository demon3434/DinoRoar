"""
贴纸与画布通用的排序更新、删除后紧凑重排及顺位插入重排工具。
"""

from typing import List, Optional, Type
from sqlalchemy.orm import Session


def batch_update_sort_order(
    db: Session,
    model_cls: Type,
    ordered_ids: List[int],
    commit: bool = True,
) -> None:
    """
    按传入 ID 列表顺序批量赋值为连续 sort_order (1..N)
    """
    for index, item_id in enumerate(ordered_ids, start=1):
        db.query(model_cls).filter(model_cls.id == item_id).update(
            {model_cls.sort_order: index}
        )
    if commit:
        db.commit()


def compact_series_sort_order(
    db: Session,
    model_cls: Type,
    series_id: int,
    exclude_id: Optional[int] = None,
) -> None:
    """
    紧凑重排指定系列下所有未删除记录的 sort_order (1..N)
    """
    query = db.query(model_cls).filter(
        model_cls.series_id == series_id,
        model_cls.is_deleted == False,
    )
    if exclude_id is not None:
        query = query.filter(model_cls.id != exclude_id)
    remaining = query.order_by(model_cls.sort_order.asc(), model_cls.id.asc()).all()
    for idx, item in enumerate(remaining, start=1):
        item.sort_order = idx


def reorder_item_in_series(
    db: Session,
    model_cls: Type,
    target_series_id: int,
    current_item_id: int,
    desired_sort_order: int,
    old_series_id: Optional[int] = None,
) -> None:
    """
    通用顺位插入重排：
    1. 若发生跨系列迁移，先紧凑重排原系列剩余记录；
    2. 取出目标系列其余未删除项，按 desired_sort_order (1-based) 插入当前项；
    3. 统一赋值为连续序号 1..N。
    """
    if old_series_id and old_series_id != target_series_id:
        compact_series_sort_order(
            db, model_cls, old_series_id, exclude_id=current_item_id
        )

    other_items = (
        db.query(model_cls)
        .filter(
            model_cls.series_id == target_series_id,
            model_cls.id != current_item_id,
            model_cls.is_deleted == False,
        )
        .order_by(model_cls.sort_order.asc(), model_cls.id.asc())
        .all()
    )

    current_item = db.query(model_cls).filter(model_cls.id == current_item_id).first()
    if not current_item:
        return

    insert_idx = max(0, min(desired_sort_order - 1, len(other_items)))
    other_items.insert(insert_idx, current_item)

    for idx, item in enumerate(other_items, start=1):
        item.sort_order = idx


def compact_collection_series_sort_order(
    db: Session,
    series_model_cls: Type,
    collection_id: int,
    exclude_id: Optional[int] = None,
) -> int:
    """
    紧凑重排指定主题合集下所有未删除系列的 sort_order (1..N)，返回重排后数量。
    """
    query = db.query(series_model_cls).filter(
        series_model_cls.collection_id == collection_id,
        series_model_cls.is_deleted == False,
    )
    if exclude_id is not None:
        query = query.filter(series_model_cls.id != exclude_id)
    remaining = query.order_by(series_model_cls.sort_order.asc(), series_model_cls.id.asc()).all()
    for idx, item in enumerate(remaining, start=1):
        item.sort_order = idx
    return len(remaining)


def get_next_collection_series_sort_order(
    db: Session,
    series_model_cls: Type,
    collection_id: int,
) -> int:
    """获取指定主题合集内下一个系列的默认 sort_order。"""
    rows = (
        db.query(series_model_cls.sort_order)
        .filter(
            series_model_cls.collection_id == collection_id,
            series_model_cls.is_deleted == False,
        )
        .all()
    )
    max_sort = max((int(r[0] or 0) for r in rows), default=0)
    return max_sort + 1


def compact_global_sort_order(
    db: Session,
    model_cls: Type,
    exclude_id: Optional[int] = None,
) -> int:
    """紧凑重排全表未删除记录的 sort_order (1..N)，返回重排后数量。"""
    query = db.query(model_cls).filter(model_cls.is_deleted == False)
    if exclude_id is not None:
        query = query.filter(model_cls.id != exclude_id)
    remaining = query.order_by(model_cls.sort_order.asc(), model_cls.id.asc()).all()
    for idx, item in enumerate(remaining, start=1):
        item.sort_order = idx
    return len(remaining)


def reorder_global_item(
    db: Session,
    model_cls: Type,
    current_item_id: int,
    desired_sort_order: int,
) -> None:
    """全局顺位插入重排：取出其余未删除项并按 1-based 顺位插入当前项，赋值连续 1..N。"""
    other_items = (
        db.query(model_cls)
        .filter(model_cls.id != current_item_id, model_cls.is_deleted == False)
        .order_by(model_cls.sort_order.asc(), model_cls.id.asc())
        .all()
    )
    current_item = db.query(model_cls).filter(model_cls.id == current_item_id).first()
    if not current_item:
        return

    target_pos = desired_sort_order if desired_sort_order > 0 else (len(other_items) + 1)
    insert_idx = max(0, min(target_pos - 1, len(other_items)))
    other_items.insert(insert_idx, current_item)

    for idx, item in enumerate(other_items, start=1):
        item.sort_order = idx


def reorder_series_in_collection(
    db: Session,
    series_model_cls: Type,
    collection_id: int,
    current_series_id: int,
    desired_sort_order: Optional[int],
    old_collection_id: Optional[int] = None,
) -> None:
    """
    合集内系列顺位插入重排：
    1. 若发生跨合集迁移，先紧凑重排源合集剩余系列的 sort_order；
    2. 取出目标合集其余未删除系列，按 desired_sort_order (1-based；<=0 或 None 则追加末尾) 插入；
    3. 统一赋值为连续序号 1..N。
    """
    if old_collection_id is not None and old_collection_id != collection_id:
        compact_collection_series_sort_order(
            db, series_model_cls, old_collection_id, exclude_id=current_series_id
        )

    other_series = (
        db.query(series_model_cls)
        .filter(
            series_model_cls.collection_id == collection_id,
            series_model_cls.id != current_series_id,
            series_model_cls.is_deleted == False,
        )
        .order_by(series_model_cls.sort_order.asc(), series_model_cls.id.asc())
        .all()
    )
    current_series = db.query(series_model_cls).filter(series_model_cls.id == current_series_id).first()
    if not current_series:
        return

    target_pos = (
        desired_sort_order
        if (desired_sort_order is not None and desired_sort_order > 0)
        else (len(other_series) + 1)
    )
    insert_idx = max(0, min(target_pos - 1, len(other_series)))
    other_series.insert(insert_idx, current_series)

    for idx, item in enumerate(other_series, start=1):
        item.sort_order = idx


