## Context

本变更围绕三个互相联动的 Web 端改进目标展开（动机详见 [proposal.md](proposal.md)，行为契约详见各 `specs/*/spec.md`）：

1. **Web 全端认证与新标签页访问稳定性**：当前认证凭证分散在 `dinoroar_token`、`token`、`dinoroar_user` 与 `cachedTheme` 四个 `localStorage` 键中。Vue 3 管理端与孩子端 Jinja2 页面读写优先级与清理口径不一致（如 `router/index.ts` 优先读 `token` 而 `apiClient` 优先读 `dinoroar_token`；`authStore.logout()` 遗漏清理 `token`；`base.html` 在网络中断或 5xx 时直接删掉 `token`；`/login` 无已登录分流；贴纸/画布首屏查询接口免鉴权导致登录态失效无感知）。
2. **管理端默认首页看板（`/admin/dashboard`）**：此前登录后跳 `/admin/users`、根路径 `/` 重定向 `/admin/stickers`，缺少统一的总览首页；同时 `themes.css` 中部分暗色主题未覆盖 `--primary` 变量，也缺少亮/暗通用的语义化半透明表面与阴影令牌。
3. **画布包 ZIP 导入预览弹层**：`CanvasImportModal.vue` 的纵向 Flex 滚动区包着 `CanvasImportSeriesAccordion.vue`（设置了 `overflow: hidden` 但缺 `flex-shrink: 0`），触发 CSS Flexbox `min-height: auto -> 0` 压缩裁切导致零滚动条；此外卡片把第 4 档长宽比误写成 `3:4`（系统标准为 `2:1`），缺少禁用态守卫，且默认值与兜底图路径存在偏差。

全栈工程规范约束：所有在用手写源码单文件严格不超过 **500 行**；禁用 `window.alert`/`confirm`/`prompt`；跨端/跨页面复用底座必须登记至 `docs/reusable_modules_guide.md`；管理端所有后端路由强制 `Depends(get_current_admin)`；看板严禁暴露孩子日记正文。

## Goals / Non-Goals

**Goals:**
- 建立 Web 端单一认证会话管理模块与单飞 `/api/auth/me` 探活机制，彻底消除多键冲突、`/login` 停滞与孩子端非 401/403 误踢问题，支持同源多标签页即时同步。
- 新增 `GET /api/admin/dashboard/overview` 与模块化 `/admin/dashboard` 首页看板，作为管理员登录后及访问 `/` / `/admin` 的统一默认落点，兼顾家长陪伴视角数据价值、高交互性与零日记正文隐私保护。
- 补全全部 16 套预设主题（6 套暗色 + 10 套亮色）的语义化 CSS Tokens，使侧边栏、趋势图与看板所有控件在任意主题下协调统一。
- 彻底修复画布包导入弹层垂直滚动条、恢复标准 `2:1` 选项卡、对缺失比例执行灰显禁用与有效比例优先回退，并修正静态兜底路径。

**Non-Goals:**
- 不改造孩子端 Web 的整体路由架构（保留现有 `templates/*.html` + `static/js/*.js` 方案，仅收敛鉴权和修复坏图路径）。
- 不引入 ECharts/Chart.js 等重型第三方图表库到 Vue 管理端（管理端看板使用轻量原生响应式 SVG 绘制，零额外包体积与暗亮主题无缝融合）。
- 不在管理端看板提供孩子日记正文预览、修改或删除功能（严格恪守树洞隐私边界）。

## Decisions

### Decision 1：Web 全端单源会话管理与单飞探活架构

