# 技术方案设计：彻底移除管理后台「全局服务发现」配置页并收敛系统配置机制

## 1. 架构演进与配置流向对比

```
【改造前】
                    ┌─────────────────────────┐
                    │ Web 管理员 (/admin/settings) │
                    └────────────┬────────────┘
                                 │ PUT /api/settings
                                 ▼
                     ┌───────────────────────┐
                     │ data/settings.json    │
                     └───────┬───────────────┘
                             │
            ┌────────────────┴────────────────┐
            ▼                                 ▼
┌───────────────────────┐         ┌───────────────────────┐
│ mdns_discovery.py     │         │ stt.py 代理转发       │
│ (读取 settings.json)   │         │ (读取 settings.json)   │
└───────────────────────┘         └───────────────────────┘

【改造后】
┌─────────────────────────────────────────────────────────┐
│ 环境变量与宿主机网络环境 (.env / os.environ / 网卡自动探测) │
└────────────────────────────┬────────────────────────────┘
                             │
            ┌────────────────┴────────────────┐
            ▼                                 ▼
┌───────────────────────┐         ┌───────────────────────┐
│ mdns_discovery.py     │         │ stt.py 代理转发       │
│ • 优先 SERVICE_ADV_HOST│         │ • 优先 STT_API_URL    │
│ • 缺省自动探测物理网卡 IP  │         │ • 缺省容器直连        │
│ • 统一单端口 8080      │         │   http://stt:18000    │
└───────────────────────┘         └───────────────────────┘
```

---

## 2. 核心模块具体改动设计

### 2.1 前端层（Vue 3 管理控制台）

1. **删除废弃页面**：
   - 彻底删除 `frontend/src/views/settings/SystemSettingsView.vue` 文件及对应的 `SystemSettingsView.css`；
2. **路由精简 (`frontend/src/router/index.ts`)**：
   - 移除 `path: 'settings'` 相关路由配置：
     ```typescript
     // 移除此项：
     // {
     //   path: 'settings',
     //   name: 'SystemSettings',
     //   component: () => import('@/views/settings/SystemSettingsView.vue')
     // }
     ```
3. **侧边栏导航精简 (`frontend/src/components/layout/SidebarNav.vue`)**：
   - 在「系统维护」（`system`）分组中，删除「🌐 全局服务发现」的 `<router-link to="/admin/settings">` 节点；
   - 系统维护菜单保留「🧹 磁盘冗余清理」（`/admin/maintenance`），激活判断逻辑同步收敛；
4. **历史 Jinja 模板清理**：
   - 删除 `backend/app/templates/admin_settings.html`；
   - 清理 `backend/app/templates/admin_base.html` 中可能残留的 `/admin/settings` 菜单项。

---

### 2.2 后端服务层（FastAPI）

1. **移除 Settings Router**：
   - 删除 `backend/app/routers/settings.py`；
   - 在 `backend/app/main.py` 中移除 `from .routers import settings` 以及 `app.include_router(settings.router)`；
2. **mDNS 广播初始化收敛 (`backend/app/services/mdns_discovery.py`)**：
   - 移除对 `system_settings_manager` 的依赖；
   - 广播 IP 解析逻辑：
     ```python
     def get_mdns_settings_and_start():
         host = settings.service_advertise_host.strip() if settings.service_advertise_host else ""
         if not host:
             host = _detect_local_ip()
         port = settings.service_advertise_port or settings.web_port or 8080
         
         if host:
             logger.info(f"Startup: Starting mDNS broadcast for {host}:{port}")
             broadcaster.start(host, port)
         else:
             logger.info("Startup: No host IP configured or detected. mDNS discovery is idle.")
     ```
3. **STT 代理透传收敛 (`backend/app/routers/stt.py`)**：
   - 移除对 `system_settings_manager` 的依赖；
   - 默认目标地址由环境变量 `settings.stt_api_url` 承载，缺省为 `http://stt:18000/api/transcribe`；
4. **数据库与配置文件管理器收敛**：
   - 在 `backend/app/database.py` 中移除 `migrate_and_cleanup_legacy_settings`（历史 SQLite 系统设置表早已在历史版本迁移完毕）；
   - 移除 `backend/app/system_settings_manager.py`。

---

## 3. 构建与验证设计

1. **前端编译打包**：
   - 执行 `npm run build`，产物自动生成至 `backend/app/static/dist/`；
2. **后端单元与冒烟测试**：
   - 验证后端应用启动无未定义模块导入错误；
   - 验证 mDNS 服务广播能够正常获取宿主机 IP 并成功启动；
   - 验证 `/api/stt/transcribe` 请求能正常向 `stt:18000` 转发。
