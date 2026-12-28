"""
AI 模型实时调用追踪器与安全排空自动切换协调器（纯内存态，进程重启自动清零）：
1. 追踪全部真实业务调用（日记分析 / 孩子端看图互动 / 深度素材淘金），管理员连通自检不纳入阻断；
2. 结合数据库 AiTask.status == 'running' 双源兜底，严禁热切换打断在途推理；
3. 支持排空等待自动切换（Graceful Drain & Switch）：登记待切换后立即停接新单，
   待最后一笔在途调用退出且 DB 无 running 任务时自动原子应用目标模板并唤醒调度器。
"""

import datetime
import logging
import threading
import time
import uuid
from contextlib import contextmanager
from dataclasses import dataclass
from typing import Callable, Dict, Iterator, List, Optional

from fastapi import HTTPException
from sqlalchemy.orm import Session

from ...ai_database import AISessionLocal
from ...models_ai import AiTask
from ...schemas.ai_model_profiles import (
    AiActiveModelCallDto,
    AiModelRuntimeStatusResponse,
    AiPendingModelSwitchDto,
)
from .config_service import get_or_init_config

logger = logging.getLogger("DinoRoar.ai_runtime_guard")

_PURPOSE_LABELS: Dict[str, str] = {
    "diary_analysis": "📝 日记分析",
    "photo_play": "🖼️ 孩子端看图互动",
    "material_search": "🔍 深度素材淘金",
}


@dataclass
class _ActiveCall:
    call_id: str
    purpose: str
    model_name: str
    started_mono: float


@dataclass
class _PendingSwitch:
    target_profile_key: str
    target_profile_name: str
    target_filename: str
    requested_at: str
    requested_mono: float


_LOCK = threading.RLock()
_ACTIVE_CALLS: Dict[str, _ActiveCall] = {}
_PENDING_SWITCH: Optional[_PendingSwitch] = None
_SWITCH_EXECUTING: bool = False
_SWITCH_EXECUTOR: Optional[Callable[[Session, str], None]] = None
_INTERACTIVE_WAITERS: int = 0


def register_switch_executor(executor: Callable[[Session, str], None]) -> None:
    """由模型模板服务注册排空完成后的原子切换执行函数（避免循环导入）。"""
    global _SWITCH_EXECUTOR
    with _LOCK:
        _SWITCH_EXECUTOR = executor


def _safe_notify_worker() -> None:
    try:
        from .worker import notify_ai_worker

        notify_ai_worker()
    except Exception as err:
        logger.debug(f"通知 AI Worker 失败（可忽略）: {err}")


def is_switch_draining() -> bool:
    """是否正在排空等待模型切换（为 True 时业务与调度器停接新推理）。"""
    with _LOCK:
        return _PENDING_SWITCH is not None


def has_interactive_priority_waiters() -> bool:
    """是否有前台实时互动（如单图看图互动）正在等待或执行，后台批量队列应立即让路。"""
    with _LOCK:
        return _INTERACTIVE_WAITERS > 0


@contextmanager
def request_interactive_priority() -> Iterator[None]:
    """标记前台实时互动优先插队：在途期间阻止后台 Worker 抢占下一任务，退出归零后立即唤醒。"""
    global _INTERACTIVE_WAITERS
    with _LOCK:
        _INTERACTIVE_WAITERS += 1
    try:
        yield
    finally:
        should_notify = False
        with _LOCK:
            _INTERACTIVE_WAITERS = max(0, _INTERACTIVE_WAITERS - 1)
            should_notify = _INTERACTIVE_WAITERS == 0
        if should_notify:
            _safe_notify_worker()


def get_pending_switch_key() -> str:
    with _LOCK:
        return _PENDING_SWITCH.target_profile_key if _PENDING_SWITCH is not None else ""


def _build_pending_dto_locked(now_mono: float) -> Optional[AiPendingModelSwitchDto]:
    if _PENDING_SWITCH is None:
        return None
    return AiPendingModelSwitchDto(
        target_profile_key=_PENDING_SWITCH.target_profile_key,
        target_profile_name=_PENDING_SWITCH.target_profile_name,
        target_filename=_PENDING_SWITCH.target_filename,
        requested_at=_PENDING_SWITCH.requested_at,
        wait_seconds=max(0, int(now_mono - _PENDING_SWITCH.requested_mono)),
    )


