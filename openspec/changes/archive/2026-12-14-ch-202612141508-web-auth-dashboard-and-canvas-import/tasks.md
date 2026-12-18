## 1. Web 全端认证与会话防误踢收敛

- [x] 1.1 新建 `frontend/src/utils/authSession.ts` 单源会话工具（实现 `getAuthToken`、`getCachedUser` 容错解析、`saveAuthSession` 双写、`clearAllAuthSession` 同步清理与 `verifySessionFromServer` 单飞 `/api/auth/me` 探活），确认仅在 401/403 时清态且不阻塞网络抖动。
- [x] 1.2 更新 `frontend/src/stores/auth.ts`、`frontend/src/api/client.ts` 与 `frontend/src/main.ts`（委托 `authSession.ts` 读写、401 同步清理 Pinia 状态并注册 `initCrossTabAuthSync` 监听 `storage` 事件），在多标签页环境测试登出/切号后另一标签页自动响应跳转 `/login`。
- [x] 1.3 更新 `frontend/src/router/index.ts` 与 `frontend/src/views/login/LoginView.vue`，实现 `/login` 已登录自动探活分流、`/` 与 `/admin` 统一落点 `/admin/dashboard`、`/admin/*` 缺失角色时自动探活补全与非管理员安全退回 `/dashboard`，在本地 `vite` 实测刷新与新开标签页访问 `/`、`/login`、`/admin/stickers` 均行为正确。
- [x] 1.4 更新孩子端 `backend/app/templates/base.html`、`backend/app/static/js/stickers.js` 与 `backend/app/static/js/canvases.js`（兼容读取 `token || dinoroar_token`、`?token=` 双写并清理旧用户信息、无 Token 跳转后立即 `return`、仅 401/403 清凭证而 5xx/中止异常保留 Token），通过人工/脚本验证切页中止 `fetch` 不再误清本地 Token。

## 2. 全量 16 套主题变量补全与侧边栏导航升级

- [x] 2.1 更新 `frontend/src/styles/variables.css` 与 `frontend/src/styles/themes.css`，为全部 16 套预设主题（6 套暗色 + 10 套亮色）补齐语义化 `--primary`、`--surface-subtle`、`--surface-hover`、`--accent-soft`、`--accent-border`、`--card-shadow` 与 `--chart-grid`，核对每套主题均有明确值且无低对比度冲突。
- [x] 2.2 更新 `frontend/src/constants/navMenu.ts` 与 `frontend/src/components/layout/SidebarNav.vue`，在侧边栏顶部注册直达项「📊 首页看板」（`/admin/dashboard`），将品牌区点击默认目标改至 `/admin/dashboard`，并将侧边栏高亮/悬停色切换为 `var(--primary)`、`var(--accent-soft)` 与 `var(--accent-border)`，实测折叠与展开两种形态及主题切换高亮效果正常。

## 3. 后端管理端首页看板聚合接口与单元测试

- [x] 3.1 在 `backend/app/schemas/core.py`（及 `schemas/__init__.py` 导出）定义强类型 `AdminDashboardOverviewResponse` 及其子模型，明确排除日记正文与敏感密码/手势序列字段，运行 `python -m py_compile` 检查无语法错误。
- [x] 3.2 新建 `backend/app/services/admin_dashboard_service.py`（严格控制在 500 行以内）与 `backend/app/routers/admin_dashboard.py`（强制 `Depends(get_current_admin)` 挂载至 `backend/app/main.py`），聚合 KPI 汇总、`DailySummary` 近 14 天趋势补零、孩子守护状态、活跃/预告促销与签到摘要、复用 `energy_display.py` 的最近 8 条流水，以及带 60 秒 TTL 缓存的上传目录存储与 STT/mDNS 系统健康数据。
- [x] 3.3 新增 `backend/tests/test_admin_dashboard.py`，覆盖未登录 401、普通孩子账号 403、管理员 200 聚合数据完整性、近 14 天趋势零填充、待重置锁统计、以及响应体不包含 `content`/`own_thoughts` 隐私字段断言，运行 `pytest backend/tests/test_admin_dashboard.py` 验证全绿。

## 4. 前端全新管理端首页看板视图与模块化子组件

- [x] 4.1 新建 `frontend/src/api/dashboard.ts` 定义强类型接口与 `fetchAdminDashboardOverview()`，并通过 TypeScript 类型检查确认类型与后端 Schema 100% 对齐。
- [x] 4.2 新建看板切片子组件 `DashboardKpiGrid.vue`、`DashboardTrendChart.vue`（纯 SVG 7/14 天双维趋势与悬浮 Tooltip）、`DashboardChildrenCard.vue`、`DashboardOpsPanel.vue` 与 `DashboardRecentLedger.vue`（均位于 `frontend/src/views/dashboard/components/`，单文件控制在 300 行以内），并在主视图 `DashboardView.vue` 完成双栏响应式编排、主题快切及复用 `ReceiptDrawer.vue` 打开交易电子回执。
- [x] 4.3 在桌面宽屏与窄屏下依次切换测试多套典型暗色/亮色主题（`dark-neon`、`deep-forest`、`aurora-night`、`dark-cyber`、`light-warm`、`nordic-cool`、`sakura-peach`、`macaron-blue`），确认所有文字、网格、趋势线与悬停状态和谐清晰且无溢出截断。

## 5. 画布包 ZIP 导入预览弹层修复

- [x] 5.1 修复 `frontend/src/views/canvases/components/CanvasImportSeriesAccordion.vue`：为 `.import-series-accordion-card` 添加 `flex-shrink: 0` 解决 Flex 压缩截断；将比例选项卡列表修正为 `['16:9', '4:3', '1:1', '2:1']`；新增 `hasRatioInstance()` 对缺失/空图比例设置原生 `disabled`、灰色禁用态样式与不可点提示，禁止切换错图与错标题预览；修正无图兜底路径为 `/static/images/canvases/canvas_fallback_16_9.jpg`。
- [x] 5.2 更新 `frontend/src/views/canvases/components/CanvasImportModal.vue`（初始化 `activeRatio` 按 `16:9 -> 4:3 -> 1:1 -> 2:1` 自动选首个有效实例，并补全清晰主题化垂直滚动条样式）及顺带修正 `backend/app/static/js/canvases.js` 中错误的 `default_canvas_16_9.png` 兜底路径，实测上传含 40 套及部分比例的仙剑画布 ZIP 包可顺畅垂直滚动且缺失比例灰显禁用。

## 6. 文档同步、构建打包与全栈门禁验收

- [x] 6.1 同步更新 `docs/reusable_modules_guide.md` 登记新增公共模块（`utils/authSession.ts` 与升级后的 `styles/themes.css`、`constants/navMenu.ts`），并在 `frontend/` 执行 `npm run build` 将前端最新产物编译输出至 `backend/app/static/dist/`。
- [x] 6.2 在仓库根目录执行三端 500 行上限扫描命令，确认所有新增及修改源文件均不超过 500 行，检索确认未引入任何原生 `window.alert`/`confirm`/`prompt`，并在 `backend/` 运行全量 `pytest` 测试通过（如用户要求部署至 186 测试服可一并验证联调）。

