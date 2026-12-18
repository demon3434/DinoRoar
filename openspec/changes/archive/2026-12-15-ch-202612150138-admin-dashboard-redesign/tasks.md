# Tasks

## 1. 后端 Schema 与自然周期趋势服务拆分

- [x] 1.1 在 `backend/app/schemas/core.py` 扩展 `DashboardSummaryDto`（新增 `canvas_active_count`、`redeemable_egg_energy`、`image_attachment_count`、`audio_attachment_count`、`video_attachment_count`），定义 `DashboardTrendTotalsDto`、更新 `DashboardTrendPointDto`（`key`、`label`、`diary_count`、`energy_gained`、`energy_spent`、`checkin_count`）与 `DashboardPeriodTrendDto`，并在 `AdminDashboardOverviewResponse` 中替换为 `period_trend`，同步导出至 `backend/app/schemas/__init__.py`；验证：使用 Python 导入检查新 Schema 可正常实例化与序列化。
- [x] 1.2 新建 `backend/app/services/admin_dashboard_trend.py`，实现对齐 Android 端的自然周期边界计算（`week` / `month` / `last_month` / `year`）及上期对比窗口推算，直接聚合 `Log`、`EggEnergyTransaction`、`CheckInRecord` 权威事实表（统一过滤 `User.is_admin == False`，支持可选 `user_id` 校验与筛选），彻底废弃读取空表 `DailySummary`；验证：单文件物理行数 < 500 行且返回 4 周期与单孩筛选结果结构完整。
- [x] 1.3 重构 `backend/app/services/admin_dashboard_service.py`：在 `build_admin_dashboard_overview` 中支持 `force_refresh` 穿透存储与 STT 缓存；为全量日记、本周日记、今日签到补齐 `User.is_admin == False` 与精确闭合时间区间过滤；重构贴纸/画布统计联表排除软删除父级并新增 `canvas_active_count`；单条 SQL 聚合 3 类多媒体附件（兼容 `log_id` 与 `log_uuid` 关联）；仅汇总活跃孩子能量作为 `redeemable_egg_energy`；批量预查消除促销摘要 N+1 查询并支持 `SHOP_ITEM` 规则文案；验证：单文件物理行数 < 500 行且响应不包含日记正文、标题及情绪内容字段。
- [x] 1.4 更新 `backend/app/routers/admin_dashboard.py`：`GET /api/admin/dashboard/overview` 增加 `force_refresh: bool = False` 查询参数；新增受 `Depends(get_current_admin)` 保护的 `GET /api/admin/dashboard/trend` 接口（支持 `period` 枚举与可选 `user_id`）；验证：启动或 TestClient 调用路由 OpenAPI Schema 校验入参枚举与鉴权依赖正确。

## 2. 后端单元测试重写与全口径/隐私回归验证

- [x] 2.1 重写 `backend/tests/test_admin_dashboard.py`，构造包含普通活跃孩子、停用孩子、管理员测试日记、已软删系列残留贴纸/画布、`log_id` 未回填但含 `log_uuid` 的图片/语音/视频附件、`SHOP_ITEM` 单品促销与真实 `EggEnergyTransaction` 流水（保持 `DailySummary` 为空）的隔离内存库夹具；验证：夹具完整覆盖上述边界场景。
- [x] 2.2 在 `backend/tests/test_admin_dashboard.py` 编写并运行断言用例，覆盖 401/403 越权拦截、默认 `week` 趋势、`/trend` 4 周期切换与单孩过滤、`user_id` 越权/不存在 404、`force_refresh=true` 缓存穿透、管理员测试数据隔离、活跃可兑能量口径、3 类多媒体计数及全响应严格零隐私字段泄露；验证：运行 `.\venv\Scripts\python.exe -m pytest backend/tests/test_admin_dashboard.py -v` 全部通过。

## 3. 前端 API 类型、通用格式化工具与样式修复

- [x] 3.1 更新 `frontend/src/api/dashboard.ts` 的 TypeScript 类型定义（`DashboardSummary`、`DashboardTrendTotals`、`DashboardTrendPoint`、`DashboardPeriodTrend`、`AdminDashboardOverview`），改造 `fetchAdminDashboardOverview(forceRefresh = false)` 支持传递 `force_refresh`，并新增 `fetchAdminDashboardTrend(period, userId)`；验证：前端类型检查 `npx vue-tsc --noEmit` 通过。
- [x] 3.2 在 `frontend/src/utils/format.ts` 新增自适应文件体积格式化工具 `formatFileSize(bytes?: number | null): string`（支持 `B / KB / MB / GB` 与 `0 B` 展示，保留 `formatFileSizeMB` 向后兼容）；验证：类型检查通过且在组件调用中正确输出各数量级单位。
- [x] 3.3 修复 `frontend/src/styles/themes.css` 中 `:root.theme-macaron-blue` 的 `--text-muted` 过饱和问题（改为高可读柔和冷蓝灰并核查各亮色主题层次），并在 `frontend/src/views/energy/components/ReceiptDrawer.vue` 将 `.receipt-drawer` 与 `.receipt-card` 改用不透明实体背景令牌防止亮色主题透底；验证：切至马卡龙蓝及其他亮/暗主题预览抽屉与看板无透字与反客为主现象。

