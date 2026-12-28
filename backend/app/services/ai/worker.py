"""
后台单并发异步任务调度器（Worker）。
特点：
1. 提交即唤醒（asyncio.Event）+ 定时巡检；
2. 严格单并发：层 2 看图互动队列（ai_photo_play_tasks）最高优优先于日记分析与历史补跑；
3. 主机关机、超时或模型重载中（loaded != true）时任务进入 sleeping 休眠且绝不消耗重试次数；
4. 支持终止批量补跑协程与随时停止看图互动协程，绝不误杀高优实时日记任务。
"""

import asyncio
import datetime
import logging
import os
from typing import Callable, Iterable, Optional

from sqlalchemy.orm import Session

from ...ai_database import AISessionLocal
from ...database import SessionLocal
from ...models_ai import AiPhotoPlayTask, AiTask
from .config_service import get_or_init_config
from .gateway import probe_health, record_health_snapshot
from .photo_play_queue import (
    PHOTO_PLAY_COOLDOWN_MAX_SECONDS,
    compute_worker_idle_wait_seconds,
    execute_single_photo_play_task,
    has_due_task_above_priority,
    mark_due_diary_tasks_sleeping,
    mark_due_photo_play_tasks_sleeping,
    recover_interrupted_photo_play_tasks,
    select_next_worker_candidate,
)
from .runtime_guard import (
    has_interactive_priority_waiters,
    is_switch_draining,
    track_model_call,
    try_execute_pending_switch,
)

logger = logging.getLogger("DinoRoar.ai_worker")


def recover_interrupted_running_tasks(ai_db: Session) -> int:
    """容器重启或进程意外中断后自愈：复位遗留的 running 僵尸任务且不扣重试次数。"""
    count = (
        ai_db.query(AiTask)
        .filter(AiTask.status == "running")
        .update(
            {
                AiTask.status: "pending",
                AiTask.started_at: None,
                AiTask.next_run_at: None,
                AiTask.last_error: "服务重启自动恢复排队",
            },
            synchronize_session=False,
        )
    )
    if count > 0:
        ai_db.commit()
    photo_count = recover_interrupted_photo_play_tasks(ai_db)
    return int(count or 0) + photo_count


