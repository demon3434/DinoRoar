# 统一贴纸存储至 UPLOAD_DIR 根目录实现任务清单

- [x] 1. 重构 `backend/app/services/stickers/storage.py` 中的 `STICKERS_UPLOAD_DIR` 为 `Path(settings.upload_dir) / "stickers"` <!-- id: task-1 -->
- [x] 2. 更新 `backend/app/services/stickers/storage.py` 中的存量迁移逻辑 `migrate_legacy_sticker_files` 兼容从旧 `static/uploads/stickers` 迁移至新 `settings.upload_dir/stickers` <!-- id: task-2 -->
- [x] 3. 更新 `backend/app/main.py` 的静态文件挂载逻辑，将 `settings.upload_dir` 挂载至 `/static/uploads` 路由 <!-- id: task-3 -->
- [x] 4. 更新 `backend/app/main.py` 默认种子图片落盘路径至 `settings.upload_dir/stickers/series_1/` <!-- id: task-4 -->
- [x] 5. 精简 `docker-compose.yml`，删除冗余的贴纸子挂载 `- /opt/docker/dinoroar/uploads/stickers:/workspace/app/static/uploads/stickers` <!-- id: task-5 -->
- [x] 6. 运行 pytest 单元测试 `backend/app/test_sticker_hierarchical_storage.py` 验证 100% 通过 <!-- id: task-6 -->
- [x] 7. 部署更新至 186 服务器并迁移整理实机贴纸资源 <!-- id: task-7 -->

