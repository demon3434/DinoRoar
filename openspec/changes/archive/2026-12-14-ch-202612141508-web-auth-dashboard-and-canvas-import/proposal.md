## Why

当前 DinoRoar Web 端存在三类体验与一致性缺陷：
1. **已登录新开标签页偶发重登**：`/login` 页面缺少已登录自动分流守卫、`token` / `dinoroar_token` / `dinoroar_user` 三键在 Vue 3 管理端与孩子端之间读写优先级相反且登出清理不完整、孩子端 `base.html` 对 `5xx` 或切页引发的请求中止直接删库踢回登录、且根路径 `/` 硬跳转 `/admin/stickers` 而贴纸/画布首屏列表接口不校验 Token 导致登录态失效无感知。
2. **管理端缺乏统一首页看板**：管理员登录后落点 `/admin/users`，根路径 `/` 却跳 `/admin/stickers`，入口割裂且缺乏家庭陪伴与运营总览页；同时 16 套亮/暗主题的局部表面与强调色变量尚不完整。
3. **画布包 ZIP 导入预览弹层交互缺陷**：`CanvasImportModal.vue` 与 `CanvasImportSeriesAccordion.vue` 受 Flexbox `flex-shrink: 1` 与 `overflow: hidden` 组合影响，大量画布卡片被压扁裁切且无垂直滚动条；同时第 4 档比例按钮误写成 `3:4`（系统标准为 `2:1`），缺失长宽比未灰显禁用且点击会静默回退错图，导致新仙剑等部分比例画布包无法准确预览。

借本次修复一次性收敛 Web 全端登录态、重构上线全新管理端首页看板（设为默认落点并完美适配 16 套主题配色），并彻底修复画布包导入预览弹层。

## What Changes

- **Web 全端统一认证与会话防误踢收敛**
  - 新增 `frontend/src/utils/authSession.ts` 作为 Web 端唯一会话存储读写/同步清理入口，统一维护 `dinoroar_token`、`token`、`dinoroar_user` 与 `cachedTheme`，支持多标签页 `storage` 事件实时同步登录/登出状态与损坏 JSON 容错。
  - 升级 Vue Router 路由守卫与 `LoginView.vue`：已携带有效 Token 访问 `/login` 或 `/` 时先经 `/api/auth/me` 探活（并发请求共享单飞去重），管理员直达 `/admin/dashboard`，孩子账号直达 `/dashboard`；访问 `/admin/*` 若缺少 `dinoroar_user` 或未校验时自动探活补全角色与主题，彻底消除“假在线”与新标签页回跳登录框问题。
  - 收敛孩子端 `backend/app/templates/base.html`（及 `stickers.js`、`canvases.js`）：兼容读取 `token || dinoroar_token`，URL `?token=` 免密登录同步双写并清理陈旧用户信息，仅在明确 `401` 或 `403` 账号停用时清理本地凭证跳转 `/login`，严禁因 `5xx` 或切页中断（`AbortError`/网络抖动）误删有效 Token。
- **全新管理端首页看板（`/admin/dashboard`）与 16 主题适配升级**
  - 新增后端聚合接口 `GET /api/admin/dashboard/overview`（`Depends(get_current_admin)` 鉴权），单次返回核心 KPI 汇总、近 14 天打卡/日记/能量趋势、孩子账号成长概览（含待重置手势锁提醒）、进行中与即将开始促销、签到参数摘要、最近 8 条蛋能量流水与家庭服务器运行健康舱数据；**严格遵守隐私边界，严禁返回孩子日记正文文本**。
  - 新增前端模块化看板页面及切片组件（`DashboardView.vue` 及 5 个单职责子组件，单文件均严格控制在 500 行以内），支持 KPI 一键跳转、7/14 天 SVG 双轴趋势切换与悬浮提示、6 宫格快捷通道、账号状态卡、电子回执抽屉联动与系统健康状态查看。
  - 补全 `variables.css` 与 `themes.css` 全部 16 套亮/暗主题的 `--primary` 与语义化表面变量（`--surface-subtle`、`--surface-hover`、`--accent-soft`、`--accent-border` 等）；在 `constants/navMenu.ts` 顶部注册直达项「📊 首页看板」并统一根路径 `/`、`/admin`、登录成功落点与侧边栏品牌点击至 `/admin/dashboard`。
