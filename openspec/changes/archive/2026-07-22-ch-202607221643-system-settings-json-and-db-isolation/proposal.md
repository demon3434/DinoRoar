## Why

目前后端数据库文件 `dinoroar.db` 混存在用于对外暴露静态文件的 `uploads/` 目录下，存在严重的数据泄露安全隐患；同时，系统配置 `SystemSetting` 与核心业务数据混存于同一个 SQLite 数据库中，导致配置解耦困难、备份回滚混乱。为了实现配置与业务数据的真正存储解耦，并彻底消除静态资源目录暴露数据库的安全隐患，需要将系统配置迁移为独立的 `settings.json` 文件存储，并将数据库文件物理隔离迁移至专用的 `data/` 目录。

## What Changes

- **系统配置解耦**：将 `SystemSetting` 从 SQLite 数据库 `dinoroar.db` 的模型与表中彻底剥离，改为基于 `data/settings.json` 的文件存储与管理，同时保持 Web 端管理员对配置的实时读写能力及 mDNS 广播触发机制。
- **数据库路径隔离**：将 `dinoroar.db` 的存放路径从 `uploads/dinoroar.db` 迁移至 `data/dinoroar.db`（Docker 挂载调整为 `/opt/docker/dinoroar/data:/workspace/data`），实现静态资源上传目录与数据库文件物理隔离。
- **基础字典自动播种（Auto-Seeding）**：保留 `dino_config`（心情恐龙）和 `sticker_configs`（贴纸库）在 `dinoroar.db` 中的数据库管理，在系统首次启动或检测到空表时，自动执行 Seed 初始数据插入，确保统一 SQL 查询路径。

## Capabilities

### New Capabilities
- `system-settings-json-management`: 基于 `data/settings.json` 的系统配置持久化、初始化与 Web 读写管理能力。
- `database-file-isolation`: 将应用主数据库物理隔离放置在专属 `data/` 目录的安全持久化能力。

### Modified Capabilities
- `dino-backend`: 调整数据库连接配置、启动初始化数据播种（Auto-Seeding）流程及物理挂载结构。

## Impact

- **后端配置与数据架构**：`backend/app/config.py`、`backend/app/models.py`、`backend/app/database.py`、`backend/app/routers/settings.py`。
- **部署与环境**：`docker-compose.yml` 卷挂载路径调整，需要确保部署脚本与数据迁移兼容。
- **客户端与 Web API**：`/api/settings` 接口响应结构与权限要求保持一致，多端无缝兼容。
