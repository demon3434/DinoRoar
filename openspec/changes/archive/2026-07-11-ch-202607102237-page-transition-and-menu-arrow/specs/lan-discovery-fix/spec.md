## ADDED Requirements

### Requirement: Android 客户端 mDNS 服务过滤鲁棒性
Android 客户端在通过 Network Service Discovery (NSD) 扫描局域网服务时，必须（MUST）清洗过滤被发现服务的 `serviceType`（移除所有前缀和尾随的点号，且不区分大小写），以保证在各种 Android 系统版本下均能成功解析到 `_dinoroar._tcp` 类型的服务。

#### Scenario: 过滤带有前导或尾随点号的服务类型并成功解析
- **WHEN** NSD 发现了类型为 `._dinoroar._tcp.`、`_dinoroar._tcp.` 或 `_dinoroar._tcp` 的局域网服务时
- **THEN** 客户端均能正确识别为目标服务，并成功解析其 IP 与端口

### Requirement: 服务端自动局域网广播
服务端在启动 mDNS 服务时，如果未配置（即为空）发布地址 `host_ip`，必须（MUST）自动获取本机的局域网 IP 作为默认的发布地址进行广播，确保客户端能自动扫描直连。

#### Scenario: 数据库无配置时自动获取局域网 IP 并广播
- **WHEN** 服务端应用启动时，读取系统设置发现 `host_ip` 未填写或为空
- **THEN** 服务端自动探测并使用当前本机的局域网 IPv4 地址进行 Zeroconf 广播通告
