"""
大模型网关推理适配选项、参数校验、llama-server 503 加载态识别与纯脱敏诊断辅助模块。
职责：从 gateway.py 剥离纯参数构造与校验逻辑，保证各文件 ≤ 500 行。
"""

import json
import logging
from dataclasses import dataclass, field
from typing import Any, Dict, Optional

logger = logging.getLogger("DinoRoar.ai_gateway_options")

VALID_THINKING_MODES = ("default", "low", "off")
VALID_JSON_OUTPUT_MODES = ("off", "json_object", "json_schema")
RESERVED_EXTRA_BODY_KEYS = frozenset({"model", "messages", "stream"})
MAX_EXTRA_BODY_JSON_CHARS = 4096
TEMP_FLOOR_MIN = 0.0
TEMP_FLOOR_MAX = 1.5


def normalize_json_output_mode(raw: Any) -> Optional[str]:
    """规整三态 JSON 输出约束：仅接受 off / json_object / json_schema，其余返回 None。"""
    val = str(raw or "").strip().lower()
    return val if val in VALID_JSON_OUTPUT_MODES else None


def resolve_json_output_mode(raw_mode: Any, raw_use_json: Any = False) -> str:
    """优先取合法三态 json_output_mode；缺失或为空时按旧布尔 use_json_format 自动推导。"""
    norm = normalize_json_output_mode(raw_mode)
    if norm is not None:
        return norm
    return "json_object" if bool(raw_use_json) else "off"


@dataclass
class InferenceOptions:
    """按模型配置或模板透传给 OpenAI 兼容网关的推理适配参数。"""

    thinking_mode: str = "default"
    use_json_format: bool = False
    json_output_mode: str = ""
    temperature_min: Optional[float] = None
    extra_body: Dict[str, Any] = field(default_factory=dict)

    def __post_init__(self) -> None:
        self.json_output_mode = resolve_json_output_mode(self.json_output_mode, self.use_json_format)
        self.use_json_format = self.json_output_mode != "off"


def normalize_thinking_mode(raw: Any) -> str:
    """规整思考强度策略：仅接受 default / low / off，其余回退 default。"""
    val = str(raw or "default").strip().lower()
    return val if val in VALID_THINKING_MODES else "default"


def validate_temperature_min(raw: Any) -> Optional[float]:
    """校验可选温度下限（允许 None 表示不启用保底）。"""
    if raw is None or raw == "":
        return None
    try:
        val = float(raw)
    except (TypeError, ValueError) as err:
        raise ValueError("温度下限必须为数字") from err
    if val < TEMP_FLOOR_MIN or val > TEMP_FLOOR_MAX:
        raise ValueError(f"温度下限须在 {TEMP_FLOOR_MIN} ~ {TEMP_FLOOR_MAX} 之间")
    return round(val, 4)


def parse_and_validate_extra_body(raw: Any, strict: bool = True) -> Dict[str, Any]:
    """
    解析并校验透传给网关的 extra_body JSON 对象：
    - 支持 None / 空串 / dict / JSON 字符串；
    - 拒绝非对象类型、超长（> 4096 字符）以及包含保留键（model/messages/stream）；
    - strict=True 抛 ValueError（供管理端接口转 HTTP 400）；strict=False 记录告警并回退 {}。
    """
    if raw is None or (isinstance(raw, str) and not raw.strip()):
        return {}

    parsed: Any = raw
    if isinstance(raw, str):
        try:
            parsed = json.loads(raw)
        except Exception as err:
            if strict:
                raise ValueError(f"extra_body 不是合法的 JSON 对象：{err}") from err
            logger.warning(f"extra_body JSON 解析失败，已自动回退为空对象: {err}")
            return {}

    if not isinstance(parsed, dict):
        if strict:
            raise ValueError("extra_body 必须是 JSON 对象（例如 {\"presence_penalty\": 1.0}）")
        logger.warning("extra_body 非 JSON 对象类型，已自动回退为空对象")
        return {}

    bad_keys = sorted(str(k) for k in parsed.keys() if str(k) in RESERVED_EXTRA_BODY_KEYS)
    if bad_keys:
        msg = f"extra_body 禁止包含保留键：{', '.join(bad_keys)}"
        if strict:
            raise ValueError(msg)
        logger.warning(f"{msg}，已自动忽略保留键")
        parsed = {k: v for k, v in parsed.items() if str(k) not in RESERVED_EXTRA_BODY_KEYS}

    try:
        serialized = json.dumps(parsed, ensure_ascii=False)
    except Exception as err:
        if strict:
            raise ValueError(f"extra_body 无法序列化为 JSON：{err}") from err
        logger.warning(f"extra_body 序列化失败，已回退为空对象: {err}")
        return {}

    if len(serialized) > MAX_EXTRA_BODY_JSON_CHARS:
        msg = f"extra_body 序列化长度不能超过 {MAX_EXTRA_BODY_JSON_CHARS} 字符"
        if strict:
            raise ValueError(msg)
        logger.warning(f"{msg}，已自动回退为空对象")
        return {}

    return parsed


