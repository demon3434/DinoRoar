"""
纯 Python Android APK 校验与元数据解析器。

仅依赖标准库（zipfile / struct / hashlib / re）与仓库既有 cryptography 库，
用于从上传的 APK 文件中自动提取 packageName、versionCode、versionName、ABI 列表
及可选的 v1 JAR 签名证书 SHA-256 指纹，避免引入重型第三方解析依赖。
"""

from __future__ import annotations

import hashlib
import re
import struct
import zipfile
from dataclasses import dataclass
from pathlib import Path
from typing import Optional

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.serialization import pkcs7

EXPECTED_PACKAGE_NAME = "com.example.dinoroar"

# Android 二进制 XML（AXML）Chunk 与属性类型常量
_RES_STRING_POOL_TYPE = 0x0001
_RES_XML_TYPE = 0x0003
_RES_XML_START_ELEMENT_TYPE = 0x0102
_RES_XML_RESOURCE_MAP_TYPE = 0x0180

_FLAG_UTF8 = 0x0100

_ATTR_RES_VERSION_CODE = 0x0101021B
_ATTR_RES_VERSION_NAME = 0x0101021C
_ATTR_RES_VERSION_CODE_MAJOR = 0x01010576

_TYPE_STRING = 0x03
_TYPE_INT_DEC = 0x10
_TYPE_INT_HEX = 0x11


class ApkValidationError(ValueError):
    """APK 文件结构非法、损坏或包名不符合预期时抛出的业务异常。"""


@dataclass(frozen=True)
class ParsedApkInfo:
    """从 APK 解析出的核心发布元数据。"""

    package_name: str
    version_code: int
    version_name: str
    abi_list: list[str]
    cert_sha256: str = ""


def _read_length8(buf: bytes, pos: int) -> tuple[int, int]:
    """读取 UTF-8 字符串池中的 1~2 字节长度字段。"""
    if pos >= len(buf):
        raise ApkValidationError("APK 清单字符串池长度字段越界")
    first = buf[pos]
    pos += 1
    if first & 0x80:
        if pos >= len(buf):
            raise ApkValidationError("APK 清单字符串池扩展长度字段越界")
        second = buf[pos]
        pos += 1
        return ((first & 0x7F) << 8) | second, pos
    return first, pos


def _read_length16(buf: bytes, pos: int) -> tuple[int, int]:
    """读取 UTF-16LE 字符串池中的 1~2 个 uint16 长度字段。"""
    if pos + 2 > len(buf):
        raise ApkValidationError("APK 清单 UTF-16 字符串池长度字段越界")
    first = struct.unpack_from("<H", buf, pos)[0]
    pos += 2
    if first & 0x8000:
        if pos + 2 > len(buf):
            raise ApkValidationError("APK 清单 UTF-16 字符串池扩展长度字段越界")
        second = struct.unpack_from("<H", buf, pos)[0]
        pos += 2
        return ((first & 0x7FFF) << 16) | second, pos
    return first, pos


def _parse_string_pool(axml_bytes: bytes, chunk_offset: int, header_size: int, chunk_size: int) -> list[str]:
    """解析 RES_STRING_POOL_TYPE，兼容 UTF-8 与 UTF-16LE 两种编码。"""
    if header_size < 28 or chunk_offset + chunk_size > len(axml_bytes):
        raise ApkValidationError("APK 清单字符串池头信息损坏")

    string_count, _style_count, flags, strings_start, _styles_start = struct.unpack_from(
        "<IIIII", axml_bytes, chunk_offset + 8
    )
    is_utf8 = bool(flags & _FLAG_UTF8)
    offsets_pos = chunk_offset + header_size
    data_base = chunk_offset + strings_start
    chunk_end = chunk_offset + chunk_size

    if offsets_pos + string_count * 4 > chunk_end:
        raise ApkValidationError("APK 清单字符串偏移表越界")

    result: list[str] = []
    for i in range(string_count):
        str_rel_offset = struct.unpack_from("<I", axml_bytes, offsets_pos + i * 4)[0]
        pos = data_base + str_rel_offset
        if pos >= chunk_end:
            result.append("")
            continue
        if is_utf8:
            # UTF-8 字符串前先存放 UTF-16 字符数，再存放 UTF-8 字节数
            _, pos = _read_length8(axml_bytes, pos)
            byte_len, pos = _read_length8(axml_bytes, pos)
            if pos + byte_len > chunk_end:
                raise ApkValidationError("APK 清单 UTF-8 字符串内容越界")
            result.append(axml_bytes[pos : pos + byte_len].decode("utf-8", errors="replace"))
        else:
            char_len, pos = _read_length16(axml_bytes, pos)
            byte_len = char_len * 2
            if pos + byte_len > chunk_end:
                raise ApkValidationError("APK 清单 UTF-16 字符串内容越界")
            result.append(axml_bytes[pos : pos + byte_len].decode("utf-16le", errors="replace"))
    return result


