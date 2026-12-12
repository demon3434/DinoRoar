"""
动图贴纸（Animated WebP / GIF）检测、像素高清缩放、仙术去黑底发光与多帧合成服务（纯 Python + Pillow）。
"""

import io
from pathlib import Path
from typing import List, Optional, Tuple, Union
from PIL import Image

_ALPHA_LUT_CACHE: dict[int, List[int]] = {}
_UNPREMUL_LUT: Optional[List[List[int]]] = None


def _get_luts(black_floor: int, solid_knee: int = 135) -> Tuple[List[int], List[List[int]]]:
    """懒加载并缓存高光色彩反解与双阈值亮度转透明度查表，消除黑边缘并保留饱满色彩。"""
    global _UNPREMUL_LUT
    if _UNPREMUL_LUT is None:
        _UNPREMUL_LUT = [
            [0 if luma == 0 else min(255, (c * 255) // luma) for c in range(256)]
            for luma in range(256)
        ]
    floor = max(0, min(solid_knee - 1, int(black_floor)))
    if floor not in _ALPHA_LUT_CACHE:
        denom = float(solid_knee - floor)
        _ALPHA_LUT_CACHE[floor] = [
            0 if luma <= floor else (255 if luma >= solid_knee else min(255, int(round((((luma - floor) / denom) ** 0.72) * 255))))
            for luma in range(256)
        ]
    return _ALPHA_LUT_CACHE[floor], _UNPREMUL_LUT


def is_animated_image(source: Union[Path, str, bytes]) -> bool:
    """判断图片路径或字节流是否为包含多帧的动图（Animated WebP / GIF）。"""
    try:
        ctx = io.BytesIO(source) if isinstance(source, (bytes, bytearray)) else Path(source)
        with Image.open(ctx) as im:
            return bool(getattr(im, "is_animated", False)) or int(getattr(im, "n_frames", 1)) > 1
    except Exception:
        return False


def crop_frames_union_bbox(frames: List[Image.Image], pad: int = 0) -> List[Image.Image]:
    """剔除全透明空帧并按所有非空帧 Alpha 通道（alpha > 0）最小包围盒并集统一裁切，保留帧间对齐关系。"""
    if not frames:
        return []
    rgba_frames = [f.convert("RGBA") for f in frames]
    non_empty = [f for f in rgba_frames if f.getchannel("A").getbbox() is not None]
    if not non_empty:
        return [rgba_frames[0]]

    # 仅当所有非空帧画布尺寸不一致时，先居中对齐至统一大画布再求联合包围盒，防止漏裁或错位
    base_size = non_empty[0].size
    if any(f.size != base_size for f in non_empty):
        non_empty = _align_frames_canvas(non_empty)
        base_size = non_empty[0].size

    w, h = base_size
    bboxes = [f.getchannel("A").getbbox() for f in non_empty]
    valid = [b for b in bboxes if b is not None]
    if not valid:
        return non_empty
    x0 = max(0, min(b[0] for b in valid) - pad)
    y0 = max(0, min(b[1] for b in valid) - pad)
    x1 = min(w, max(b[2] for b in valid) + pad)
    y1 = min(h, max(b[3] for b in valid) + pad)
    if x0 >= x1 or y0 >= y1:
        return non_empty
    return [f.crop((x0, y0, x1, y1)) for f in non_empty]


def apply_luma_to_alpha_glow(img: Image.Image, black_floor: int = 14) -> Image.Image:
    """
    将叠加混合残留在图像中的暗黑光晕底转化为平滑 8-bit 透明通道并还原高光色彩。
    """
    rgba = img.convert("RGBA")
    alpha_lut, unpremul_lut = _get_luts(black_floor)
    raw = rgba.tobytes()
    out = bytearray(len(raw))

    for i in range(0, len(raw), 4):
        a = raw[i + 3]
        if a == 0:
            continue
        r = raw[i]
        g = raw[i + 1]
        b = raw[i + 2]
        luma = r if r >= g and r >= b else (g if g >= b else b)
        if luma <= black_floor:
            continue
        new_a = alpha_lut[luma]
        if new_a <= 0:
            continue
        if a < new_a:
            new_a = a
        row = unpremul_lut[luma]
        out[i] = row[r]
        out[i + 1] = row[g]
        out[i + 2] = row[b]
        out[i + 3] = new_a

    return Image.frombytes("RGBA", rgba.size, bytes(out))


def _compute_resize_spec(
    width: int,
    height: int,
    pixel_upscale: bool,
    max_long_edge: int = 512,
) -> Tuple[int, int, Image.Resampling]:
    """根据原图尺寸计算目标宽高及重采样算法，确保小像素精灵整数倍放大至 ~400-520px。"""
    long_edge = max(width, height)
    if long_edge <= 0:
        return width, height, Image.Resampling.NEAREST

    if pixel_upscale:
        if long_edge < 140:
            pixel_cap = max(max_long_edge, 520)
            scale = max(2, min(5, pixel_cap // long_edge))
            return width * scale, height * scale, Image.Resampling.NEAREST
        if long_edge <= 260:
            if long_edge * 2 <= max_long_edge:
                return width * 2, height * 2, Image.Resampling.LANCZOS
            ratio = max_long_edge / long_edge
            return max(1, round(width * ratio)), max(1, round(height * ratio)), Image.Resampling.LANCZOS

    if long_edge > max_long_edge:
        ratio = max_long_edge / long_edge
        return max(1, round(width * ratio)), max(1, round(height * ratio)), Image.Resampling.LANCZOS
    return width, height, Image.Resampling.LANCZOS


def upscale_pixel_frame(
    img: Image.Image,
    target_long_edge: int = 440,
    max_long_edge: int = 512,
) -> Image.Image:
    """按 2K 平板高清策略对单帧执行像素整数放大或最大边封顶缩放。"""
    rgba = img.convert("RGBA")
    _ = target_long_edge  # 保留参数签名兼容
    tw, th, resample = _compute_resize_spec(rgba.width, rgba.height, pixel_upscale=True, max_long_edge=max_long_edge)
    if (tw, th) == rgba.size:
        return rgba
    return rgba.resize((tw, th), resample)


def _align_frames_canvas(frames: List[Image.Image]) -> List[Image.Image]:
    """将尺寸不一致的多帧居中对齐至同一最大透明画布。"""
    max_w = max(f.width for f in frames)
    max_h = max(f.height for f in frames)
    aligned: List[Image.Image] = []
    for f in frames:
        if f.size == (max_w, max_h):
            aligned.append(f)
        else:
            canvas = Image.new("RGBA", (max_w, max_h), (0, 0, 0, 0))
            canvas.paste(f, ((max_w - f.width) // 2, (max_h - f.height) // 2))
            aligned.append(canvas)
    return aligned


def build_animated_webp(
    frames: List[Image.Image],
    fps: int = 8,
    pixel_upscale: bool = True,
    remove_black_glow: bool = False,
    max_edge: int = 512,
    auto_crop: bool = True,
) -> bytes:
    """将有序帧列表合成为支持 8-bit 透明通道的 Animated WebP 字节流。"""
    if not frames:
        raise ValueError("至少需要 1 帧图像才能合成动图")

    working = [f.convert("RGBA") for f in frames]
    # 先去黑底转透明通道，再对齐画布并按 Alpha 联合包围盒统一裁切，防止黑底占位导致漏裁
    if remove_black_glow:
        working = [apply_luma_to_alpha_glow(f) for f in working]

    working = _align_frames_canvas(working)
    if auto_crop:
        working = crop_frames_union_bbox(working, pad=0)

    orig_w, orig_h = working[0].size
    orig_long_edge = max(orig_w, orig_h)

    tw, th, resample = _compute_resize_spec(
        orig_w,
        orig_h,
        pixel_upscale=pixel_upscale,
        max_long_edge=max_edge,
    )
    if (tw, th) != (orig_w, orig_h):
        working = [f.resize((tw, th), resample) for f in working]
        if auto_crop and resample != Image.Resampling.NEAREST:
            # 非最近邻缩放后兜底再紧贴一次 Alpha 联合包围盒，消除 LANCZOS 产生的极淡透明边
            working = crop_frames_union_bbox(working, pad=0)

    clamped_fps = max(1, min(30, int(fps)))
    duration_ms = max(20, int(round(1000 / clamped_fps)))
    use_lossless = pixel_upscale and orig_long_edge < 140

    save_kwargs: dict = {
        "format": "WEBP",
        "method": 4,
    }
    if use_lossless:
        save_kwargs["lossless"] = True
    else:
        save_kwargs["lossless"] = False
        save_kwargs["quality"] = 85

    buf = io.BytesIO()
    if len(working) > 1:
        working[0].save(
            buf,
            save_all=True,
            append_images=working[1:],
            duration=duration_ms,
            loop=0,
            background=(0, 0, 0, 0),
            **save_kwargs,
        )
    else:
        working[0].save(buf, **save_kwargs)
    return buf.getvalue()
