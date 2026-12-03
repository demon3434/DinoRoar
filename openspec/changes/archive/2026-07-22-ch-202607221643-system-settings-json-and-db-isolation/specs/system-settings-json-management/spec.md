## ADDED Requirements

### Requirement: 系统配置基于 JSON 文件持久化与读写
系统应当（SHALL）将系统全局配置（通告 IP `host_ip`、通告端口 `host_port`、语音转写 API 地址 `stt_url`）存放在 `data/settings.json` 文件中，并彻底从 SQLite 数据库表中解耦剥离。

#### Scenario: 配置文件初始化
- **WHEN** 服务端启动且 `data/settings.json` 文件不存在时
- **THEN** 系统从环境变量（`.env`）读取默认配置并自动创建 `data/settings.json` 文件

#### Scenario: 存量数据库系统配置迁移与旧表删除
- **WHEN** 服务端启动检测到 `dinoroar.db` 中存在旧的 `system_settings` 表时
- **THEN** 系统将旧表存量配置导出至 `data/settings.json`（若 `settings.json` 尚未生成），随后自动执行 `DROP TABLE IF EXISTS system_settings;` 清理旧表

#### Scenario: 管理员在网页端修改系统配置
- **WHEN** 管理员通过 Web 端更新系统配置并调用 `PUT /api/settings` 时
- **THEN** 服务端原子化更新 `data/settings.json` 文件，并自动触发 Zeroconf 重新注册局域网 mDNS 广播
