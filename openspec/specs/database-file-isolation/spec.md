# database-file-isolation Specification

## Purpose
将应用主数据库物理隔离放置在专属 `data/` 目录的安全持久化能力。

## Requirements

### Requirement: 应用主数据库物理隔离至专用目录
系统应当（SHALL）将 SQLite 主数据库文件 `dinoroar.db` 放置在专属的 `data/` 物理目录（`data/dinoroar.db`），禁止将数据库放置在暴露给外部 Web 静态路由访问的 `uploads/` 目录下。

#### Scenario: 数据库路径隔离与自动迁移
- **WHEN** 系统启动且检测到旧路径 `uploads/dinoroar.db` 存在而新路径 `data/dinoroar.db` 不存在时
- **THEN** 服务端自动将数据库文件及关联的 WAL/SHM 日志移动至 `data/` 目录，并以 `data/dinoroar.db` 完成数据库连接

#### Scenario: Docker 挂载隔离
- **WHEN** 服务在 Docker 环境中启动时
- **THEN** `data/` 目录通过专属的挂载卷 `/opt/docker/dinoroar/data:/workspace/data` 进行持久化，`uploads/` 目录仅用于对外存放静态媒体文件
