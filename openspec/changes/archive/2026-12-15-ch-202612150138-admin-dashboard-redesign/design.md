# Design

## Context

当前管理端首页看板（`/admin/dashboard`）由 `frontend/src/views/dashboard/` 与 `backend/app/services/admin_dashboard_service.py` 协同驱动，但存在以下技术约束与现实问题（详细动机见 `proposal.md`）：
- 全仓三端所有在用手写源码文件物理行数必须严格控制在 **500 行以内**，且禁止新增重复轮子。
- 管理员首页看板严格遵守隐私边界：**禁止返回或展示任何日记正文（`content`）、悄悄话（`own_thoughts`）、日记标题、解锁序列明文及情绪内容统计**，仅提供脱敏数量指标。
- `DailySummary` 表在全仓生产代码中无任何写入路径；管理端趋势、全员汇总与 3 类多媒体统计必须直查权威业务事实表（`Log`、`Attachment`、`EggEnergyTransaction`、`CheckInRecord`）。

## Goals / Non-Goals

**Goals:**
- 将顶部 KPI 重构为 3 张职责明确、零逻辑重叠的卡片（手账商城资产双区等权跳转、用户与活跃可兑蛋能量双区跳转、日记与 3 类多媒体纯统计无跳转）。
- 后端拆分自然周期聚合服务 `admin_dashboard_trend.py`，新增 `GET /api/admin/dashboard/trend` 接口，彻底解决趋势折线恒为 `0`、管理员混入、软删除残留、促销 N+1 查询与 `SHOP_ITEM` 漏分支问题。
- 前端重构 `DashboardTrendChart.vue`，对齐 Android 端「本周 / 本月 / 上月 / 本年」自然周期及上期环比，支持「全部孩子 / 单个孩子」筛选，采用 `ResizeObserver` 1:1 真实像素重绘双轴 SVG 图表。
- 右栏保留「高频快捷通道（6 宫格）」，将「商城限时特惠」与「每日签到策略」拆分为独立卡片并完善健康舱告警、错误重试兜底与主题对比度修复。
- 清理零引用孤儿组件与涉及日记正文的孤儿路由。

**Non-Goals:**
- 不删除数据库物理表 `daily_summary` 及其 ORM 模型 `models.DailySummary`（保持历史表结构向后兼容，仅停止在看板中依赖读取该表）。
- 不修改 Android 客户端或孩子端 Web 页面代码。
- 不在管理端开放任何日记正文查看或情绪倾向分析功能。

## Decisions

### 1. 看板 API 契约扩展与增量趋势端点
- **决策**：保留 `GET /api/admin/dashboard/overview` 作为首屏单次聚合入口，增加可选查询参数 `force_refresh: bool = False`（当 `force_refresh=True` 时先调用 `invalidate_dashboard_storage_cache()` 与 `invalidate_server_stt_cache()` 再采集）；同时新增轻量接口 `GET /api/admin/dashboard/trend?period=week|month|last_month|year&user_id=<int|None>`。
- **理由**：切换周期或孩子账号时仅重查日记/流水/签到事实表，无需重复触发全目录磁盘体积扫描与 STT 容器健康探测，降低延迟与服务端负载。
- **备选方案及舍弃原因**：将 4 个周期 × 所有孩子的趋势在 `/overview` 一次性全量预计算下发——响应体积膨胀且在多孩账号下造成无效全期 SQL 扫描。
- **核心 DTO 结构（`schemas/core.py` 扩展并通过 `schemas/__init__.py` 导出）**：
  - `DashboardSummaryDto` 保留既有字段并在其上扩展：
    - `sticker_active_series_count: int = 0`
    - `canvas_active_series_count: int = 0`
    - `canvas_active_count: int = 0`
    - `redeemable_egg_energy: int = 0`
    - `image_attachment_count: int = 0`
    - `audio_attachment_count: int = 0`
    - `video_attachment_count: int = 0`
  - 新增 `DashboardTrendTotalsDto`（`diary_count`、`prev_diary_count`、`diary_diff`、`energy_gained`、`prev_energy_gained`、`energy_gained_diff`、`energy_spent`、`checkin_count`）、`DashboardTrendPointDto`（`key`、`label`、`diary_count`、`energy_gained`、`energy_spent`、`checkin_count`）与 `DashboardPeriodTrendDto`（`period`、`user_id`、`date_range_str`、`granularity`、`totals`、`points`）。
  - `AdminDashboardOverviewResponse` 将原 `activity_trend` 字段替换为 `period_trend: DashboardPeriodTrendDto`（默认返回全员「本周」数据；前端及单测同步升级）。