- **画布包 ZIP 导入确认弹层修复**
  - 修复 `CanvasImportSeriesAccordion.vue` 根容器缺少 `flex-shrink: 0` 导致被纵向 Flex 滚动容器压扁裁切的 Bug，补全明暗主题清晰垂直滚动条。
  - 将第 4 档长宽比选项卡由误写的 `3:4` 修正为系统标准 `2:1`（`['16:9', '4:3', '1:1', '2:1']`），并结合图片缩略图/路径存在性判定：缺失的长宽比按钮设为原生 `disabled`、灰色禁用态样式与 `cursor: not-allowed`（附提示文案），禁止点击与错图回退；初始化时按 `16:9 -> 4:3 -> 1:1 -> 2:1` 自动选中首个有效比例。
  - 同步修正 `CanvasImportSeriesAccordion.vue` 与孩子端 `canvases.js` 中错误的默认画布兜底图路径为 `/static/images/canvases/canvas_fallback_16_9.jpg`。

## Capabilities

### New Capabilities
- `web-auth-session`: Web 全端（Vue 3 管理端与孩子端 Web）统一会话存储、双键同步清理、登录页/根路径服务端探活分流、多标签页状态同步与网络/5xx 异常防误踢规范。
- `admin-dashboard`: 管理端首页运营与陪伴总览看板规范，涵盖后端 `GET /api/admin/dashboard/overview` 聚合接口、隐私安全边界、模块化看板信息架构与 16 套亮/暗主题语义化配色适配。

### Modified Capabilities
- `admin-vue3-refactor`: 升级支持 16 套主题的语义化表面与主色 CSS 变量体系，并在侧边栏顶部新增直达「📊 首页看板」（`/admin/dashboard`）入口及主题跟随激活态。
- `child-web-portal`: 将管理员账号登录成功后的默认跳转目标由 `/admin/users` 统一变更为 `/admin/dashboard`，并规范孩子端鉴权凭证读取及异常防误踢行为。
- `sticker-background-canvas`: 修正画布包 ZIP 导入预览弹层垂直滚动条截断缺陷、将错写的 `3:4` 修正为标准 `2:1`、规定缺失长宽比选项卡必须灰显禁用且不可点击、并修复无效默认画布兜底图路径。

## Impact

- **前端（Vue 3 管理端 `frontend/src/`）**：
  - 认证与导航：`utils/authSession.ts`（新增，同步登记 `docs/reusable_modules_guide.md`）、`stores/auth.ts`、`api/client.ts`、`router/index.ts`、`views/login/LoginView.vue`、`constants/navMenu.ts`、`components/layout/SidebarNav.vue`。
  - 主题样式：`styles/variables.css`、`styles/themes.css`。
  - 首页看板：`api/dashboard.ts`（新增）、`views/dashboard/DashboardView.vue`（新增）及 `views/dashboard/components/` 下 5 个子组件（新增）。
  - 画布导入：`views/canvases/components/CanvasImportModal.vue`、`views/canvases/components/CanvasImportSeriesAccordion.vue`。
- **后端与孩子端 Web（`backend/app/`）**：
  - 新增看板接口与服务：`schemas/core.py`、`schemas/__init__.py`、`services/admin_dashboard_service.py`、`routers/admin_dashboard.py`、`main.py`。
  - 孩子端模板与脚本：`templates/base.html`、`static/js/stickers.js`、`static/js/canvases.js`。
  - 前端构建产物同步更新：`static/dist/`（实施阶段执行 `npm run build` 生成）。
- **文档与测试**：
  - 同步更新 `docs/reusable_modules_guide.md`；
  - 新增后端看板单测 `backend/tests/test_admin_dashboard.py`，并保持全仓前后端单文件均不超过 500 行。

