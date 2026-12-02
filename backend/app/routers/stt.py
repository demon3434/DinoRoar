from pathlib import Path
from typing import Any, Optional
from fastapi import APIRouter, Body, Depends, File, HTTPException, Query, UploadFile, status
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from ..auth import get_current_admin, get_current_user
from ..models import User
from ..services.stt_manifest_service import apply_manifest_updates, check_remote_manifest
from ..services.stt_model_bootstrap import (
    delete_model_cache,
    get_bootstrap_runtime_states,
    install_uploaded_model_zip,
    trigger_stt_models_sync,
)
from ..services.stt_model_catalog import (
    build_admin_model_catalog_items,
    compute_sha256_cached,
    resolve_model_archive,
)
from ..services.stt_model_store import (
    SUPPORTED_ENGINE_TYPES,
    delete_model_config,
    get_manifest_urls,
    get_model_config,
    reset_default_model_configs,
    set_manifest_urls,
    upsert_model_config,
)
from ..services.stt_service import get_stt_full_status, proxy_transcribe_audio

router = APIRouter(prefix="/api/stt", tags=["STT"])

_DOWNLOAD_CHUNK_SIZE = 256 * 1024


class ManifestUrlsPayload(BaseModel):
    manifest_urls: list[str] = Field(..., min_length=1)


class ManifestCheckPayload(BaseModel):
    custom_url: Optional[str] = None


class ManifestApplyPayload(BaseModel):
    models: list[dict[str, Any]] = Field(..., min_length=1)
    trigger_download: bool = True


def _iter_archive_chunks(path: Path, chunk_size: int = _DOWNLOAD_CHUNK_SIZE):
    with path.open("rb") as fp:
        while chunk := fp.read(chunk_size):
            yield chunk


@router.get("/status")
async def get_stt_status(
    refresh: bool = Query(False, description="是否强制刷新服务端 STT 容器在线探测缓存"),
    current_user: User = Depends(get_current_user),
):
    """获取服务端云端 STT 启用/在线状态，以及托管的手机端中文离线模型清单"""
    return await get_stt_full_status(force_refresh=refresh)


@router.post("/models/sync")
async def sync_stt_models(
    current_user: User = Depends(get_current_user),
):
    """手动触发服务端后台重新从国内镜像站拉取缺失的端侧中文语音模型"""
    started = trigger_stt_models_sync()
    return {
        "triggered": started,
        "message": "已在后台启动端侧语音模型同步任务" if started else "后台模型同步任务正在运行中，请稍候刷新状态",
    }


@router.get("/models/{model_id}/download")
async def download_stt_model(
    model_id: str,
    current_user: User = Depends(get_current_user),
):
    """向手机客户端流式分发已就绪的端侧中文离线模型归档包 (.zip)"""
    resolved = resolve_model_archive(model_id)
    if resolved is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"未知的离线语音模型标识: {model_id}",
        )

    spec, archive_path = resolved
    if not archive_path.is_file():
        rt = get_bootstrap_runtime_states().get(model_id, {})
        rt_status = rt.get("status", "missing")
        if rt_status == "downloading":
            pct = rt.get("progress", 0)
            detail = f"服务器正在后台从镜像站缓存 {spec.name} ({pct}%)，请稍候再试"
        elif rt_status == "failed":
            err = rt.get("error", "网络异常")
            detail = f"服务器拉取模型失败（{err}），可在设置页点击重试同步"
        else:
            detail = f"服务端尚未准备好模型文件 ({archive_path.name})，请触发模型同步或稍候重试"
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=detail,
        )

    file_size = archive_path.stat().st_size
    sha256 = compute_sha256_cached(archive_path)
    headers = {
        "Content-Length": str(file_size),
        "Content-Disposition": f'attachment; filename="{archive_path.name}"',
        "X-Model-Id": spec.id,
        "X-Model-Sha256": sha256,
    }
    return StreamingResponse(
        _iter_archive_chunks(archive_path),
        media_type="application/zip",
        headers=headers,
    )


@router.post("/transcribe")
async def transcribe_audio(file: UploadFile = File(...)):
    """代理客户端音频文件并透传至内部 SenseVoice STT 引擎执行云端转写"""
    content = await file.read()
    return await proxy_transcribe_audio(
        filename=file.filename or "audio.m4a",
        content=content,
        content_type=file.content_type or "audio/m4a",
    )


# ==================== 管理员专属：动态语音模型管理 API ====================

@router.get("/admin/models")
async def admin_list_stt_models(
    admin_user: User = Depends(get_current_admin),
):
    """管理员获取完整动态语音模型目录、引擎家族列表与清单订阅地址"""
    runtime_states = get_bootstrap_runtime_states()
    return {
        "models": build_admin_model_catalog_items(runtime_states=runtime_states),
        "manifest_urls": get_manifest_urls(),
        "supported_engine_types": list(SUPPORTED_ENGINE_TYPES),
    }


@router.post("/admin/models")
async def admin_create_stt_model(
    payload: dict[str, Any] = Body(...),
    auto_download: bool = Query(True, description="新增后是否立即在后台拉取该模型"),
    admin_user: User = Depends(get_current_admin),
):
    """管理员新增自定义端侧语音模型配置"""
    try:
        entry = upsert_model_config(payload, is_create=True)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))

    triggered = False
    if auto_download and (entry.file_mirror_bases or entry.fallback_tar_bz2_urls):
        triggered = trigger_stt_models_sync(model_ids=[entry.id], force=True)

    return {
        "model": entry.to_dict(),
        "download_triggered": triggered,
        "message": f"模型 {entry.name} 已保存" + ("并开始后台拉取" if triggered else ""),
    }


