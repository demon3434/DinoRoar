# 设计方案：单端口与 Avahi Reflector mDNS 内网服务发现

## 架构拓扑设计

```
┌─────────────────────────────────────────────────────────────┐
│                    Android 客户端 (App)                     │
│   • 使用原生 android.net.nsd.NsdManager                      │
│   • 发现服务类型: "_dinoroar._tcp"                           │
│   • 解析出宿主机通告 IP (如 192.168.7.186) 与端口 (如 8080)    │
└──────────────────────────────┬──────────────────────────────┘
                               │
               mDNS 组播查询 / 响应 (224.0.0.251:5353)
                               │
┌──────────────────────────────▼──────────────────────────────┐
│ 宿主机 (Linux / Debian / Ubuntu)                            │
│                                                             │
│  ┌───────────────────────────────────────────────────────┐  │
│  │ 宿主机服务: avahi-daemon (开启 enable-reflector=yes)    │  │
│  │ allow-interfaces = <物理上行网卡>, br-dinoroar        │  │
│  │ 自动在物理局域网与 Docker 容器网桥间双向反射 mDNS 报文   │  │
│  └───────────────────────────▲───────────────────────────┘  │
│                              │                              │
│  ┌───────────────────────────▼───────────────────────────┐  │
│  │ Docker 专属网桥: br-dinoroar (dinoroar_mdns)          │  │
│  └───────────────────────────▲───────────────────────────┘  │
│                              │                              │
│  ┌───────────────────────────┴───────────────────────────┐  │
│  │ Docker 容器: dinoroar-app                             │  │
│  │  • zeroconf 库广播 ServiceInfo                        │  │
│  │  • 仅暴露单一 HTTP 端口: 0.0.0.0:8080 -> 8080         │  │
│  │  • 彻底移除 UDP 8090 监听与映射                       │  │
│  └───────────────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────────┘
```

## 关键技术细节

### 1. 服务端 mDNS 广播重构
- **清理**：在 `backend/app/services/mdns_discovery.py` 中删除 `start_udp_discovery_responder` 函数和任何与 `8090` 端口绑定的 socket 线程。
- **完善**：`ServiceDiscoveryBroadcaster` 中的 `ServiceInfo`：
  - `type_`: `"_dinoroar._tcp.local."`（确保以点结尾或自动补点）
  - `name`: `f"{settings.service_discovery_name}.{service_type}"`
  - `addresses`: `[socket.inet_aton(host_ip)]`
  - `port`: `web_port` (默认 8080)
  - `properties`:
    ```python
    {
        b"host": host_ip.encode("utf-8"),
        b"mappedPort": str(web_port).encode("utf-8"),
        b"url": f"http://{host_ip}:{web_port}".encode("utf-8"),
        b"version": b"1.0",
        b"path": b"/api"
    }
    ```
  - `server`: `f"{settings.service_discovery_name.lower()}.local."`

### 2. Docker Compose 网络与端口定义
- 废弃 `8090:8090/udp` 端口映射，保留 `${WEB_PORT:-8080}:8080`；
- 在 `docker-compose.yml` 中定义或引用外部 `dinoroar_mdns` 网络：
  ```yaml
  services:
    app:
      # ...
      ports:
        - "${WEB_PORT:-8080}:8080"
      networks:
        - dinoroar_mdns
        - dinoroar_net

  networks:
    dinoroar_net:
      name: dinoroar_net
      driver: bridge
    dinoroar_mdns:
      external: true
      name: dinoroar_mdns
  ```

### 3. 宿主机自动化配置脚本 (`scripts/setup_avahi_dinoroar.sh`)
- 自动检测默认物理网卡；
- 创建指定网桥名的 Docker 网络：
  `docker network create --driver bridge --opt "com.docker.network.bridge.name=br-dinoroar" dinoroar_mdns`
- 安装 `avahi-daemon`，写入 `/etc/avahi/avahi-daemon.conf`：
  ```ini
  [server]
  use-ipv4=yes
  use-ipv6=no
  allow-interfaces=<uplink_iface>,br-dinoroar

  [reflector]
  enable-reflector=yes
  ```
- 重启 `avahi-daemon` 守护进程。

### 4. Android 端开发指导
- 在 `../DinoRoar-Android/docs/内网服务发现单端口mDNS重构方案.md` 中给出完整的 Kotlin `NsdHelper.kt` 示例。
- 使用 `NsdManager.DiscoveryListener` 订阅 `_dinoroar._tcp`；
- 使用 `NsdManager.resolveService()` 获取主机的 `host.hostAddress` 与 `serviceInfo.port`；
- 彻底移除 `java.net.DatagramSocket` 往 8090 的发包逻辑与 MulticastLock 的私有管理。
