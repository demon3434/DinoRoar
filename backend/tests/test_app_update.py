"""
Android 应用内自更新模块单元测试。

覆盖：
- 纯 Python 二进制 AXML 解析（UTF-8 与 UTF-16LE 字符串池）
- 错误包名、缺少清单/dex、损坏 ZIP 校验拦截
- 免登录 /api/app-update/latest 空态与发布态响应
- 免登录 /api/app-update/download 流式下载、Range 206 与 X-Apk-Sha256 头
- 管理端未鉴权 401/403 拦截、同版本/降级 409 与 allow_downgrade=true 覆盖清理旧包
- 独立更新说明修改、下架清理及 /app/download 公开扫码落地页渲染
"""

from __future__ import annotations

import hashlib
import io
import struct
import sys
import zipfile
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.auth import get_current_admin
from app.config import settings
from app.main import app
from app.models import User
from app.services import apk_parser, app_update_service


def _encode_string_pool(strings: list[str], utf8: bool = True) -> bytes:
    """构造最小合规的 RES_STRING_POOL_TYPE 二进制块。"""
    encoded_items: list[bytes] = []
    offsets: list[int] = []
    cursor = 0
    for s in strings:
        offsets.append(cursor)
        if utf8:
            raw = s.encode("utf-8")
            u16_len = len(s.encode("utf-16le")) // 2
            item = bytes([u16_len, len(raw)]) + raw + b"\x00"
        else:
            raw = s.encode("utf-16le")
            item = struct.pack("<H", len(s)) + raw + b"\x00\x00"
        encoded_items.append(item)
        cursor += len(item)

    data_blob = b"".join(encoded_items)
    # 4 字节对齐填充
    pad = (4 - (len(data_blob) % 4)) % 4
    data_blob += b"\x00" * pad

    header_size = 28
    strings_start = header_size + len(strings) * 4
    chunk_size = strings_start + len(data_blob)
    flags = 0x0100 if utf8 else 0

    header = struct.pack(
        "<HHIIIIII",
        0x0001,
        header_size,
        chunk_size,
        len(strings),
        0,
        flags,
        strings_start,
        0,
    )
    offset_table = struct.pack(f"<{len(offsets)}I", *offsets) if offsets else b""
    return header + offset_table + data_blob


def _build_synthetic_axml(
    package_name: str,
    version_code: int,
    version_name: str,
    utf8: bool = True,
) -> bytes:
    """构造仅含 <manifest> 根节点的合成二进制 AndroidManifest.xml。"""
    strings = [
        "versionCode",
        "versionName",
        "package",
        "manifest",
        package_name,
        version_name,
    ]
    pool_chunk = _encode_string_pool(strings, utf8=utf8)

    res_map_ids = [0x0101021B, 0x0101021C]
    res_map_chunk = struct.pack("<HHI", 0x0180, 8, 8 + len(res_map_ids) * 4) + struct.pack(
        f"<{len(res_map_ids)}I", *res_map_ids
    )

    attrs = b"".join(
        [
            # versionCode (TYPE_INT_DEC = 0x10)
            struct.pack("<iiiHBBI", -1, 0, -1, 8, 0, 0x10, version_code),
            # versionName (TYPE_STRING = 0x03)
            struct.pack("<iiiHBBI", -1, 1, 5, 8, 0, 0x03, 5),
            # package (TYPE_STRING = 0x03)
            struct.pack("<iiiHBBI", -1, 2, 4, 8, 0, 0x03, 4),
        ]
    )
    ext_header = struct.pack("<iiHHHHHH", -1, 3, 20, 20, 3, 0, 0, 0)
    node_size = 16 + len(ext_header) + len(attrs)
    start_elem_chunk = struct.pack("<HHIII", 0x0102, 16, node_size, 1, 0xFFFFFFFF) + ext_header + attrs

    body = pool_chunk + res_map_chunk + start_elem_chunk
    return struct.pack("<HHI", 0x0003, 8, 8 + len(body)) + body


def _build_synthetic_apk(
    package_name: str = "com.example.dinoroar",
    version_code: int = 33,
    version_name: str = "1.5.0",
    abis: tuple[str, ...] = ("arm64-v8a",),
    include_dex: bool = True,
    utf8: bool = True,
) -> bytes:
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr(
            "AndroidManifest.xml",
            _build_synthetic_axml(package_name, version_code, version_name, utf8=utf8),
        )
        if include_dex:
            zf.writestr("classes.dex", b"dex\n035\x00" + b"\x00" * 32)
        for abi in abis:
            zf.writestr(f"lib/{abi}/libdummy.so", b"\x7fELF" + b"\x00" * 16)
    return buf.getvalue()


@pytest.fixture()
def isolated_app_update_env(tmp_path, monkeypatch):
    data_dir = tmp_path / "data"
    data_dir.mkdir(parents=True, exist_ok=True)
    monkeypatch.setattr(settings, "data_dir", str(data_dir))
    return data_dir


@pytest.fixture()
def client(isolated_app_update_env):
    return TestClient(app)


@pytest.fixture()
def admin_override():
    fake_admin = User(id=1, username="admin_test", is_admin=True)
    app.dependency_overrides[get_current_admin] = lambda: fake_admin
    yield fake_admin
    app.dependency_overrides.pop(get_current_admin, None)


