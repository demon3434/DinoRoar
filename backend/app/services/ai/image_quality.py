"""
纯 Pillow 零依赖图像 EXIF 方向摆正、压缩编码与像素清晰度预检模块。
用于拦截捂镜头纯黑/纯白/极度过曝/无纹理废片，并对失焦/偏暗图给出预警信号。
"""

import base64
import io
import logging
from dataclasses import dataclass
from pathlib import Path
from typing import Literal, Optional

from PIL import Image, ImageFilter, ImageOps, ImageStat

logger = logging.getLogger("DinoRoar.ai_image_quality")

ClarityLevel = Literal["clear", "low_clarity_warn", "unreadable"]


@dataclass
class ImageEncodeResult:
    """单张图片编码与清晰度预检结果。"""

    data_url: Optional[str]
    clarity_level: ClarityLevel
    reason: str = ""
    width: int = 0
    height: int = 0


def evaluate_image_clarity(rgb_img: Image.Image) -> tuple[ClarityLevel, str]:
    """
    基于灰度亮度均值、像素标准差与边缘锐度做快速启发式清晰度预检（0ms 级）。
    - unreadable：纯黑、纯白、捂镜头、极度过曝或几乎无纹理废片（跳过送入大模型）；
    - low_clarity_warn：偏暗、对比度低或明显失焦（继续送入，但在提示词中附加谨慎提示）；
    - clear：常规可辨认图像。
    """
    gray = rgb_img.convert("L")
    # 使用适中分析尺寸保证边缘均值稳定且开销极低
    probe = gray.copy()
    probe.thumbnail((256, 256), Image.Resampling.BILINEAR)
    stat = ImageStat.Stat(probe)
    mean_val = float(stat.mean[0]) if stat.mean else 0.0
    std_val = float(stat.stddev[0]) if stat.stddev else 0.0

    edge_img = probe.filter(ImageFilter.FIND_EDGES)
    edge_stat = ImageStat.Stat(edge_img)
    edge_mean = float(edge_stat.mean[0]) if edge_stat.mean else 0.0

    if std_val < 8.0:
        return "unreadable", "画面几乎纯色或无纹理"
    if mean_val < 12.0:
        return "unreadable", "画面过于漆黑"
    if mean_val > 246.0:
        return "unreadable", "画面极度过曝泛白"
    if edge_mean < 2.2 and std_val < 18.0:
        return "unreadable", "画面严重失焦模糊"

    if mean_val < 35.0:
        return "low_clarity_warn", "画面偏暗"
    if edge_mean < 7.5 or std_val < 25.0:
        return "low_clarity_warn", "画面偏模糊或对比度偏低"
    return "clear", ""


def prepare_vision_image(
    file_path: str,
    max_side: int = 768,
    quality: int = 80,
) -> ImageEncodeResult:
    """
    打开图片 → EXIF 方向自动摆正 → 转 RGB → 等比缩放至 max_side（默认 768px）→ 清晰度预检 → JPEG DataURL。
    """
    path = Path(file_path)
    if not path.is_file():
        return ImageEncodeResult(data_url=None, clarity_level="unreadable", reason="图片文件不存在")

    try:
        with Image.open(path) as raw_img:
            # 必须在 convert/thumbnail 前执行 EXIF 方向摆正，防止手机竖拍图横躺送入模型
            transposed = ImageOps.exif_transpose(raw_img)
            rgb = transposed.convert("RGB")
            rgb.thumbnail((max_side, max_side), Image.Resampling.LANCZOS)
            width, height = rgb.size
            clarity_level, reason = evaluate_image_clarity(rgb)
            if clarity_level == "unreadable":
                return ImageEncodeResult(
                    data_url=None,
                    clarity_level="unreadable",
                    reason=reason,
                    width=width,
                    height=height,
                )

            buf = io.BytesIO()
            rgb.save(buf, format="JPEG", quality=quality, optimize=True)
            b64 = base64.b64encode(buf.getvalue()).decode("ascii")
            return ImageEncodeResult(
                data_url=f"data:image/jpeg;base64,{b64}",
                clarity_level=clarity_level,
                reason=reason,
                width=width,
                height=height,
            )
    except Exception as err:
        logger.warning(f"图片方向摆正或压缩编码失败: {err}")
        return ImageEncodeResult(data_url=None, clarity_level="unreadable", reason="图片解码失败")

