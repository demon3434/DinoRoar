"""
层 2 单图按需多花样看图互动路由模块（挂载于 /api/ai）。
严格按 current_user.id 校验归属；停用白名单账号（策略 B）可继续只读查看已缓存历史花样。
"""

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from ..ai_database import get_ai_db
from ..auth import get_current_user
from ..database import get_db
from ..models import User
from ..schemas.ai_photo import (
    AiPhotoPlayCancelResponse,
    AiPhotoPlayRequest,
    AiPhotoPlayResponse,
    AiPhotoPlaysListResponse,
    AiPhotoPlaysSyncResponse,
    PhotoPlayMode,
)
from ..services.ai.photo_play_helpers import sync_user_photo_plays
from ..services.ai.photo_play_queue import (
    cancel_attachment_photo_play_tasks,
    cancel_log_photo_play_tasks,
    cancel_photo_play_mode_task,
    enqueue_or_get_photo_play,
    list_attachment_photo_plays_with_tasks,
)

router = APIRouter()


@router.get("/photos/sync", response_model=AiPhotoPlaysSyncResponse)
def sync_child_photo_plays(
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """全量同步本人存活照片的互动缓存（供 Android L3 Room 离线秒开）。"""
    return sync_user_photo_plays(main_db=main_db, ai_db=ai_db, user_id=current_user.id)


@router.get("/photos/{attachment_uuid}/plays", response_model=AiPhotoPlaysListResponse)
def get_attachment_photo_plays(
    attachment_uuid: str,
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """只读查询指定照片已缓存的全部看图互动花样及当前队列任务状态。"""
    return list_attachment_photo_plays_with_tasks(
        main_db=main_db,
        ai_db=ai_db,
        user_id=current_user.id,
        attachment_uuid=attachment_uuid,
    )


@router.post("/photos/{attachment_uuid}/play", response_model=AiPhotoPlayResponse)
def trigger_attachment_photo_play(
    attachment_uuid: str,
    payload: AiPhotoPlayRequest,
    current_user: User = Depends(get_current_user),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """触发单张照片指定花样互动：默认缓存命中秒返，未命中/重刷幂等入队异步执行。"""
    return enqueue_or_get_photo_play(
        main_db=main_db,
        ai_db=ai_db,
        user_id=current_user.id,
        attachment_uuid=attachment_uuid,
        play_mode=payload.play_mode,
        force_refresh=bool(payload.force_refresh),
        template_mode=payload.template_mode,
        template_id=payload.template_id,
    )


@router.delete("/photos/{attachment_uuid}/play-tasks/{play_mode}", response_model=AiPhotoPlayCancelResponse)
def cancel_single_photo_play_task(
    attachment_uuid: str,
    play_mode: PhotoPlayMode,
    current_user: User = Depends(get_current_user),
    ai_db: Session = Depends(get_ai_db),
):
    """停止并清除指定照片单个花样的排队或运行中任务。"""
    return cancel_photo_play_mode_task(
        ai_db=ai_db, user_id=current_user.id, attachment_uuid=attachment_uuid, play_mode=play_mode
    )


@router.delete("/photos/{attachment_uuid}/play-tasks", response_model=AiPhotoPlayCancelResponse)
def cancel_all_tasks_for_photo(
    attachment_uuid: str,
    current_user: User = Depends(get_current_user),
    ai_db: Session = Depends(get_ai_db),
):
    """一键停止并清除指定照片的全部排队或运行中花样任务。"""
    return cancel_attachment_photo_play_tasks(
        ai_db=ai_db, user_id=current_user.id, attachment_uuid=attachment_uuid
    )


@router.delete("/photos/logs/{log_uuid}/play-tasks", response_model=AiPhotoPlayCancelResponse)
def cancel_all_photo_tasks_for_log(
    log_uuid: str,
    current_user: User = Depends(get_current_user),
    ai_db: Session = Depends(get_ai_db),
):
    """一键停止并清除指定日记下全部看图互动排队任务（专供配额拦截一键解堵）。"""
    return cancel_log_photo_play_tasks(
        ai_db=ai_db, user_id=current_user.id, log_uuid=log_uuid
    )