def test_axml_parser_utf8_and_utf16(tmp_path):
    for utf8_mode in (True, False):
        apk_bytes = _build_synthetic_apk(
            version_code=45,
            version_name="2.1.0-beta",
            abis=("arm64-v8a", "armeabi-v7a"),
            utf8=utf8_mode,
        )
        apk_path = tmp_path / f"sample_{'u8' if utf8_mode else 'u16'}.apk"
        apk_path.write_bytes(apk_bytes)
        info = apk_parser.parse_and_validate_apk(apk_path)
        assert info.package_name == "com.example.dinoroar"
        assert info.version_code == 45
        assert info.version_name == "2.1.0-beta"
        assert info.abi_list == ["arm64-v8a", "armeabi-v7a"]


def test_apk_parser_rejects_invalid_packages(tmp_path):
    bad_zip = tmp_path / "not_zip.apk"
    bad_zip.write_bytes(b"not a zip file")
    with pytest.raises(apk_parser.ApkValidationError, match="有效的 APK/ZIP"):
        apk_parser.parse_and_validate_apk(bad_zip)

    wrong_pkg = tmp_path / "wrong_pkg.apk"
    wrong_pkg.write_bytes(_build_synthetic_apk(package_name="com.other.app"))
    with pytest.raises(apk_parser.ApkValidationError, match="包名不匹配"):
        apk_parser.parse_and_validate_apk(wrong_pkg)

    no_dex = tmp_path / "no_dex.apk"
    no_dex.write_bytes(_build_synthetic_apk(include_dex=False))
    with pytest.raises(apk_parser.ApkValidationError, match="classes"):
        apk_parser.parse_and_validate_apk(no_dex)


def test_public_empty_state_and_admin_auth(client):
    r_latest = client.get("/api/app-update/latest")
    assert r_latest.status_code == 200
    assert r_latest.json()["has_release"] is False

    r_dl = client.get("/api/app-update/download")
    assert r_dl.status_code == 404

    r_page = client.get("/app/download")
    assert r_page.status_code == 200
    assert "暂未发布" in r_page.text
    assert "MicroMessenger" in r_page.text

    # 管理接口未登录应返回 401
    assert client.get("/api/app-update/admin/current").status_code == 401
    assert client.delete("/api/app-update/admin/current").status_code == 401


def test_upload_download_range_conflict_notes_and_delete(client, admin_override, isolated_app_update_env):
    apk_v33 = _build_synthetic_apk(version_code=33, version_name="1.5.0")
    sha_v33 = hashlib.sha256(apk_v33).hexdigest()

    # 1. 非法后缀拦截
    r_bad = client.post(
        "/api/app-update/admin/upload",
        files={"file": ("demo.zip", apk_v33, "application/zip")},
    )
    assert r_bad.status_code == 400

    # 2. 正常上传 v1.5.0 (Build 33)
    r_up = client.post(
        "/api/app-update/admin/upload",
        files={"file": ("DinoRoar-v1.5.0.apk", apk_v33, "application/vnd.android.package-archive")},
        data={"release_notes": "新增应用内自更新"},
    )
    assert r_up.status_code == 200
    body = r_up.json()
    assert body["has_release"] is True
    assert body["version_code"] == 33
    assert body["version_name"] == "1.5.0"
    assert body["sha256"] == sha_v33
    assert body["release_notes"] == "新增应用内自更新"

    # 3. 免登录查询与落地页渲染
    r_latest = client.get("/api/app-update/latest")
    assert r_latest.status_code == 200
    assert r_latest.json()["version_code"] == 33
    assert r_latest.json()["download_url"] == "/api/app-update/download"

    r_page = client.get("/app/download")
    assert r_page.status_code == 200
    assert "v1.5.0" in r_page.text
    assert "新增应用内自更新" in r_page.text

    # 4. 全量下载与 Range 206 断点续传验证
    r_dl = client.get("/api/app-update/download")
    assert r_dl.status_code == 200
    assert r_dl.headers["X-Apk-Sha256"] == sha_v33
    assert r_dl.content == apk_v33

    r_range = client.get("/api/app-update/download", headers={"Range": "bytes=0-15"})
    assert r_range.status_code == 206
    assert r_range.content == apk_v33[:16]

    # 5. 同版本/降级默认返回 409
    apk_v32 = _build_synthetic_apk(version_code=32, version_name="1.4.1")
    r_conflict = client.post(
        "/api/app-update/admin/upload",
        files={"file": ("DinoRoar-v1.4.1.apk", apk_v32, "application/vnd.android.package-archive")},
    )
    assert r_conflict.status_code == 409
    assert r_conflict.json()["detail"]["code"] == "VERSION_NOT_HIGHER"

    # 6. 确认 allow_downgrade=true 覆盖并删除旧 APK
    r_force = client.post(
        "/api/app-update/admin/upload",
        files={"file": ("DinoRoar-v1.4.1.apk", apk_v32, "application/vnd.android.package-archive")},
        data={"release_notes": "回退测试", "allow_downgrade": "true"},
    )
    assert r_force.status_code == 200
    assert r_force.json()["version_code"] == 32
    releases_dir = app_update_service.get_app_releases_dir()
    apk_files = list(releases_dir.glob("*.apk"))
    assert len(apk_files) == 1

    # 7. 单独修改更新说明
    r_notes = client.patch(
        "/api/app-update/admin/release-notes",
        json={"release_notes": "补充说明：修复若干问题"},
    )
    assert r_notes.status_code == 200
    assert r_notes.json()["release_notes"] == "补充说明：修复若干问题"

    # 8. 下架删除
    r_del = client.delete("/api/app-update/admin/current")
    assert r_del.status_code == 200
    assert r_del.json()["deleted"] is True
    assert list(releases_dir.glob("*.apk")) == []
    assert client.get("/api/app-update/latest").json()["has_release"] is False

