import os
import shutil
from datetime import datetime
from typing import Optional
from fastapi import APIRouter, Depends, HTTPException, status, File, UploadFile, Form
from fastapi.responses import FileResponse
from sqlalchemy.orm import Session

from ..database import get_db
from ..models import Attachment, Log, User
from ..schemas import AttachmentResponse
from ..auth import get_current_user
from ..config import settings

router = APIRouter(prefix="/api/attachments", tags=["Attachments"])

# Ensure attachments folder exists
ATTACHMENTS_DIR = os.path.join(settings.upload_dir, "attachments")
os.makedirs(ATTACHMENTS_DIR, exist_ok=True)

from pydantic import BaseModel

class CheckMd5Request(BaseModel):
    md5: str
    uuid: str
    log_uuid: Optional[str] = None
    title: Optional[str] = None

def _reward_media_bonus_if_first_attachment(db: Session, log_uuid: Optional[str], current_user: User, incoming_uuid: str):
    """
    当上传/关联首个多媒体附件到日记时，若该日记在新建同步时因网络时序未获得多媒体奖励，
    在此自动为用户补发多媒体奖励差额（无活动为 +20；若命中写日记加倍活动则锁定一致倍率补足差额），并标记 media_rewarded = True。
    后续无论对该日记进行多少次修改追加多媒体，均直接拦截，绝不重复发放。
    """
    if not log_uuid or not current_user:
        return
    log = db.query(Log).filter(Log.uuid == log_uuid, Log.user_id == current_user.id).first()
    if log and not getattr(log, "media_rewarded", False):
        log.media_rewarded = True
        from ..services.energy_boost import resolve_log_media_boost_reward
        from ..services.energy_service import EnergyEngineService

        now_dt = datetime.now()
        change_amt, base_amt, boost_cid, boost_mult = resolve_log_media_boost_reward(
            db=db,
            log=log,
            user_id=current_user.id,
            server_now=now_dt,
        )
        EnergyEngineService.apply_transaction(
            db=db,
            user_id=current_user.id,
            event_type_id=201, # LOG_REWARD
            change_amount=change_amt,
            target_type_id=3,  # LOG
            target_id=log.id,
            request_uuid=f"log_media_reward_{log.uuid}",
            created_at=now_dt,
            commit=False,
            base_amount=base_amt,
            boost_campaign_id=boost_cid,
            boost_multiplier=boost_mult,
        )
        import logging
        logging.getLogger(__name__).info(
            f"Sticker Economy: User {current_user.id} rewarded +{change_amt} bonus energy "
            f"(base={base_amt}, boost_cid={boost_cid}, mult={boost_mult}) "
            f"for first media attachment on log {log_uuid} (media_rewarded set to True)"
        )


def _notify_ai_media_change(
    main_db: Session,
    user_id: int,
    log_uuid: Optional[str],
    mime_type: Optional[str],
    cleanup_attachment_uuid: Optional[str] = None,
) -> None:
    """图片附件增删/覆写/备注变动时，兜底联动清理旧看图缓存并触发 30s 滑动防抖综合指纹重算。"""
    if not (mime_type or "").startswith("image/") and not cleanup_attachment_uuid:
        return
    try:
        from .. import ai_database
        from ..services.ai.photo_play_service import cleanup_attachment_photo_plays
        from ..services.ai.task_queue import enqueue_media_change_task
        from ..services.ai.worker import notify_ai_worker

        ai_db = ai_database.AISessionLocal()
        try:
            if cleanup_attachment_uuid:
                cleanup_attachment_photo_plays(ai_db, cleanup_attachment_uuid, log_uuid=log_uuid)
            if log_uuid and (mime_type or "").startswith("image/"):
                task = enqueue_media_change_task(
                    main_db=main_db,
                    ai_db=ai_db,
                    user_id=user_id,
                    log_uuid=log_uuid,
                )
                if task is not None:
                    notify_ai_worker()
        finally:
            ai_db.close()
    except Exception:
        # AI 联动兜底异常绝不阻塞主附件上传/删除接口
        pass


