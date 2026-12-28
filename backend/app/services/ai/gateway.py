"""
OpenAI 兼容内网大模型网关客户端（适配 Strata Qwen4）。
提供 /health 探活、可选图片缩略压缩编码、思考模式 max_tokens 截断识别与连通性自检。
"""

import logging
import time
from dataclasses import dataclass
from typing import Any, Dict, List, Optional

import httpx
from sqlalchemy.orm import Session

from ...models_ai import AiRunMetric
from ...schemas.ai import AiConnectionTestRequest, AiConnectionTestResponse
from .config_service import get_or_init_config
from .gateway_options import (
    InferenceOptions,
    apply_inference_options_to_body,
    build_inference_options_from_config,
    extract_reasoning_tokens,
    is_loading_503_response,
    normalize_thinking_mode,
    parse_and_validate_extra_body,
    resolve_json_output_mode,
    validate_temperature_min,
)
from .image_quality import ImageEncodeResult, prepare_vision_image

__all__ = [
    "GatewayChatResult",
    "ImageEncodeResult",
    "clear_health_cache",
    "derive_health_url",
    "encode_image_for_vision",
    "prepare_vision_image",
    "probe_health",
    "probe_health_cached",
    "record_health_snapshot",
    "run_connection_test",
    "call_chat_completion",
]

logger = logging.getLogger("DinoRoar.ai_gateway")

# 进程内短期健康探活缓存：{规范化 base_url: (monotonic_ts, snapshot_dict)}
_HEALTH_CACHE: Dict[str, tuple[float, Dict[str, Any]]] = {}


def _normalize_health_cache_key(base_url: str) -> str:
    return derive_health_url(base_url)


def record_health_snapshot(base_url: str, snapshot: Dict[str, Any]) -> None:
    """将最新一次 /health 探活结果写入进程内共享快照，供孩子端状态接口瞬时复用。"""
    key = _normalize_health_cache_key(base_url)
    if key:
        _HEALTH_CACHE[key] = (time.monotonic(), dict(snapshot))


def clear_health_cache() -> None:
    """清空探活缓存（供测试隔离或配置变更时调用）。"""
    _HEALTH_CACHE.clear()


async def probe_health_cached(
    base_url: str,
    ttl_seconds: float = 15.0,
    timeout: float = 1.2,
    force_refresh: bool = False,
    probe_fn=None,
) -> Dict[str, Any]:
    """
    带短期内存缓存的 /health 探活：
    - 避免每次点击检索或刷新状态都阻塞等待 TCP 超时；
    - 当外部显式传入被 monkeypatch 的自定义 probe_fn 时直接穿透调用，兼容测试隔离。
    """
    active_probe = probe_fn if probe_fn is not None else probe_health
    if active_probe is not probe_health:
        return await active_probe(base_url, timeout=timeout)

    key = _normalize_health_cache_key(base_url)
    if not key:
        return await probe_health(base_url, timeout=timeout)

    now_mono = time.monotonic()
    if not force_refresh:
        cached = _HEALTH_CACHE.get(key)
        if cached is not None and (now_mono - cached[0]) <= max(1.0, float(ttl_seconds)):
            return dict(cached[1])

    snap = await probe_health(base_url, timeout=timeout)
    return snap


@dataclass
class GatewayChatResult:
    """统一的大模型对话调用结果结构体。"""

    success: bool
    content: str = ""
    reasoning_content: str = ""
    duration_ms: int = 0
    prompt_tokens: int = 0
    completion_tokens: int = 0
    reasoning_tokens: int = 0
    is_truncated: bool = False
    http_status: int = 0
    finish_reason: str = ""
    effective_temperature: Optional[float] = None
    error_category: Optional[str] = None
    error_message: str = ""


def derive_health_url(base_url: str) -> str:
    """将 OpenAI Base URL（如 http://host:8080/v1）规整为服务健康检查地址（/health）。"""
    clean = (base_url or "").strip().rstrip("/")
    if not clean:
        return ""
    if clean.endswith("/v1"):
        clean = clean[:-3].rstrip("/")
    return f"{clean}/health"


def _build_chat_url(base_url: str) -> str:
    """规整聊天补全端点地址，防止重复拼接 /v1/v1。"""
    clean = (base_url or "").strip().rstrip("/")
    if clean.endswith("/chat/completions"):
        return clean
    if clean.endswith("/v1"):
        return f"{clean}/chat/completions"
    return f"{clean}/v1/chat/completions"