## 4. 前端首页看板重构

- [x] 4.1 重构 `frontend/src/views/dashboard/components/DashboardKpiGrid.vue` 为 3 张核心卡片：卡 1「手账商城资产」左右双区平等加大加粗数值与独立跳转（`/admin/stickers`、`/admin/canvases`）；卡 2「用户与蛋能量池」左区跳转 `/admin/users`（含待重置手势锁跳转定位）、右区展示活跃可兑蛋能量总和与人均结余跳转 `/admin/energy/ledger`；卡 3「日记与多媒体足迹」纯展示累计/今日/本周日记数及图片/语音/视频数量，禁止点击跳转与 hover 可点态；验证：卡片均等对齐且跳转与非跳转行为符合规格。
- [x] 4.2 重构 `frontend/src/views/dashboard/components/DashboardTrendChart.vue`：顶部增加「全部孩子 / 单个孩子」下拉与 `本周 / 本月 / 上月 / 本年` 切换，展示周期范围与 4 项脱敏指标摘要（日记篇数及环比、发放能量及环比、消耗能量、签到人次）；使用 `ResizeObserver` 动态测量容器宽高以 1:1 真实像素重绘 SVG（移除 `preserveAspectRatio="none"`），绘制左右 Y 轴刻度、修复 0 值柱溢出基线、X 轴自动抽稀防碰撞与双维 Tooltip；验证：切换周期/孩子及缩放窗口时图表不拉伸不变形且交互流畅。
- [x] 4.3 重构 `frontend/src/views/dashboard/components/DashboardOpsPanel.vue`：保留「⚡ 高频快捷通道（6 宫格）」，将「🏷️ 商城限时特惠」（配独立 `管理活动 → /admin/promotions` 与最快到期倒计时）与「🥚 每日签到策略」（配独立 `调参 → /admin/checkin`）拆分为两张独立卡片；健康舱完善云端 STT 离线告警态、`stt_message` 提示与 `formatFileSize` 自适应体积展示；验证：各策略卡片跳转独立准确且健康舱状态显示清晰。
- [x] 4.4 更新 `frontend/src/views/dashboard/components/DashboardChildrenCard.vue` 与目标联动页：点击孩子行跳转 `/admin/energy/ledger?user_id=<id>`，待重置手势锁徽标 `@click.stop` 跳转 `/admin/users?highlight_user_id=<id>`；在 `frontend/src/views/energy/EnergyLedgerView.vue` 读取 `route.query.user_id` 自动预筛选并在 `frontend/src/views/users/UserListView.vue` 读取 `route.query.highlight_user_id` 高亮定位对应行；验证：从看板点击不同孩子或待重置徽标可准确跳转并联动目标页面。
- [x] 4.5 完善 `frontend/src/views/dashboard/DashboardView.vue`：集成新 KPI、`period_trend` 默认状态与增量 `/trend` 请求状态；手动刷新传入 `forceRefresh = true`；补齐首次加载失败 `v-else` 错误重试兜底界面、响应式脉动骨架屏与主题快切菜单 `Escape` 关闭键监听；验证：模拟接口异常时展示重试界面，点击重试可恢复，按 `Escape` 关闭主题菜单。

## 5. 孤儿死代码清理与可复用手册同步

- [x] 5.1 删除零引用孤儿文件 `frontend/src/components/layout/HeaderBar.vue`、`frontend/src/views/diaries/DiaryListView.vue`、`frontend/src/views/persons/PersonListView.vue`，同步从 `frontend/src/router/index.ts` 移除 `/admin/diaries` 与 `/admin/persons` 孤儿路由；验证：全仓检索确认无任何对已删组件及路由路径的残留引用。
- [x] 5.2 在 `docs/reusable_modules_guide.md` 中同步更新 `utils/format.ts` 的导出列表（补录自适应文件体积格式化工具 `formatFileSize`）；验证：文档路径、符号名与代码 100% 一致。

## 6. 全量构建与规范门禁验证

- [x] 6.1 运行后端全量相关测试（`.\venv\Scripts\python.exe -m pytest backend/tests/test_admin_dashboard.py -v` 及受影响测试集）；验证：全部用例通过且无跳过或放宽断言。
- [x] 6.2 在 `frontend/` 执行 `npm run build` 并将构建产物同步至 `backend/app/static/dist/`（按工程现有构建脚本/Vite 配置确认），执行全仓三端 500 行上限静态扫描；验证：TypeScript/Vite 构建零错误零警告，且所有在用手写源码文件均不超过 500 行。
