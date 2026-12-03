# 变更提案：彻底移除管理后台「全局服务发现」配置页并收敛系统配置机制

## 1. 业务背景与问题阐述

目前 DinoRoar Web 管理后台在「系统维护」分组下保留了「全局服务发现」（`/admin/settings`）配置页面，允许管理员在页面上手动填写：
1. **通告 IP (局域网 IP)**
2. **通告端口 (8080)**
3. **STT 引擎地址 (stt:18000)**

经过对当前前后端与 Docker 容器网络架构的深度梳理，该页面已不再具备存在必要，主要原因如下：
1. **微服务与容器网络已内聚**：在现行标准 Docker 部署中，`dinoroar-app` 和 `dinoroar-stt` 统一运行在 Docker 内部桥接网络 `dinoroar_net` 中。STT 引擎已关闭宿主机端口暴露，后端代理通过内部固定服务名 `http://stt:18000/api/transcribe` 直连。在前台暴露容器内部服务名配置反而增加了误操作和运维混淆风险；
2. **mDNS 服务发现已具备自动化探测能力**：系统在启动时会自动探测宿主机物理网卡 IP 并结合环境变量 `SERVICE_ADVERTISE_HOST` 与 `APP_HTTP_PORT`（8080）执行 Zeroconf 广播。自建/家庭服务器 IP 与单端口通常固定，无需通过 Web 前台重复维护；
3. **管理后台交互聚焦**：移除低频、易混淆的技术性配置表单，有助于让管理控制台更加清爽、聚焦于业务管理与必要维护。

## 2. 拟定改造范围与解决方案

本次变更将彻底删除 `/admin/settings` 页面，并收敛前后端相关冗余逻辑：

1. **前端层（Vue 3 管理后台）**：
   - 删除页面组件 `frontend/src/views/settings/SystemSettingsView.vue`；
   - 从 `frontend/src/router/index.ts` 中移除 `/admin/settings` 路由；
   - 从 `frontend/src/components/layout/SidebarNav.vue` 中移除「🌐 全局服务发现」侧边栏菜单项；
   - 清理后端遗留的 Jinja 模板 `backend/app/templates/admin_settings.html` 及 `admin_base.html` 中的旧菜单引用。

2. **后端层（FastAPI 业务与服务）**：
   - 移除 `backend/app/routers/settings.py` 路由模块，并在 `backend/app/main.py` 中移除挂载；
   - 改造 `backend/app/services/mdns_discovery.py`，启动广播时直接从环境变量与宿主机物理网卡自动探测读取通告 IP 与端口，不再依赖 Web 端设置；
   - 改造 `backend/app/routers/stt.py`，直接使用环境变量 `STT_API_URL` 或默认内部网络 `http://stt:18000/api/transcribe` 进行请求转发；
   - 清理 `backend/app/database.py` 中旧数据库迁移逻辑对 `system_settings_manager` 的依赖，并删除/清理 `system_settings_manager.py`。

3. **运维与规范对齐**：
   - 维持既有 `.env` 与 `docker-compose.yaml` 规范不变，配置全生命周期统一归位到运维层；
   - 重新构建前端静态产物并验证 mDNS 广播与 STT 服务可用性。

## 3. 影响评估与兼容性

- **Android 客户端**：无任何影响。Android 端通过标准 mDNS 组播（`_dinoroar._tcp`）发现服务或通过 App 设置直接连接，不依赖 Web 设置接口；
- **Web 端体验**：侧边栏「系统维护」下将只保留「🧹 磁盘冗余清理」，界面更加简洁统一；
- **配置运维**：若服务器处于多网卡复杂网络环境，可在 `.env` 中配置 `SERVICE_ADVERTISE_HOST`，符合现代 Docker 应用标准规范。
