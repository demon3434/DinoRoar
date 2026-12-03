# 统一贴纸存储至 UPLOAD_DIR 根目录规格变更提案

## 变更背景与原因 (Why)
当前 DinoRoar 项目中，日记附件存储于统一上传根目录 `settings.upload_dir` 下的 `attachments/` 子目录（容器路径 `/workspace/uploads/attachments`），而贴纸存储物理路径却被硬编码为源码目录下的 `backend/app/static/uploads/stickers/`。

这种存储架构存在以下严重逻辑缺陷与维护痛点：
1. **上传根路径逻辑不一致**：贴纸与附件均为用户/管理员上传的动态媒体资产，存储目录逻辑分散不规范。
2. **Docker 挂载冗余碎片化**：为防止容器重建丢失贴纸，`docker-compose.yml` 必须额外配置重叠的硬挂载 `- /opt/docker/dinoroar/uploads/stickers:/workspace/app/static/uploads/stickers`，容易造成数据挂载混淆。

## 变更方案 (What)
1. **物理路径统一**：将贴纸物理根存储路径收拢重构为 `settings.upload_dir / "stickers"`（即 `/workspace/uploads/stickers/series_{series_id}/`）。
2. **静态路由集中托管**：在 `backend/app/main.py` 中挂载静态路由时，将 `settings.upload_dir` 挂载至 `/static/uploads`，确保对外 HTTP URL 仍维持 `/static/uploads/stickers/series_{series_id}/file.png`，与数据库记录及 Android 客户端 100% 向后兼容。
3. **精简 Docker 卷挂载**：`docker-compose.yml` 中删去冗余的贴纸专有子挂载，仅保留单一干净的上传根目录挂载：
   `- /opt/docker/dinoroar/uploads:/workspace/uploads`
4. **数据库与本地存量平滑迁移**：启动时自动将位于原 `static/uploads/stickers/` 目录中的文件平滑迁移移动至 `settings.upload_dir / "stickers"`。