def build_inference_options_from_config(cfg: Any) -> InferenceOptions:
    """从 AiServiceConfig（或同构对象）安全构造运行期推理适配选项。"""
    thinking_mode = normalize_thinking_mode(getattr(cfg, "thinking_mode", "default"))
    raw_use_json = bool(getattr(cfg, "use_json_format", False))
    json_mode = resolve_json_output_mode(getattr(cfg, "json_output_mode", ""), raw_use_json)
    raw_temp_min = getattr(cfg, "temperature_min", None)
    temp_min: Optional[float] = None
    if raw_temp_min is not None:
        try:
            temp_min = validate_temperature_min(raw_temp_min)
        except ValueError:
            temp_min = None
    raw_extra = getattr(cfg, "extra_body_json", None)
    extra_body = parse_and_validate_extra_body(raw_extra, strict=False)
    return InferenceOptions(
        thinking_mode=thinking_mode,
        use_json_format=(json_mode != "off"),
        json_output_mode=json_mode,
        temperature_min=temp_min,
        extra_body=extra_body,
    )


def apply_inference_options_to_body(
    body: Dict[str, Any],
    options: Optional[InferenceOptions],
    expect_json: bool = False,
    apply_temp_floor: bool = True,
    response_schema: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    """将推理适配参数安全合并进 /v1/chat/completions 请求体（绝不修改原 dict）。"""
    merged = dict(body)
    if options is None:
        return merged

    extra_ctk: Optional[Dict[str, Any]] = None
    if options.extra_body:
        for key, val in options.extra_body.items():
            if key in RESERVED_EXTRA_BODY_KEYS:
                continue
            # 保护健康自检（apply_temp_floor=False）基准温度不被 extra_body.temperature 误覆盖
            if not apply_temp_floor and key == "temperature":
                continue
            if key == "chat_template_kwargs" and isinstance(val, dict):
                extra_ctk = dict(val)
            else:
                merged[key] = val

    mode = normalize_thinking_mode(options.thinking_mode)
    ctk: Dict[str, Any] = {}
    if mode == "low":
        ctk = {"enable_thinking": True, "reasoning_effort": "low"}
    elif mode == "off":
        ctk = {"enable_thinking": False}

    if extra_ctk is not None:
        ctk.update(extra_ctk)
    if ctk:
        merged["chat_template_kwargs"] = ctk

    if expect_json:
        json_mode = resolve_json_output_mode(options.json_output_mode, options.use_json_format)
        if json_mode == "json_schema":
            target_rf = response_schema if isinstance(response_schema, dict) else {"type": "json_object"}
            merged.setdefault("response_format", target_rf)
        elif json_mode == "json_object":
            merged.setdefault("response_format", {"type": "json_object"})

    if apply_temp_floor and options.temperature_min is not None:
        cur_temp = float(merged.get("temperature", 0.0) or 0.0)
        merged["temperature"] = max(cur_temp, float(options.temperature_min))

    return merged


def extract_reasoning_tokens(usage: Dict[str, Any]) -> int:
    """兼容多种 OpenAI 兼容后端的思考 Token 计数位置。"""
    if not isinstance(usage, dict):
        return 0
    if usage.get("reasoning_tokens") is not None:
        return int(usage.get("reasoning_tokens") or 0)
    details = usage.get("completion_tokens_details")
    if isinstance(details, dict) and details.get("reasoning_tokens") is not None:
        return int(details.get("reasoning_tokens") or 0)
    return 0


def is_loading_503_response(status_code: int, response_text: str) -> bool:
    """识别 llama-server 等服务在模型加载期返回的 HTTP 503 Loading model。"""
    if status_code != 503:
        return False
    low = (response_text or "").lower()
    return ("loading model" in low) or ("model is loading" in low) or ("unavailable_error" in low)


def build_desanitized_parse_diag(res: Any) -> str:
    """构造纯脱敏 JSON 解析失败诊断摘要（严禁包含任何模型输出正文片段）。"""
    content = str(getattr(res, "content", "") or "")
    reasoning = str(getattr(res, "reasoning_content", "") or "")
    finish_reason = str(getattr(res, "finish_reason", "") or "")
    has_brace = ("{" in content) and ("}" in content)
    return (
        f"finish={finish_reason or 'unknown'}, "
        f"content_len={len(content)}, "
        f"reasoning_len={len(reasoning)}, "
        f"has_brace={has_brace}, "
        f"prompt_tok={int(getattr(res, 'prompt_tokens', 0) or 0)}, "
        f"comp_tok={int(getattr(res, 'completion_tokens', 0) or 0)}, "
        f"reason_tok={int(getattr(res, 'reasoning_tokens', 0) or 0)}"
    )