async def probe_health(base_url: str, timeout: float = 3.0) -> Dict[str, Any]:
    """探测内网模型服务 /health 状态（不携带密钥，快速返回在线与加载态）。"""
    health_url = derive_health_url(base_url)
    if not health_url:
        return {
            "online": False,
            "loaded": False,
            "model": None,
            "images": None,
            "api_key_required": None,
            "busy": False,
            "raw": {},
            "error": "未配置服务地址",
        }
    try:
        # 禁用环境变量代理透传，防止宿主机/开发机代理劫持内网服务地址返回 502
        async with httpx.AsyncClient(timeout=timeout, trust_env=False) as client:
            resp = await client.get(health_url)
        if resp.status_code != 200:
            if is_loading_503_response(resp.status_code, resp.text):
                snap = {
                    "online": True, "loaded": False, "model": None, "images": None,
                    "api_key_required": None, "busy": False, "raw": {},
                    "error": "模型正在加载中（HTTP 503）",
                }
            else:
                snap = {
                    "online": False, "loaded": False, "model": None, "images": None,
                    "api_key_required": None, "busy": False, "raw": {},
                    "error": f"HTTP {resp.status_code}",
                }
            record_health_snapshot(base_url, snap)
            return snap
        data = resp.json() if resp.content else {}
        loaded = bool(data.get("loaded", True))
        # 若后端将来返回 busy / active_requests 字段，自动感知忙碌态
        busy = bool(data.get("busy", False)) or int(data.get("active_requests", 0) or 0) > 0
        snap = {
            "online": True,
            "loaded": loaded,
            "model": data.get("model"),
            "images": data.get("images"),
            "api_key_required": data.get("api_key"),
            "busy": busy,
            "raw": data,
            "error": None,
        }
        record_health_snapshot(base_url, snap)
        return snap
    except (httpx.ConnectError, httpx.ConnectTimeout, httpx.ReadTimeout, httpx.NetworkError) as net_err:
        snap = {
            "online": False,
            "loaded": False,
            "model": None,
            "images": None,
            "api_key_required": None,
            "busy": False,
            "raw": {},
            "error": f"无法连接主机: {type(net_err).__name__}",
        }
        record_health_snapshot(base_url, snap)
        return snap
    except Exception as err:
        snap = {
            "online": False,
            "loaded": False,
            "model": None,
            "images": None,
            "api_key_required": None,
            "busy": False,
            "raw": {},
            "error": f"探测异常: {type(err).__name__}",
        }
        record_health_snapshot(base_url, snap)
        return snap


def encode_image_for_vision(file_path: str, max_side: int = 768, quality: int = 80) -> Optional[str]:
    """将日记图片按 EXIF 摆正并缩略压缩为 JPEG DataURL（极端废片自动返回 None）。"""
    result = prepare_vision_image(file_path=file_path, max_side=max_side, quality=quality)
    return result.data_url