```text
新开标签页进入 Web 端
  ├── 目标 = /login
  │      └── getAuthToken() 存在? ──否──► 停留在登录页
  │                                  └──是──► verifySessionFromServer() (单飞 /api/auth/me)
  │                                            ├─ 401/403(停用) ─► clearAllAuthSession() 留登录页
  │                                            ├─ 网络/5xx       ─► 保留凭证，避免误删
  │                                            └─ 200 OK         ─► is_admin ? /admin/dashboard : /dashboard
  ├── 目标 = / 或 /admin*
  │      └── getAuthToken() 缺失? ────是──► next('/login')
  │                                  └──否──► 确保本标签页已完成 verifySessionFromServer(仅首次或缺 user 时)
  │                                            ├─ 失效(401/403)  ─► clearAllAuthSession() ─► /login
  │                                            ├─ is_admin=false ─► window.location.replace('/dashboard')
  │                                            └─ is_admin=true  ─► 放行 (/ 与 /admin 落到 /admin/dashboard)
  └── 孩子端 (/dashboard 等 Jinja2 页面, base.html)
         ├── 读取 token = localStorage.getItem('token') || localStorage.getItem('dinoroar_token')
         ├── ?token=... 落地：同步写 token & dinoroar_token，并清理陈旧 dinoroar_user
         ├── 无 token：window.location.replace('/login'); return;
         └── fetch('/api/auth/me')：仅 status === 401 || status === 403 清凭证跳 /login；5xx 或 AbortError 不删 token
```

- **新增共用工具 `frontend/src/utils/authSession.ts`（并登记至 `docs/reusable_modules_guide.md`）**：
  - `AUTH_KEYS` 常量统一管理 `'dinoroar_token'`、`'token'`、`'dinoroar_user'`、`'cachedTheme'`；
  - `getAuthToken()`：优先读取 `dinoroar_token || token`，若仅其中之一存在则自动双写补全另一键；
  - `getCachedUser()`：内置 `try/catch` 解析 `dinoroar_user`，解析失败自动删除脏键值；
  - `saveAuthSession(token, user?)`：原子写入 `dinoroar_token`、`token` 及可选 `dinoroar_user`（双端保持同步）；
  - `clearAllAuthSession(options?)`：同时移除 `dinoroar_token`、`token`、`dinoroar_user` 与可选 `cachedTheme`，并重置内部单飞缓存；
  - `verifySessionFromServer()`：内置模块级 `inflightVerifyPromise` 与短期（如 5 秒）最近探活时间戳防抖，避免标签页启动瞬间路由守卫 + 组件 `onMounted` 重复并发打 `/api/auth/me`；仅在 HTTP `401` 或 `403` 时认定登录失效并调用 `clearAllAuthSession()`，遇到网络断开或 `5xx` 保留本地凭据不误踢。
- **Store / Axios / Router / 标签页联动**：
  - `stores/auth.ts` 委托 `authSession.ts` 读写与登出；注册 `initCrossTabAuthSync(router)` 监听 `window.addEventListener('storage', ...)`：当 `dinoroar_token` 或 `token` 被其他标签页清空时立即同步清空 Pinia 状态并跳转 `/login`；当登录新账号且当前处于 `/login` 时自动跳转对应首页。
  - `api/client.ts` 改为调用 `getAuthToken()` 注入请求头；响应拦截器遇到 `401`（及账号停用 `403`）时统一调用 `authStore.logout()`（确保 Pinia 内存与本地双键同时清空）再跳 `/login`。
  - `stickers.js` 与 `canvases.js` 同步升级为 `localStorage.getItem('token') || localStorage.getItem('dinoroar_token')`，确保两套入口任意切换无缝衔接。
- **替代方案考量**：
  - *方案 A（放弃）*：完全废弃 `token` 键改为只用 `dinoroar_token`。由于孩子端 8 个原生 JS 与 Jinja2 页面多处已依赖 `token` 变量且部分脚本内联在模板中，统一双写双清改造成本极低且向后 100% 兼容历史浏览器书签或 `?token=` 免密跳转链接。

### Decision 2：后端管理端首页看板单接口聚合与性能/隐私边界

- **路由与服务拆解**（遵循后端路由轻量化与 `services/` 下沉规范）：
  - 新增 `backend/app/routers/admin_dashboard.py`（注册至 `main.py`）：暴露 `GET /api/admin/dashboard/overview`，唯一权限守卫 `Depends(get_current_admin)`。
  - 新增 `backend/app/services/admin_dashboard_service.py`：拆分为清晰的小型纯查询/组装函数（整文件控制在 260 行以内），在 `schemas/core.py` 补充强类型响应模型 `AdminDashboardOverviewResponse` 并在 `schemas/__init__.py` 导出。