def get_runtime_status(ai_db: Session) -> AiModelRuntimeStatusResponse:
    """聚合返回纯脱敏模型运行态：内存活跃调用 + DB running 任务 + 排空待切换状态。"""
    now_mono = time.monotonic()
    cfg = get_or_init_config(ai_db)
    running_rows = (
        ai_db.query(AiTask.id, AiTask.started_at)
        .filter(AiTask.status == "running")
        .all()
    )
    running_task_count = len(running_rows)

    with _LOCK:
        active_calls: List[AiActiveModelCallDto] = [
            AiActiveModelCallDto(
                purpose=c.purpose,
                label=_PURPOSE_LABELS.get(c.purpose, c.purpose),
                model_name=c.model_name,
                elapsed_seconds=max(0, int(now_mono - c.started_mono)),
            )
            for c in sorted(_ACTIVE_CALLS.values(), key=lambda x: x.started_mono)
        ]
        pending_dto = _build_pending_dto_locked(now_mono)

    # DB 仍有 running 行但内存中无日记分析追踪时，补脱敏兜底项防漏报
    mem_diary_count = sum(1 for c in active_calls if c.purpose == "diary_analysis")
    missing_diary = max(0, running_task_count - mem_diary_count)
    now_dt = datetime.datetime.now()
    for idx in range(missing_diary):
        row = running_rows[idx] if idx < len(running_rows) else None
        elapsed = 0
        if row is not None and row.started_at is not None:
            elapsed = max(0, int((now_dt - row.started_at).total_seconds()))
        active_calls.append(
            AiActiveModelCallDto(
                purpose="diary_analysis",
                label=_PURPOSE_LABELS["diary_analysis"],
                model_name=str(cfg.model_name or ""),
                elapsed_seconds=elapsed,
            )
        )

    active_call_count = len(active_calls)
    return AiModelRuntimeStatusResponse(
        busy=(active_call_count > 0 or running_task_count > 0),
        active_call_count=active_call_count,
        running_task_count=running_task_count,
        active_calls=active_calls,
        pending_switch=pending_dto,
        active_profile_key=(getattr(cfg, "active_profile_key", "") or "").strip(),
    )


def build_model_busy_http_exception(status: AiModelRuntimeStatusResponse) -> HTTPException:
    """构造统一结构化 409 MODEL_BUSY 异常（msg 键对齐前端 apiClient.ts 拦截器）。"""
    labels = "、".join(dict.fromkeys(c.label for c in status.active_calls)) or "进行中的推理任务"
    msg = (
        f"当前有 {status.active_call_count} 个模型调用正在执行（{labels}），"
        "为避免中断在途任务，已阻止直接热切换，可选择等待当前任务完成后自动切换。"
    )
    return HTTPException(
        status_code=409,
        detail={
            "code": "MODEL_BUSY",
            "msg": msg,
            "runtime_status": status.model_dump(),
        },
    )


def schedule_pending_switch(
    target_profile_key: str,
    target_profile_name: str,
    target_filename: str,
) -> AiPendingModelSwitchDto:
    """登记（或覆盖更新）待排空自动切换目标并立即关闸停接新单。"""
    now_mono = time.monotonic()
    now_str = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    with _LOCK:
        global _PENDING_SWITCH
        _PENDING_SWITCH = _PendingSwitch(
            target_profile_key=target_profile_key,
            target_profile_name=target_profile_name,
            target_filename=target_filename,
            requested_at=now_str,
            requested_mono=now_mono,
        )
        dto = _build_pending_dto_locked(now_mono)
    _safe_notify_worker()
    return dto  # type: ignore[return-value]


def clear_pending_switch() -> bool:
    """清除待切换标记（同步切换成功时调用）。"""
    with _LOCK:
        global _PENDING_SWITCH
        existed = _PENDING_SWITCH is not None
        _PENDING_SWITCH = None
        return existed


