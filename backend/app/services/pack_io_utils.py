"""
贴纸包、画布包与主题综合包 ZIP 导入导出通用引擎：
流式分块上传落盘、防路径穿越安全解压、智能 ZIP_STORED 写入、过期清理、缩略图生成与冲突判定。
"""

import io
import os
import re
import json
import uuid
import shutil
import base64
import zipfile
import datetime
from pathlib import Path
from typing import Optional, List, Dict, Sequence, Tuple
from PIL import Image

STREAM_CHUNK_SIZE = 256 * 1024
PRECOMPRESSED_EXTENSIONS = {
    ".webp",
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".avif",
    ".mp4",
    ".webm",
    ".zip",
}


def make_series_dir_name(series_id: int, series_name: str) -> str:
    """构造安全的系列归档目录名 series_{id}_{sanitized_name}。"""
    safe_name = re.sub(r"[^\w\u4e00-\u9fa5]", "_", series_name or "")
    return f"series_{series_id}_{safe_name}"


def normalize_pack_type(pack_info: dict) -> str:
    """归一化识别 pack_info.json 的包类型（兼容未声明 type 的历史贴纸包）。"""
    raw_type = str((pack_info or {}).get("type") or "").strip().lower()
    if raw_type == "collection_bundle":
        return "collection_bundle"
    if raw_type == "canvases":
        return "canvases"
    return "stickers"


def write_file_smart_to_zip(zf: zipfile.ZipFile, src_path: Path, arcname: str) -> None:
    """已压缩媒体文件走 ZIP_STORED 免重复压缩提速，文本等其余文件走 ZIP_DEFLATED。"""
    compress_type = (
        zipfile.ZIP_STORED
        if src_path.suffix.lower() in PRECOMPRESSED_EXTENSIONS
        else zipfile.ZIP_DEFLATED
    )
    zf.write(src_path, arcname, compress_type=compress_type)


def write_json_to_zip(zf: zipfile.ZipFile, arcname: str, data: dict) -> None:
    """以 UTF-8 + ZIP_DEFLATED 写入规范 JSON 描述文件。"""
    zf.writestr(
        arcname,
        json.dumps(data, ensure_ascii=False, indent=2),
        compress_type=zipfile.ZIP_DEFLATED,
    )


def build_pack_info(
    series_info_list: list,
    pack_type: Optional[str] = None,
    collections: Optional[list] = None,
    spec_version: Optional[str] = None,
) -> dict:
    """生成标准 pack_info.json 描述结构（传入 collections 或指定 2.0 时自动升级为 2.0 规范）。"""
    resolved_version = spec_version or ("2.0" if collections is not None else "1.0")
    info = {
        "spec_version": resolved_version,
        "app": "DinoRoar",
        "exported_at": datetime.datetime.utcnow().isoformat() + "Z",
        "series_count": len(series_info_list),
        "series_list": series_info_list,
    }
    if collections is not None:
        info["collections"] = collections
    if pack_type:
        info["type"] = pack_type
    return info


def clean_stale_temp_imports(temp_dir: Path, max_age_seconds: int = 1800) -> dict:
    """清理临时导入目录中超过指定时长未处理的陈旧临时文件夹及临时 .zip。"""
    deleted_files: List[str] = []
    freed_bytes = 0
    if not temp_dir.exists():
        return {"deleted_files": deleted_files, "freed_bytes": freed_bytes}
    now = datetime.datetime.now().timestamp()
    for item in temp_dir.iterdir():
        try:
            if now - item.stat().st_mtime <= max_age_seconds:
                continue
            if item.is_dir():
                dir_bytes = sum(
                    f.stat().st_size for f in item.rglob("*") if f.is_file()
                )
                shutil.rmtree(item, ignore_errors=True)
                deleted_files.append(item.name)
                freed_bytes += dir_bytes
            elif item.is_file():
                f_size = item.stat().st_size
                item.unlink(missing_ok=True)
                deleted_files.append(item.name)
                freed_bytes += f_size
        except Exception:
            pass
    return {"deleted_files": deleted_files, "freed_bytes": freed_bytes}


def cancel_import_temp(temp_dir: Path, temp_token: str) -> None:
    """按安全 token 立即清理指定临时导入解压目录。"""
    if not temp_token:
        return
    safe_token = os.path.basename(temp_token.strip())
    if not safe_token:
        return
    target_dir = temp_dir / safe_token
    if target_dir.exists():
        shutil.rmtree(target_dir, ignore_errors=True)