- **聚合载荷结构（零日记正文泄露）**：
  1. `summary`：`total_children`、`active_children`、`pending_lock_reset_count`、`total_diaries`、`today_diaries`、`week_diaries`、`today_checkins`、`sticker_series_count`、`sticker_total_count`、`sticker_active_count`、`canvas_series_count`、`canvas_set_count`、`active_promotions_count`、`upcoming_promotions_count`。
  2. `activity_trend`（近 14 个自然日 `YYYY-MM-DD` 完整补零序列）：直接聚合查询 `DailySummary` 表与今日实时 `CheckInRecord` 统计，返回 `{ date, label, diary_count, energy_gained, checkin_count }`，**零全表正文扫描**。
  3. `children_overview`：各非管理员用户摘要 `{ id, username, nickname, is_active, egg_energy, diary_count, week_diary_count, checked_in_today, streak_days, lock_reset_flag, last_active_date }`，不返回密码哈希或手势锁原始明文序列（管理员如需查看手势锁仍在用户管理弹窗中单独操作）。
  4. `promotions_overview`：最多 4 条活跃/即将开始的活动 `{ id, name, status, start_time, end_time, rules_summary }`，外加 `checkin_config` 摘要 `{ base_min, base_max, crit_rate, crit_min, crit_max, streak_enabled }`。
  5. `recent_transactions`：按 `EggEnergyTransaction.id DESC` 取最近 8 条，直接复用 `services/energy_display.py` 的 `serialize_energy_transaction` 与 `User` 映射，补充 `username`/`nickname` 字段以便在全局流水中区分小朋友；保证点击流水行时结构与 `ReceiptDrawer.vue` 100% 兼容（如无额外请求即可直接复用 `ReceiptDrawer.vue`）。
  6. `system_health`：`server_id`（取 `get_server_id()[:8]` 展示短指纹）、`mdns_active`、`advertised_address`、`stt_enabled`、`stt_online`、`stt_ready_models`、`stt_total_models`、`storage_uploads_bytes`、`storage_db_bytes`。其中 `storage_uploads_bytes` 通过**60 秒 TTL 线程安全内存缓存**计算 `settings.upload_dir` 磁盘占用，避免刷新首页频繁全盘递归 `os.walk` 卡顿；`stt` 在线探测复用既有非阻塞缓存机制（或设置短超时快速降级不阻塞首屏）。

### Decision 3：管理端首页看板视觉布局与 16 套主题完美配色

```text
+-----------------------------------------------------------------------------------+
| [问候语 & 今日日期] 欢迎回来，管理员 · 家庭树洞运行第 X 天   [主题快切] [刷新]      |
+-----------------------------------------------------------------------------------+
| [KPI 1: 账号守护]    | [KPI 2: 成长足迹]    | [KPI 3: 手账商城]  | [KPI 4: 限时特惠] |
| 活跃/总孩子数        | 今日新增 / 累计日记  | 贴纸款数 / 画布套  | 生效中活动数       |
| (待重置锁角标提醒)   | (今日已签到人数)     | (上架状态概要)     | (最快截止倒计时)   |
+-----------------------------------------------------------------------------------+
| [左 65% 主区]                                   | [右 35% 侧区]                    |
| 1. 成长与能量趋势图 (纯 SVG, [7天|14天] 切换)    | 1. 高频入口 6 宫格               |
|    柱状(日记数) + 平滑折线(蛋能量) + 悬浮气泡   |    账号/贴纸/画布/活动/签到/维护  |
| 2. 小朋友守护状态一览 (横向卡片/紧凑列表)       | 2. 促销活动 & 签到策略卡         |
|    头像首字/能量余额/今日签到徽标/周活跃/重置锁 |    当前规则摘要 + 暴击/连签参数   |
| 3. 最近蛋能量流水动态 (最近 8 条)               | 3. 家庭服务器健康舱              |
|    头像/事件/数额/余额 -> 点击弹出回执抽屉      |    mDNS广播/STT模型/存储空间占用 |
+-----------------------------------------------------------------------------------+
```

