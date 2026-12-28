"""
Web Admin「写作伙伴（AI 服务）」配置管理、白名单、历史静默补跑与脱敏运维看板路由。
全路由强制 Depends(get_current_admin) 鉴权，严禁泄露 API Key 明文与任何日记内容。
"""

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.orm import Session

from ..ai_database import get_ai_db
from ..auth import get_current_admin
from ..database import get_db
from ..models import User
from ..schemas.ai import (
    AiBackfillActionResponse,
    AiBackfillStartRequest,
    AiConnectionTestRequest,
    AiConnectionTestResponse,
    AiMetricsDashboardResponse,
    AiServiceConfigResponse,
    AiServiceConfigUpdateRequest,
    AiUserPoliciesUpdateRequest,
    AiUserPolicyItemDto,
)
from ..schemas.ai_photo import (
    AiPhotoPlayBackfillActionResponse,
    AiPhotoPlayBackfillStartRequest,
)
from ..services.ai.config_service import (
    serialize_service_config,
    update_child_policies,
    update_service_config,
)
from ..services.ai.gateway import run_connection_test
from ..services.ai.metrics_service import build_ai_metrics_dashboard
from ..services.ai.photo_play_backfill_service import (
    AdminPhotoPlayBackfillAlreadyRunningError,
    cancel_admin_photo_play_backfill,
    pause_admin_photo_play_backfill,
    resume_admin_photo_play_backfill,
    start_admin_photo_play_backfill,
)
from ..services.ai.task_queue import (
    AdminBackfillAlreadyRunningError,
    cancel_admin_backfill,
    pause_admin_backfill,
    resume_admin_backfill,
    start_admin_backfill,
)
from ..services.ai.worker import notify_ai_worker

router = APIRouter(prefix="/api/admin/ai", tags=["Admin AI"])


@router.get("/config", response_model=AiServiceConfigResponse)
def get_admin_ai_config(
    admin: User = Depends(get_current_admin),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """获取 AI 服务配置（API Key 脱敏）、成长风格预设及孩子账号白名单。"""
    return serialize_service_config(main_db, ai_db)


@router.put("/config", response_model=AiServiceConfigResponse)
def put_admin_ai_config(
    payload: AiServiceConfigUpdateRequest,
    admin: User = Depends(get_current_admin),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """更新 AI 连接参数、伙伴名称、激励规则与任务调度限流策略。"""
    update_service_config(ai_db, payload)
    notify_ai_worker()
    return serialize_service_config(main_db, ai_db)


@router.put("/policies", response_model=list[AiUserPolicyItemDto])
def put_admin_ai_policies(
    payload: AiUserPoliciesUpdateRequest,
    admin: User = Depends(get_current_admin),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """批量保存适用孩子账号白名单与单账号成长风格覆盖。"""
    return update_child_policies(main_db, ai_db, payload)


@router.post("/test-connection", response_model=AiConnectionTestResponse)
async def post_admin_ai_test_connection(
    payload: AiConnectionTestRequest = AiConnectionTestRequest(),
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """一键连通性自检（探测 /health 并发送最小鉴权对话）。"""
    return await run_connection_test(ai_db, payload)


@router.get("/metrics", response_model=AiMetricsDashboardResponse)
async def get_admin_ai_metrics(
    admin: User = Depends(get_current_admin),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """获取纯脱敏 AI 运维简易看板数据（严禁返回任何日记正文或批改文案）。"""
    return await build_ai_metrics_dashboard(main_db, ai_db)


@router.post("/backfill/start", response_model=AiBackfillActionResponse)
def post_admin_ai_backfill_start(
    payload: AiBackfillStartRequest,
    admin: User = Depends(get_current_admin),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """按时间范围或全量启动历史老日记低优先级静默补跑（跨浏览器全局互斥）。"""
    try:
        res = start_admin_backfill(
            main_db=main_db,
            ai_db=ai_db,
            scope=payload.scope,
            days=payload.days,
            user_ids=payload.user_ids,
            template_mode=payload.template_mode,
            template_id=payload.template_id,
            clear_photo_plays=payload.clear_photo_plays,
        )
    except AdminBackfillAlreadyRunningError as err:
        raise HTTPException(status_code=409, detail=err.message) from err
    if res["enqueued_count"] > 0:
        notify_ai_worker()
    return AiBackfillActionResponse(**res)


@router.post("/backfill/pause", response_model=AiBackfillActionResponse)
def post_admin_ai_backfill_pause(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """暂停历史老日记低优先级静默补跑（不影响新日记分析）。"""
    return AiBackfillActionResponse(**pause_admin_backfill(ai_db))


@router.post("/backfill/resume", response_model=AiBackfillActionResponse)
def post_admin_ai_backfill_resume(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """恢复历史老日记低优先级静默补跑。"""
    res = resume_admin_backfill(ai_db)
    notify_ai_worker()
    return AiBackfillActionResponse(**res)


@router.post("/backfill/cancel", response_model=AiBackfillActionResponse)
def post_admin_ai_backfill_cancel(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """彻底终止当前管理员批量补跑批次（不影响高优实时日记与单图互动）。"""
    res = cancel_admin_backfill(ai_db)
    notify_ai_worker()
    return AiBackfillActionResponse(**res)


@router.post("/photo-plays/backfill/start", response_model=AiPhotoPlayBackfillActionResponse)
def post_admin_ai_photo_plays_backfill_start(
    payload: AiPhotoPlayBackfillStartRequest,
    admin: User = Depends(get_current_admin),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """管理员按条件低优静默触发层 2「逗一逗小恐龙」批量补跑（跨浏览器全局互斥）。"""
    try:
        res = start_admin_photo_play_backfill(
            main_db=main_db,
            ai_db=ai_db,
            mode=payload.mode,
            play_modes=payload.play_modes,
            days=payload.days,
            user_ids=payload.user_ids,
            log_uuid=payload.log_uuid,
            template_mode=payload.template_mode,
            template_id=payload.template_id,
            skip_comfort=payload.skip_comfort,
        )
    except AdminPhotoPlayBackfillAlreadyRunningError as err:
        raise HTTPException(status_code=409, detail=err.message) from err
    if res["enqueued_count"] > 0:
        notify_ai_worker()
    return AiPhotoPlayBackfillActionResponse(**res)


@router.post("/photo-plays/backfill/pause", response_model=AiPhotoPlayBackfillActionResponse)
def post_admin_ai_photo_plays_backfill_pause(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """暂停管理员批量看图互动补跑（不影响孩子手动点选与写日记自动触发）。"""
    return AiPhotoPlayBackfillActionResponse(**pause_admin_photo_play_backfill(ai_db))


@router.post("/photo-plays/backfill/resume", response_model=AiPhotoPlayBackfillActionResponse)
def post_admin_ai_photo_plays_backfill_resume(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """恢复管理员批量看图互动补跑。"""
    res = resume_admin_photo_play_backfill(ai_db)
    notify_ai_worker()
    return AiPhotoPlayBackfillActionResponse(**res)


@router.post("/photo-plays/backfill/cancel", response_model=AiPhotoPlayBackfillActionResponse)
def post_admin_ai_photo_plays_backfill_cancel(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """终止当前管理员批量看图互动补跑批次（不影响孩子手动与自动触发任务）。"""
    res = cancel_admin_photo_play_backfill(ai_db)
    notify_ai_worker()
    return AiPhotoPlayBackfillActionResponse(**res)

