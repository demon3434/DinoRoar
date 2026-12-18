"""
贴纸包与画布包 ZIP 导入导出通用引擎：防路径穿越安全解压、过期清理、缩略图生成与冲突判定。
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
from typing import Optional, List, Dict, Tuple
from PIL import Image


def make_series_dir_name(series_id: int, series_name: str) -> str:
    """
    构造安全的系列归档目录名 series_{id}_{sanitized_name}
    """
    safe_name = re.sub(r"[^\w\u4e00-\u9fa5]", "_", series_name or "")
    return f"series_{series_id}_{safe_name}"


def build_pack_info(
    series_info_list: list,
    pack_type: Optional[str] = None,
    collections: Optional[list] = None,
    spec_version: Optional[str] = None,
) -> dict:
    """
    生成标准 pack_info.json 描述结构（传入 collections 或指定 2.0 时自动升级为 2.0 规范）
    """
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


def clean_stale_temp_imports(temp_dir: Path, max_age_seconds: int = 1800) -> None:
    """
    清理临时导入目录中超过指定时长未处理的陈旧临时文件夹
    """
    if not temp_dir.exists():
        return
    now = datetime.datetime.now().timestamp()
    for item in temp_dir.iterdir():
        if item.is_dir():
            try:
                if now - item.stat().st_mtime > max_age_seconds:
                    shutil.rmtree(item, ignore_errors=True)
            except Exception:
                pass


def cancel_import_temp(temp_dir: Path, temp_token: str) -> None:
    """
    按安全 token 立即清理指定临时导入解压目录
    """
    if not temp_token:
        return
    safe_token = os.path.basename(temp_token.strip())
    if not safe_token:
        return
    target_dir = temp_dir / safe_token
    if target_dir.exists():
        shutil.rmtree(target_dir, ignore_errors=True)


def safe_extract_pack_zip(
    zip_bytes: bytes,
    temp_dir: Path,
    max_size_bytes: int,
    label: str = "资源包",
    expected_type: Optional[str] = None,
) -> Tuple[str, Path, dict]:
    """
    校验大小限制、防 Zip-Slip 路径穿越解压上传包，并读取验证 pack_info.json。
    返回 (temp_token, target_dir, pack_info)；校验失败自动清理临时目录并抛出 ValueError。
    """
    clean_stale_temp_imports(temp_dir)

    if len(zip_bytes) > max_size_bytes:
        max_mb = max_size_bytes // (1024 * 1024)
        raise ValueError(f"上传的{label}不能超过 {max_mb}MB")

    temp_token = uuid.uuid4().hex
    target_dir = temp_dir / temp_token
    target_dir.mkdir(parents=True, exist_ok=True)

    try:
        with zipfile.ZipFile(io.BytesIO(zip_bytes), "r") as zf:
            target_dir_canonical = os.path.realpath(target_dir)
            for member in zf.infolist():
                extracted_path = os.path.realpath(target_dir / member.filename)
                if not extracted_path.startswith(target_dir_canonical):
                    raise ValueError(f"极高风险：检测到{label}中包含路径穿越越权文件")
            zf.extractall(target_dir)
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

    if expected_type and pack_info.get("type") != expected_type:
        shutil.rmtree(target_dir, ignore_errors=True)
        raise ValueError(f"格式错误：上传的文件非{label}")

    return temp_token, target_dir, pack_info


def generate_thumbnail_b64(
    img_path: Path,
    max_dim: int = 160,
    preserve_jpeg: bool = False,
) -> str:
    """
    为导入预览生成轻量级 Base64 缩略图。
    preserve_jpeg=False 固定转 PNG RGBA 保留透明通道（贴纸）；
    preserve_jpeg=True 无透明通道时转 JPEG 以压缩画布预览 JSON 体积。
    """
    try:
        with Image.open(img_path) as im:
            buf = io.BytesIO()
            if preserve_jpeg:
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

            if not preserve_jpeg and getattr(im, "is_animated", False) and getattr(im, "n_frames", 1) > 1:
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


def order_parsed_series(raw_series_map: Dict[str, dict], pack_info: dict) -> List[dict]:
    """
    按 pack_info.series_list 指定顺序排列解析出的系列，其余按 sort_order 升序追加
    """
    parsed_series_list: List[dict] = []
    pack_series_info = pack_info.get("series_list", [])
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

