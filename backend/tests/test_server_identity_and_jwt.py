"""服务器实例指纹（server_id）与 JWT 跨服防穿透校验单元测试。"""

import datetime
import os
import sys
from pathlib import Path
from typing import Optional

import pytest
from fastapi import Depends, FastAPI
from fastapi.testclient import TestClient
from jose import jwt
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

# 确保 backend 目录在导入路径中
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app.auth import get_optional_current_user, get_password_hash
from app.config import settings
from app.database import Base, get_db
from app.main import health_check
from app.models import User
from app.routers import auth as auth_router
from app.services.server_identity import (
    SERVER_ID_FILENAME,
    get_server_id,
    invalidate_server_id_cache,
)


@pytest.fixture
def isolated_identity_env(tmp_path, monkeypatch):
    """为每个测试构建独立的 data_dir 与内存 SQLite 会话，清理服务端指纹缓存。"""
    data_dir = tmp_path / "data"
    data_dir.mkdir(parents=True, exist_ok=True)
    monkeypatch.setattr(settings, "data_dir", str(data_dir))
    monkeypatch.setattr(settings, "server_instance_id", "")
    invalidate_server_id_cache()

    engine = create_engine(
        "sqlite:///:memory:",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)

    db = TestingSessionLocal()
    user = User(
        username="dino_kid",
        hashed_password=get_password_hash("secret123"),
        is_admin=False,
        is_active=True,
        nickname="小恐龙",
        lock_pattern="1,2,3",
        lock_reset_flag="none",
        theme="dark-neon",
        egg_energy=100,
    )
    db.add(user)
    db.commit()
    db.close()

    test_app = FastAPI()
    test_app.include_router(auth_router.router)
    test_app.add_api_route("/api/health", health_check, methods=["GET"])

    @test_app.get("/api/test-optional-user")
    def optional_user_probe(opt_user: Optional[User] = Depends(get_optional_current_user)):
        return {"username": opt_user.username if opt_user else None}

    def override_get_db():
        session = TestingSessionLocal()
        try:
            yield session
        finally:
            session.close()

    test_app.dependency_overrides[get_db] = override_get_db
    client = TestClient(test_app)
    yield client, data_dir, tmp_path

    invalidate_server_id_cache()


def test_server_id_persists_across_cache_reset(isolated_identity_env):
    """验证首次自动生成 .server_instance_id 文件，且清缓存重启后返回值恒定。"""
    _, data_dir, _ = isolated_identity_env
    first_id = get_server_id()
    id_file = Path(data_dir) / SERVER_ID_FILENAME

    assert first_id
    assert id_file.is_file()
    assert id_file.read_text(encoding="utf-8").strip() == first_id

    invalidate_server_id_cache()
    second_id = get_server_id()
    assert second_id == first_id


def test_distinct_data_dirs_generate_distinct_server_ids(isolated_identity_env, monkeypatch):
    """验证两个独立的 data_dir（模拟拷贝 db 到测试机）会生成不同的 server_id。"""
    _, _, tmp_path = isolated_identity_env
    dir_194 = tmp_path / "server_194_data"
    dir_186 = tmp_path / "server_186_data"

    monkeypatch.setattr(settings, "data_dir", str(dir_194))
    invalidate_server_id_cache()
    id_194 = get_server_id()

    monkeypatch.setattr(settings, "data_dir", str(dir_186))
    invalidate_server_id_cache()
    id_186 = get_server_id()

    assert id_194 != id_186


def test_env_server_instance_id_overrides_file(isolated_identity_env, monkeypatch):
    """验证配置 server_instance_id 时优先返回显式配置的实例指纹。"""
    _, data_dir, _ = isolated_identity_env
    monkeypatch.setattr(settings, "server_instance_id", "prod-194")
    assert get_server_id() == "prod-194"
    assert not (Path(data_dir) / SERVER_ID_FILENAME).exists()


def test_health_endpoint_exposes_server_id(isolated_identity_env, monkeypatch):
    """验证 GET /api/health 返回 200 且包含当前 server_id。"""
    client, _, _ = isolated_identity_env
    monkeypatch.setattr(settings, "server_instance_id", "test-186")

    resp = client.get("/api/health")
    assert resp.status_code == 200
    body = resp.json()
    assert body["status"] == "healthy"
    assert body["server_id"] == "test-186"


def test_jwt_iss_prevents_cross_server_penetration(isolated_identity_env, monkeypatch):
    """验证同密钥同名账号下，194 签发带 iss 的 Token 在 186 上会被直接 401 拦截。"""
    client, _, _ = isolated_identity_env

    # 1. 在 server-194 上登录，验证 Token 含 iss 且在本服鉴权通过
    monkeypatch.setattr(settings, "server_instance_id", "server-194")
    login_resp = client.post(
        "/api/auth/login",
        data={"username": "dino_kid", "password": "secret123"},
    )
    assert login_resp.status_code == 200
    token_194 = login_resp.json()["access_token"]

    claims = jwt.decode(token_194, settings.secret_key, algorithms=[settings.algorithm])
    assert claims["sub"] == "dino_kid"
    assert claims["iss"] == "server-194"

    me_194 = client.get("/api/auth/me", headers={"Authorization": f"Bearer {token_194}"})
    assert me_194.status_code == 200
    assert me_194.json()["username"] == "dino_kid"

    # 2. 持 194 的 Token 访问 server-186（即使 secret_key 相同、账号也存在），必须返回 401
    monkeypatch.setattr(settings, "server_instance_id", "server-186")
    me_186 = client.get("/api/auth/me", headers={"Authorization": f"Bearer {token_194}"})
    assert me_186.status_code == 401

    opt_186 = client.get(
        "/api/test-optional-user",
        headers={"Authorization": f"Bearer {token_194}"},
    )
    assert opt_186.status_code == 200
    assert opt_186.json()["username"] is None


def test_legacy_jwt_without_iss_remains_compatible(isolated_identity_env, monkeypatch):
    """验证升级前签发的不含 iss 声明的存量旧令牌仍可平滑兼容通过鉴权。"""
    client, _, _ = isolated_identity_env
    monkeypatch.setattr(settings, "server_instance_id", "server-186")

    expire = datetime.datetime.utcnow() + datetime.timedelta(days=1)
    legacy_token = jwt.encode(
        {"sub": "dino_kid", "exp": expire},
        settings.secret_key,
        algorithm=settings.algorithm,
    )

    me_resp = client.get("/api/auth/me", headers={"Authorization": f"Bearer {legacy_token}"})
    assert me_resp.status_code == 200
    assert me_resp.json()["username"] == "dino_kid"

    opt_resp = client.get(
        "/api/test-optional-user",
        headers={"Authorization": f"Bearer {legacy_token}"},
    )
    assert opt_resp.status_code == 200
    assert opt_resp.json()["username"] == "dino_kid"