- **16 套主题视觉协调方案（`styles/variables.css` & `styles/themes.css`）**：
  - **补齐全部 16 套主题的 `--primary` 与渐变伴生色**：当前 `themes.css` 中 `deep-forest`、`aurora-night`、`violet-dream`、`dark-cyber`、`dark-obsidian` 缺失 `--primary` 覆写，导致全部暗色主题回退成紫色 `#8b5cf6`，与森林绿/极光青/赛博粉冲突。本次将为 16 套主题全部显式定义协调主色及统一语义化表面令牌：
    - `--surface-subtle`（暗色 `rgba(255,255,255,0.035)` / 亮色 `rgba(15,23,42,0.035)`）
    - `--surface-hover`（暗色 `rgba(255,255,255,0.08)` / 亮色 `rgba(15,23,42,0.07)`）
    - `--accent-soft`（按各主题 `--primary` 计算的 `14%` 透明柔和底色）
    - `--accent-border`（按各主题 `--primary` 计算的 `32%` 透明边框色）
    - `--card-shadow`（暗色 `0 12px 30px rgba(0, 0, 0, 0.28)` / 亮色 `0 10px 26px rgba(15, 23, 42, 0.08)`）
    - `--chart-grid`（SVG 图表虚线网格线高兼容色）
  - **主题亮点代表配色**：
    - `dark-neon`：电光紫 `#8b5cf6`；`deep-forest`：翡翠绿 `#10b981`；`aurora-night`：极光青 `#06b6d4`；`violet-dream`：罗兰紫 `#a855f7`；`dark-cyber`：赛博玫红 `#ec4899`；`dark-obsidian`：琥珀金 `#f59e0b`；
    - 10 套亮色/马卡龙主题同步使用各自主题色系深饱和 `--primary`（如 `light-warm` `#d97706`、`nordic-cool` `#0284c7`、`sakura-peach` `#ec4899`、`macaron-blue` `#2563eb` 等），配合实色/高透白卡与深棕/深蓝文字保证 WCAG 清晰对比度。
- **前端模块化拆解与 500 行控制**：
  - `frontend/src/api/dashboard.ts`（~95 行）：强类型接口定义与 `fetchAdminDashboardOverview()`；
  - `frontend/src/views/dashboard/DashboardView.vue`（~220 行）：页面主编排、顶部栏、主题快切与 `ReceiptDrawer` 集成；
  - `frontend/src/views/dashboard/components/DashboardKpiGrid.vue`（~160 行）：4 张可点击联动 KPI 卡；
  - `frontend/src/views/dashboard/components/DashboardTrendChart.vue`（~240 行）：7/14 天纯 SVG 双维趋势图与悬浮气泡；
  - `frontend/src/views/dashboard/components/DashboardChildrenCard.vue`（~180 行）：孩子账号守护概览与待重置锁高亮提醒；
  - `frontend/src/views/dashboard/components/DashboardOpsPanel.vue`（~230 行）：快捷入口、促销与签到摘要、系统健康舱；
  - `frontend/src/views/dashboard/components/DashboardRecentLedger.vue`（~150 行）：最近 8 条流水动态并触发回执查看。

### Decision 4：侧边栏直达入口与默认路由收敛
- **导航配置 `constants/navMenu.ts`**：新增顶层直达菜单常量 `ADMIN_TOP_LINKS = [{ to: '/admin/dashboard', emoji: '📊', label: '首页看板' }]`（或支持无二级折叠的直达项），放在 `SidebarNav.vue` 菜单区域最上方；当侧边栏折叠为 `78px` 窄条时，仅展示居中 Emoji 图标与 `title="首页看板"`。
- **侧边栏主题跟随修复**：将 `SidebarNav.vue` 中硬编码的 `#c084fc` / `rgba(139, 92, 246, 0.15)` 替换为 `var(--primary)` / `var(--accent-soft)` / `var(--accent-border)`，解决切换绿/蓝/粉等主题时侧边栏依然固执显示紫色的问题。
- **默认落点统一**：`router/index.ts` 中 `/`、`/admin`、`/admin/:pathMatch`、`LoginView.vue` 管理员登录成功、以及 `SidebarNav.vue` 品牌区点击，全部统一导向 `/admin/dashboard`。

