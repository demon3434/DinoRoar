import os
import re
import datetime
import logging
from typing import List, Optional
from sqlalchemy import or_, and_, desc
from sqlalchemy.orm import Session, selectinload
from ..models import Log, Attachment, User, Person, PersonCategory, DinoConfig
from ..schemas import LogSyncPayload

logger = logging.getLogger("DinoRoar.logs")

def sync_logs_service(db: Session, current_user: User, payload: LogSyncPayload) -> List[Log]:
    deleted_log_uuids: List[str] = []
    ai_enqueue_items: List[tuple[str, str, str]] = []
    from .ai.task_queue import compute_log_text_hash

    # 1. Process client deletions (Hard Delete)
    if payload.deleted_uuids:
        to_delete = db.query(Log).filter(
            Log.uuid.in_(payload.deleted_uuids),
            Log.user_id == current_user.id
        ).all()
        
        for log in to_delete:
            deleted_log_uuids.append(log.uuid)
            for attachment in log.attachments:
                if os.path.exists(attachment.file_path):
                    try:
                        os.remove(attachment.file_path)
                    except Exception:
                        pass
            db.delete(log)
        db.commit()

    # 2. Process client additions/updates (按 incident_date 正序排列，保证先写的离线日记优先占满每日加倍限额)
    ordered_logs = sorted(
        payload.logs,
        key=lambda x: (
            x.incident_date.replace(tzinfo=None)
            if (x.incident_date and x.incident_date.tzinfo is not None)
            else (x.incident_date or datetime.datetime.max)
        ),
    )
    for log_data in ordered_logs:
        existing_log = db.query(Log).filter(
            Log.uuid == log_data.uuid,
            Log.user_id == current_user.id
        ).first()

        associated_persons = []
        if log_data.person_uuids:
            associated_persons = db.query(Person).filter(
                Person.uuid.in_(log_data.person_uuids),
                Person.user_id == current_user.id
            ).all()

        if existing_log:
            if existing_log.version > log_data.version:
                logger.warning(f"Sync conflict: Server version ({existing_log.version}) is higher than client base version ({log_data.version}) for UUID {log_data.uuid}. Skipping client update.")
                continue

            client_updated_at = log_data.updated_at
            if client_updated_at and client_updated_at.tzinfo is not None:
                client_updated_at = client_updated_at.replace(tzinfo=None)
                
            db_updated_at = existing_log.updated_at
            if db_updated_at and db_updated_at.tzinfo is not None:
                db_updated_at = db_updated_at.replace(tzinfo=None)

            if db_updated_at and client_updated_at and db_updated_at > client_updated_at:
                logger.info(f"Sync logs LWW: Skipped stale client update for UUID {log_data.uuid}")
                continue

            old_text_hash = compute_log_text_hash(
                existing_log.title, existing_log.content, existing_log.own_thoughts
            )
            existing_log.incident_date = log_data.incident_date.replace(tzinfo=None) if log_data.incident_date.tzinfo is not None else log_data.incident_date
            existing_log.mood_dino_id = log_data.mood_dino_id
            existing_log.content = log_data.content
            existing_log.own_thoughts = log_data.own_thoughts
            existing_log.title = log_data.title[:10] if log_data.title else None
            existing_log.updated_at = client_updated_at or datetime.datetime.utcnow()
            existing_log.version = max(existing_log.version, log_data.version) + 1
            new_text_hash = compute_log_text_hash(
                existing_log.title, existing_log.content, existing_log.own_thoughts
            )
            if new_text_hash != old_text_hash:
                ai_enqueue_items.append((existing_log.uuid, new_text_hash, "edited_log"))
            
            existing_log.persons = associated_persons

            # 更新/保存背景画布关联（将 <= 0 的哨兵值规范化为 None）
            from ..models import LogCanvas
            norm_canvas_id = (
                log_data.canvas_instance_id
                if (log_data.canvas_instance_id and log_data.canvas_instance_id > 0)
                else None
            )
            log_canvas = db.query(LogCanvas).filter(LogCanvas.log_uuid == existing_log.uuid).first()
            if log_canvas:
                log_canvas.canvas_instance_id = norm_canvas_id
                log_canvas.canvas_aspect_ratio = log_data.canvas_aspect_ratio
            else:
                log_canvas = LogCanvas(
                    log_uuid=existing_log.uuid,
                    canvas_instance_id=norm_canvas_id,
                    canvas_aspect_ratio=log_data.canvas_aspect_ratio
                )
                db.add(log_canvas)
        else:
            client_updated_at = log_data.updated_at
            if client_updated_at and client_updated_at.tzinfo is not None:
                client_updated_at = client_updated_at.replace(tzinfo=None)
                
            new_log = Log(
                user_id=current_user.id,
                uuid=log_data.uuid,
                title=log_data.title[:10] if log_data.title else None,
                incident_date=log_data.incident_date.replace(tzinfo=None) if log_data.incident_date.tzinfo is not None else log_data.incident_date,
                mood_dino_id=log_data.mood_dino_id,
                content=log_data.content,
                own_thoughts=log_data.own_thoughts,
                updated_at=client_updated_at or datetime.datetime.utcnow(),
                version=log_data.version or 1
            )
            new_log.persons = associated_persons

            has_media = db.query(Attachment).filter(Attachment.log_uuid == log_data.uuid).first() is not None
            new_log.media_rewarded = bool(has_media)

            db.add(new_log)
            db.flush() # 确保先写入 logs 生成物理主键 new_log.id，再写入依赖 logs.uuid 的 log_canvases
            ai_enqueue_items.append((
                new_log.uuid,
                compute_log_text_hash(new_log.title, new_log.content, new_log.own_thoughts),
                "new_log",
            ))

            # 新增背景画布关联（将 <= 0 的哨兵值规范化为 None）
            from ..models import LogCanvas
            norm_canvas_id = (
                log_data.canvas_instance_id
                if (log_data.canvas_instance_id and log_data.canvas_instance_id > 0)
                else None
            )
            log_canvas = LogCanvas(
                log_uuid=new_log.uuid,
                canvas_instance_id=norm_canvas_id,
                canvas_aspect_ratio=log_data.canvas_aspect_ratio
            )
            db.add(log_canvas)

            # 通过统一能量引擎写入流水事实并更新余额（接入写日记蛋能量加倍活动计算）
            tx_time = datetime.datetime.now()
            from .energy_boost import resolve_log_reward_with_boost
            earned_energy, base_energy, boost_cid, boost_mult = resolve_log_reward_with_boost(
                db=db,
                user_id=current_user.id,
                content=log_data.content,
                has_media=has_media,
                incident_date=new_log.incident_date,
                server_now=tx_time,
            )
            from .energy_service import EnergyEngineService
            EnergyEngineService.apply_transaction(
                db=db,
                user_id=current_user.id,
                event_type_id=201, # LOG_REWARD
                change_amount=earned_energy,
                target_type_id=3,  # LOG
                target_id=new_log.id, # 严格强类型整型主键
                request_uuid=f"log_reward_{new_log.uuid}",
                created_at=tx_time,
                commit=False,
                base_amount=base_energy,
                boost_campaign_id=boost_cid,
                boost_multiplier=boost_mult,
            )
            logger.info(
                f"Sticker Economy: User {current_user.id} earned {earned_energy} energy "
                f"(base={base_energy}, boost_cid={boost_cid}, mult={boost_mult}) "
                f"for new log {new_log.id} (uuid={log_data.uuid}, media_rewarded={new_log.media_rewarded})"
            )



            stickers_in_log = re.findall(r'\[sticker:([^:]+):[0-9.-]+,[0-9.-]+\]', log_data.content)
            if stickers_in_log:
                stickers_to_deduct = {}
                for st in stickers_in_log:
                    try:
                        s_id = int(st.strip())
                        stickers_to_deduct[s_id] = stickers_to_deduct.get(s_id, 0) + 1
                    except ValueError:
                        continue
                
                if stickers_to_deduct:
                    inventory = {}
                    inv_str = current_user.sticker_inventory or ""
                    for item in inv_str.split(','):
                        parts = item.split(':')
                        if len(parts) == 2:
                            try:
                                inventory[int(parts[0])] = int(parts[1])
                            except ValueError:
                                pass
                    for s_id, count in stickers_to_deduct.items():
                        if s_id in inventory:
                            inventory[s_id] = max(0, inventory[s_id] - count)
                      
                    current_user.sticker_inventory = ",".join(f"{k}:{v}" for k, v in inventory.items())
                    logger.info(f"Sticker Economy: User {current_user.id} sticker inventory updated after sync: {current_user.sticker_inventory}")

    db.commit()

    # 跨库异步联动写作伙伴任务队列与删日记清理（全程兜底，绝不阻塞主同步流程）
    if deleted_log_uuids or ai_enqueue_items:
        try:
            from .. import ai_database
            from .ai.config_service import get_or_init_config
            from .ai.task_queue import (
                IMAGE_DEBOUNCE_SECONDS,
                PRIORITY_HIGH,
                cleanup_deleted_logs_ai_data,
                compute_log_composite_hash,
                enqueue_diary_task,
            )
            from .ai.worker import notify_ai_worker

            ai_db = ai_database.AISessionLocal()
            try:
                if deleted_log_uuids:
                    cleanup_deleted_logs_ai_data(ai_db, deleted_log_uuids)
                cfg = get_or_init_config(ai_db)
                include_imgs = bool(cfg.image_analysis_enabled)
                debounce_sec = IMAGE_DEBOUNCE_SECONDS if include_imgs else 0
                enqueued_any = False
                for l_uuid, c_hash, src in ai_enqueue_items:
                    eff_hash = c_hash
                    if include_imgs:
                        log_obj = db.query(Log).filter(Log.uuid == l_uuid, Log.is_deleted == False).first()
                        if log_obj is not None:
                            eff_hash = compute_log_composite_hash(db, log_obj, include_images=True)
                    task = enqueue_diary_task(
                        ai_db=ai_db,
                        user_id=current_user.id,
                        log_uuid=l_uuid,
                        content_hash=eff_hash,
                        source=src,
                        priority=PRIORITY_HIGH,
                        debounce_seconds=debounce_sec,
                    )
                    if task is not None:
                        enqueued_any = True
                if enqueued_any:
                    notify_ai_worker()
            finally:
                ai_db.close()
        except Exception as ai_hook_err:
            logger.warning(f"写作伙伴跨库同步钩子执行失败（已忽略，不影响主业务）: {ai_hook_err}")

    active_logs = db.query(Log).filter(
        Log.user_id == current_user.id,
        Log.is_deleted == False
    ).all()
    
    log_uuids = [log.uuid for log in active_logs]
    orphans = db.query(Attachment).filter(
        Attachment.log_uuid.in_(log_uuids),
        Attachment.log_id.is_(None)
    ).all()
    
    if orphans:
        log_map = {log.uuid: log.id for log in active_logs}
        for attachment in orphans:
            attachment.log_id = log_map.get(attachment.log_uuid)
        db.commit()

    active_logs_loaded = db.query(Log).filter(
        Log.user_id == current_user.id,
        Log.is_deleted == False
    ).options(selectinload(Log.attachments), selectinload(Log.persons)).all()

    populate_log_canvas_details(db, active_logs_loaded)
    return active_logs_loaded


