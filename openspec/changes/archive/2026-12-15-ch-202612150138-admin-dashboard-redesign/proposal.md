# Proposal

## Why

当前管理端首页看板（`/admin/dashboard`）在功能划分、接口数据口径与视觉细节上存在多处粗糙与缺陷：

1. **卡片逻辑重叠与混排**：Hero 副标题、顶部 KPI 与「小朋友守护概览」反复展示账号数、待重置锁、签到与能量数据；右栏「高频快捷通道」中的「冗余清理」与「家庭服务器健康舱」重复；「活动与签到策略」硬将促销活动与签到参数拼入同一张卡片。
2. **卡片跳转链接错位**：日记 KPI 卡跳转至 `/admin/energy/ledger` 图文不符；贴纸与画布合卡只能跳转 `/admin/stickers`，画布无独立跳转入口；混拼的活动签到卡缺乏进入 `/admin/promotions` 的主入口；小朋友行及待重置锁缺少携带用户上下文的直达联动。
3. **视觉层级与主题对比度失衡**：商城资产卡中贴纸数字（如 `506`）放大加粗而画布套数（如 `188`）被塞入 `.kpi-sub-num` 导致字号与颜色同时降格；`macaron-blue` 主题将 `--text-muted` 设为高饱和深蓝 `#1d4ed8`，反客为主；`ReceiptDrawer` 复用半透明 `--card-bg` 导致亮色主题下内容透底。
4. **后端存在严重数据 Bug 与口径缺失**：`DailySummary` 表在全仓生产代码中从未被写入，导致趋势图「发放蛋能量」折线在真实部署后恒为 `0`；`total_diaries` 与 `today_checkins` 未过滤 `User.is_admin == False`；资产统计未联表排除已软删除父系列下的残留子项，且缺少已上架画布套数与 3 类多媒体附件统计；促销规则格式化存在 N+1 查询且遗漏 `SHOP_ITEM` 单品分支。
5. **成长与能量趋势未对齐 Android 端自然周期**：当前仅支持近 7/14 天滚动窗口，未对齐 Android 端「本周 / 本月 / 上月 / 本年」自然周期及上期环比口径；且前端 SVG 采用 `preserveAspectRatio="none"` 造成圆点与坐标轴文字拉伸变形、0 值柱向下刺穿基线、缺少双 Y 轴刻度与末尾 X 轴标签防重叠处理。
6. **交互兜底不足与孤儿死代码残留**：看板缺少首次加载失败重试兜底界面、静态骨架屏无响应式断点、手动刷新未穿透服务端缓存、主题快切缺少 `Escape` 关闭、健康舱缺少云端 STT 离线告警态；仓库中仍残存零引用的 `HeaderBar.vue` 以及孤儿路由 `/admin/diaries`（`DiaryListView.vue` 甚至包含泄露日记正文的弹窗）和 `/admin/persons`。

## What Changes

- **顶部核心 KPI 重构为 3 张职责清晰的卡片**：
  - **卡 1「手账商城资产」**：保留贴纸与画布同卡并采用左右双区平等加粗主数值与独立点击跳转——左侧展示贴纸总数/已上架款数/系列数，点击直达 `/admin/stickers`；右侧展示画布套总数/已上架套数/系列数/实例数，点击直达 `/admin/canvases`。
  - **卡 2「用户与蛋能量池」**：采用左右双区独立点击跳转——左侧展示活跃/总孩子账号数与待重置手势锁告警徽标，点击直达 `/admin/users`；右侧展示**仅活跃孩子账号（`is_active == True`）持有**的可兑换蛋能量总和与人均能量，辅助管理员判断是否需要发起促销消耗囤积能量，点击直达 `/admin/energy/ledger`。
  - **卡 3「日记与多媒体足迹」**：**纯统计展示、禁止超链接跳转与可点击交互态**，展示孩子累计日记篇数（含今日与本周新增）及 3 种多媒体附件数量（图片、语音、视频），严禁触及任何日记正文、标题或内容详情。
  - 删除原顶部「手账商城限时特惠」KPI 卡片。
- **「成长与能量统计」对齐 Android 端自然周期与孩子维度筛选**：
  - 周期切换改造为 **`本周`（周一~周日，按日）/ `本月`（1 日~月末，按日）/ `上月`（上月整月，按日）/ `本年`（1~12 月，按月）**，并新增 **「全部孩子 / 单个孩子」** 下拉筛选。
  - 仅展示脱敏数量统计：**日记篇数（含较上期环比增减）、发放蛋能量（含较上期环比增减）、消耗蛋能量、签到人次**；严格禁止返回或展示任何日记正文、悄悄话、标题或情绪内容统计。
  - 重构趋势 SVG 渲染为 `ResizeObserver` 1:1 真实像素坐标系（移除 `preserveAspectRatio="none"`），补齐双 Y 轴刻度、修复 0 值柱基线溢出及 X 轴标签自动抽稀防重叠。
