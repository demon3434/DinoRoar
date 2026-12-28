"""
AI 纯脱敏运维指标记账与失败模板集合辅助模块。
职责：
- 统一向 ai_run_metrics 写入含模板/模型/实际温度/结束原因/长度的纯脱敏记录，
  严禁传入或落盘任何日记正文、标题、悄悄话或模型输出文本片段；
- 封装 ai_tasks.failed_template_ids 的解析、去重追加与上限裁剪逻辑。
"""

import json
from typing import List, Optional

from sqlalchemy.orm import Session

from ...models_ai import AiRunMetric

MAX_FAILED_TEMPLATE_IDS = 16


def record_ai_run_metric(
    ai_db: Session,
    *,
    task_type: str,
    task_id: Optional[int] = None,
    user_id: Optional[int] = None,
    duration_ms: int = 0,
    prompt_tokens: int = 0,
    completion_tokens: int = 0,
    reasoning_tokens: int = 0,
    is_truncated: bool = False,
    http_status: int = 0,
    success: bool = False,
    error_category: Optional[str] = None,
    template_id: Optional[int] = None,
    template_name: Optional[str] = None,
    model_name: Optional[str] = None,
    temperature: Optional[float] = None,
    finish_reason: Optional[str] = None,
    content_len: Optional[int] = None,
    commit: bool = False,
) -> AiRunMetric:
    """落盘纯脱敏运维指标流水（长度截断防御，绝不写入正文）。"""
    safe_tpl_name = str(template_name).strip()[:48] if template_name else None
    safe_model = str(model_name).strip()[:128] if model_name else None
    safe_finish = str(finish_reason).strip()[:32] if finish_reason else None
    safe_err = str(error_category).strip()[:64] if error_category else None
    safe_temp = round(float(temperature), 4) if temperature is not None else None
    safe_content_len = max(0, int(content_len)) if content_len is not None else None

    metric = AiRunMetric(
        task_id=task_id,
        user_id=user_id,
        task_type=str(task_type or "diary_analysis")[:32],
        duration_ms=max(0, int(duration_ms or 0)),
        prompt_tokens=max(0, int(prompt_tokens or 0)),
        completion_tokens=max(0, int(completion_tokens or 0)),
        reasoning_tokens=max(0, int(reasoning_tokens or 0)),
        is_truncated=bool(is_truncated),
        http_status=int(http_status or 0),
        success=bool(success),
        error_category=safe_err,
        template_id=int(template_id) if template_id is not None else None,
        template_name=safe_tpl_name or None,
        model_name=safe_model or None,
        temperature=safe_temp,
        finish_reason=safe_finish or None,
        content_len=safe_content_len,
    )
    ai_db.add(metric)
    if commit:
        ai_db.commit()
    return metric


def parse_failed_template_ids(raw: Optional[str]) -> List[int]:
    """安全解析 ai_tasks.failed_template_ids JSON 数组为去重保序的正整数列表。"""
    if not raw or not str(raw).strip():
        return []
    try:
        parsed = json.loads(raw)
    except Exception:
        return []
    if not isinstance(parsed, list):
        return []
    out: List[int] = []
    seen: set[int] = set()
    for item in parsed:
        try:
            tid = int(item)
        except (TypeError, ValueError):
            continue
        if tid > 0 and tid not in seen:
            seen.add(tid)
            out.append(tid)
    return out


def append_failed_template_id(
    raw: Optional[str],
    template_id: Optional[int],
    max_items: int = MAX_FAILED_TEMPLATE_IDS,
) -> Optional[str]:
    """将本次失败使用的模板 ID 追加写入 JSON 数组（保序去重，最多保留最近 max_items 个）。"""
    if template_id is None:
        return raw
    try:
        tid = int(template_id)
    except (TypeError, ValueError):
        return raw
    if tid <= 0:
        return raw
    ids = [existing for existing in parse_failed_template_ids(raw) if existing != tid]
    ids.append(tid)
    cap = max(1, int(max_items))
    if len(ids) > cap:
        ids = ids[-cap:]
    return json.dumps(ids, ensure_ascii=False)


__all__ = [
    "MAX_FAILED_TEMPLATE_IDS",
    "record_ai_run_metric",
    "parse_failed_template_ids",
    "append_failed_template_id",
]

