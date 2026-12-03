# 实施任务清单：彻底移除管理后台「全局服务发现」配置页并收敛系统配置机制

- [x] 1. 后端 API 路由与配置管理收敛 <!-- id: 1-backend-refactor -->
  - [x] 1.1 移除 `backend/app/routers/settings.py` 并在 `backend/app/main.py` 中清理 settings 路由挂载 <!-- id: 1.1-remove-settings-router -->
  - [x] 1.2 改造 `backend/app/services/mdns_discovery.py`，直接基于环境变量与网卡自动探测启动 mDNS 广播 <!-- id: 1.2-mdns-direct-env -->
  - [x] 1.3 改造 `backend/app/routers/stt.py`，直接读取环境变量 `STT_API_URL` 或默认容器内网地址转发 <!-- id: 1.3-stt-direct-env -->
  - [x] 1.4 清理 `backend/app/database.py` 中对 `system_settings_manager` 的旧表清理引用 <!-- id: 1.4-database-cleanup -->
  - [x] 1.5 移除 `backend/app/system_settings_manager.py` 冗余模块 <!-- id: 1.5-remove-settings-manager -->

- [x] 2. 前端页面、路由与导航清理 <!-- id: 2-frontend-cleanup -->
  - [x] 2.1 删除 `frontend/src/views/settings/SystemSettingsView.vue` 页面组件 <!-- id: 2.1-delete-settings-view -->
  - [x] 2.2 在 `frontend/src/router/index.ts` 中移除 `/admin/settings` 路由定义 <!-- id: 2.2-clean-router -->
  - [x] 2.3 在 `frontend/src/components/layout/SidebarNav.vue` 中移除「全局服务发现」子菜单项并精简菜单高亮判断 <!-- id: 2.3-clean-sidebar -->
  - [x] 2.4 清理 `backend/app/templates/admin_settings.html` 及 `admin_base.html` 中的历史设置入口 <!-- id: 2.4-clean-legacy-templates -->

- [x] 3. 构建打包与回归验证 <!-- id: 3-build-and-verify -->
  - [x] 3.1 在 `frontend/` 目录执行 `npm run build` 打包前端产物至 `backend/app/static/dist/` <!-- id: 3.1-frontend-build -->
  - [x] 3.2 运行后端服务验证系统启动、mDNS 初始化日志与健康状态 <!-- id: 3.2-verify-backend -->
  - [x] 3.3 验证管理后台页面导航无 404，磁盘冗余清理等其他功能正常可用 <!-- id: 3.3-verify-ui -->
