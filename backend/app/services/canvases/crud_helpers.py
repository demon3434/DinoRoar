"""
画布实例上传处理与启停删除辅助服务（从 canvases_service.py 拆出以满足 500 行规范）。
"""

import io
import os
from PIL import Image
from fastapi import UploadFile, HTTPException
from sqlalchemy.orm import Session

from ...config import settings
from ...models import CanvasSet, CanvasInstance

RATIO_FLOAT_MAP = {"16:9": 16 / 9, "4:3": 4 / 3, "1:1": 1.0, "2:1": 2.0, "9:16": 9 / 16, "3:4": 3 / 4}


async def process_and_save_canvas_instance(
    db: Session,
    canvas_set_id: int,
    aspect_ratio: str,
    file: UploadFile,
) -> CanvasInstance:
    """处理上传的画布图片重采样并保存为 JPEG（quality=90），然后记录入库。"""
    cset = db.query(CanvasSet).filter(
        CanvasSet.id == canvas_set_id,
        CanvasSet.is_deleted == False,
    ).first()
    if not cset:
        raise HTTPException(status_code=404, detail="画布套件不存在")

    try:
        content = await file.read()
        image = Image.open(io.BytesIO(content))
        r_val = RATIO_FLOAT_MAP.get(aspect_ratio, 16 / 9)
        target_width = 1440
        target_height = int(target_width / r_val)
        resized_img = image.resize((target_width, target_height), Image.Resampling.LANCZOS).convert("RGB")
    except Exception as e:
        raise HTTPException(status_code=400, detail=f"图片读取或缩放处理失败: {str(e)}")

    ratio_suffix = aspect_ratio.replace(":", "_")
    relative_dir = f"canvases/series_{cset.series_id}"
    physical_dir = os.path.join(settings.upload_dir, relative_dir)
    os.makedirs(physical_dir, exist_ok=True)

    file_name = f"canvas_{cset.id}_{ratio_suffix}.jpg"
    physical_path = os.path.join(physical_dir, file_name)
    resized_img.save(physical_path, format="JPEG", quality=90)
    image_url = f"/static/uploads/{relative_dir}/{file_name}"

    instance = db.query(CanvasInstance).filter(
        CanvasInstance.canvas_set_id == cset.id,
        CanvasInstance.aspect_ratio == aspect_ratio,
    ).first()

    if not instance:
        max_id = db.query(CanvasInstance.id).filter(CanvasInstance.id >= 4001).order_by(CanvasInstance.id.desc()).first()
        next_id = 4001 if not max_id else max_id[0] + 1
        instance = CanvasInstance(
            id=next_id,
            canvas_set_id=cset.id,
            aspect_ratio=aspect_ratio,
            image_url=image_url,
            width=target_width,
            height=target_height,
            is_active=True,
        )
        db.add(instance)
    else:
        instance.image_url = image_url
        instance.width = target_width
        instance.height = target_height
        instance.is_deleted = False

    db.commit()
    db.refresh(instance)
    return instance


def toggle_canvas_instance_active(db: Session, instance_id: int) -> CanvasInstance:
    """切换单个图片实例的启用/停用状态。"""
    instance = db.query(CanvasInstance).filter(
        CanvasInstance.id == instance_id,
        CanvasInstance.is_deleted == False,
    ).first()
    if not instance:
        raise HTTPException(status_code=404, detail="画布图片实例不存在")
    instance.is_active = not instance.is_active
    db.commit()
    db.refresh(instance)
    return instance


def delete_canvas_instance(db: Session, instance_id: int):
    """软删除单个画布图片实例。"""
    instance = db.query(CanvasInstance).filter(
        CanvasInstance.id == instance_id,
        CanvasInstance.is_deleted == False,
    ).first()
    if not instance:
        raise HTTPException(status_code=404, detail="画布图片实例不存在")
    instance.is_deleted = True
    db.commit()

