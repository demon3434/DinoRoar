import hashlib
import os
import sys
import zipfile
from unittest.mock import AsyncMock, MagicMock, patch

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

# 确保 backend 目录在导入路径中
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app.auth import get_current_user
from app.config import settings
from app.models import User
from app.routers import stt as stt_router
from app.services.stt_service import invalidate_server_stt_cache


@pytest.fixture
def stt_test_env(tmp_path, monkeypatch):
    """构建隔离临时模型目录与免库鉴权的 FastAPI 测试客户端"""
    models_dir = tmp_path / "stt_models"
    models_dir.mkdir(parents=True, exist_ok=True)
    monkeypatch.setattr(settings, "stt_models_dir", str(models_dir))
    monkeypatch.setattr(settings, "stt_auto_download_models", False)
    invalidate_server_stt_cache()

    test_app = FastAPI()
    test_app.include_router(stt_router.router)

    fake_user = User(id=1, username="dino_tester", hashed_password="x", is_admin=False)
    test_app.dependency_overrides[get_current_user] = lambda: fake_user

    client = TestClient(test_app)
    return client, models_dir


def test_status_and_transcribe_when_server_stt_disabled(stt_test_env, monkeypatch):
    """验证轻量主机禁用云端 STT 时状态接口与转写接口均零阻塞快速响应"""
    client, _ = stt_test_env
    monkeypatch.setattr(settings, "stt_enabled", False)
    invalidate_server_stt_cache()

    resp = client.get("/api/stt/status")
    assert resp.status_code == 200
    data = resp.json()
    assert data["server_stt"]["enabled"] is False
    assert data["server_stt"]["online"] is False
    assert len(data["models"]) == 2
    assert {m["id"] for m in data["models"]} == {
        "sensevoice_small_int8",
        "paraformer_zh_small_int8",
    }

    trans_resp = client.post(
        "/api/stt/transcribe",
        files={"file": ("test.m4a", b"fake_audio_bytes", "audio/m4a")},
    )
    assert trans_resp.status_code == 503
    assert "未启用云端语音识别" in trans_resp.json()["detail"]


def test_status_when_server_stt_enabled_and_online(stt_test_env, monkeypatch):
    """验证强性能主机启用云端 STT 且内部健康检查正常时返回 online=True"""
    client, _ = stt_test_env
    monkeypatch.setattr(settings, "stt_enabled", True)
    monkeypatch.setattr(settings, "stt_api_url", "http://stt:18000/api/transcribe")
    invalidate_server_stt_cache()

    mock_resp = MagicMock()
    mock_resp.status_code = 200
    mock_resp.json.return_value = {"status": "healthy", "model_loaded": True}

    mock_client_instance = AsyncMock()
    mock_client_instance.get.return_value = mock_resp
    mock_client_ctx = AsyncMock()
    mock_client_ctx.__aenter__.return_value = mock_client_instance

    with patch("app.services.stt_service.httpx.AsyncClient", return_value=mock_client_ctx):
        resp = client.get("/api/stt/status?refresh=true")
        assert resp.status_code == 200
        body = resp.json()
        assert body["server_stt"]["enabled"] is True
        assert body["server_stt"]["online"] is True


def test_model_download_missing_unknown_and_ready(stt_test_env, monkeypatch):
    """验证端侧模型未知 404、未就绪 503、就绪后流式下载与 SHA256 一致性"""
    client, models_dir = stt_test_env
    monkeypatch.setattr(settings, "stt_enabled", False)

    # 1. 未知模型返回 404
    r_404 = client.get("/api/stt/models/non_existent_model/download")
    assert r_404.status_code == 404

    # 2. 未准备好的模型返回 503
    r_503 = client.get("/api/stt/models/sensevoice_small_int8/download")
    assert r_503.status_code == 503

    # 3. 写入模拟就绪的压缩归档包 (>1KB)
    archive_path = models_dir / "sensevoice_small_int8.zip"
    with zipfile.ZipFile(archive_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("tokens.txt", "\n".join(f"tok_{i} {i}" for i in range(400)))
        zf.writestr("model.int8.onnx", b"\x08\x07onnx_payload_" * 300)

    expected_sha256 = hashlib.sha256(archive_path.read_bytes()).hexdigest()

    # 4. 查询状态接口应显示 ready 与匹配 sha256
    st_resp = client.get("/api/stt/status")
    assert st_resp.status_code == 200
    sv_item = next(m for m in st_resp.json()["models"] if m["id"] == "sensevoice_small_int8")
    assert sv_item["available_on_server"] is True
    assert sv_item["status"] == "ready"
    assert sv_item["sha256"] == expected_sha256

    # 5. 流式下载校验响应头与字节完整性
    dl_resp = client.get("/api/stt/models/sensevoice_small_int8/download")
    assert dl_resp.status_code == 200
    assert dl_resp.headers["X-Model-Id"] == "sensevoice_small_int8"
    assert dl_resp.headers["X-Model-Sha256"] == expected_sha256
    assert int(dl_resp.headers["Content-Length"]) == archive_path.stat().st_size
    assert hashlib.sha256(dl_resp.content).hexdigest() == expected_sha256


def test_manual_sync_trigger_endpoint(stt_test_env):
    """验证手动触发模型后台同步接口正常响应"""
    client, _ = stt_test_env
    with patch("app.routers.stt.trigger_stt_models_sync", return_value=True) as mock_sync:
        resp = client.post("/api/stt/models/sync")
        assert resp.status_code == 200
        assert resp.json()["triggered"] is True
        mock_sync.assert_called_once()