async def stream_upload_file_to_temp(
    upload_file,
    temp_dir: Path,
    max_size_bytes: int,
    label: str = "资源包",
) -> Tuple[Path, int]:
    """
    256KB 分块流式接收上传 ZIP 到临时磁盘文件，边写边累加字节。
    超限瞬间中断读取、删除临时文件并抛出 ValueError（内存占用恒定 < 2MB）。
    """
    temp_dir.mkdir(parents=True, exist_ok=True)
    clean_stale_temp_imports(temp_dir)
    tmp_zip = temp_dir / f".upload_{uuid.uuid4().hex}.zip"
    total_size = 0
    try:
        with tmp_zip.open("wb") as fp:
            while True:
                chunk = await upload_file.read(STREAM_CHUNK_SIZE)
                if not chunk:
                    break
                total_size += len(chunk)
                if total_size > max_size_bytes:
                    max_mb = max_size_bytes // (1024 * 1024)
                    raise ValueError(f"上传的{label}不能超过 {max_mb} MB")
                fp.write(chunk)
        if total_size <= 0:
            raise ValueError(f"上传的{label}文件为空")
        return tmp_zip, total_size
    except Exception:
        tmp_zip.unlink(missing_ok=True)
        raise


def _format_expected_type_error(label: str) -> str:
    return f"格式错误：上传的文件非{label}"


def safe_extract_pack_zip_file(
    zip_path: Path,
    temp_dir: Path,
    max_size_bytes: Optional[int] = None,
    label: str = "资源包",
    expected_types: Optional[Sequence[str]] = None,
) -> Tuple[str, Path, dict]:
    """
    直接从磁盘 ZIP 文件防 Zip-Slip 流式安全解压，校验 pack_info.json 与包类型。
    返回 (temp_token, target_dir, pack_info)；校验失败自动清理临时目录并抛出 ValueError。
    """
    temp_dir.mkdir(parents=True, exist_ok=True)
    clean_stale_temp_imports(temp_dir)

    if not zip_path.exists() or not zip_path.is_file():
        raise ValueError(f"未找到待解压的{label}文件")
    if max_size_bytes is not None and zip_path.stat().st_size > max_size_bytes:
        max_mb = max_size_bytes // (1024 * 1024)
        raise ValueError(f"上传的{label}不能超过 {max_mb} MB")

    temp_token = uuid.uuid4().hex
    target_dir = temp_dir / temp_token
    target_dir.mkdir(parents=True, exist_ok=True)

    try:
        with zipfile.ZipFile(zip_path, "r") as zf:
            target_dir_canonical = os.path.realpath(target_dir)
            safe_prefix = target_dir_canonical + os.sep
            for member in zf.infolist():
                member_name = member.filename.replace("\\", "/")
                if member_name.startswith("/") or ".." in member_name.split("/"):
                    raise ValueError(f"极高风险：检测到{label}中包含路径穿越越权文件")
                extracted_path = os.path.realpath(target_dir / member.filename)
                if extracted_path != target_dir_canonical and not extracted_path.startswith(safe_prefix):
                    raise ValueError(f"极高风险：检测到{label}中包含路径穿越越权文件")
                if member.is_dir():
                    Path(extracted_path).mkdir(parents=True, exist_ok=True)
                    continue
                out_path = Path(extracted_path)
                out_path.parent.mkdir(parents=True, exist_ok=True)
                with zf.open(member, "r") as src_fp, out_path.open("wb") as dst_fp:
                    shutil.copyfileobj(src_fp, dst_fp, length=STREAM_CHUNK_SIZE)
    except ValueError:
        shutil.rmtree(target_dir, ignore_errors=True)
        raise
    except Exception as e:
        shutil.rmtree(target_dir, ignore_errors=True)
        raise ValueError(f"{label}格式非法或解析解压失败: {str(e)}")

    pack_info_path = target_dir / "pack_info.json"
    if not pack_info_path.exists():
        shutil.rmtree(target_dir, ignore_errors=True)
        raise ValueError("解压失败：缺失标准 pack_info.json 规范描述文件")

    try:
        with open(pack_info_path, "r", encoding="utf-8") as f:
            pack_info = json.load(f)
    except Exception as e:
        shutil.rmtree(target_dir, ignore_errors=True)
        raise ValueError(f"pack_info.json 解析失败: {str(e)}")

    if expected_types:
        actual_type = normalize_pack_type(pack_info)
        allowed = {t.lower() for t in expected_types}
        if actual_type not in allowed:
            shutil.rmtree(target_dir, ignore_errors=True)
            raise ValueError(_format_expected_type_error(label))

    return temp_token, target_dir, pack_info


def safe_extract_pack_zip(
    zip_bytes: bytes,
    temp_dir: Path,
    max_size_bytes: int,
    label: str = "资源包",
    expected_type: Optional[str] = None,
) -> Tuple[str, Path, dict]:
    """向后兼容内存字节入口：先校验并落盘临时文件，再委托 safe_extract_pack_zip_file。"""
    temp_dir.mkdir(parents=True, exist_ok=True)
    if len(zip_bytes) > max_size_bytes:
        max_mb = max_size_bytes // (1024 * 1024)
        raise ValueError(f"上传的{label}不能超过 {max_mb}MB")

    tmp_zip = temp_dir / f".bytes_{uuid.uuid4().hex}.zip"
    try:
        tmp_zip.write_bytes(zip_bytes)
        expected_types = [expected_type] if expected_type else None
        return safe_extract_pack_zip_file(
            zip_path=tmp_zip,
            temp_dir=temp_dir,
            max_size_bytes=max_size_bytes,
            label=label,
            expected_types=expected_types,
        )
    finally:
        tmp_zip.unlink(missing_ok=True)