class AiTaskWorker:
    """严格单并发、可唤醒、五梯队优先级抢占、可单步测试的持久化任务调度器。"""

    def __init__(self) -> None:
        self._wake_event: Optional[asyncio.Event] = None
        self._stop_event: Optional[asyncio.Event] = None
        self._bg_task: Optional[asyncio.Task] = None
        self._last_task_source: str = "new_log"
        self._last_task_priority: int = 100
        self._active_task_id: Optional[int] = None
        self._active_task_source: Optional[str] = None
        self._active_exec_task: Optional[asyncio.Task] = None
        self._active_photo_task_id: Optional[int] = None
        self._active_photo_task_source: Optional[str] = None

    def cancel_running_tasks(self, task_ids: Iterable[int]) -> int:
        """仅中断指定的在途 admin_backfill 协程（绝不误杀高优实时日记任务）。"""
        id_set = {int(tid) for tid in task_ids}
        if (
            self._active_task_id in id_set
            and self._active_task_source == "admin_backfill"
            and self._active_exec_task is not None
            and not self._active_exec_task.done()
        ):
            self._active_exec_task.cancel()
            return 1
        return 0

    def cancel_running_photo_play_tasks(
        self,
        task_ids: Iterable[int],
        admin_backfill_only: bool = False,
    ) -> int:
        """中断指定的在途看图互动协程（admin_backfill_only=True 时绝不误杀手动/自动任务）。"""
        id_set = {int(tid) for tid in task_ids}
        if admin_backfill_only and self._active_photo_task_source != "admin_backfill":
            return 0
        if (
            self._active_photo_task_id in id_set
            and self._active_exec_task is not None
            and not self._active_exec_task.done()
        ):
            self._active_exec_task.cancel()
            return 1
        return 0

    def _ensure_events(self) -> None:
        if self._wake_event is None:
            self._wake_event = asyncio.Event()
        if self._stop_event is None:
            self._stop_event = asyncio.Event()

    def notify(self) -> None:
        """在日记提交、看图入队或手动补跑后立刻唤醒调度循环。"""
        if self._wake_event is not None:
            self._wake_event.set()

    def start(self) -> None:
        """在 FastAPI lifespan 启动阶段拉起后台调度循环。"""
        if os.environ.get("DINOROAR_DISABLE_AI_WORKER") == "1":
            logger.info("AI 调度器: 检测到 DINOROAR_DISABLE_AI_WORKER=1，已跳过启动。")
            return
        if self._bg_task is not None and not self._bg_task.done():
            return
        self._ensure_events()
        self._stop_event.clear()
        self._bg_task = asyncio.create_task(self.run_loop(), name="dinoroar-ai-worker")
        logger.info("AI 调度器: 后台单并发任务循环已启动。")

    async def stop(self) -> None:
        """在 FastAPI lifespan 关闭阶段优雅停止调度循环。"""
        if self._stop_event is not None:
            self._stop_event.set()
        if self._wake_event is not None:
            self._wake_event.set()
        if self._bg_task is not None:
            try:
                await asyncio.wait_for(self._bg_task, timeout=5.0)
            except (asyncio.TimeoutError, asyncio.CancelledError):
                self._bg_task.cancel()
            self._bg_task = None
            logger.info("AI 调度器: 已优雅停止。")

    async def _run_claimed_photo_task(
        self,
        photo_task_id: int,
        main_session_factory: Callable[[], Session],
        ai_session_factory: Callable[[], Session],
    ) -> str:
        main_db = main_session_factory()
        ai_db = ai_session_factory()
        try:
            ptask = ai_db.query(AiPhotoPlayTask).filter(AiPhotoPlayTask.id == photo_task_id).first()
            cfg = get_or_init_config(ai_db)
            if ptask is None or ptask.status == "cancelled":
                return "photo_cancelled"
            exec_task = asyncio.create_task(execute_single_photo_play_task(main_db, ai_db, ptask, cfg))
            self._active_photo_task_id = photo_task_id
            self._active_photo_task_source = str(getattr(ptask, "source", None) or "child_manual")
            self._active_exec_task = exec_task
            try:
                return await exec_task
            except asyncio.CancelledError:
                if self._stop_event is not None and self._stop_event.is_set():
                    raise
                logger.info(f"看图互动任务已响应主动停止 (photo_task_id={photo_task_id})")
                return "photo_cancelled"
        except Exception as err:
            logger.exception(f"看图互动任务执行异常 (photo_task_id={photo_task_id}): {err}")
            ai_db.rollback()
            ptask = ai_db.query(AiPhotoPlayTask).filter(AiPhotoPlayTask.id == photo_task_id).first()
            if ptask is not None and ptask.status != "cancelled":
                ptask.status = "failed"
                ptask.result_message = "刚才走神出错了，稍后再试试吧"
                ptask.finished_at = datetime.datetime.now()
                ai_db.add(ptask)
                ai_db.commit()
            return "photo_failed"
        finally:
            self._active_photo_task_id = None
            self._active_photo_task_source = None
            self._active_exec_task = None
            main_db.close()
            ai_db.close()

    async def process_once(
        self,
        main_session_factory: Callable[[], Session] = SessionLocal,
        ai_session_factory: Callable[[], Session] = AISessionLocal,
    ) -> str:
        """执行单轮调度：五梯队单并发（T1 200 > T2 100 > T3 60 > T4 10 > T5 5）。"""
        from .analyzer import analyze_diary_task

        if is_switch_draining():
            try_execute_pending_switch(ai_session_factory)
            if is_switch_draining():
                return "draining"
        if has_interactive_priority_waiters():
            return "yielding"

        guard_cm = None
        claimed_photo_id: Optional[int] = None
        task_id: Optional[int] = None
        ai_db = ai_session_factory()
        try:
            cfg = get_or_init_config(ai_db)
            if not cfg.enabled:
                return "disabled"
            now = datetime.datetime.now()
            photo_task, diary_task = select_next_worker_candidate(ai_db, cfg, now)
            if photo_task is None and diary_task is None:
                return "idle"

            if not (cfg.base_url or "").strip() or not (cfg.model_name or "").strip():
                if photo_task is not None:
                    mark_due_photo_play_tasks_sleeping(ai_db, cfg, now, "尚未配置接口地址或模型名称")
                else:
                    mark_due_diary_tasks_sleeping(ai_db, cfg, now, "尚未配置接口地址或模型名称")
                return "sleeping"

            health = await probe_health(cfg.base_url, timeout=3.0)
            record_health_snapshot(cfg.base_url, health)
            if is_switch_draining():
                try_execute_pending_switch(ai_session_factory)
                if is_switch_draining():
                    return "draining"
            if not health["online"] or not health["loaded"]:
                reason = health.get("error") or "模型正在加载中"
                if photo_task is not None:
                    mark_due_photo_play_tasks_sleeping(ai_db, cfg, now, reason)
                else:
                    mark_due_diary_tasks_sleeping(ai_db, cfg, now, reason)
                return "sleeping"
            if health.get("busy"):
                if photo_task is not None:
                    photo_task.next_run_at = now + datetime.timedelta(seconds=5)
                    photo_task.result_message = "主机正在处理其它任务，稍后自动继续"
                    ai_db.add(photo_task)
                elif diary_task is not None:
                    diary_task.next_run_at = now + datetime.timedelta(seconds=10)
                    diary_task.last_error = "主机正在处理其它任务，稍后自动重试"
                    ai_db.add(diary_task)
                ai_db.commit()
                return "busy"

            if photo_task is not None:
                photo_task.status = "running"
                photo_task.started_at = now
                p_src = str(getattr(photo_task, "source", None) or "child_manual")
                self._last_task_source = f"photo_{p_src}"
                self._last_task_priority = int(getattr(photo_task, "priority", 200) or 200)
                ai_db.add(photo_task)
                ai_db.commit()
                claimed_photo_id = int(photo_task.id)
            else:
                guard_cm = track_model_call("diary_analysis", str(cfg.model_name or ""), session_factory=ai_session_factory)
                guard_cm.__enter__()
                if is_switch_draining():
                    guard_cm.__exit__(None, None, None)
                    guard_cm = None
                    return "draining"
                if has_interactive_priority_waiters():
                    guard_cm.__exit__(None, None, None)
                    guard_cm = None
                    return "yielding"
                diary_task.status = "running"  # type: ignore[union-attr]
                diary_task.started_at = now  # type: ignore[union-attr]
                self._last_task_source = diary_task.source  # type: ignore[union-attr]
                self._last_task_priority = int(getattr(diary_task, "priority", 100) or 100)  # type: ignore[union-attr]
                ai_db.add(diary_task)
                ai_db.commit()
                task_id = diary_task.id  # type: ignore[union-attr]
        except BaseException:
            if guard_cm is not None:
                guard_cm.__exit__(None, None, None)
            raise
        finally:
            ai_db.close()

        if claimed_photo_id is not None:
            return await self._run_claimed_photo_task(claimed_photo_id, main_session_factory, ai_session_factory)

        main_db = main_session_factory()
        ai_db = ai_session_factory()
        try:
            task = ai_db.query(AiTask).filter(AiTask.id == task_id).first()
            cfg = get_or_init_config(ai_db)
            if task is None:
                return "idle"
            exec_task = asyncio.create_task(analyze_diary_task(main_db=main_db, ai_db=ai_db, task=task, cfg=cfg))
            self._active_task_id = task_id
            self._active_task_source = task.source
            self._active_exec_task = exec_task
            try:
                outcome = await exec_task
            except asyncio.CancelledError:
                if self._stop_event is not None and self._stop_event.is_set():
                    raise
                logger.info(f"AI 任务已响应管理员手动终止 (task_id={task_id})")
                return "cancelled"
            finish_now = datetime.datetime.now()
            ai_db.refresh(task)
            if task.status == "cancelled":
                return "cancelled"
            if outcome.ok:
                task.status, task.finished_at, task.last_error = "completed", finish_now, None
                ai_db.add(task)
                ai_db.commit()
                return "completed"
            if getattr(outcome, "superseded", False):
                task.status, task.finished_at = "superseded", finish_now
                task.last_error = outcome.error_message or "已被更新后的图文内容替代"
                ai_db.add(task)
                ai_db.commit()
                return "superseded"
            if outcome.error_category in ("offline", "loading"):
                task.status = "sleeping"
                task.next_run_at = finish_now + datetime.timedelta(seconds=max(15, int(cfg.offline_probe_interval_seconds)))
                task.last_error = outcome.error_message
                ai_db.add(task)
                ai_db.commit()
                return "sleeping"
            task.retry_count = int(task.retry_count or 0) + 1
            task.last_error = outcome.error_message
            if task.retry_count < int(task.max_retries or 3):
                task.status = "pending"
                task.next_run_at = finish_now + datetime.timedelta(seconds=min(300, 15 * (2 ** (task.retry_count - 1))))
                res_code = "retried"
            else:
                task.status, task.finished_at, res_code = "failed", finish_now, "failed"
            ai_db.add(task)
            ai_db.commit()
            return res_code
        except Exception as err:
            logger.exception(f"AI 任务执行意外异常 (task_id={task_id}): {err}")
            ai_db.rollback()
            task = ai_db.query(AiTask).filter(AiTask.id == task_id).first()
            if task is not None:
                task.retry_count = int(task.retry_count or 0) + 1
                task.last_error = f"内部异常: {type(err).__name__}"
                if task.retry_count < int(task.max_retries or 3):
                    task.status = "pending"
                    task.next_run_at = datetime.datetime.now() + datetime.timedelta(seconds=30)
                else:
                    task.status, task.finished_at = "failed", datetime.datetime.now()
                ai_db.add(task)
                ai_db.commit()
            return "failed"
        finally:
            self._active_task_id = self._active_task_source = self._active_exec_task = None
            main_db.close()
            ai_db.close()
            if guard_cm is not None:
                guard_cm.__exit__(None, None, None)

    async def _sleep_interruptible(self, seconds: float) -> None:
        self._ensure_events()
        self._wake_event.clear()
        try:
            await asyncio.wait_for(self._wake_event.wait(), timeout=max(0.5, seconds))
        except asyncio.TimeoutError:
            pass

    async def _cooldown_sleep(self, seconds: float) -> None:
        self._ensure_events()
        try:
            await asyncio.wait_for(self._stop_event.wait(), timeout=max(0.0, seconds))
        except asyncio.TimeoutError:
            pass

    async def _cooldown_interruptible_above(
        self, total_cd: int, base_cd: int, interrupt_min_priority: int
    ) -> None:
        """可打断冷却：一旦出现优先级 >= interrupt_min_priority 的到期任务立刻插队。"""
        base = max(0, min(total_cd, base_cd))
        if base > 0:
            await self._cooldown_sleep(base)
        remain = max(0, total_cd - base)
        deadline = asyncio.get_running_loop().time() + remain
        while remain > 0 and not self._stop_event.is_set():
            await self._sleep_interruptible(remain)
            if self._stop_event.is_set():
                break
            ai_db = AISessionLocal()
            try:
                cfg = get_or_init_config(ai_db)
                if has_due_task_above_priority(ai_db, cfg, datetime.datetime.now(), interrupt_min_priority):
                    return
            except Exception:
                pass
            finally:
                ai_db.close()
            remain = max(0.0, deadline - asyncio.get_running_loop().time())

    def _compute_idle_wait_seconds(self) -> float:
        ai_db = AISessionLocal()
        try:
            return compute_worker_idle_wait_seconds(ai_db)
        except Exception:
            return 30.0
        finally:
            ai_db.close()

    async def run_loop(self) -> None:
        self._ensure_events()
        try:
            init_ai_db = AISessionLocal()
            try:
                recovered = recover_interrupted_running_tasks(init_ai_db)
                if recovered > 0:
                    logger.info(f"AI 调度器: 已自动恢复 {recovered} 个因重启中断的 running 任务。")
            finally:
                init_ai_db.close()
        except Exception as rec_err:
            logger.warning(f"AI 调度器: 启动自愈 running 任务失败（已忽略）: {rec_err}")

        while not self._stop_event.is_set():
            try:
                result = await self.process_once()
            except Exception as loop_err:
                logger.exception(f"AI 调度循环异常: {loop_err}")
                result = "failed"
            if self._stop_event.is_set():
                break

            ai_db = AISessionLocal()
            try:
                cfg = get_or_init_config(ai_db)
                normal_cd, backfill_cd, probe_interval = int(cfg.normal_cooldown_seconds), int(cfg.backfill_cooldown_seconds), int(cfg.offline_probe_interval_seconds)
            finally:
                ai_db.close()

            if result in ("photo_completed", "photo_retried", "photo_failed"):
                if self._last_task_source == "photo_child_manual":
                    cd = min(PHOTO_PLAY_COOLDOWN_MAX_SECONDS, normal_cd)
                    if cd > 0:
                        await self._cooldown_sleep(cd)
                elif self._last_task_source == "photo_auto_diary" and normal_cd > 0:
                    await self._cooldown_interruptible_above(normal_cd, min(1, normal_cd), 100)
                elif self._last_task_source == "photo_admin_backfill" and backfill_cd > 0:
                    await self._cooldown_interruptible_above(backfill_cd, min(1, backfill_cd), 10)
            elif result in ("photo_cancelled", "cancelled", "superseded"):
                continue
            elif result in ("photo_sleeping", "sleeping"):
                await self._sleep_interruptible(min(probe_interval, 60))
            elif result in ("completed", "retried", "failed"):
                if self._last_task_source == "admin_backfill" and backfill_cd > 0:
                    await self._cooldown_interruptible_above(backfill_cd, min(backfill_cd, normal_cd), 60)
                elif normal_cd > 0:
                    await self._cooldown_interruptible_above(normal_cd, min(1, normal_cd), 200)
            elif result == "yielding": await self._sleep_interruptible(1.0)
            elif result == "busy": await self._cooldown_sleep(5)
            elif result == "draining": await self._sleep_interruptible(2.0)
            else: await self._sleep_interruptible(self._compute_idle_wait_seconds())


ai_worker = AiTaskWorker()

def notify_ai_worker() -> None:
    ai_worker.notify()

def cancel_running_backfill_tasks(task_ids: Iterable[int]) -> int:
    return ai_worker.cancel_running_tasks(task_ids)

def cancel_running_photo_play_tasks(
    task_ids: Iterable[int], admin_backfill_only: bool = False
) -> int:
    return ai_worker.cancel_running_photo_play_tasks(task_ids, admin_backfill_only=admin_backfill_only)
