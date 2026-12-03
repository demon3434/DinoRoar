# 变更提案：单端口与 Avahi Reflector mDNS 内网服务发现优化

## 变更背景与原因
当前 DinoRoar 服务端在提供服务时，除了开放业务 Web/API 端口（默认 8080）外，还额外开放了 UDP `8090` 端口。这是因为早期为了内网发现，在服务端启动了自定义 UDP Socket 监听线程，并在 Android 端通过向 `255.255.255.255:8090` 发送明文字符串报文进行私有广播探测。

参考优秀实践项目 `WhereIsIt` 的网络架构，标准局域网服务发现应当采用 mDNS / DNS-SD 零配置网络协议（RFC 6762 / RFC 6763），其原生基于组播地址 `224.0.0.251:5353` 运作，业务容器无需暴露任何非业务端口。通过在宿主机部署 `avahi-daemon` 并开启反射（Reflector）机制，即可打通 Docker 网桥与物理局域网的 mDNS 组播互通。

因此，本项目决定全面优化服务发现机制：优化掉冗余的 8090 端口，统一收敛为单端口服务，并配套提供宿主机 Avahi 自动化脚本与 Android 端的原生 NsdManager 对接升级方案。

## 变更目标
1. **移除 8090 冗余端口**：
   - 清理服务端 `mdns_discovery.py` 中私有的 UDP 8090 监听线程；
   - 清理 `docker-compose.yml` 及 `.env.example` 中的 `8090:8090/udp` 端口映射；
2. **规范标准 mDNS 服务广播**：
   - 完善 `ServiceDiscoveryBroadcaster` 的 ServiceInfo 与 TXT 记录（包含 `host`、`mappedPort`、`url`、`version` 等）；
   - 在系统设置修改 IP/端口时，平滑重新注册 mDNS 广播；
3. **引入 Avahi 组播反射支持**：
   - 提供宿主机自动化配置脚本 `scripts/setup_avahi_dinoroar.sh`，创建专用网桥 `br-dinoroar` 并配置 `avahi-daemon` 组播双向反射；
   - 更新 Docker Compose 网络配置，无缝接入 `dinoroar_mdns` 网桥；
4. **双端无缝对接**：
   - 编写 Android 端的标准 mDNS 适配开发文档，指导客户端使用 Android 原生 `NsdManager`（监听 `_dinoroar._tcp`），移除客户端的私有 UDP 8090 广播逻辑。

## 非目标 (Non-Goals)
- 本次变更不改变 DinoRoar 的现有 HTTP API 路径定义与业务鉴权流程；
- 本次变更不改变已有的数据库与文件挂载目录规范。
