## 1. 物理目录结构与 JSON 配置模块基础建设

- [x] 1.1 在后端增加 `data/` 目录初始化支持与 JSON 配置文件 `data/settings.json` 的读写 Helper 模块（支持默认环境变量 fallback 机制）。
- [x] 1.2 重构 `backend/app/models.py`，从 SQLAlchemy 模型中移除 `SystemSetting`；在服务启动中增加旧表无损迁移与清理逻辑（转存 `system_settings` 至 `data/settings.json` 并执行 `DROP TABLE IF EXISTS system_settings;`）。

## 2. 系统配置路由重构与离线广播对接

- [x] 2.1 重构 `backend/app/routers/settings.py`，将 `GET /api/settings` 和 `PUT /api/settings` 改为读写 `data/settings.json`。
- [x] 2.2 验证在管理员修改配置时，新的 JSON 文件配置更新能正确触发 Zeroconf mDNS 服务重注册和网络广播。

## 3. 数据库物理目录隔离与自动迁移

- [x] 3.1 修改 `backend/app/config.py` 和 `docker-compose.yml` 中的默认 `DATABASE_URL` 为 `sqlite:///./data/dinoroar.db`。
- [x] 3.2 在数据库连接初始化流程中实现兼容迁移逻辑：若检测到 `uploads/dinoroar.db` 存在而 `data/dinoroar.db` 不存在，自动迁移数据库文件及关联 WAL 日志至 `data/` 目录。
- [x] 3.3 调整 Docker Volume 映射配置，引入 `/opt/docker/dinoroar/data:/workspace/data` 并隔离 `uploads` 仅托管媒体文件。

## 4. 基础字典数据库自动播种（Auto-Seeding）与校验

- [x] 4.1 在后端服务启动阶段添加基础字典校验函数，检查 `dino_config` 和 `sticker_configs` 表是否为空并自动插表填充默认数据。
- [x] 4.2 运行自动化测试与 API 校验，确保数据库隔离与 JSON 配置迁移后后端服务正常提供接口。
