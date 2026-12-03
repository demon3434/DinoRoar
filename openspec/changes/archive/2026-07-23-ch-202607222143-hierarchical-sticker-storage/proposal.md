## Why

目前服务端贴纸图片文件均平铺直接保存在 `backend/app/static/uploads/stickers/` 根目录下。随着贴纸分类与数量增加，单目录拥挤可能引发文件系统检索效率降低、运维困难与删除清理不便。
同时，`backend/app/services/stickers.py` 单文件行数已超过 500 行规范上限且包含历史遗留过时代码。
因此，需要将贴纸存储升级为按系列 ID 划分的层级目录（`series_{series_id}/`），并对 `stickers.py` 进行解耦拆分与废弃代码清理。

## What Changes

- **按系列 ID 划分层级存储**：服务端新贴纸上传、导入落盘路径统一为 `uploads/stickers/series_{series_id}/<filename>`，数据库记录的 `image_url` 同步保存层级相对路径 `/static/uploads/stickers/series_{series_id}/<filename>`。避开使用中文/动态系列名称命名目录引发的 URL 编码问题。
- **重构拆分贴纸服务模块**：将原 `backend/app/services/stickers.py`（> 500 行）拆分为 `backend/app/services/stickers/` 子包（包含 `crud.py`、`inventory.py`、`import_export.py`、`storage.py`），使每个子文件行数控制在 500 行以内。
- **清理过时代码**：彻底移除遗留的过渡软编码路径（如 `STATIC_DIR / "images" / "dinosaurs"`）、硬编码占位文本及硬编码资源默认回退。
- **旧文件平滑迁移与递归清理**：提供自动平滑迁移函数将存量根目录平铺贴纸移动到 `series_{series_id}` 子目录中，并提供递归扫描孤立文件与空目录清理工具。
- **Android 端对接文档**：在 `../DinoRoar-Android/docs/` 补充中文架构对接说明文档，记录 `series_{series_id}` 的 URL 规范。

## Capabilities

### New Capabilities
- `hierarchical-sticker-storage`: 定义服务端贴纸物理图片的按系列 ID 层级存储规范（`series_{series_id}/`）、存量平铺图片平滑迁移逻辑、以及孤立文件与空目录递归清理机制。

### Modified Capabilities
- `sticker-exchange-and-management`: 升级贴纸新增、修改与静态 URL 生成逻辑，支持层级路径 `series_{series_id}/`。
- `sticker-import-export`: 升级贴纸 Zip 包导入确认落盘路径，支持按解析出的系列 ID 写入对应的层级子目录。

## Impact

- **服务端代码**：
  - `backend/app/services/stickers.py` -> 拆分为 `backend/app/services/stickers/` 模块包
  - `backend/app/routers/stickers.py`: 更新调用点与图片写入路径
  - `backend/app/main.py`: 更新 Seed 初始化贴纸路径为 `series_1/`
- **磁盘文件**：
  - 静态资源路径变更为 `backend/app/static/uploads/stickers/series_{series_id}/`
- **Android 客户端**：
  - 无需代码修改（Android `DinoHelper.kt` 使用 `substringAfterLast('/')` 读取文件名，完全透明兼容），仅需更新 `../DinoRoar-Android/docs/` 的中文对接文档。