async def call_chat_completion(
    base_url: str,
    api_key: str,
    model_name: str,
    messages: List[Dict[str, Any]],
    max_tokens: int = 6144,
    timeout_seconds: int = 180,
    temperature: float = 0.4,
    inference_options: Optional[InferenceOptions] = None,
    expect_json: bool = False,
    apply_temp_floor: bool = True,
    response_schema: Optional[Dict[str, Any]] = None,
) -> GatewayChatResult:
    """
    调用内网 OpenAI 兼容 /v1/chat/completions 接口。
    自动识别思考模式耗尽 max_tokens 导致的空正文截断现象（is_truncated=True）。
    """
    if not (base_url or "").strip():
        return GatewayChatResult(success=False, error_category="config_missing", error_message="尚未配置模型接口地址（Base URL）")
    if not (model_name or "").strip():
        return GatewayChatResult(success=False, error_category="config_missing", error_message="尚未配置模型名称（Model ID）")
    url = _build_chat_url(base_url)
    headers = {"Content-Type": "application/json"}
    if (api_key or "").strip():
        headers["Authorization"] = f"Bearer {api_key.strip()}"

    body = {
        "model": model_name,
        "messages": messages,
        "max_tokens": max(512, int(max_tokens)),
        "temperature": temperature,
        "stream": False,
    }
    body = apply_inference_options_to_body(
        body, inference_options, expect_json=expect_json,
        apply_temp_floor=apply_temp_floor, response_schema=response_schema,
    )
    eff_temp = float(body.get("temperature", temperature))

    start_ts = time.perf_counter()
    try:
        # 禁用环境变量代理透传，保证内网直连稳定
        async with httpx.AsyncClient(timeout=float(timeout_seconds), trust_env=False) as client:
            resp = await client.post(url, headers=headers, json=body)
        duration_ms = int((time.perf_counter() - start_ts) * 1000)

        if resp.status_code in (401, 403):
            return GatewayChatResult(
                success=False, duration_ms=duration_ms, http_status=resp.status_code,
                effective_temperature=eff_temp, error_category="auth_401",
                error_message="API Key 无效或缺失（HTTP 401/403）",
            )
        if resp.status_code != 200:
            if is_loading_503_response(resp.status_code, resp.text):
                return GatewayChatResult(
                    success=False, duration_ms=duration_ms, http_status=resp.status_code,
                    effective_temperature=eff_temp, error_category="loading",
                    error_message="模型正在加载中（HTTP 503），任务将休眠等待",
                )
            return GatewayChatResult(
                success=False, duration_ms=duration_ms, http_status=resp.status_code,
                effective_temperature=eff_temp, error_category="http_error",
                error_message=f"模型服务返回异常状态码 HTTP {resp.status_code}",
            )

        payload = resp.json()
        choices = payload.get("choices") or []
        finish_reason = str((choices[0] or {}).get("finish_reason") or "").lower() if choices else ""
        message = (choices[0].get("message") or {}) if choices else {}
        content = message.get("content") or ""
        if isinstance(content, list):
            # 兼容分块文本内容格式
            content = "".join(str(part.get("text", "")) for part in content if isinstance(part, dict))
        reasoning = message.get("reasoning_content") or ""
        usage = payload.get("usage") or {}
        prompt_tokens = int(usage.get("prompt_tokens") or 0)
        completion_tokens = int(usage.get("completion_tokens") or 0)
        reasoning_tokens = extract_reasoning_tokens(usage)

        # 区分思考模式耗尽 max_tokens 与 finish_reason="stop" 未闭合 </think> 导致的空正文
        if not content.strip() and reasoning.strip():
            if finish_reason == "stop":
                return GatewayChatResult(
                    success=False, content="", reasoning_content=reasoning,
                    duration_ms=duration_ms, prompt_tokens=prompt_tokens,
                    completion_tokens=completion_tokens, reasoning_tokens=reasoning_tokens,
                    is_truncated=False, http_status=200, finish_reason=finish_reason,
                    effective_temperature=eff_temp, error_category="empty_content",
                    error_message="思考结束后正文为空（可能未闭合 </think>），建议将思考模式调为 low 或 off",
                )
            return GatewayChatResult(
                success=False, content="", reasoning_content=reasoning,
                duration_ms=duration_ms, prompt_tokens=prompt_tokens,
                completion_tokens=completion_tokens, reasoning_tokens=reasoning_tokens,
                is_truncated=True, http_status=200, finish_reason=finish_reason,
                effective_temperature=eff_temp, error_category="truncated",
                error_message="思考内容耗尽 max_tokens 导致正文为空，请调大 max_tokens 或将思考模式调为 low/off",
            )

        if not content.strip():
            return GatewayChatResult(
                success=False, content="", reasoning_content=reasoning,
                duration_ms=duration_ms, prompt_tokens=prompt_tokens,
                completion_tokens=completion_tokens, reasoning_tokens=reasoning_tokens,
                http_status=200, finish_reason=finish_reason, effective_temperature=eff_temp,
                error_category="empty_content", error_message="模型返回正文为空",
            )

        return GatewayChatResult(
            success=True, content=content, reasoning_content=reasoning,
            duration_ms=duration_ms, prompt_tokens=prompt_tokens,
            completion_tokens=completion_tokens, reasoning_tokens=reasoning_tokens,
            is_truncated=(finish_reason == "length"), http_status=200, finish_reason=finish_reason,
            effective_temperature=eff_temp,
        )
    except httpx.TimeoutException:
        return GatewayChatResult(
            success=False, duration_ms=int((time.perf_counter() - start_ts) * 1000),
            effective_temperature=eff_temp, error_category="timeout", error_message="请求内网模型服务超时",
        )
    except (httpx.ConnectError, httpx.NetworkError) as net_err:
        return GatewayChatResult(
            success=False, duration_ms=int((time.perf_counter() - start_ts) * 1000),
            effective_temperature=eff_temp, error_category="offline",
            error_message=f"无法连接内网模型服务: {type(net_err).__name__}",
        )
    except Exception as err:
        return GatewayChatResult(
            success=False, duration_ms=int((time.perf_counter() - start_ts) * 1000),
            effective_temperature=eff_temp, error_category="unknown_error",
            error_message=f"调用异常: {type(err).__name__}",
        )