@router.post("/check-md5")
async def check_md5(
    payload: CheckMd5Request,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
):
    """
    Checks if a file with the given MD5 already exists on the server.
    If it exists, clones a new attachment record to support offline-first/fast-upload
    without writing duplicate files on disk.
    """
    existing = db.query(Attachment).filter(Attachment.md5 == payload.md5).first()
    if not existing:
        return {"status": "not_found", "message": "MD5 check failed, upload is required"}
        
    # Resolve log_id if log_uuid is provided
    log_id = None
    if payload.log_uuid:
        log = db.query(Log).filter(Log.uuid == payload.log_uuid, Log.user_id == current_user.id).first()
        if log:
            log_id = log.id

    existing_new = db.query(Attachment).filter(Attachment.uuid == payload.uuid).first()
    if existing_new:
        old_md5 = existing_new.md5
        existing_new.log_id = log_id
        existing_new.log_uuid = payload.log_uuid
        existing_new.file_path = existing.file_path
        existing_new.file_name = existing.file_name
        existing_new.mime_type = existing.mime_type
        existing_new.file_size = existing.file_size
        existing_new.md5 = payload.md5
        existing_new.title = payload.title or existing.title
        _reward_media_bonus_if_first_attachment(db, payload.log_uuid, current_user, payload.uuid)
        db.commit()
        db.refresh(existing_new)
        _notify_ai_media_change(
            db, current_user.id, payload.log_uuid, existing_new.mime_type,
            cleanup_attachment_uuid=(payload.uuid if old_md5 != payload.md5 else None),
        )
        return {"status": "exists", "id": existing_new.id, "uuid": existing_new.uuid, "remote_url": f"/api/attachments/download/{existing_new.uuid}"}
    else:
        new_attachment = Attachment(
            uuid=payload.uuid,
            log_id=log_id,
            log_uuid=payload.log_uuid,
            file_path=existing.file_path,
            file_name=existing.file_name,
            mime_type=existing.mime_type,
            file_size=existing.file_size,
            md5=payload.md5,
            title=payload.title or existing.title
        )
        db.add(new_attachment)
        _reward_media_bonus_if_first_attachment(db, payload.log_uuid, current_user, payload.uuid)
        db.commit()
        db.refresh(new_attachment)
        _notify_ai_media_change(db, current_user.id, payload.log_uuid, new_attachment.mime_type)
        return {"status": "exists", "id": new_attachment.id, "uuid": new_attachment.uuid, "remote_url": f"/api/attachments/download/{new_attachment.uuid}"}

@router.post("/upload", response_model=AttachmentResponse)

