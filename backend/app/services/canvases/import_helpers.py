"""
画布套件多比例图片实例导入辅助函数。
从 canvases/import_export.py 拆分以保持单文件严格 <= 500 行。
"""

import shutil
from pathlib import Path
from sqlalchemy.orm import Session

from ...models import CanvasInstance


def import_canvas_set_instances(
    db: Session,
    root: str,
    dest_dir: Path,
    series_id: int,
    cset_id: int,
    instances_raw: list,
    copied_files: list,
) -> None:
    """将单个画布套件的多比例原图拷贝至目标系列目录并维护 CanvasInstance 记录。"""
    for inst_raw in instances_raw:
        ratio = inst_raw.get("aspect_ratio", "16:9")
        img_file = inst_raw.get("image_file", "")
        src_img_path = Path(root) / img_file
        if not img_file or not src_img_path.exists():
            continue

        ratio_suffix = ratio.replace(":", "_")
        src_ext = src_img_path.suffix.lower()
        dest_file_name = f"canvas_{cset_id}_{ratio_suffix}{src_ext}"
        dest_path = dest_dir / dest_file_name

        # 直接拷贝原图，保留设计师原始质量
        shutil.copy2(src_img_path, dest_path)
        copied_files.append(dest_path)

        final_image_url = f"/static/uploads/canvases/series_{series_id}/{dest_file_name}"
        existing_inst = db.query(CanvasInstance).filter(
            CanvasInstance.canvas_set_id == cset_id,
            CanvasInstance.aspect_ratio == ratio,
        ).first()

        if existing_inst:
            existing_inst.image_url = final_image_url
            existing_inst.width = inst_raw.get("width", 1440)
            existing_inst.height = inst_raw.get("height", 810)
            existing_inst.is_deleted = False
            db.flush()
        else:
            max_inst_id = (
                db.query(CanvasInstance.id)
                .filter(CanvasInstance.id >= 4001)
                .order_by(CanvasInstance.id.desc())
                .first()
            )
            next_inst_id = 4001 if not max_inst_id else max_inst_id[0] + 1
            db.add(CanvasInstance(
                id=next_inst_id,
                canvas_set_id=cset_id,
                aspect_ratio=ratio,
                image_url=final_image_url,
                width=inst_raw.get("width", 1440),
                height=inst_raw.get("height", 810),
                is_active=True,
            ))
            db.flush()