### 2. 自然周期边界算法与权威事实表聚合口径
- **决策**：由 `backend/app/services/admin_dashboard_trend.py` 统一计算自然周期起止时间并直查 `Log`、`EggEnergyTransaction`、`CheckInRecord`（全部通过 `User.is_admin == False` 过滤排除管理员）：
  - `week`（本周）：`today - timedelta(days=today.weekday())` 至 `+6` 天（周一~周日，7 个按日桶）；对比窗口为上周一至上周日。
  - `month`（本月）：当月 1 日至当月月末（`28~31` 个按日桶）；对比窗口为上月 1 日至上月月末。
  - `last_month`（上月）：上月 1 日至上月月末（按日桶）；对比窗口为上上月 1 日至上上月月末。
  - `year`（本年）：当年 `1 月` 至 `12 月`（12 个按月桶，`key` 为 `YYYY-MM`）；对比窗口为上年 1 月 1 日至 12 月 31 日。
- **统计口径**：
  - **日记**：`Log.is_deleted == False` 且 `User.is_admin == False` 且 `incident_date` 落入 `[start_dt, end_exclusive_dt)`（避免仅用 `>=` 漏掉上限导致把未来测试日期计入本周）。
  - **蛋能量**：直接聚合 `EggEnergyTransaction`（关联 `User.is_admin == False`），`change_amount > 0` 累加为 `energy_gained`，`change_amount < 0` 取 `abs(change_amount)` 累加为 `energy_spent`。
  - **签到**：聚合 `CheckInRecord`（关联 `User.is_admin == False`），按 `check_in_date` 字符串范围统计人次。
  - 当传入 `user_id` 时校验对应用户存在且 `is_admin == False`（否则返回 `404`），并作用于上述三张表的查询过滤。

### 3. 全量概览口径修复与 3 类多媒体附件统计
- **决策**：
  - `summary.total_diaries`、`summary.today_diaries`、`summary.week_diaries`、`summary.today_checkins` 及 `children_overview` 中 `week_diary_count` 全部补齐 `User.is_admin == False` 与闭合时间区间限制。
  - `summary.redeemable_egg_energy` **仅汇总 `User.is_admin == False` 且 `User.is_active == True` 的活跃孩子账号余额**，供管理员判断活跃可消费能量池水位；保留 `total_egg_energy` 作为全量孩子总余额字段以维持语义清晰。
  - **商城资产父子联表过滤**：`sticker_total_count` 联表 `StickerSeries` 排除已软删除系列下的残留贴纸；`canvas_set_count` 联表 `CanvasSeries` 排除已软删除系列下的残留画布套；新增 `canvas_active_count` 要求 `CanvasSeries` 与 `CanvasSet` 同时满足 `is_deleted == False` 且 `is_active == True`；`canvas_instance_count` 三级联表排除父级已软删残留。
  - **3 类多媒体附件统计**：由于端侧同步时序下部分 `Attachment` 可能暂未回填 `log_id` 而仅持有 `log_uuid`，采用如下联表条件单次聚合：
    `Attachment` outerjoin `Log` on `or_(Attachment.log_id == Log.id, and_(Attachment.log_id.is_(None), Attachment.log_uuid == Log.uuid))` 并 join `User`，过滤 `User.is_admin == False` 与 `Log.is_deleted == False`，以 `func.count(func.distinct(Attachment.id))` 分别按 `image/%`、`audio/%`、`video/%` 汇总。

### 4. 促销摘要 N+1 消除、全范围支持与到期倒计时
- **决策**：在 `_build_promotions_and_checkin` 中批量预查所涉的 `StickerSeries`、`CanvasSeries`、`ShopItem` 及其关联 `StickerConfig`/`CanvasSet` 建立内存映射字典；在规则格式化时同时支持 `ALL`、`ITEM_TYPE`、`SERIES`、`SHOP_ITEM` 四种 `target_scope`，过滤已停用或已软删除系列/商品的失效规则；卡片展示按 `end_time` 计算可读的到期倒计时（或未开始活动的开启倒计时）。

### 5. 前端 3 卡架构、无变形双轴图表与跨页联动
- **顶部 3 卡布局（`DashboardKpiGrid.vue`）**：
  - 采用响应式 3 列网格（大屏 `repeat(3, minmax(0, 1fr))`，中屏自适应换行）。
  - **卡 1「🎨 手账商城资产」**：卡片内部拆分左右两个平等可点击区域，双方主数字均使用同等 `1.55rem / font-weight: 800` 大字加粗样式——左区点击跳转 `/admin/stickers`，右区点击跳转 `/admin/canvases`。
  - **卡 2「👦 用户与蛋能量池」**：左区（活跃/总孩子账号数 + 待重置锁告警徽标）点击跳转 `/admin/users`（若有待重置锁则携带首条待处理用户定位）；右区（活跃孩子可兑蛋能量总额 + 人均结余）点击跳转 `/admin/energy/ledger`。
  - **卡 3「📝 日记与多媒体足迹」**：展示累计日记数（含今日/本周新增）以及图片、语音、视频 3 类附件总数；**整张卡片不绑定 `@click` 导航、不设 `cursor: pointer` 与悬浮高亮位移**。
