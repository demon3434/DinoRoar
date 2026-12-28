"""
管理端贴纸与背景画布三层按需只读查询接口（独立路由文件，避免既有 CRUD 路由文件超 500 行）。
全部采用同步 def 交由 FastAPI 线程池执行，并统一使用 Depends(get_current_admin) 鉴权。
"""

from typing import List, Optional
from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy.orm import Session

from ..auth import get_current_admin
from ..database import get_db
from ..models import User
from ..schemas import (
    CanvasSeriesResponse,
    CanvasSeriesSummaryResponse,
    StickerSeriesResponse,
    StickerSeriesSummaryResponse,
)
from ..services.admin_asset_query import (
    get_admin_canvas_series_detail,
    get_admin_sticker_series_detail,
    list_admin_canvas_series_summary,
    list_admin_sticker_series_summary,
)

router = APIRouter(tags=["Admin Asset Queries"])


@router.get("/api/stickers/admin/series-summary", response_model=List[StickerSeriesSummaryResponse])
def admin_sticker_series_summary(
    collection_id: Optional[int] = Query(None, description="仅返回指定主题合集下的贴纸系列"),
    q: Optional[str] = Query(None, description="跨合集穿透搜索关键字（匹配合集名/系列名/贴纸名）"),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """获取管理端贴纸系列轻量摘要及 Top-4 预览。"""
    return list_admin_sticker_series_summary(db, collection_id=collection_id, q=q)


@router.get("/api/stickers/admin/series/{series_id}/detail", response_model=StickerSeriesResponse)
def admin_sticker_series_detail(
    series_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """获取管理端单个贴纸系列的完整贴纸列表。"""
    detail = get_admin_sticker_series_detail(db, series_id=series_id)
    if detail is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="贴纸系列不存在或已删除")
    return detail


@router.get("/api/canvases/admin/series-summary", response_model=List[CanvasSeriesSummaryResponse])
def admin_canvas_series_summary(
    collection_id: Optional[int] = Query(None, description="仅返回指定主题合集下的画布系列"),
    q: Optional[str] = Query(None, description="跨合集穿透搜索关键字（匹配合集名/系列名/套件名）"),
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """获取管理端画布系列轻量摘要及 Top-4 首选比例预览。"""
    return list_admin_canvas_series_summary(db, collection_id=collection_id, q=q)


@router.get("/api/canvases/admin/series/{series_id}/detail", response_model=CanvasSeriesResponse)
def admin_canvas_series_detail(
    series_id: int,
    current_user: User = Depends(get_current_admin),
    db: Session = Depends(get_db),
):
    """获取管理端单个画布系列的完整套件与实例列表。"""
    detail = get_admin_canvas_series_detail(db, series_id=series_id)
    if detail is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="画布系列不存在或已删除")
    return detail

