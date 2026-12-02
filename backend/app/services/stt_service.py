import time
import logging
from urllib.parse import urlsplit, urlunsplit
import httpx
from fastapi import HTTPException, status

from ..config import settings
from .stt_model_catalog import build_model_catalog_items
from .stt_model_bootstrap import get_bootstrap_runtime_states

logger = logging.getLogger("STTService")

# 服务端 STT 容器健康状态内存级缓存 (避免高频查询阻塞)
_HEALTH_CACHE: dict[str, object] = {
    "expires_at": 0.0,
    "payload": None,
}
_HEALTH_CACHE_TTL_SEC = 15.0


def _derive_health_url(transcribe_url: str) -> str:
    """根据转写接口地址推导对应的 /api/health 探测地址"""
    parts = urlsplit(transcribe_url)
    return urlunsplit((parts.scheme, parts.netloc, "/api/health", "", ""))


async def check_server_stt_status(force_refresh: bool = False) -> dict:
    """
    探测服务端云端 STT 容器的启用配置与实时在线就绪状态。
    当 stt_enabled=False 时零网络开销立即返回禁用状态。
    """
    if not settings.stt_enabled or not (settings.stt_api_url or "").strip():
        return {
            "enabled": False,
            "online": False,
            "message": "当前服务器未启用云端语音识别服务",
        }

    now = time.monotonic()
    cached_payload = _HEALTH_CACHE.get("payload")
    expires_at = float(_HEALTH_CACHE.get("expires_at", 0.0))
    if not force_refresh and cached_payload is not None and now < expires_at:
        return dict(cached_payload)  # type: ignore[arg-type]

    target_url = settings.stt_api_url.strip()
    health_urls = [_derive_health_url(target_url)]
    fallback_health = "http://stt:18000/api/health"
    if fallback_health not in health_urls:
        health_urls.append(fallback_health)

    result = {
        "enabled": True,
        "online": False,
        "message": "云端语音识别容器暂不可达",
    }

    async with httpx.AsyncClient(timeout=4.0) as client:
        for h_url in health_urls:
            try:
                resp = await client.get(h_url)
                if resp.status_code == status.HTTP_200_OK:
                    data = resp.json()
                    model_loaded = data.get("model_loaded", True)
                    if model_loaded:
                        result = {
                            "enabled": True,
                            "online": True,
                            "message": "云端语音识别服务在线就绪",
                        }
                    else:
                        result = {
                            "enabled": True,
                            "online": False,
                            "message": "云端语音识别模型正在加载中",
                        }
                    break
            except Exception as exc:
                logger.debug(f"探测服务端 STT 健康状态未通 ({h_url}): {exc}")

    _HEALTH_CACHE["payload"] = result
    _HEALTH_CACHE["expires_at"] = now + _HEALTH_CACHE_TTL_SEC
    return dict(result)


def invalidate_server_stt_cache() -> None:
    """清空服务端 STT 健康探测缓存（供测试或配置变更时调用）"""
    _HEALTH_CACHE["expires_at"] = 0.0
    _HEALTH_CACHE["payload"] = None


async def get_stt_full_status(force_refresh: bool = False) -> dict:
    """聚合服务端云端 STT 状态与端侧托管模型清单"""
    server_stt = await check_server_stt_status(force_refresh=force_refresh)
    runtime_states = get_bootstrap_runtime_states()
    models = build_model_catalog_items(runtime_states=runtime_states)
    return {
        "server_stt": server_stt,
        "models": models,
    }


async def proxy_transcribe_audio(
    filename: str,
    content: bytes,
    content_type: str,
) -> dict:
    """将客户端上传的音频透传至内部 SenseVoice 容器执行在线转写"""
    if not settings.stt_enabled or not (settings.stt_api_url or "").strip():
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="当前服务器未启用云端语音识别服务，请在客户端设置中切换使用手机本地模型",
        )

    target_url = settings.stt_api_url.strip()
    logger.info(f"转发 STT 音频转译请求至: {target_url}")

    files = {
        "file": (filename or "audio.m4a", content, content_type or "audio/m4a")
    }

    try:
        async with httpx.AsyncClient(timeout=30.0) as client:
            try:
                response = await client.post(target_url, files=files)
            except httpx.RequestError:
                fallback_url = "http://stt:18000/api/transcribe"
                if target_url != fallback_url:
                    logger.warning(
                        f"主 STT 地址 ({target_url}) 连接失败，降级尝试 Docker 内网地址 ({fallback_url})"
                    )
                    response = await client.post(fallback_url, files=files)
                else:
                    raise

        if response.status_code == status.HTTP_503_SERVICE_UNAVAILABLE:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="语音识别 AI 模型尚在后台下载或加载中（全新部署约需 1~2 分钟），请稍候重试",
            )
        if response.status_code != status.HTTP_200_OK:
            logger.error(f"STT 远程引擎异常 [{response.status_code}]: {response.text}")
            raise HTTPException(
                status_code=response.status_code,
                detail=f"STT 转译引擎响应异常: {response.text}",
            )

        return response.json()
    except httpx.RequestError as exc:
        logger.error(f"无法连接到 STT 引擎 ({target_url}): {exc}")
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="网络连接失败，无法连接至 STT 引擎，请检查 STT 容器及 18000 端口状态",
        )
    except HTTPException:
        raise
    except Exception as exc:
        logger.exception(f"STT 代理透传过程发生未知错误: {exc}")
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail=f"STT 服务处理失败: {str(exc)}",
        )

