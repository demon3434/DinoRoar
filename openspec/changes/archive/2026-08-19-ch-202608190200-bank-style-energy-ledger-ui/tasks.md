# Tasks: 银行级双端蛋能量流水账本与图鉴凭证系统 (全面应用至 Android)

## 阶段一：服务端 DTO 增强与时间/图鉴解析 (Backend - Done)

- [x] 1.1 扩展 `schemas.py` 数据传输模型
  - 在 `EnergySummaryDto` 中增加 `last_month_income`, `last_month_expense`, `year_income`, `year_expense`
  - 在 `EnergyAssetDisplayDto` 中增加 `subtitle`, `type_icon`, `direction`
- [x] 1.2 升级 `EnergyEngineService.resolve_transaction_asset()` 实体物化逻辑
  - **日记流水**：提取并展示日记真实标题 `log.title`
  - **商城流水**：严格按照“先展示系列，再展示名称”拼接 `subtitle`
  - **签到流水**：主标题规范为 `每日敲蛋签到`
- [x] 1.3 接口支持 `time_range` 过滤参数（`today` / `week` / `month` / `last_month` / `year` / `all`）

---

## 阶段二：Web 端固定高度、5 维时间卡片与可调分页 (Web UI - Done)

- [x] 2.1 重构 Web 端用户流水弹出层 (`overview.js` & `dashboard.html`)
  - 弹窗外框采用固定高度（`height: 680px; max-height: 86vh;`），内部弹性滚动
  - 5 列独立立体带边框时间筛选卡片（今日/本周/本月/上月/本年）
  - 蓝框 36px 实体微缩图与红框紧凑无闪电符号结余
  - 支持下拉选择每页条数（10/20/50 条），首页/末页智能禁能置灰
- [x] 2.2 部署至 186 测试服务器并通过 100% 自动化测试

---

## 阶段三：Android 客户端全面对齐与重构 (Android Client Implementation - Done)

- [x] 3.1 扩展 Android 网络层与 DTO (`EnergyDtos.kt` & `DinoApiService.kt`)
  - `EnergySummaryDto` 接入 `week_income`, `week_expense`, `last_month_income`, `last_month_expense`, `year_income`, `year_expense`
  - `DinoApiService.getEnergyTransactions` 接入 `time_range: String? = null` 参数
- [x] 3.2 升级 ViewModel 状态管理 (`EnergyLedgerViewModel.kt`)
  - 增加 `LedgerTimeRange` 状态（`ALL`, `TODAY`, `WEEK`, `MONTH`, `LAST_MONTH`, `YEAR`）
  - 移除月度强制吸顶分组逻辑，改为流畅平铺列表
- [x] 3.3 升级顶部 5 维立体带边框时间卡片 (`EnergySummaryHeader.kt`)
  - 在资产卡片下方排布 5 维独立带边框时间卡片（今日/本周/本月/上月/本年）
  - 点击即时联动时间段过滤，选中态高亮琥珀金边框
- [x] 3.4 优化单条流水卡片排版 (`EnergyTransactionCard.kt` & `EnergyLedgerScreen.kt`)
  - 严格保持左侧类型 Logo、中间三层文字（日记真实标题/先系列后名称）、蓝框 36dp 实物微缩图、右侧紧凑结余（去除闪电/蛋等符号），平铺连续展示
- [x] 3.5 升级拟物电子回单弹窗 (`EnergyReceiptDialog.kt`)
  - 纸质凭证回单展示完整流水单号、系列/日记档案、变动前后余额、直达手账/商城操作按钮

---

## 阶段四：编译构建、测试与 186 部署验证 (Verification - Done)

- [x] 4.1 Android 客户端代码行数与架构规范检查（单文件 < 500 行，`components/` 目录组织）
- [x] 4.2 186 测试服务器后端接口与 Web 端验收通过
- [x] 4.3 整体端到端链路验证与变更就绪报告
