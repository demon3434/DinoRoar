"""
Web Admin 服务器多模型配置模板库（独立 JSON 文件）管理路由。
全部路由强制 Depends(get_current_admin) 鉴权，严禁下发任何明文 API Key。
"""

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from ..ai_database import get_ai_db
from ..auth import get_current_admin
from ..database import get_db
from ..models import User
from ..schemas.ai import AiConnectionTestResponse, AiModelProfileActivateResponse
from ..schemas.ai_model_profiles import (
    AiModelProfileActivateRequest,
    AiModelProfileDeleteResponse,
    AiModelProfileDraftTestRequest,
    AiModelProfileDto,
    AiModelProfileListResponse,
    AiModelProfilePinRequest,
    AiModelProfileSaveRequest,
    AiModelProfileTestRequest,
    AiModelProfileUpdateRequest,
    AiModelRuntimeStatusResponse,
    AiPendingSwitchCancelResponse,
)
from ..services.ai.model_profile_service import (
    activate_model_profile,
    delete_model_profile,
    list_model_profiles,
    save_model_profile,
    set_model_profile_pinned,
    test_model_profile_connection,
    test_model_profile_draft,
    update_model_profile,
)
from ..services.ai.runtime_guard import cancel_pending_switch, get_runtime_status
from ..services.ai.worker import notify_ai_worker

router = APIRouter(prefix="/api/admin/ai/model-profiles", tags=["Admin AI Model Profiles"])


@router.get("", response_model=AiModelProfileListResponse)
def get_admin_ai_model_profiles(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """实时浏览服务器数据目录下的全部模型配置模板、脱敏差异与实时运行态。"""
    return list_model_profiles(ai_db)


@router.get("/runtime-status", response_model=AiModelRuntimeStatusResponse)
def get_admin_ai_model_runtime_status(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """显式前置注册：查询当前是否有在途业务模型调用及安全排空待切换状态。"""
    return get_runtime_status(ai_db)


@router.delete("/pending-switch", response_model=AiPendingSwitchCancelResponse)
def delete_admin_ai_pending_switch(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """显式前置注册：取消排队等待中的模型切换并恢复调度器派发。"""
    cancelled, status = cancel_pending_switch(ai_db)
    msg = "已取消待切换队列，恢复正常任务调度" if cancelled else "当前没有待执行的排空切换"
    return AiPendingSwitchCancelResponse(cancelled=cancelled, message=msg, runtime_status=status)


@router.post("/test-draft", response_model=AiConnectionTestResponse)
async def post_admin_ai_model_profile_test_draft(
    payload: AiModelProfileDraftTestRequest,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """显式前置注册：使用编辑器未保存草稿执行隔离试连（严禁借用线上其他模型密钥）。"""
    return await test_model_profile_draft(ai_db, payload)


@router.post("", response_model=AiModelProfileDto)
def post_admin_ai_model_profile(
    payload: AiModelProfileSaveRequest,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """新建、克隆或固化运行态为独立 JSON 模板文件（可选 apply_immediately 与 apply_mode）。"""
    res = save_model_profile(ai_db, payload)
    if payload.apply_immediately and not res.pending_switch_queued:
        notify_ai_worker()
    return res


@router.put("/{profile_key}", response_model=AiModelProfileDto)
def put_admin_ai_model_profile(
    profile_key: str,
    payload: AiModelProfileUpdateRequest,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """编辑任意已激活或未激活模型模板全部参数，支持安全重命名与安全立即生效/排空生效。"""
    res = update_model_profile(ai_db, profile_key, payload)
    if payload.apply_immediately and not res.pending_switch_queued:
        notify_ai_worker()
    return res


@router.patch("/{profile_key}/pin", response_model=AiModelProfileDto)
def patch_admin_ai_model_profile_pin(
    profile_key: str,
    payload: AiModelProfilePinRequest,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """一键切换模板常用置顶标记（不改动密钥或运行态配置，不触发漂移告警）。"""
    return set_model_profile_pinned(ai_db, profile_key, payload.pinned)


@router.post("/{profile_key}/activate", response_model=AiModelProfileActivateResponse)
def post_admin_ai_model_profile_activate(
    profile_key: str,
    payload: AiModelProfileActivateRequest = AiModelProfileActivateRequest(),
    admin: User = Depends(get_current_admin),
    main_db: Session = Depends(get_db),
    ai_db: Session = Depends(get_ai_db),
):
    """安全切换模型模板（默认 strict 遇忙返 409，传 queue 则停接新单排空后自动切换）。"""
    res = activate_model_profile(main_db, ai_db, profile_key, switch_mode=payload.switch_mode)
    if res.switch_status == "applied":
        notify_ai_worker()
    return res


@router.post("/{profile_key}/test", response_model=AiConnectionTestResponse)
async def post_admin_ai_model_profile_test(
    profile_key: str,
    payload: AiModelProfileTestRequest = AiModelProfileTestRequest(),
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """在不切换线上配置的前提下，使用指定模板自身参数与真实密钥执行隔离试连。"""
    return await test_model_profile_connection(ai_db, profile_key, timeout_seconds=payload.timeout_seconds)


@router.delete("/{profile_key}", response_model=AiModelProfileDeleteResponse)
def delete_admin_ai_model_profile(
    profile_key: str,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """删除服务器指定模型模板文件（若为当前激活模板仅清空激活标记，若在待切换队列则取消排空）。"""
    return delete_model_profile(ai_db, profile_key)