async def run_connection_test(
    ai_db: Session,
    payload: Optional[AiConnectionTestRequest] = None,
    override_options: Optional[InferenceOptions] = None,
    allow_cfg_key_fallback: bool = True,
) -> AiConnectionTestResponse:
    """执行 Admin 一键连通性自检：先探测 /health，再发送最小鉴权对话并记录脱敏指标。"""
    cfg = get_or_init_config(ai_db)
    base_url = ((payload.base_url if payload and payload.base_url else cfg.base_url) or "").strip()
    if payload and payload.api_key is not None and (payload.api_key.strip() or not allow_cfg_key_fallback):
        api_key = payload.api_key.strip()
    else:
        api_key = (cfg.api_key or "").strip() if allow_cfg_key_fallback else ""
    model_name = ((payload.model_name if payload and payload.model_name else cfg.model_name) or "").strip()
    timeout_sec = int(payload.timeout_seconds) if payload else 30

    if override_options is not None:
        opts = override_options
    else:
        base_opts = build_inference_options_from_config(cfg)
        fields_set = getattr(payload, "model_fields_set", set()) if payload is not None else set()
        t_mode = normalize_thinking_mode(payload.thinking_mode) if (payload and "thinking_mode" in fields_set and payload.thinking_mode) else base_opts.thinking_mode
        if payload and "json_output_mode" in fields_set and payload.json_output_mode is not None:
            j_mode = resolve_json_output_mode(payload.json_output_mode, base_opts.use_json_format)
        elif payload and "use_json_format" in fields_set and payload.use_json_format is not None:
            j_mode = resolve_json_output_mode("", payload.use_json_format)
        else:
            j_mode = base_opts.json_output_mode
        u_json = j_mode != "off"
        t_min = base_opts.temperature_min
        if payload and "temperature_min" in fields_set:
            try:
                t_min = validate_temperature_min(payload.temperature_min)
            except ValueError as err:
                return AiConnectionTestResponse(health_online=False, model_loaded=False, chat_ok=False, message=str(err), error_category="config_invalid")
        e_body = base_opts.extra_body
        if payload and "extra_body" in fields_set:
            try:
                e_body = parse_and_validate_extra_body(payload.extra_body, strict=True)
            except ValueError as err:
                return AiConnectionTestResponse(health_online=False, model_loaded=False, chat_ok=False, message=str(err), error_category="config_invalid")
        opts = InferenceOptions(thinking_mode=t_mode, use_json_format=u_json, json_output_mode=j_mode, temperature_min=t_min, extra_body=e_body)

    if not base_url:
        return AiConnectionTestResponse(
            health_online=False,
            model_loaded=False,
            chat_ok=False,
            message="请先填写接口地址（Base URL）",
            error_category="config_missing",
        )

    health = await probe_health(base_url, timeout=4.0)
    if not health["online"]:
        return AiConnectionTestResponse(
            health_online=False,
            model_loaded=False,
            chat_ok=False,
            message=f"内网模型主机暂不可达（{health.get('error') or '可能已关机'}）",
            error_category="offline",
        )
    if not health["loaded"]:
        return AiConnectionTestResponse(
            health_online=True,
            model_loaded=False,
            detected_model=health.get("model"),
            supports_images=health.get("images"),
            api_key_required=health.get("api_key_required"),
            chat_ok=False,
            message="主机在线但模型仍在加载中（Strata 重启约需 90~110 秒），请稍后再测",
            error_category="loading",
        )
    if not model_name:
        return AiConnectionTestResponse(
            health_online=True,
            model_loaded=True,
            detected_model=health.get("model"),
            supports_images=health.get("images"),
            api_key_required=health.get("api_key_required"),
            chat_ok=False,
            message="主机在线就绪，请再填写模型名称（Model ID）后完成对话自检",
            error_category="config_missing",
        )

    res = await call_chat_completion(
        base_url=base_url,
        api_key=api_key,
        model_name=model_name,
        messages=[{"role": "user", "content": "只回复两个字：正常"}],
        max_tokens=512,
        timeout_seconds=timeout_sec,
        temperature=0.0,
        inference_options=opts,
        expect_json=False,
        apply_temp_floor=False,
    )

    ai_db.add(
        AiRunMetric(
            task_id=None,
            user_id=None,
            task_type="health_test",
            duration_ms=res.duration_ms,
            prompt_tokens=res.prompt_tokens,
            completion_tokens=res.completion_tokens,
            reasoning_tokens=res.reasoning_tokens,
            is_truncated=res.is_truncated,
            http_status=res.http_status,
            success=res.success,
            error_category=res.error_category,
            model_name=model_name[:128] if model_name else None,
            temperature=res.effective_temperature,
            finish_reason=res.finish_reason[:32] if res.finish_reason else None,
            content_len=len(res.content or ""),
        )
    )
    ai_db.commit()

    return AiConnectionTestResponse(
        health_online=True,
        model_loaded=True,
        detected_model=health.get("model"),
        supports_images=health.get("images"),
        api_key_required=health.get("api_key_required"),
        chat_ok=res.success,
        latency_ms=res.duration_ms,
        is_truncated=res.is_truncated,
        message="连通与鉴权自检通过！" if res.success else res.error_message,
        error_category=res.error_category,
    )