@router.put("/admin/models/{model_id}")
async def admin_update_stt_model(
    model_id: str,
    payload: dict[str, Any] = Body(...),
    redownload: bool = Query(False, description="保存后是否立即强制重新拉取该模型"),
    admin_user: User = Depends(get_current_admin),
):
    """管理员更新已有端侧语音模型配置与镜像源"""
    body = dict(payload)
    body["id"] = model_id
    try:
        entry = upsert_model_config(body, is_create=False)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))

    triggered = False
    if redownload:
        triggered = trigger_stt_models_sync(model_ids=[entry.id], force=True)

    return {
        "model": entry.to_dict(),
        "download_triggered": triggered,
        "message": f"模型 {entry.name} 配置已更新" + ("并开始重新拉取" if triggered else ""),
    }


@router.delete("/admin/models/{model_id}")
async def admin_delete_stt_model(
    model_id: str,
    remove_cache: bool = Query(True, description="是否同时删除本地缓存的 .zip 文件"),
    admin_user: User = Depends(get_current_admin),
):
    """管理员删除指定端侧模型配置（可选同步删除缓存包）"""
    if remove_cache:
        delete_model_cache(model_id)
    deleted = delete_model_config(model_id)
    if deleted is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail=f"模型 {model_id} 不存在")
    return {"deleted_id": deleted.id, "message": f"已删除模型配置 {deleted.name}"}


@router.post("/admin/models/{model_id}/redownload")
async def admin_redownload_stt_model(
    model_id: str,
    admin_user: User = Depends(get_current_admin),
):
    """管理员强制重新拉取指定模型（忽略旧缓存并刷新 SHA256）"""
    entry = get_model_config(model_id)
    if entry is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail=f"模型 {model_id} 不存在")
    started = trigger_stt_models_sync(model_ids=[model_id], force=True)
    return {
        "triggered": started,
        "message": f"已触发强制重新拉取 {entry.name}" if started else "当前已有后台拉取任务在运行，请稍候重试",
    }


@router.delete("/admin/models/{model_id}/cache")
async def admin_clear_stt_model_cache(
    model_id: str,
    admin_user: User = Depends(get_current_admin),
):
    """管理员仅清理指定模型的本地 .zip 缓存文件（保留配置条目）"""
    entry = get_model_config(model_id)
    if entry is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail=f"模型 {model_id} 不存在")
    existed = delete_model_cache(model_id)
    return {
        "cleared": existed,
        "message": f"已清理 {entry.name} 的本地缓存包" if existed else "本地暂无缓存文件",
    }


@router.post("/admin/models/{model_id}/upload")
async def admin_upload_stt_model_zip(
    model_id: str,
    file: UploadFile = File(...),
    admin_user: User = Depends(get_current_admin),
):
    """管理员流式上传本地 .zip 模型归档包进行兜底安装或覆盖更新"""
    entry = get_model_config(model_id)
    if entry is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail=f"模型 {model_id} 不存在")

    filename = (file.filename or "").lower()
    if filename and not filename.endswith(".zip"):
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="仅支持上传 .zip 格式的模型压缩包")

    try:
        file.file.seek(0)
        target_zip, size_bytes = install_uploaded_model_zip(entry, file.file)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))
    finally:
        await file.close()

    sha256 = compute_sha256_cached(target_zip)
    return {
        "id": entry.id,
        "size_bytes": size_bytes,
        "sha256": sha256,
        "message": f"模型 {entry.name} 上传校验成功并已生效",
    }


@router.post("/admin/models/reset-defaults")
async def admin_reset_default_stt_models(
    admin_user: User = Depends(get_current_admin),
):
    """管理员将模型清单与远端订阅地址恢复为内置默认配置"""
    entries = reset_default_model_configs()
    return {
        "count": len(entries),
        "message": f"已恢复默认语音模型清单（共 {len(entries)} 项），已缓存文件保留不动",
    }


@router.get("/admin/manifest-urls")
async def admin_get_manifest_urls(
    admin_user: User = Depends(get_current_admin),
):
    return {"manifest_urls": get_manifest_urls()}


@router.put("/admin/manifest-urls")
async def admin_update_manifest_urls(
    payload: ManifestUrlsPayload,
    admin_user: User = Depends(get_current_admin),
):
    try:
        saved = set_manifest_urls(payload.manifest_urls)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))
    return {"manifest_urls": saved, "message": "远端清单订阅地址已保存"}


@router.post("/admin/manifest/check")
async def admin_check_remote_manifest(
    payload: ManifestCheckPayload = Body(default_factory=ManifestCheckPayload),
    admin_user: User = Depends(get_current_admin),
):
    """管理员一键检查远端 stt_models_manifest.json 差异预览"""
    try:
        return check_remote_manifest(custom_url=payload.custom_url)
    except RuntimeError as exc:
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc))


@router.post("/admin/manifest/apply")
async def admin_apply_remote_manifest(
    payload: ManifestApplyPayload,
    admin_user: User = Depends(get_current_admin),
):
    """管理员确认应用勾选的远端模型清单更新"""
    try:
        return apply_manifest_updates(
            models=payload.models,
            trigger_download=payload.trigger_download,
        )
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))
