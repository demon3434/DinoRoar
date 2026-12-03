## MODIFIED Requirements

### Requirement: 系统全局设置与 mDNS 广播
系统应当（SHALL）允许管理员通过 Web 设置面板配置宿主机局域网 IP 和外部端口，后端必须（MUST）将配置写回 `data/settings.json` 并使用这些参数注册并广播 `_dinoroar._tcp.local` mDNS 服务。

#### Scenario: 修改配置更新 mDNS 广播
- **WHEN** 管理员在网页端将通告 IP 更新为 `192.168.1.100` 且端口更新为 `8443`
- **THEN** 后端更新 `data/settings.json` 配置文件，并通过 Zeroconf 库使用新参数重新注册服务，向局域网广播最新的网络地址

## ADDED Requirements

### Requirement: 基础字典数据库自动播种 (Auto-Seeding)
系统应当（SHALL）在启动时检查 `dino_config` 与 `sticker_configs` 数据库表。若检测到数据表为空，系统必须（MUST）自动插入预置的 11 只心情恐龙与默认 3D 贴纸数据。

#### Scenario: 空库冷启动自动播种
- **WHEN** 全新安装或空数据库启动后端服务时
- **THEN** 系统自动完成 11 只心情恐龙与默认 3D 贴纸数据的插表操作，确保前后端查询正常
