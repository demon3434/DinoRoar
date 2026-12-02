import io
import json
import sys
import zipfile
from pathlib import Path

import pytest

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.config import settings
from app.services import stt_manifest_service, stt_model_bootstrap, stt_model_store


def _make_zip_bytes(file_map: dict[str, bytes]) -> io.BytesIO:
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", compression=zipfile.ZIP_STORED) as zf:
        for name, data in file_map.items():
            zf.writestr(name, data)
    buf.seek(0)
    return buf


@pytest.fixture()
def isolated_stt_env(tmp_path, monkeypatch):
    data_dir = tmp_path / "data"
    models_dir = tmp_path / "stt_models"
    data_dir.mkdir(parents=True, exist_ok=True)
    models_dir.mkdir(parents=True, exist_ok=True)
    monkeypatch.setattr(settings, "data_dir", str(data_dir))
    monkeypatch.setattr(settings, "stt_models_dir", str(models_dir))
    return data_dir, models_dir


def test_store_init_crud_and_validation(isolated_stt_env):
    data_dir, _ = isolated_stt_env
    # 首次读取应自动写入默认 2 个模型至 settings.json
    entries = stt_model_store.list_model_configs()
    assert len(entries) == 2
    assert (data_dir / "settings.json").is_file()

    # 新增多权重模型（Whisper）
    whisper = stt_model_store.upsert_model_config(
        {
            "id": "whisper_tiny_zh",
            "name": "Whisper Tiny 中文测试",
            "version": "2026-01-01",
            "engine_type": "offline_whisper",
            "required_files": ["encoder.int8.onnx", "decoder.int8.onnx", "tokens.txt"],
            "min_total_onnx_bytes": 2 * 1024 * 1024,
            "file_mirror_bases": ["https://example.com/whisper"],
        },
        is_create=True,
    )
    assert whisper.id == "whisper_tiny_zh"
    assert len(stt_model_store.list_model_configs()) == 3

    # 非法引擎类型拦截
    with pytest.raises(ValueError, match="不支持的引擎家族"):
        stt_model_store.upsert_model_config(
            {
                "id": "bad_model",
                "name": "Bad",
                "engine_type": "unknown_engine",
                "required_files": ["model.onnx", "tokens.txt"],
            },
            is_create=True,
        )

    # 删除并恢复默认
    deleted = stt_model_store.delete_model_config("whisper_tiny_zh")
    assert deleted is not None and deleted.id == "whisper_tiny_zh"
    restored = stt_model_store.reset_default_model_configs()
    assert len(restored) == 2


def test_multi_file_upload_and_zip_slip_guard(isolated_stt_env):
    _, models_dir = isolated_stt_env
    entry = stt_model_store.upsert_model_config(
        {
            "id": "whisper_custom",
            "name": "Whisper Custom",
            "version": "1.0",
            "engine_type": "offline_whisper",
            "required_files": ["encoder.int8.onnx", "decoder.int8.onnx", "tokens.txt"],
            "min_total_onnx_bytes": 2 * 1024 * 1024,
        },
        is_create=True,
    )

    # 1. 合法嵌套目录 ZIP 应成功提取并扁平重打包
    valid_zip = _make_zip_bytes(
        {
            "nested/encoder.int8.onnx": b"E" * (1200 * 1024),
            "nested/decoder.int8.onnx": b"D" * (1200 * 1024),
            "nested/tokens.txt": b"a 0\n" * 200,
        }
    )
    target, size = stt_model_bootstrap.install_uploaded_model_zip(entry, valid_zip)
    assert target.is_file() and size > 0
    with zipfile.ZipFile(target, "r") as zf:
        assert set(zf.namelist()) == {"encoder.int8.onnx", "decoder.int8.onnx", "tokens.txt"}

    # 2. 路径穿越拦截
    evil_zip = _make_zip_bytes({"../evil.onnx": b"X" * (2 * 1024 * 1024)})
    with pytest.raises(ValueError, match="路径穿越"):
        stt_model_bootstrap.install_uploaded_model_zip(entry, evil_zip)

    # 3. 缺失必需文件拦截
    missing_zip = _make_zip_bytes({"encoder.int8.onnx": b"E" * (2 * 1024 * 1024)})
    with pytest.raises(ValueError, match="缺失必需模型文件"):
        stt_model_bootstrap.install_uploaded_model_zip(entry, missing_zip)


def test_remote_manifest_diff_and_fallback(isolated_stt_env, monkeypatch):
    fake_remote = {
        "schema_version": 1,
        "updated_at": "2026-12-02",
        "models": [
            {
                **stt_model_store.DEFAULT_MODEL_ENTRIES[0],
                "version": "2026-12-01",
            },
            stt_model_store.DEFAULT_MODEL_ENTRIES[1],
            {
                "id": "dolphin_zh_int8",
                "name": "Dolphin 方言中文版",
                "version": "2026-11-01",
                "engine_type": "offline_dolphin",
                "required_files": ["model.int8.onnx", "tokens.txt"],
                "min_total_onnx_bytes": 10 * 1024 * 1024,
                "file_mirror_bases": ["https://example.com/dolphin"],
            },
        ],
    }

    monkeypatch.setattr(stt_manifest_service, "_fetch_manifest_json", lambda url, timeout=15: fake_remote)
    diff = stt_manifest_service.check_remote_manifest()
    assert diff["added_count"] == 1
    assert diff["updated_count"] == 1
    diff_map = {item["id"]: item["diff_type"] for item in diff["items"]}
    assert diff_map["sensevoice_small_int8"] == "updated"
    assert diff_map["paraformer_zh_small_int8"] == "unchanged"
    assert diff_map["dolphin_zh_int8"] == "added"

    # 远端全部不可达时优雅报错
    def _boom(url, timeout=15):
        raise ConnectionError("network down")

    monkeypatch.setattr(stt_manifest_service, "_fetch_manifest_json", _boom)
    with pytest.raises(RuntimeError, match="所有远端清单地址均拉取失败"):
        stt_manifest_service.check_remote_manifest()