def populate_log_canvas_details(db: Session, logs: List[Log]):
    """
    辅助函数：从独立的 log_canvases 关联表和 canvas_instances 实例表中查询，
    为 logs 列表的各个元素动态填入 canvas_instance_id、canvas_aspect_ratio、canvas_image_url
    """
    if not logs:
        return
    from ..models import LogCanvas, CanvasInstance
    log_uuids = [log.uuid for log in logs]
    log_canvases = db.query(LogCanvas).filter(LogCanvas.log_uuid.in_(log_uuids)).all()
    log_canvas_map = {lc.log_uuid: lc for lc in log_canvases}

    instance_ids = [lc.canvas_instance_id for lc in log_canvases if lc.canvas_instance_id]
    instance_url_map = {}
    if instance_ids:
        canvas_instances = db.query(CanvasInstance).filter(CanvasInstance.id.in_(instance_ids)).all()
        instance_url_map = {inst.id: inst.image_url for inst in canvas_instances}

    for log in logs:
        lc = log_canvas_map.get(log.uuid)
        if lc:
            valid_cid = lc.canvas_instance_id if (lc.canvas_instance_id and lc.canvas_instance_id > 0) else None
            log.canvas_instance_id = valid_cid
            log.canvas_aspect_ratio = lc.canvas_aspect_ratio
            log.canvas_image_url = instance_url_map.get(valid_cid) if valid_cid else None
        else:
            log.canvas_instance_id = None
            log.canvas_aspect_ratio = "2:1"
            log.canvas_image_url = None


from .log_helpers import get_logs_stats_overview_service

