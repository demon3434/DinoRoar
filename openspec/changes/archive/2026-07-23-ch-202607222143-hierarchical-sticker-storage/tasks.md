## 1. 贴纸服务重构与模块拆分

- [x] 1.1 创建 `backend/app/services/stickers/` 目录结构及 `__init__.py` 文件，导出公共服务接口
- [x] 1.2 创建 `backend/app/services/stickers/crud.py`，迁移并清理贴纸与系列 CRUD、排序、停启用函数
- [x] 1.3 创建 `backend/app/services/stickers/inventory.py`，迁移并清理用户资产查询与兑换事务逻辑
- [x] 1.4 创建 `backend/app/services/stickers/import_export.py`，迁移并清理 Zip 导出与导入预览/确认逻辑
- [x] 1.5 删除原超限的单文件 `backend/app/services/stickers.py`

## 2. 存储层级、旧文件迁移与孤立文件清理

- [x] 2.1 创建 `backend/app/services/stickers/storage.py`，实现获取系列层级目录路径与安全写入帮助函数
- [x] 2.2 在 `storage.py` 中实现存量平铺贴纸图片平滑迁移函数 `migrate_legacy_sticker_files`
- [x] 2.3 在 `storage.py` 中实现递归清理孤立贴纸文件与空目录函数 `cleanup_sticker_orphans`

## 3. 服务端路由与初始化落盘路径改造

- [x] 3.1 修改 `backend/app/routers/stickers.py` 中单张贴纸上传/修改逻辑，保存到 `uploads/stickers/series_{series_id}/` 子目录
- [x] 3.2 修改 `import_export.py` 中确认导入逻辑，将解压图片写入 `uploads/stickers/series_{series_id}/` 子目录
- [x] 3.3 修改 `backend/app/main.py` 中 Seed 初始化贴纸逻辑，配置统一子路径 `/static/uploads/stickers/series_1/`

## 4. Android 端对接文档与单元测试验证

- [x] 4.1 在 `../DinoRoar-Android/docs/DinoRoar_贴纸层级存储与服务端重构对接文档.md` 中编写中文对接说明
- [x] 4.2 运行全量单元测试（`pytest`），验证贴纸 CRUD、导入导出、旧文件迁移及交易等功能无异常