- **自然周期双轴图表（`DashboardTrendChart.vue`）**：
  - 顶部保留「本周 / 本月 / 上月 / 本年」Segmented Switch 与「全部孩子 / 单个孩子」`<select>` 筛选器；周期下方展示日期范围与 4 项汇总卡片（日记篇数及环比、发放能量及环比、消耗能量、签到人次）。
  - 通过 `ResizeObserver` 监听图表容器真实宽度与高度动态设置 SVG `viewBox`，**移除 `preserveAspectRatio="none"`**，保证圆形节点与文字绝对不变形；绘制左 Y 轴（日记篇数）与右 Y 轴（能量）刻度；当 `diary_count === 0` 时不绘制柱条（或高度严格为 `0`），杜绝刺穿底轴；根据桶数量自适应计算 X 轴刻度步长（如本月 30 天每隔 4~5 天展示且末项避免与前一项间距过近碰撞）。
- **右侧栏与跨页预筛选联动**：
  - `DashboardOpsPanel.vue` 保留「⚡ 高频快捷通道（6 宫格）」，将「🏷️ 商城限时特惠」（配 `管理活动 → /admin/promotions` 与到期倒计时）和「🥚 每日签到策略」（配 `调参 → /admin/checkin`）拆为两张独立卡片；健康舱中云端 STT 启用但离线时应用 `warn` 告警色并展示 `stt_message` 提示。
  - `DashboardChildrenCard.vue` 支持点击孩子行跳转 `/admin/energy/ledger?user_id=<id>`，点击待重置锁徽标 `@click.stop` 跳转 `/admin/users?highlight_user_id=<id>`；`EnergyLedgerView.vue` 与 `UserListView.vue` 解析对应 query 参数完成预筛选/高亮定位。

### 6. 主题配色、公共格式化与死代码清理
- **决策**：
  - `frontend/src/styles/themes.css`：将 `:root.theme-macaron-blue` 的 `--text-muted` 调整为柔和对比度协调的 `#3b5984`（原 `#1d4ed8` 过饱和刺眼），同步微调亮色主题从属文本视觉层级。
  - `frontend/src/views/energy/components/ReceiptDrawer.vue`：`.receipt-drawer` 与 `.receipt-card` 改用实体不透明底色 `var(--surface-elevated)` 并在亮/暗主题下保持实底防透字。
  - `frontend/src/utils/format.ts`：新增自适应字节格式化函数 `formatFileSize(bytes?: number | null): string`（支持 `B / KB / MB / GB`，`0` 显示 `'0 B'`），保留 `formatFileSizeMB` 向后兼容，并在 `docs/reusable_modules_guide.md` 中登记。
  - `DashboardView.vue` 补齐 `v-else` 错误重试面板、脉动响应式骨架屏以及主题下拉 `Escape` 关闭监听。
  - **死代码清理**：删除零引用 `frontend/src/components/layout/HeaderBar.vue`，从 `frontend/src/router/index.ts` 移除 `/admin/diaries` 与 `/admin/persons` 孤儿路由并删除 `DiaryListView.vue`、`PersonListView.vue`。

### 7. 模块拆分与 500 行上限控制
- 后端拆分 `admin_dashboard_trend.py`（约 180~250 行）与 `admin_dashboard_service.py`（约 260~320 行），路由器 `admin_dashboard.py`（< 60 行）。
- 前端每个 `.vue` 子组件按单一卡片职责拆分，单文件严格控制在 500 行以内。

## Risks / Trade-offs

- **[Risk] 替换 `AdminDashboardOverviewResponse.activity_trend` 字段为 `period_trend` 会使旧版 `test_admin_dashboard.py` 断言与旧结构耦合失效** → Mitigation：本次立项已同步纳入 `backend/tests/test_admin_dashboard.py` 重写任务，全面覆盖 `period_trend`、4 个周期、单孩过滤与旧 `DailySummary` 忽略验证；确认全仓无其他客户端调用 `/api/admin/dashboard/overview`。
- **[Risk] `EnergyLedgerView` 默认日期范围为本月第一天至月末，从首页跳转 `?user_id=<id>` 时若用户本月暂无流水可能显示空表** → Mitigation：`EnergyLedgerView` 在读取到 `user_id` 查询参数并处于近 1 个月无数据或按当前默认月加载时保持清晰的用户筛选提示，也可直接展示该孩子本月流水并在界面显眼展示当前持有蛋能量余额。
- **[Risk] `ResizeObserver` 在极小屏或测试环境 JSDOM 中可能未挂载初始宽度** → Mitigation：提供合理默认宽度回退值（如 `640`）并在 `onUnmounted` 清理观察器。

