# system-settings-json-management Specification

## Purpose
系统配置向 Docker 环境变量（`.env`）与网卡自探测收敛，废除旧版 Web 端设置页面与 `data/settings.json` 读写机制。

## Requirements

### Requirement: 系统全局配置向环境运维层与自动探测收敛
系统应当（SHALL）废除 Web 管理页面的设置读写与 `data/settings.json` 管理机制。系统运行所需的通告 IP、端口与 STT 服务地址统一由环境变量（`.env`）、Docker 网络编排及网卡自动探测提供，系统启动时直接据此启动 mDNS 广播与配置 STT 内部代理，无需通过 Web 端介入管理。

#### Scenario: 服务端启动并初始化 mDNS 广播
- **WHEN** 服务端应用启动时
- **THEN** 系统直接读取环境变量中的 `SERVICE_ADVERTISE_HOST`，若为空则自动探测物理网卡 IP；同时读取 `APP_HTTP_PORT`（默认 8080）并启动局域网 mDNS 广播服务。

#### Scenario: 服务端代理 STT 语音转译请求
- **WHEN** 收到客户端发起的语音转译请求时
- **THEN** 后端直接向环境变量 `STT_API_URL` 或默认容器内部域名 `http://stt:18000/api/transcribe` 发起代理透传。

#### Scenario: Web 端与旧路由清理
- **WHEN** 客户端或浏览器访问管理后台时
- **THEN** 不再提供 `/admin/settings` 前端页面及 `/api/settings` 接口，侧边栏「系统维护」收敛为仅提供「磁盘冗余清理」等必要运维功能。
