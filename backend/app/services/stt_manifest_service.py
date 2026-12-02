import json
import logging
import urllib.request
from typing import Any, Optional

from .stt_model_bootstrap import trigger_stt_models_sync
from .stt_model_store import (
    SttModelConfigEntry,
    batch_upsert_model_configs,
    get_manifest_urls,
    list_model_configs,
    validate_and_normalize_model_dict,
)

logger = logging.getLogger("STTManifestService")

_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) DinoRoar-Server/1.0"
_DIFF_FIELDS: tuple[str, ...] = (
    "name",
    "version",
    "engine_type",
    "badge",
    "description",
    "approx_size_mb",
    "recommended",
    "required_files",
    "min_total_onnx_bytes",
    "file_mirror_bases",
    "fallback_tar_bz2_urls",
    "prefer_tar_first",
)


def _fetch_manifest_json(url: str, timeout: int = 15) -> dict[str, Any]:
    req = urllib.request.Request(url, headers={"User-Agent": _USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        raw_bytes = resp.read(2 * 1024 * 1024)
    payload = json.loads(raw_bytes.decode("utf-8"))
    if not isinstance(payload, dict) or not isinstance(payload.get("models"), list):
        raise ValueError("远端清单 JSON 缺少合法的 models 数组字段")
    return payload


def _diff_model_entry(local_entry: SttModelConfigEntry, remote_norm: dict[str, Any]) -> list[str]:
    local_dict = local_entry.to_dict()
    changed: list[str] = []
    for key in _DIFF_FIELDS:
        if local_dict.get(key) != remote_norm.get(key):
            changed.append(key)
    return changed


def check_remote_manifest(custom_url: Optional[str] = None) -> dict[str, Any]:
    """
    从远端清单地址拉取最新 stt_models_manifest.json 并与本地配置逐项比对差异。
    不自动静默覆盖本地配置，返回供管理员确认的差异预览。
    """
    candidate_urls = [custom_url.strip()] if (custom_url and custom_url.strip()) else get_manifest_urls()
    payload: Optional[dict[str, Any]] = None
    source_url = ""
    errors: list[str] = []

    for url in candidate_urls:
        try:
            payload = _fetch_manifest_json(url)
            source_url = url
            break
        except Exception as exc:
            logger.warning(f"拉取远端模型清单失败 ({url}): {exc}")
            errors.append(f"{url}: {exc}")

    if payload is None:
        raise RuntimeError(f"所有远端清单地址均拉取失败：{'；'.join(errors[:2])}")

    local_map = {entry.id: entry for entry in list_model_configs()}
    items: list[dict[str, Any]] = []
    added_count = 0
    updated_count = 0

    for raw_model in payload.get("models", []):
        try:
            remote_norm = validate_and_normalize_model_dict(raw_model)
        except Exception as exc:
            logger.warning(f"忽略远端清单中不合法的模型条目: {exc}")
            continue

        mid = remote_norm["id"]
        local_entry = local_map.get(mid)
        if local_entry is None:
            diff_type = "added"
            changed_fields = ["new_model"]
            added_count += 1
        else:
            changed_fields = _diff_model_entry(local_entry, remote_norm)
            if changed_fields:
                diff_type = "updated"
                updated_count += 1
            else:
                diff_type = "unchanged"

        items.append(
            {
                "id": mid,
                "diff_type": diff_type,
                "changed_fields": changed_fields,
                "local_version": local_entry.version if local_entry else "",
                "remote_version": remote_norm["version"],
                "remote_model": remote_norm,
            }
        )

    return {
        "source_url": source_url,
        "manifest_updated_at": str(payload.get("updated_at", "")),
        "schema_version": int(payload.get("schema_version", 1)),
        "added_count": added_count,
        "updated_count": updated_count,
        "items": items,
    }


def apply_manifest_updates(
    models: list[dict[str, Any]],
    trigger_download: bool = True,
) -> dict[str, Any]:
    """将管理员勾选确认的远端模型配置合并写入 settings.json，并按需触发后台拉取"""
    if not models:
        raise ValueError("请至少勾选一个要应用的模型条目")

    local_map = {entry.id: entry for entry in list_model_configs()}
    need_force_redownload_ids: list[str] = []

    for raw in models:
        norm = validate_and_normalize_model_dict(raw)
        local_entry = local_map.get(norm["id"])
        if local_entry is None:
            need_force_redownload_ids.append(norm["id"])
        else:
            changed = _diff_model_entry(local_entry, norm)
            if any(k in changed for k in ("version", "required_files", "file_mirror_bases", "fallback_tar_bz2_urls", "prefer_tar_first")):
                need_force_redownload_ids.append(norm["id"])

    saved = batch_upsert_model_configs(models)
    triggered = False
    if trigger_download and need_force_redownload_ids:
        triggered = trigger_stt_models_sync(model_ids=need_force_redownload_ids, force=True)

    return {
        "applied_count": len(saved),
        "applied_ids": [e.id for e in saved],
        "download_triggered": triggered,
        "download_model_ids": need_force_redownload_ids,
    }