### Decision 5：画布包 ZIP 导入预览弹层修复
- **恢复垂直滚动条**：在 `CanvasImportSeriesAccordion.vue` 中，为 `.import-series-accordion-card` 显式增加 `flex-shrink: 0;`。原因：外层 `.import-series-scroll-container` 为纵向 Flex 容器，而手风琴卡片设置了 `overflow: hidden` 且使用默认 `flex-shrink: 1`，按照 Flexbox 规范当内容超出时其计算最小高度会退化为 0 从而直接压缩内容而不是撑开滚动高度。同步在 `CanvasImportModal.vue` 为 `.import-series-scroll-container` 补充使用 `var(--card-border)` / `var(--primary)` 的清晰自定义滚动条样式，并在底部预留 `padding-bottom: 4px`。
- **标准 4 档比例纠偏与缺失灰显禁用**：
  - 常量修正为 `const STANDARD_RATIOS = ['16:9', '4:3', '1:1', '2:1'] as const`；
  - 新增纯判别辅助函数 `getRatioInstance(cs, ratio)` 与 `hasRatioInstance(cs, ratio)`：仅当存在对应比例实例且 `Boolean(inst.image_b64 || inst.file_path)` 为真时判定为有效；
  - 模板中为缺失比例按钮绑定 `:disabled="!hasRatioInstance(cs, r)"`、`:class="{ active: activeRatio === r, 'is-disabled': !hasRatioInstance(cs, r) }"` 及 `:title="hasRatioInstance(cs, r) ? \`预览 \${r} 比例\` : \`该画布未包含 \${r} 比例\`"`，点击事件仅在有效时更新 `cs.activeRatio`；
  - `.small-ratio-btn.is-disabled` 使用低饱和灰显态（`opacity: 0.36; cursor: not-allowed; filter: grayscale(1); background: var(--surface-subtle);` 且禁用 `:hover` 高亮与位移）；
  - `CanvasImportModal.vue` 初始化 `activeRatio` 时按 `['16:9', '4:3', '1:1', '2:1']` 查找首个有效实例比例；`getPreviewImage` / `getPreviewFilePath` 不再无条件回退到 `instances[0]` 混淆比例，未命中时返回合法的默认兜底路径 `/static/images/canvases/canvas_fallback_16_9.jpg`（同步修复 `backend/app/static/js/canvases.js` 第 193 行的同一历史错路径）。

## Risks / Trade-offs

- **[Risk] 路由守卫改为异步调用 `/api/auth/me` 后可能增加每次开新标签页的首屏延迟** → **Mitigation**: 通过 `verifySessionFromServer()` 模块级单飞 Promise 与短期内存态校验标记，同一标签页内路由切换仅首次触发 1 次轻量请求，已命中有效状态直接同步放行；且先渲染登录/框架壳，体验无卡顿。
- **[Risk] 看板聚合接口遍历 `uploads/` 目录体积在附件数以万计的家庭服务器上耗时偏高** → **Mitigation**: 为上传目录体积扫描加装 60 秒内存 TTL 缓存（并捕获权限/IO 异常兜底为 `0`），同时数据库聚合全部依赖 `DailySummary`、`EggEnergyTransaction` 等有索引小表与按 `user_id` 分组 `COUNT` 查询，确保首屏接口耗时控制在百毫秒内。
- **[Risk] 新主题 `--surface-subtle` / `--accent-soft` 等 CSS 变量如遗漏个别主题定义，会导致亮色主题卡片对比度下降** → **Mitigation**: 在 `variables.css` 声明完整默认暗色基准值，并在 `themes.css` 中对全部 16 套主题逐一显式核对覆盖（特别是 10 套亮色/马卡龙主题使用深色半透明底与深字对比），并在验收阶段逐套主题截图或 DOM 校验。
- **[Risk] 修改 `router/index.ts` 默认路径可能影响习惯访问 `/admin/users` 或 `/admin/stickers` 的管理员** → **Mitigation**: 原有全部子路由路径 100% 保持不变，旧书签直达依然生效，仅变更 `/` 与登录后默认落点为 `/admin/dashboard`，且看板首屏内置「6 宫格高频快捷入口」一键直达所有老模块。

## Migration Plan

1. 本次变更不涉及数据库表结构改动与历史数据迁移，原有 SQLite 数据库零迁移直接兼容。
2. 实施阶段严格按「会话底座 → 主题与侧边栏 → 后端看板接口与单测 → 前端看板视图 → 画布导入修复 → `npm run build` 打包产出至 `backend/app/static/dist/`」顺序执行并部署至 186 测试服务器验证。
3. 回滚策略：如遇异常仅需回退本次变更提交并重跑前端构建即可完全恢复原默认路由与旧界面，无不可逆数据变更。