def cancel_pending_switch(ai_db: Session) -> tuple[bool, AiModelRuntimeStatusResponse]:
    """取消排空待切换并唤醒 Worker 恢复正常任务派发。"""
    existed = clear_pending_switch()
    if existed:
        _safe_notify_worker()
    return existed, get_runtime_status(ai_db)


def on_profile_deleted(profile_key: str) -> None:
    """删除模板时，若该模板正处于待切换队列则自动取消排空并恢复派发。"""
    with _LOCK:
        global _PENDING_SWITCH
        if _PENDING_SWITCH is not None and _PENDING_SWITCH.target_profile_key == profile_key:
            _PENDING_SWITCH = None
            should_notify = True
        else:
            should_notify = False
    if should_notify:
        _safe_notify_worker()


def on_profile_renamed(old_key: str, new_key: str, new_name: str) -> None:
    """重命名模板时，若该模板正处于待切换队列则同步更新目标标识。"""
    with _LOCK:
        if _PENDING_SWITCH is not None and _PENDING_SWITCH.target_profile_key == old_key:
            _PENDING_SWITCH.target_profile_key = new_key
            _PENDING_SWITCH.target_filename = f"{new_key}.json"
            _PENDING_SWITCH.target_profile_name = new_name


def try_execute_pending_switch(
    ai_session_factory: Optional[Callable[[], Session]] = None,
) -> bool:
    """若当前内存活跃数与 DB running 数均为 0，立即原子执行排空待切换。"""
    with _LOCK:
        global _PENDING_SWITCH, _SWITCH_EXECUTING
        if _PENDING_SWITCH is None or _ACTIVE_CALLS or _SWITCH_EXECUTING:
            return False
        executor = _SWITCH_EXECUTOR
        if executor is None:
            return False
        pending = _PENDING_SWITCH
        _SWITCH_EXECUTING = True

    factory = ai_session_factory or AISessionLocal
    db = factory()
    switched = False
    should_clear = False
    try:
        running_count = int(
            db.query(AiTask.id).filter(AiTask.status == "running").count() or 0
        )
        if running_count > 0:
            return False
        executor(db, pending.target_profile_key)
        switched = True
        should_clear = True
        logger.info(f"安全排空完成，已自动切换至模型模板「{pending.target_profile_key}」。")
    except Exception as err:
        # 目标模板丢失或损坏时清除待切换，避免 Worker 永久卡死在 draining 状态
        should_clear = True
        logger.warning(f"排空自动切换执行失败（已解除排空锁）: {err}")
    finally:
        db.close()
        with _LOCK:
            if should_clear and _PENDING_SWITCH is not None and _PENDING_SWITCH.requested_at == pending.requested_at and _PENDING_SWITCH.target_profile_key == pending.target_profile_key:
                _PENDING_SWITCH = None
            _SWITCH_EXECUTING = False

    if should_clear:
        _safe_notify_worker()
    return switched


@contextmanager
def track_model_call(
    purpose: str,
    model_name: str = "",
    session_factory: Optional[Callable[[], Session]] = None,
) -> Iterator[str]:
    """包裹真实业务 LLM 调用，退出时自动检查并触发排空待切换。"""
    call_id = uuid.uuid4().hex
    with _LOCK:
        _ACTIVE_CALLS[call_id] = _ActiveCall(
            call_id=call_id,
            purpose=purpose,
            model_name=str(model_name or ""),
            started_mono=time.monotonic(),
        )
    try:
        yield call_id
    finally:
        should_try = False
        with _LOCK:
            _ACTIVE_CALLS.pop(call_id, None)
            should_try = (len(_ACTIVE_CALLS) == 0 and _PENDING_SWITCH is not None)
        if should_try:
            try_execute_pending_switch(session_factory)


def reset_runtime_guard_for_tests() -> None:
    """仅限单元测试重置内存态（严禁业务调用）。"""
    with _LOCK:
        global _PENDING_SWITCH, _SWITCH_EXECUTING, _INTERACTIVE_WAITERS
        _ACTIVE_CALLS.clear()
        _PENDING_SWITCH = None
        _SWITCH_EXECUTING = False
        _INTERACTIVE_WAITERS = 0

