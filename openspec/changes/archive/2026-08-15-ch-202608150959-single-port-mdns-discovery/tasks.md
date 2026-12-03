# 实现任务书：单端口与 Avahi Reflector mDNS 内网服务发现

## 1. 服务端代码清理与 mDNS 广播增强
- [x] 1.1 修改 `backend/app/services/mdns_discovery.py`，移除 `start_udp_discovery_responder` 函数及 UDP 8090 监听
- [x] 1.2 增强 `backend/app/services/mdns.py`，完善 `ServiceDiscoveryBroadcaster` 的 ServiceInfo 与 TXT 记录（包含 host, mappedPort, url, version, path），并提供稳健的自动 IP 探测与热重载接口
- [x] 1.3 检查 `backend/app/main.py` 及生命周期启动项，移除任何对 8090 UDP 服务的调用

## 2. 容器配置与环境变量重构
- [x] 2.1 修改 `docker-compose.yml`，删除 `8090:8090/udp` 端口映射，仅保留 `${WEB_PORT:-8080}:8080`，并配置 `dinoroar_mdns` 专属 Docker 网络与 `br-dinoroar` 网桥
- [x] 2.2 修改 `docker-compose.aliyun.yml` 与 `docker-compose.local-deploy.yml` 保持网络与端口定义同步
- [x] 2.3 修改 `.env.example` 与 `.env`，清理 `APP_UDP_PORT=8090`，明确 `WEB_PORT` 与 `SERVICE_ADVERTISE_HOST`

## 3. 宿主机自动化配置脚本
- [x] 3.1 创建 `scripts/setup_avahi_dinoroar.sh` 脚本，支持自动安装 Avahi、创建 `br-dinoroar` 网桥网络、配置 `enable-reflector=yes` 并重启守护进程
- [x] 3.2 更新部署脚本与使用说明

## 4. Android 端对接开发文档与方案同步
- [x] 4.1 在 `../DinoRoar-Android/docs/内网服务发现单端口mDNS重构方案.md` 编写完整的 Android 端重构指南（包含 NsdManager 重构代码、权限要求与测试方法）

## 5. 验证与回归测试
- [x] 5.1 运行服务端测试与语法检查，确认应用正常启动且无 8090 端口占用
- [x] 5.2 验证 mDNS 广播在本地与容器网桥正常注册