def generate_thumbnail_b64(
    img_path: Path,
    max_dim: int = 160,
    preserve_jpeg: bool = False,
    allow_animated_passthrough: bool = True,
) -> str:
    """
    为导入预览生成轻量级 Base64 缩略图。
    preserve_jpeg=False 固定转 PNG RGBA 保留透明通道（贴纸）；
    preserve_jpeg=True 无透明通道时转 JPEG 以压缩画布预览 JSON 体积，并启用 DCT 降采样提速。
    allow_animated_passthrough=False 时强制输出静态 PNG 缩略图（用于大包动图预览预算熔断）。
    """
    try:
        with Image.open(img_path) as im:
            buf = io.BytesIO()
            if preserve_jpeg:
                if (im.format or "").upper() == "JPEG":
                    try:
                        im.draft("RGB", (max_dim, max_dim))
                    except Exception:
                        pass
                w, h = im.size
                if w > max_dim:
                    new_h = max(1, int(h * (max_dim / w)))
                    im = im.resize((max_dim, new_h), Image.Resampling.BILINEAR)
                if im.mode in ("RGBA", "LA") or (im.mode == "P" and "transparency" in im.info):
                    im.save(buf, format="PNG", optimize=True)
                    ext = "png"
                else:
                    if im.mode != "RGB":
                        im = im.convert("RGB")
                    im.save(buf, format="JPEG", quality=70, optimize=True)
                    ext = "jpeg"
                return f"data:image/{ext};base64," + base64.b64encode(buf.getvalue()).decode("utf-8")

            if (
                allow_animated_passthrough
                and not preserve_jpeg
                and getattr(im, "is_animated", False)
                and getattr(im, "n_frames", 1) > 1
            ):
                try:
                    if img_path.stat().st_size <= 512 * 1024:
                        mime_ext = (im.format or img_path.suffix.lstrip(".") or "webp").lower()
                        if mime_ext not in ("webp", "gif"):
                            mime_ext = "webp"
                        with open(img_path, "rb") as raw_f:
                            return f"data:image/{mime_ext};base64," + base64.b64encode(raw_f.read()).decode("utf-8")
                except Exception:
                    pass

            im.thumbnail((max_dim, max_dim), Image.Resampling.BILINEAR)
            if im.mode != "RGBA":
                im = im.convert("RGBA")
            im.save(buf, format="PNG", optimize=True)
            return "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode("utf-8")
    except Exception:
        try:
            with open(img_path, "rb") as imf:
                ext = img_path.suffix.lstrip(".").lower() or "png"
                if not preserve_jpeg:
                    ext = "png"
                return f"data:image/{ext};base64," + base64.b64encode(imf.read()).decode("utf-8")
        except Exception:
            return ""


def order_parsed_series(
    raw_series_map: Dict[str, dict],
    pack_info: dict,
    series_list_key: str = "series_list",
) -> List[dict]:
    """按 pack_info 指定列表顺序排列解析出的系列，其余按 sort_order 升序追加。"""
    parsed_series_list: List[dict] = []
    pack_series_info = pack_info.get(series_list_key, [])
    if pack_series_info and isinstance(pack_series_info, list):
        for s_info in pack_series_info:
            d_name = s_info.get("dir_name") if isinstance(s_info, dict) else s_info
            if d_name in raw_series_map:
                parsed_series_list.append(raw_series_map.pop(d_name))

    remaining = list(raw_series_map.values())
    remaining.sort(key=lambda x: x.get("sort_order", 0))
    parsed_series_list.extend(remaining)
    return parsed_series_list


def resolve_series_conflict(
    raw_name: str,
    existing_series_map: Dict[str, int],
    conflict_resolution: str,
) -> Tuple[Optional[str], Optional[int], bool]:
    """
    处理同名系列导入冲突策略：skip / merge / rename。
    返回 (final_series_name, existing_series_id, should_skip)。
    """
    if raw_name not in existing_series_map:
        return raw_name, None, False
    if conflict_resolution == "skip":
        return None, None, True
    if conflict_resolution == "merge":
        return raw_name, existing_series_map[raw_name], False
    if conflict_resolution == "rename":
        idx = 1
        while f"{raw_name}_{idx}" in existing_series_map:
            idx += 1
        return f"{raw_name}_{idx}", None, False
    return raw_name, None, False