- **后端看板接口修复、拆分与缓存穿透**：
  - 废弃对空表 `DailySummary` 的读取依赖，改为直查权威事实表 `Log`、`EggEnergyTransaction`、`CheckInRecord`；全量孩子统计统一过滤 `User.is_admin == False`。
  - 新增轻量端点 `GET /api/admin/dashboard/trend` 支持周期与 `user_id` 动态切换，避免重复扫盘与 STT 探测；`GET /api/admin/dashboard/overview` 增加 `force_refresh` 参数穿透缓存。
  - 拆分新增 `admin_dashboard_trend.py`，确保前后端所有文件物理行数严格不超过 500 行。
- **右侧栏瘦身与精准直达联动**：
  - 保留「⚡ 高频快捷通道（6 宫格）」。
  - 将原「活动与签到策略」拆分为两张独立卡片：「🏷️ 商城限时特惠」（独立 `管理活动 →` 跳转 `/admin/promotions`、补齐 `SHOP_ITEM` 文案与消除 N+1、展示最快到期倒计时）与「🥚 每日签到策略」（独立 `调参 →` 跳转 `/admin/checkin`）。
  - 优化「家庭服务器健康舱」STT 启用但离线时的告警态与 `stt_message` 提示，升级通用字节自适应格式化工具 `formatFileSize`（B / KB / MB / GB）。
  - 小朋友守护概览支持点击孩子行直达 `/admin/energy/ledger?user_id=<id>`；待重置手势锁徽标支持携带高亮定位参数跳转 `/admin/users?highlight_user_id=<id>`。
- **交互兜底、主题修复与孤儿死代码清理**：
  - 补齐首页加载失败错误重试界面、响应式脉动骨架屏与主题快切 `Escape` 关闭；修复 `macaron-blue` `--text-muted` 过饱和与 `ReceiptDrawer.vue` 亮色透底。
  - 删除零引用孤儿组件 `HeaderBar.vue`，移除孤儿路由 `/admin/diaries`、`/admin/persons` 并删除对应死页面 `DiaryListView.vue`、`PersonListView.vue`。

## Capabilities

### New Capabilities
- （无）

### Modified Capabilities
- `admin-dashboard`: 重构管理端首页看板的顶部 3 卡布局与精准跳转边界、自然周期多维度脱敏成长趋势统计（直查事实流水并过滤管理员）、右栏活动/签到拆卡与健康舱告警、主题与抽屉视觉修复及孤儿死代码清理。

## Impact

- **后端受影响代码与接口**：
  - `backend/app/routers/admin_dashboard.py`（新增 `/trend` 接口及 `overview` 的 `force_refresh` 查询参数）
  - `backend/app/services/admin_dashboard_service.py`（重构统计口径、过滤管理员/父级软删除、消除促销 N+1、新增画布上架数/活跃可兑能量/3 类附件数）
  - 新增 `backend/app/services/admin_dashboard_trend.py`（自然周期边界算法与权威表聚合服务）
  - `backend/app/schemas/core.py` 与 `backend/app/schemas/__init__.py`（扩展 `DashboardSummaryDto`、新增周期趋势 Schema）
  - `backend/tests/test_admin_dashboard.py`（全面覆盖新 KPI 口径、自然周期切换、单孩过滤、缓存穿透与隐私边界）
- **前端受影响代码**：
  - `frontend/src/api/dashboard.ts`、`frontend/src/utils/format.ts`、`frontend/src/styles/themes.css`、`frontend/src/router/index.ts`
  - `frontend/src/views/dashboard/DashboardView.vue` 及 `frontend/src/views/dashboard/components/` 下全部看板组件
  - `frontend/src/views/energy/EnergyLedgerView.vue`、`frontend/src/views/energy/components/ReceiptDrawer.vue`、`frontend/src/views/users/UserListView.vue`
  - 删除孤儿文件：`frontend/src/components/layout/HeaderBar.vue`、`frontend/src/views/diaries/DiaryListView.vue`、`frontend/src/views/persons/PersonListView.vue`
- **文档与规范同步**：
  - `docs/reusable_modules_guide.md`（登记 `utils/format.ts` 新增公共函数 `formatFileSize`）
- **端侧影响**：Android 客户端与孩子端 Web 均无需代码修改。