async def upload_attachment(
    file: UploadFile = File(...),
    uuid: str = Form(...),
    log_uuid: Optional[str] = Form(None),
    md5: Optional[str] = Form(None),
    title: Optional[str] = Form(None),
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
):
    """
    Uploads a media attachment (compressed WebP image, H.265 video, etc.)
    and links it to a log by uuid if it exists.
    """
    # Clean file name and generate local path
    safe_filename = "".join(c for c in file.filename if c.isalnum() or c in "._-").strip()
    file_ext = os.path.splitext(safe_filename)[1]
    
    # Target file path with YYYY/MM subfolder
    now_year_month = datetime.utcnow().strftime("%Y/%m")
    target_dir = os.path.join(ATTACHMENTS_DIR, now_year_month)
    os.makedirs(target_dir, exist_ok=True)
    target_filename = f"{uuid}{file_ext}"
    target_path = os.path.join(target_dir, target_filename)
 
    # Resolve log_id if log already exists
    log_id = None
    if log_uuid:
        log = db.query(Log).filter(Log.uuid == log_uuid, Log.user_id == current_user.id).first()
        if log:
            log_id = log.id
 
    # Check if attachment record already exists
    existing_attachment = db.query(Attachment).filter(Attachment.uuid == uuid).first()
    if existing_attachment:
        # Delete old file if exists
        if os.path.exists(existing_attachment.file_path):
            try:
                os.remove(existing_attachment.file_path)
            except Exception:
                pass
 
    # Save uploaded file chunk by chunk to disk
    temp_size = 0
    try:
        with open(target_path, "wb") as buffer:
            shutil.copyfileobj(file.file, buffer)
        temp_size = os.path.getsize(target_path)
    except Exception as e:
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail=f"Failed to write attachment file to disk: {e}"
        )
    finally:
        await file.close()

    # 自动优化 MP4 视频，将 moov atom 移动至文件头部 (FastStart)
    if (file.content_type == "video/mp4" or target_path.endswith(".mp4")) and temp_size > 0:
        import subprocess
        temp_fast_path = target_path + ".fast.mp4"
        try:
            res = subprocess.run(
                ["ffmpeg", "-y", "-i", target_path, "-c", "copy", "-movflags", "+faststart", temp_fast_path],
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                timeout=30
            )
            if res.returncode == 0 and os.path.exists(temp_fast_path) and os.path.getsize(temp_fast_path) > 0:
                os.replace(temp_fast_path, target_path)
                temp_size = os.path.getsize(target_path)
        except Exception:
            if os.path.exists(temp_fast_path):
                try:
                    os.remove(temp_fast_path)
                except Exception:
                    pass
 
    if existing_attachment:
        old_md5 = existing_attachment.md5
        existing_attachment.file_path = target_path
        existing_attachment.file_name = file.filename
        existing_attachment.mime_type = file.content_type or "application/octet-stream"
        existing_attachment.file_size = temp_size
        existing_attachment.log_id = log_id
        existing_attachment.log_uuid = log_uuid
        existing_attachment.md5 = md5
        if title is not None:
            existing_attachment.title = title
        _reward_media_bonus_if_first_attachment(db, log_uuid, current_user, uuid)
        db.commit()
        db.refresh(existing_attachment)
        _notify_ai_media_change(
            db, current_user.id, log_uuid, existing_attachment.mime_type,
            cleanup_attachment_uuid=(uuid if (md5 and old_md5 != md5) or (not md5) else None),
        )
        return existing_attachment
    else:
        new_attachment = Attachment(
            uuid=uuid,
            log_id=log_id,
            log_uuid=log_uuid,
            file_path=target_path,
            file_name=file.filename,
            mime_type=file.content_type or "application/octet-stream",
            file_size=temp_size,
            md5=md5,
            title=title
        )
        db.add(new_attachment)
        _reward_media_bonus_if_first_attachment(db, log_uuid, current_user, uuid)
        db.commit()
        db.refresh(new_attachment)
        _notify_ai_media_change(db, current_user.id, log_uuid, new_attachment.mime_type)
        return new_attachment


@router.get("/download/{uuid}")
async def download_attachment(
    uuid: str,
    download: bool = False,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
):
    """
    Downloads an uploaded media attachment by UUID. Requires authentication.
    """
    attachment = db.query(Attachment).filter(Attachment.uuid == uuid).first()
    if not attachment:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Attachment not found"
        )
    
    # Eagerly verify the parent log belongs to the current user (if linked)
    if attachment.log_id:
        log = db.query(Log).filter(Log.id == attachment.log_id).first()
        if log and log.user_id != current_user.id:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Not authorized to access this file"
            )

    if not os.path.exists(attachment.file_path):
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Physical file not found on server disk"
        )

    return FileResponse(
        path=attachment.file_path,
        media_type=attachment.mime_type,
        filename=attachment.file_name if download else None,
        content_disposition_type="attachment" if download else "inline"
    )

@router.delete("/{uuid}")
async def delete_attachment(
    uuid: str,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db)
):
    """
    Deletes an uploaded media attachment by UUID.
    """
    attachment = db.query(Attachment).filter(Attachment.uuid == uuid).first()
    if not attachment:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Attachment not found"
        )
    
    # Eagerly verify the parent log belongs to the current user (if linked)
    if attachment.log_id:
        log = db.query(Log).filter(Log.id == attachment.log_id).first()
        if log and log.user_id != current_user.id:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Not authorized to delete this file"
            )

    # Delete physical file on disk
    if os.path.exists(attachment.file_path):
        try:
            os.remove(attachment.file_path)
        except Exception:
            pass

    deleted_log_uuid = attachment.log_uuid
    deleted_mime = attachment.mime_type
    db.delete(attachment)
    db.commit()
    _notify_ai_media_change(db, current_user.id, deleted_log_uuid, deleted_mime, cleanup_attachment_uuid=uuid)
    return {"status": "success", "message": "Attachment deleted successfully"}

