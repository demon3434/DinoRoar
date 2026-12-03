# dino-backend Specification

## MODIFIED Requirements

### Requirement: 系统全局设置与 mDNS 广播
系统应当（SHALL）允许管理员通过 Web 设置面板配置宿主机局域网 IP 和外部业务端口，后端必须（MUST）将配置写回 `data/settings.json` 并使用这些参数通过标准 mDNS / DNS-SD 协议注册并广播 `_dinoroar._tcp.local` 服务（携带 host, mappedPort, url 等 TXT 记录），**严禁**额外监听或开放任何非业务的 UDP 自定义端口（如 8090）。

#### Scenario: 修改配置平滑更新 mDNS 广播
- **WHEN** 管理员在网页端将通告 IP 更新为 `192.168.1.100` 且端口更新为 `8080`
- **THEN** 后端更新 `data/settings.json` 配置文件，并通过 Zeroconf 库使用新参数重新注册 mDNS 服务，向局域网广播最新的网络地址与元数据，且无需重启私有 UDP 轮询端口

#### Scenario: 服务端单端口与 mDNS 启动
- **WHEN** 服务端应用容器启动时
- **THEN** 系统仅暴露单一 HTTP 业务端口，并在后台注册 `_dinoroar._tcp.local` 组播服务，不再启动 8090 端口的 UDP 监听线程
