"""
管理端主题合集 CRUD、4:3 封面上传裁剪、全局排序、启停与跨合集系列迁移路由接口。
"""

from typing import List, Optional
from fastapi import APIRouter, Body, Depends, File, Form, HTTPException, UploadFile, status
from sqlalchemy.orm import Session

from ..auth import get_current_admin
from ..database import get_db
from ..models import User
from ..schemas import (
    AssetCollectionResponse,
    AssetCollectionReorderRequest,
    AssetCollectionToggleActiveRequest,
    SeriesMoveCollectionRequest,
    SeriesBatchMoveCollectionRequest,
)
from ..services.collections import (
    list_collections,
    create_collection,
    update_collection,
    reorder_collections,
    toggle_collection_active,
    delete_collection,
    move_series_to_collection,
)

router = APIRouter(tags=["Collections Admin"])


@router.get("/api/admin/collections", response_model=List[AssetCollectionResponse])
async def admin_list_collections(
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """管理员获取全部未删除主题合集（含 0 系列空合集及停用合集）。"""
    return list_collections(db=db, for_admin=True)


@router.post("/api/admin/collections", response_model=AssetCollectionResponse)
async def admin_create_collection(
    name: str = Form(...),
    description: Optional[str] = Form(None),
    sort_order: int = Form(0),
    file: Optional[UploadFile] = File(default=None),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """新建主题合集（可选同步上传 4:3 封面图）。"""
    cover_bytes = await file.read() if (file is not None and file.filename) else None
    try:
        col = create_collection(
            db=db,
            name=name,
            description=description,
            sort_order=sort_order,
            cover_bytes=cover_bytes,
        )
        all_rows = list_collections(db=db, for_admin=True)
        matched = next((r for r in all_rows if r["id"] == col.id), None)
        return matched or col
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.put("/api/admin/collections/{collection_id}", response_model=AssetCollectionResponse)
async def admin_update_collection(
    collection_id: int,
    name: Optional[str] = Form(None),
    description: Optional[str] = Form(None),
    sort_order: Optional[int] = Form(None),
    file: Optional[UploadFile] = File(default=None),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """更新主题合集基础信息及可选替换 4:3 封面图。"""
    cover_bytes = await file.read() if (file is not None and file.filename) else None
    try:
        update_collection(
            db=db,
            collection_id=collection_id,
            name=name,
            description=description,
            sort_order=sort_order,
            cover_bytes=cover_bytes,
        )
        all_rows = list_collections(db=db, for_admin=True)
        matched = next((r for r in all_rows if r["id"] == collection_id), None)
        if not matched:
            raise HTTPException(status_code=404, detail="主题合集不存在")
        return matched
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.post("/api/admin/collections/{collection_id}/cover", response_model=AssetCollectionResponse)
async def admin_upload_collection_cover(
    collection_id: int,
    file: UploadFile = File(...),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """单独上传并替换指定主题合集的 4:3 封面图。"""
    raw_bytes = await file.read()
    try:
        update_collection(db=db, collection_id=collection_id, cover_bytes=raw_bytes)
        all_rows = list_collections(db=db, for_admin=True)
        matched = next((r for r in all_rows if r["id"] == collection_id), None)
        if not matched:
            raise HTTPException(status_code=404, detail="主题合集不存在")
        return matched
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.post("/api/admin/collections/reorder")
@router.put("/api/admin/collections/sort")
@router.post("/api/admin/collections/sort")
async def admin_reorder_collections(
    payload: AssetCollectionReorderRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """全局拖拽更新主题合集 sort_order。"""
    reorder_collections(db, payload.get_ids())
    return {"status": "success", "message": "主题合集排序已更新"}


@router.post("/api/admin/collections/{collection_id}/toggle-active", response_model=AssetCollectionResponse)
async def admin_toggle_collection_active(
    collection_id: int,
    payload: Optional[AssetCollectionToggleActiveRequest] = Body(default=None),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """切换主题合集启用/停用态，并精确重算关联 ShopItem.is_active。"""
    try:
        desired = payload.is_active if payload is not None else None
        toggle_collection_active(db, collection_id, desired)
        all_rows = list_collections(db=db, for_admin=True)
        matched = next((r for r in all_rows if r["id"] == collection_id), None)
        if not matched:
            raise HTTPException(status_code=404, detail="主题合集不存在")
        return matched
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.delete("/api/admin/collections/{collection_id}")
async def admin_delete_collection(
    collection_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """软删除主题合集（存在任意未删除贴纸或画布系列时拒绝）。"""
    try:
        delete_collection(db, collection_id)
        return {"status": "success", "message": "主题合集已删除"}
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.put("/api/stickers/admin/series/{series_id}/move-collection")
@router.post("/api/stickers/admin/series/{series_id}/move-collection")
async def move_sticker_series_collection(
    series_id: int,
    payload: SeriesMoveCollectionRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """将单个贴纸系列迁移至目标主题合集。"""
    try:
        moved = move_series_to_collection(db, "STICKER", [series_id], payload.target_collection_id)
        return {"status": "success", "moved_count": moved}
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.post("/api/stickers/admin/series/batch-move-collection")
async def batch_move_sticker_series_collection(
    payload: SeriesBatchMoveCollectionRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """批量迁移贴纸系列至目标主题合集。"""
    try:
        moved = move_series_to_collection(db, "STICKER", payload.series_ids, payload.target_collection_id)
        return {"status": "success", "moved_count": moved}
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.put("/api/canvases/admin/series/{series_id}/move-collection")
@router.post("/api/canvases/admin/series/{series_id}/move-collection")
async def move_canvas_series_collection(
    series_id: int,
    payload: SeriesMoveCollectionRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """将单个画布系列迁移至目标主题合集。"""
    try:
        moved = move_series_to_collection(db, "CANVAS_SET", [series_id], payload.target_collection_id)
        return {"status": "success", "moved_count": moved}
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


@router.post("/api/canvases/admin/series/batch-move-collection")
async def batch_move_canvas_series_collection(
    payload: SeriesBatchMoveCollectionRequest,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """批量迁移画布系列至目标主题合集。"""
    try:
        moved = move_series_to_collection(db, "CANVAS_SET", payload.series_ids, payload.target_collection_id)
        return {"status": "success", "moved_count": moved}
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))

