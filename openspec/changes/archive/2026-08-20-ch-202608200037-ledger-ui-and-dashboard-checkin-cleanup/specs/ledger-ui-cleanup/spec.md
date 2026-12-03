# Spec: 蛋能量流水明细与看板签到精简规范

## 1. 蛋能量流水明细页面规范 (Energy Ledger Screen)

### 1.1 顶部时间筛选卡片
* **R-LEDGER-01**：卡片宽度必须为自适应布局（`widthIn(min = 76.dp)`），不得使用固定硬编码宽度。
* **R-LEDGER-02**：卡片内所有文本（包含时间标签、收入金额、支出金额）必须配置 `softWrap = false`，严禁发生单字符垂直折行。

### 1.2 流水明细列表项卡片
* **R-LEDGER-03**：流水列表项卡片中不得渲染 `request_uuid` 字符串，卡片高度应严格限制在 80dp 以内。
* **R-LEDGER-04**：流水明细的完整 `request_uuid` 必须且仅在点击后打开的电子回单弹窗（`EnergyReceiptDialog`）中展示。
* **R-LEDGER-05**：主标题、副标题文本必须配置 `maxLines = 1` 与 `TextOverflow.Ellipsis` 截断保护。

### 1.3 底部翻页控制条
* **R-LEDGER-06**：“◀ 上一页”与“下一页 ▶”按钮文本必须配置 `softWrap = false`，在 360dp 及以上分辨率下必须完整保持水平单行显示。

---

## 2. 首页看板顶部栏规范 (Dashboard TopBar)

### 2.1 顶部栏精简
* **R-TOPBAR-01**：`MainTopBar` 顶部导航栏中不得包含独立签到按钮，右上角仅保留蛋能量余额胶囊与网络指示器。
* **R-TOPBAR-02**：侧滑抽屉（`MainDrawerContent`）中必须保留用户的签到打卡按钮与签到状态反馈。
