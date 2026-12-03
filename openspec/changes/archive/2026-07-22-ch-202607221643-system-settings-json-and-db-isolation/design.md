## Context

在 DinoRoar 当前实现中，系统数据库 `dinoroar.db` 被配置放置在 `./uploads/dinoroar.db`，且通过 Docker Volume `- /opt/docker/dinoroar/uploads:/workspace/uploads` 挂载到容器中。由于 `uploads/` 目录被 FastAPI / Web 静态服务器直接托管映射为公开的媒体访问目录，导致 SQLite 数据库文件存在被网络扫描器直接下载泄露风险。
此外，`SystemSetting` 作为系统运维参数（局域网播报 IP/端口、STT 服务 URL），目前存在于数据库 `system_settings` 表中。这导致数据库恢复/重置与系统配置交织在一起。通过引入 JSON 配置文件 `data/settings.json` 托管 `SystemSetting`，并将 `dinoroar.db` 隔离存放至 `data/dinoroar.db`，可彻底解决该架构缺陷。

## Goals / Non-Goals

**Goals:**
- 将系统动态配置从 SQLite 数据库移除，改由轻量持久化文件 `data/settings.json` 统一读写管理。
- 保证 Web 管理后台对 `/api/settings` 的 GET（查看配置）和 PUT（修改配置）接口功能完全保持不变，并在配置修改时自动刷回 `data/settings.json` 及触发 mDNS 广播。
- 将 `dinoroar.db` 数据库迁移至 `data/` 专属安全目录，并更新 Docker 部署与后端 `config.py` 配置。
- 保留 `dino_config` 与 `sticker_configs` 数据库表的集中管理，并在系统首次启动时自动执行播种（Auto-Seeding）。

**Non-Goals:**
- 不改变移动端（Android）或 Web 端的 API 接口结构及 Payload 参数格式。
- 不引入复杂的分布式配置中心或额外的第三方 key-value 数据库。

## Decisions

### 1. 采用 `data/settings.json` 替代 `SystemSetting` 数据库表
- **决策理由**：配置读写频次极低，使用独立 JSON 文件管理可实现真正的配置与业务数据解耦。当使用 SQLite 数据库备份/恢复时，系统配置不受影响。
- **替代方案考虑**：
  - *方案 B (双 DB 架构)*：维护 `config.db` 与 `dinoroar.db` 两个数据库文件。增加了 FastAPI 连接池和引擎绑定的复杂度，过度设计。
  - *方案 C (纯 .env 环境变量)*：环境变无法在 Web 后台界面在线动态修改保存，不满足管理需求。

### 2. 数据库物理目录隔离至 `data/dinoroar.db`
- **决策理由**：`data/` 目录绝不对外托管静态服务，确保即使静态路由泄露也无法下载 `.db` 物理文件。
- **Docker 卷挂载变动**：
  - 新增：`/opt/docker/dinoroar/data:/workspace/data`（数据库隔离区）
  - 保留：`/opt/docker/dinoroar/uploads:/workspace/uploads`（仅媒体附件区）

### 3. 基础字典数据库自动播种（Auto-Seeding）
- **决策理由**：心情恐龙与贴纸配置保留数据库管理，以保持 SQL 查询和两端代码逻辑统一。首次启动检查表为空时自动播种（Auto-Seeding），避免手动插表。

## Risks / Trade-offs

- **[并发写 JSON 冲突风险]** → 管理员在线修改配置频次极低，在后端修改 `settings.json` 时使用线程锁或原子写入（先写临时文件再 `os.replace`）规避文件损坏风险。
- **[存量数据迁移与废弃表清理]** → 
  1. 启动时若检测到老路径 `uploads/dinoroar.db` 存在而新路径 `data/dinoroar.db` 不存在，自动平滑移动文件至 `data/dinoroar.db`。
  2. 若老数据库中存在 `system_settings` 旧表，启动时自动读取其中存量数据（若 `settings.json` 尚未生成）初始化写入 `data/settings.json`，随后执行 `DROP TABLE IF EXISTS system_settings;` 彻底清理废弃旧表，保持数据库简洁干净。

## Migration Plan

1. 创建 `data/` 目录结构与 `settings.json` 读写 Helper 模块。
2. 移除 `models.py` 中的 `SystemSetting` SQLAlchemy 表定义。
3. 实现存量数据迁移与清理：读取 `system_settings` 表写回 `data/settings.json`，随后 `DROP TABLE IF EXISTS system_settings;`。
4. 重构 `routers/settings.py`，改由 `settings.json` 读写配置。
5. 修改 `config.py` 与 `docker-compose.yml` 中的 `DATABASE_URL` 默认值为 `sqlite:///./data/dinoroar.db`。
6. 实现旧数据库文件自动迁移逻辑（`uploads/dinoroar.db` ➔ `data/dinoroar.db`）。
7. 添加启动时 `dino_config` / `sticker_configs` 自动播种（Auto-Seeding）函数。
