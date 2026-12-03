# 统一贴纸存储至 UPLOAD_DIR 根目录架构设计文档

## 架构重构细节

### 1. `storage.py` 目录定义重构
由原本依赖静态源码路径 `STATIC_DIR / "uploads" / "stickers"` 调整为：
```python
from ...config import settings

# 统一贴纸存储根目录 -> /workspace/uploads/stickers
STICKERS_UPLOAD_DIR = Path(settings.upload_dir) / "stickers"
TEMP_IMPORT_DIR = Path(settings.upload_dir) / "temp_import"
```

### 2. `main.py` 静态目录挂载调整
原本：
```python
app.mount("/static", StaticFiles(directory=str(static_dir)), name="static")
```
调整后：
```python
# 1. 挂载源码级别的 CSS/JS 静态目录
app.mount("/static", StaticFiles(directory=str(static_dir)), name="static")

# 2. 将上传根目录 settings.upload_dir 挂载至 /static/uploads，保证 HTTP URL 完全一致
uploads_dir = Path(settings.upload_dir)
uploads_dir.mkdir(parents=True, exist_ok=True)
app.mount("/static/uploads", StaticFiles(directory=str(uploads_dir)), name="static_uploads")
```

### 3. `docker-compose.yml` 卷挂载精简
删除行 `- /opt/docker/dinoroar/uploads/stickers:/workspace/app/static/uploads/stickers`，仅保留根目录：
```yaml
volumes:
  - /opt/docker/dinoroar/data:/workspace/data
  - /opt/docker/dinoroar/uploads:/workspace/uploads
```

### 4. 存量自动平滑迁移函数升级
`migrate_legacy_sticker_files` 会自动检测老路径 `backend/app/static/uploads/stickers/` 下是否存在残留图片，并将其透明剪切/移动至新统一路径 `Path(settings.upload_dir) / "stickers"` 下。
