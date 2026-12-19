"""
Android 客户端自更新与安装包托管 API 路由。

公开接口（免登录）：
- GET /api/app-update/latest
- GET /api/app-update/download

管理端接口（Depends(get_current_admin)）：
- GET    /api/app-update/admin/current
- POST   /api/app-update/admin/upload
- PATCH  /api/app-update/admin/release-notes
- DELETE /api/app-update/admin/current
"""

from __future__ import annotations

import hashlib
import uuid
from fastapi import APIRouter, Depends, File, Form, HTTPException, UploadFile, status
from fastapi.responses import FileResponse, JSONResponse

from ..auth import get_current_admin
from ..models import User
from ..schemas import (
    AppReleaseAdminResponse,
    AppReleaseNotesUpdateRequest,
    AppUpdateLatestResponse,
)
from ..services.app_update_service import (
    ApkDowngradeConflictError,
    ApkValidationError,
    build_admin_release_payload,
    build_public_release_payload,
    delete_current_release,
    get_app_releases_dir,
    get_latest_release,
    resolve_latest_apk_path,
    save_uploaded_apk_from_temp,
    update_release_notes,
)

router = APIRouter(prefix="/api/app-update", tags=["AppUpdate"])

_STREAM_CHUNK_SIZE = 256 * 1024
_MAX_APK_UPLOAD_BYTES = 500 * 1024 * 1024  # 500 MB 上限
_NO_STORE_HEADERS = {
    "Cache-Control": "no-store, no-cache, must-revalidate",
    "Pragma": "no-cache",
}


@router.get("/latest", response_model=AppUpdateLatestResponse)
async def get_public_latest_app_release():
    """免登录查询当前服务端托管的最新 Android 客户端版本元数据。"""
    payload = build_public_release_payload(get_latest_release())
    return JSONResponse(content=payload, headers=_NO_STORE_HEADERS)


@router.get("/download")
async def download_latest_app_apk():
    """免登录流式下载最新 Android 安装包，原生支持 HTTP Range 断点续传。"""
    resolved = resolve_latest_apk_path()
    if resolved is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="服务端暂未发布 Android 客户端安装包",
        )

    meta, apk_path = resolved
    headers = {
        "X-Apk-Sha256": str(meta["sha256"]),
        "X-Apk-Version-Code": str(meta["version_code"]),
        "X-Apk-Version-Name": str(meta["version_name"]),
        "Cache-Control": "no-store",
    }
    return FileResponse(
        path=str(apk_path),
        media_type="application/vnd.android.package-archive",
        filename=str(meta["file_name"]),
        headers=headers,
    )


@router.get("/admin/current", response_model=AppReleaseAdminResponse)
async def admin_get_current_app_release(
    admin_user: User = Depends(get_current_admin),
):
    """管理员查询当前托管的安装包完整元数据。"""
    return JSONResponse(
        content=build_admin_release_payload(get_latest_release()),
        headers=_NO_STORE_HEADERS,
    )


@router.post("/admin/upload", response_model=AppReleaseAdminResponse)
async def admin_upload_app_apk(
    file: UploadFile = File(...),
    release_notes: str = Form(""),
    allow_downgrade: bool = Form(False),
    admin_user: User = Depends(get_current_admin),
):
    """管理员流式上传新版 APK 安装包，自动解析校验并原子覆盖线上版本。"""
    original_name = (file.filename or "").strip()
    if not original_name.lower().endswith(".apk"):
        await file.close()
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="仅支持上传 .apk 格式的 Android 安装包",
        )

    releases_dir = get_app_releases_dir()
    tmp_path = releases_dir / f".upload_{uuid.uuid4().hex}.tmp"
    hasher = hashlib.sha256()
    total_size = 0

    try:
        with tmp_path.open("wb") as fp:
            while True:
                chunk = await file.read(_STREAM_CHUNK_SIZE)
                if not chunk:
                    break
                total_size += len(chunk)
                if total_size > _MAX_APK_UPLOAD_BYTES:
                    raise HTTPException(
                        status_code=status.HTTP_400_BAD_REQUEST,
                        detail="安装包体积超过 500 MB 上限",
                    )
                fp.write(chunk)
                hasher.update(chunk)
    except HTTPException:
        tmp_path.unlink(missing_ok=True)
        raise
    except Exception as exc:
        tmp_path.unlink(missing_ok=True)
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail=f"保存上传安装包失败：{exc}",
        ) from exc
    finally:
        await file.close()

    if total_size <= 0:
        tmp_path.unlink(missing_ok=True)
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="上传的 APK 文件为空",
        )

    try:
        meta = save_uploaded_apk_from_temp(
            tmp_path=tmp_path,
            original_filename=original_name,
            file_size=total_size,
            sha256=hasher.hexdigest(),
            release_notes=release_notes,
            uploaded_by=admin_user.username,
            allow_downgrade=allow_downgrade,
        )
    except ApkValidationError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=str(exc),
        ) from exc
    except ApkDowngradeConflictError as exc:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail={
                "code": "VERSION_NOT_HIGHER",
                "message": str(exc),
                "current_version_code": exc.current_version_code,
                "current_version_name": exc.current_version_name,
                "incoming_version_code": exc.incoming_version_code,
                "incoming_version_name": exc.incoming_version_name,
            },
        ) from exc

    return build_admin_release_payload(meta)


@router.patch("/admin/release-notes", response_model=AppReleaseAdminResponse)
async def admin_update_app_release_notes(
    payload: AppReleaseNotesUpdateRequest,
    admin_user: User = Depends(get_current_admin),
):
    """管理员在不重传 APK 的情况下更新版本说明。"""
    try:
        meta = update_release_notes(payload.release_notes)
    except FileNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=str(exc),
        ) from exc
    return build_admin_release_payload(meta)


@router.delete("/admin/current")
async def admin_delete_current_app_release(
    admin_user: User = Depends(get_current_admin),
):
    """管理员下架并删除当前托管的安装包。"""
    deleted = delete_current_release()
    return {
        "deleted": deleted,
        "message": "已下架并清理当前 Android 客户端安装包" if deleted else "当前服务端暂无安装包",
    }