def _parse_resource_map(axml_bytes: bytes, chunk_offset: int, header_size: int, chunk_size: int) -> dict[int, int]:
    """解析 RES_XML_RESOURCE_MAP_TYPE，建立 string_index -> resource_id 映射。"""
    payload_start = chunk_offset + header_size
    payload_end = chunk_offset + chunk_size
    count = max(0, (payload_end - payload_start) // 4)
    res_map: dict[int, int] = {}
    for idx in range(count):
        res_map[idx] = struct.unpack_from("<I", axml_bytes, payload_start + idx * 4)[0]
    return res_map


def parse_apk_manifest_xml(axml_bytes: bytes) -> tuple[str, int, str]:
    """
    解析二进制 AndroidManifest.xml，提取 (package_name, version_code, version_name)。
    """
    total_len = len(axml_bytes)
    if total_len < 8:
        raise ApkValidationError("AndroidManifest.xml 内容过短，不是合法的二进制清单")

    xml_type, xml_header_size, xml_chunk_size = struct.unpack_from("<HHI", axml_bytes, 0)
    if xml_type != _RES_XML_TYPE:
        raise ApkValidationError("AndroidManifest.xml 并非二进制 AXML 格式")

    parse_end = min(total_len, xml_chunk_size) if xml_chunk_size >= xml_header_size else total_len
    offset = xml_header_size
    strings: list[str] = []
    res_map: dict[int, int] = {}

    while offset + 8 <= parse_end:
        chunk_type, header_size, chunk_size = struct.unpack_from("<HHI", axml_bytes, offset)
        if chunk_size < 8 or offset + chunk_size > total_len:
            break

        if chunk_type == _RES_STRING_POOL_TYPE:
            strings = _parse_string_pool(axml_bytes, offset, header_size, chunk_size)
        elif chunk_type == _RES_XML_RESOURCE_MAP_TYPE:
            res_map = _parse_resource_map(axml_bytes, offset, header_size, chunk_size)
        elif chunk_type == _RES_XML_START_ELEMENT_TYPE:
            ext_offset = offset + header_size
            if ext_offset + 20 > offset + chunk_size:
                break
            _ns_idx, name_idx, attr_start, attr_size, attr_count = struct.unpack_from(
                "<iiHHH", axml_bytes, ext_offset
            )
            tag_name = strings[name_idx] if 0 <= name_idx < len(strings) else ""
            if tag_name == "manifest":
                pkg_name = ""
                version_code_minor: Optional[int] = None
                version_code_major: int = 0
                version_name = ""

                attr_cursor = ext_offset + attr_start
                step = attr_size if attr_size >= 20 else 20
                for _ in range(attr_count):
                    if attr_cursor + 20 > offset + chunk_size:
                        break
                    _attr_ns, attr_name_idx, raw_val_idx, _t_size, _t_res0, t_type, t_data = (
                        struct.unpack_from("<iiiHBBI", axml_bytes, attr_cursor)
                    )
                    attr_cursor += step

                    attr_name = strings[attr_name_idx] if 0 <= attr_name_idx < len(strings) else ""
                    attr_res_id = res_map.get(attr_name_idx)

                    if attr_name == "package":
                        if 0 <= raw_val_idx < len(strings):
                            pkg_name = strings[raw_val_idx].strip()
                        elif t_type == _TYPE_STRING and 0 <= t_data < len(strings):
                            pkg_name = strings[t_data].strip()
                    elif attr_res_id == _ATTR_RES_VERSION_CODE or attr_name == "versionCode":
                        if t_type in (_TYPE_INT_DEC, _TYPE_INT_HEX):
                            version_code_minor = int(t_data)
                        elif 0 <= raw_val_idx < len(strings) and strings[raw_val_idx].isdigit():
                            version_code_minor = int(strings[raw_val_idx])
                    elif attr_res_id == _ATTR_RES_VERSION_CODE_MAJOR or attr_name == "versionCodeMajor":
                        if t_type in (_TYPE_INT_DEC, _TYPE_INT_HEX):
                            version_code_major = int(t_data)
                    elif attr_res_id == _ATTR_RES_VERSION_NAME or attr_name == "versionName":
                        if 0 <= raw_val_idx < len(strings):
                            version_name = strings[raw_val_idx].strip()
                        elif t_type == _TYPE_STRING and 0 <= t_data < len(strings):
                            version_name = strings[t_data].strip()
                        elif t_type in (_TYPE_INT_DEC, _TYPE_INT_HEX):
                            version_name = str(t_data)

                full_version_code = (
                    ((version_code_major & 0xFFFFFFFF) << 32) | (version_code_minor & 0xFFFFFFFF)
                    if version_code_minor is not None
                    else 0
                )
                return pkg_name, full_version_code, version_name

        offset += chunk_size

    raise ApkValidationError("未能从 AndroidManifest.xml 中定位 <manifest> 根节点")


def _extract_v1_cert_sha256(zf: zipfile.ZipFile) -> str:
    """尝试从 v1 JAR 签名块提取首张证书 SHA-256 指纹；纯 v2/v3 签名时返回空串。"""
    sig_pattern = re.compile(r"^META-INF/[^/]+\.(RSA|DSA|EC)$", re.IGNORECASE)
    for name in zf.namelist():
        if not sig_pattern.match(name):
            continue
        try:
            der_bytes = zf.read(name)
            certs = pkcs7.load_der_pkcs7_certificates(der_bytes)
            if certs:
                return certs[0].fingerprint(hashes.SHA256()).hex().lower()
        except Exception:
            continue
    return ""


def parse_and_validate_apk(
    apk_path: Path,
    expected_package: str = EXPECTED_PACKAGE_NAME,
) -> ParsedApkInfo:
    """校验 APK 压缩结构、核心清单字段及包名一致性，返回解析元数据。"""
    if not apk_path.is_file():
        raise ApkValidationError("待解析的 APK 文件不存在")

    try:
        zf_ctx = zipfile.ZipFile(apk_path, "r")
    except (zipfile.BadZipFile, OSError) as exc:
        raise ApkValidationError(f"上传的文件不是有效的 APK/ZIP 归档包：{exc}") from exc

    with zf_ctx as zf:
        names = zf.namelist()
        if "AndroidManifest.xml" not in names:
            raise ApkValidationError("APK 缺少 AndroidManifest.xml 清单文件")
        has_dex = any(
            re.fullmatch(r"classes\d*\.dex", name) for name in names
        )
        if not has_dex:
            raise ApkValidationError("APK 缺少 classes*.dex 可执行字节码")

        manifest_bytes = zf.read("AndroidManifest.xml")
        package_name, version_code, version_name = parse_apk_manifest_xml(manifest_bytes)

        if not package_name:
            raise ApkValidationError("无法从 APK 中解析包名（package）")
        if expected_package and package_name != expected_package:
            raise ApkValidationError(
                f"APK 包名不匹配：期望 {expected_package}，实际为 {package_name}"
            )
        if version_code <= 0:
            raise ApkValidationError(f"APK versionCode 无效：{version_code}")
        if not version_name:
            raise ApkValidationError("APK 缺少有效的 versionName")

        abi_set: set[str] = set()
        for name in names:
            if name.startswith("lib/"):
                parts = name.split("/")
                if len(parts) >= 3 and parts[1]:
                    abi_set.add(parts[1])

        cert_sha256 = _extract_v1_cert_sha256(zf)

    return ParsedApkInfo(
        package_name=package_name,
        version_code=version_code,
        version_name=version_name,
        abi_list=sorted(abi_set),
        cert_sha256=cert_sha256,
    )

