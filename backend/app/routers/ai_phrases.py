"""
孩子端好词好句本独立 API 路由（由 ai_child.py 挂载，严格按 current_user.id 隔离）。
停用白名单账号（策略 B）同样可正常查阅、筛选、同步、收藏与移除历史词句。
"""

from typing import Optional

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from ..ai_database import get_ai_db
from ..auth import get_current_user
from ..database import get_db
from ..models import User
from ..schemas.ai_phrases import (
    AiGoldenPhraseDeleteResponse,
    AiGoldenPhraseFavoriteRequest,
    AiGoldenPhraseItemDto,
    AiGoldenPhrasePageResponse,
    AiGoldenPhraseSyncResponse,
    PhraseSortBy,
)
from ..services.ai.phrase_service import (
    query_golden_phrases,
    set_phrase_favorite,
    soft_remove_phrase,
    sync_all_golden_phrases,
)

router = APIRouter(tags=["Companion"])


@router.get("/golden-phrases", response_model=AiGoldenPhrasePageResponse)
def get_child_golden_phrases(
    page: int = Query(1, ge=1),
    limit: int = Query(20, ge=1, le=100),
    query: Optional[str] = Query(None),
    category: Optional[str] = Query(None),
    canonical_category: Optional[str] = Query(None),
    source_type: Optional[str] = Query(None),
    phrase_kind: Optional[str] = Query(None),
    theme: Optional[str] = Query(None),
    emotion_arc: Optional[str] = Query(None),
    sort: PhraseSortBy = Query("diary_date_desc"),
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """分页浏览、四维联动筛选与近义词检索当前孩子的好词好句本。"""
    return query_golden_phrases(
        main_db=main_db,
        ai_db=ai_db,
        user_id=current_user.id,
        page=page,
        limit=limit,
        query=query,
        category=category,
        canonical_category=canonical_category,
        source_type=source_type,
        phrase_kind=phrase_kind,
        theme=theme,
        emotion_arc=emotion_arc,
        sort=sort,
    )


@router.get("/golden-phrases/sync", response_model=AiGoldenPhraseSyncResponse)
def sync_child_golden_phrases(
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """供 Android L3 缓存与灵感盲盒全量拉取本人未隐藏好词好句（突破百条截断）。"""
    return sync_all_golden_phrases(
        main_db=main_db,
        ai_db=ai_db,
        user_id=current_user.id,
    )


@router.patch("/golden-phrases/{phrase_id}/favorite", response_model=AiGoldenPhraseItemDto)
def patch_child_golden_phrase_favorite(
    phrase_id: int,
    payload: AiGoldenPhraseFavoriteRequest,
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """切换单条好词好句收藏星标状态。"""
    return set_phrase_favorite(
        main_db=main_db,
        ai_db=ai_db,
        user_id=current_user.id,
        phrase_id=phrase_id,
        is_favorite=payload.is_favorite,
    )


@router.delete("/golden-phrases/{phrase_id}", response_model=AiGoldenPhraseDeleteResponse)
def delete_child_golden_phrase(
    phrase_id: int,
    current_user: User = Depends(get_current_user),
    ai_db: Session = Depends(get_ai_db),
):
    """软移除单条不喜欢的词句（保留防重跑哨兵，不影响原日记正文）。"""
    return soft_remove_phrase(
        ai_db=ai_db,
        user_id=current_user.id,
        phrase_id=phrase_id,
    )

