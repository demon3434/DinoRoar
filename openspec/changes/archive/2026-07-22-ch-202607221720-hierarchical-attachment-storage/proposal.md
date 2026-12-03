## Why

目前 DinoRoar 所有日记附件（图片、音频、视频等）均无子文件夹分级，直接平铺保存在 `uploads/attachments/` 根目录下。随着附件数量增加，单目录文件过多会导致文件系统遍历与索引性能下降，给运维备份、按月归档以及定期清理造成严重困难。因此需要引入按上传年月（`YYYY/MM`）划分的分层目录架构，并支持现有存量文件的平滑无缝迁移。

## What Changes

- **存储路径分层化**：新上传的日记附件按当前服务器 UTC 上传年月自动创建子目录（如 `uploads/attachments/2026/07/filename.ext`）并保存。
- **数据库路径与相对路径适配**：数据库 `attachments` 表 `file_path` 保持存放服务器上的完整文件路径，且后端路由（如下载、清理）兼容递归目录或相对子目录解析。
- **孤儿文件清理脚本升级**：`services/cleanup.py` 从原先的单层 `os.listdir` 升级为 `os.walk` 递归遍历，支持清理深层目录下的无主孤儿文件与空文件夹。
- **平滑迁移工具与机制**：提供命令行/初始化平滑迁移能力，自动将根目录下既有的存量附件搬迁至 `uploads/attachments/YYYY/MM/` 目录下，并联动更新数据库记录。

## Capabilities

### New Capabilities
- `hierarchical-attachment-storage`: 包含分层目录存放机制、路径生成算法、存量平滑迁移及递归清理逻辑。

### Modified Capabilities
- `dino-backend`: 修改附件上传、读取与清理的存储目录结构约定。

## Impact

- **后端路由与服务**：`backend/app/routers/attachments.py`（上传逻辑与目录创建）、`backend/app/services/cleanup.py`（递归清理与空目录回收）。
- **静态资源与路径依赖**：数据库 `attachments` 表中的 `file_path` 记录。
- **数据迁移脚本**：迁移存量平滑归档工具。
