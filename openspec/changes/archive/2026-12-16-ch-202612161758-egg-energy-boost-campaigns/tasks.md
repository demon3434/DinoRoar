## 1. 后端数据模型、Schema 扩展与启动幂等迁移

- [x] 1.1 新增 `backend/app/models_boost.py` 定义 `EnergyBoostCampaign`（`9001` 起步，含 `auto_expired` 字段）与 `EnergyBoostTargetUser`（复合主键 `campaign_id + user_id`），并在 `backend/app/models.py` 扩展 `EggEnergyTransaction` 的 `base_amount`、`boost_campaign_id`、`boost_multiplier` 可空列及导出模型（确保两文件均 `<= 500` 行；通过 Python 导入建表测试验证模型映射无误）
- [x] 1.2 新增 `backend/app/services/energy_boost/schema_sync.py` 实现 `ensure_energy_boost_schema`（自动建表、幂等 `ALTER TABLE` 补列与复合索引构建）与 `backend/app/services/campaign_lifecycle.py`（全站共享活动生命周期服务：时间归一化、单条批量 SQL 逾期自动停用、四态筛选条件、改时间段自动启停与逾期禁启校验），并在 `backend/app/services/system_init.py` 接入（验证启动对存量逾期商城优惠活动自动停用且重复执行幂等无异常）
- [x] 1.3 新增 `backend/app/schemas/energy_boost.py` 并在 `backend/app/schemas/__init__.py` 导出，同时更新 `backend/app/schemas/shop_energy.py` 的 `EnergyTransactionDto`（新增 `base_amount`、`boost_campaign_id`、`boost_multiplier`、`boost_campaign_name`、`bonus_amount`）与 `EnergySummaryDto`（补充 `last_week_income`）及 `core.py` 看板统计 DTO（通过 Schema 校验单测）

## 2. 后端倍率引擎、日记入账与历史隐患修复

- [x] 2.1 新增 `backend/app/services/energy_boost/calculator.py` 实现时间规范化（本地 Naive）、星期掩码校验、正则剥离 `[sticker:...]` 有效字数统计、`Decimal` + `ROUND_CEILING` 向上取整、多活动取最高倍率、基于流水表按日去重的限额计数及 48 小时离线宽限窗防穿越校验（通过纯函数边界单测覆盖）
- [x] 2.2 新增 `backend/app/services/energy_boost/crud.py` 与 `summary.py` 实现管理端活动 CRUD（分配 `9001` 起步 ID，接入 `campaign_lifecycle.py` 逾期自动停用、四态筛选与改时间段自动启停）、无 N+1 批量战报聚合（`triggered_diary_count` / `bonus_energy_granted`）及 C 端/管理看板 `active-summary`（含今日已用/剩余与收益预览），并新增 `backend/app/routers/energy_boosts.py` 挂载至 `main.py`（所有管理路由强制 `Depends(get_current_admin)`）
- [x] 2.3 改造 `backend/app/services/shop/promotions.py` 与 `backend/app/routers/shop.py` 接入 `campaign_lifecycle.py`，实现商城优惠活动逾期自动落库停用、四态筛选口径修正（`ended` vs `disabled`）、编辑修改时间段自动联动启停以及逾期禁止直接点亮启用开关（返回 `HTTP 400` 引导编辑顺延时间）
- [x] 2.4 改造 `backend/app/services/energy_service.py`（`apply_transaction` 支持写入 `base_amount`/`boost_campaign_id`/`boost_multiplier` 及在 `summary` 补充 `last_week_income`）与 `energy_display.py`（流水物化组装透出倍率快照与活动名）
- [x] 2.5 改造 `backend/app/services/log_service.py`（按 `incident_date` 正序处理新日记避免限额顺序错位、接入加倍引擎结算并锁痕）与 `backend/app/routers/attachments.py`（两阶段配图补发按 `DIARY_ALL` 继承锁定倍率与 `DIARY_MEDIA_ONLY` 整篇差额补足 `ceil(30*M)-10`，封堵老日记补图套利）
- [x] 2.6 修复 `backend/app/services/energy_repair.py` 硬编码 `change_amount == 30` 缺陷为按 `COALESCE(base_amount, change_amount) >= 30` 判断，以及 `backend/app/services/log_helpers.py` 孩子端 Web 看板增量改由真实 `EggEnergyTransaction` `EARN` 流水聚合（验证服务重启不误补发且看板增量与账本一致）
- [x] 2.7 更新 `backend/app/services/admin_dashboard_service.py` 与 `admin_dashboard_ops.py`（查询前触发逾期自动停用同步）聚合 `active_boosts_count`、`upcoming_boosts_count` 与 `boost_items` 摘要（验证 `/api/admin/dashboard/overview` 不含隐私正文并包含加倍活动摘要）
- [x] 2.8 新增 `backend/tests/test_energy_boost_campaigns.py` 并在后端虚拟环境运行全量 `pytest`，覆盖倍率 `Decimal` 向上取整、多活动取最大不连乘、48h 离线宽限窗与防穿越、两阶段跨午夜同步一致、老日记补图防套利、每日限额去重防删重刷、纯贴纸凑字数拦截、重启不误补发，以及商城优惠与蛋能量活动双体系的逾期自动停用、四态筛选、改时间段自动启停、逾期禁启和自然过期保留宽限窗 vs 人工停用拦截宽限窗

## 3. Vue 3 管理端运营台、看板与账本展示

- [x] 3.1 新增 `frontend/src/types/energyBoost.ts` 与 `frontend/src/api/energyBoosts.ts`（复用 `apiClient` 单次报错出口），并更新 `frontend/src/constants/navMenu.ts` 与 `router/index.ts` 在「🎉 活动运营」分组下注册 `⚡ 蛋能量加倍活动`（`/admin/energy-boosts`）
- [x] 3.2 新增 `frontend/src/views/energyBoosts/` 目录及组件（`EnergyBoostListView.vue`、`EnergyBoostTable.vue`、`EnergyBoostFormModal.vue`、`EnergyBoostUserPicker.vue`），复用 `BaseModal.vue`、`PaginationBar.vue`、`usePagination`、`showConfirm`、`showToast`，内置快捷倍率胶囊、实时收益试算条、星期掩码快捷选择、防刷护栏及战报展示（验证每文件 `<= 500` 行且零原生弹窗 API）
- [x] 3.3 拆出独立组件 `frontend/src/views/dashboard/components/DashboardBoostCard.vue` 并集成至 `DashboardOpsPanel.vue`（更新 `api/dashboard.ts` 类型），展示当前进行中/即将开始的加倍活动、倍率、倒计时并支持跳转配置（保证 `DashboardOpsPanel.vue <= 500` 行）
- [x] 3.4 改造 `frontend/src/views/promotions/PromotionListView.vue`、`components/PromotionTable.vue` 与 `components/PromotionFormModal.vue` 对齐四态开关一致性（`⚪ 已结束` 优先于 `🔴 已停用`、已结束活动开关呈灰色停用态、点击逾期开关弹窗提示引导先编辑延长时间、编辑修改时间段保存后 Toast 反馈自动启停结果），并在 `EnergyBoostListView` / `EnergyBoostTable` 同步落实一致交互
- [x] 3.5 更新 `frontend/src/api/energy.ts`、`views/energy/components/EnergyLedgerTable.vue` 与 `ReceiptDrawer.vue` 展示流水行的 `🔥 N×` 倍率标签及电子回执的基础奖励、倍率、加赠能量与活动名称，并在 `frontend/` 执行 `npm.cmd run build` 验证零 TypeScript 错误通过

## 4. 孩子端 Web 门户体验升级

- [x] 4.1 修改 `backend/app/templates/dashboard.html` 与 `backend/app/static/js/overview.js` 新增独立的金橙色「⚡ 蛋能量翻倍中」顶部横幅（与商城特惠横幅共存），并扩展「❓ 蛋能量说明书」弹窗文案说明加倍活动玩法（手工验证双横幅并存不挤压）
- [x] 4.2 修改 `backend/app/static/js/overview_ledger.js` 与 `overview_receipt.js` 在流水明细列表展示 `🔥 N×` 角标，在拟物电子回单补齐原始基础能量、活动名称、锁定倍率与活动加赠明细

## 5. Android 孩子端激励闭环实现

- [x] 5.1 新增 `android/.../network/EnergyBoostDtos.kt` 并在 `DinoApiService.kt` 新增 `GET /api/energy-boosts/active-summary` 接口；更新 `EnergyDtos.kt` 对齐流水 `base_amount`、`boost_campaign_id`、`boost_multiplier`、`boost_campaign_name` 与 `last_week_income` 字段
- [x] 5.2 新增 `android/.../data/local/EnergyBoostCacheStore.kt`（严格写入 L3 `dinoroar_session_prefs` 隔离存储并确保 `SecurePrefs.clearSessionPrefs()` 与 `SessionResetCoordinator` 会话重置时同步清空），并在 `SyncManager.kt` 阶段 0 及登录后同步刷新活跃活动摘要缓存（保证 `SecurePrefs.kt <= 500` 行）
- [x] 5.3 新增只读弹窗 `android/.../ui/main/components/EnergyBoostDetailDialog.kt`（无输入框豁免语音灵动岛），改造 `StickerEnergyPouchPanel.kt` 与 `DashboardTab.kt` 展示金橙色 `⚡ N× 能量` 胶囊并支持点击直达新建日记页面
- [x] 5.4 新增 `android/.../ui/main/DashboardEnergyDeltaHelper.kt` 并改造 `MainScreenViewModel.kt` 优先使用服务端真实账本汇总展示今日/本周/上周/本月增量，离线平滑降级本地估算（保证 `MainScreenViewModel.kt <= 500` 行）
- [x] 5.5 新增写日记顶部激励条 `android/.../ui/diary/components/EnergyBoostBanner.kt` 并接入 `LogCreateScreen.kt` 与 `LogCreateContent.kt`（位于滚动区顶部不干扰既有同窗 `.imePadding()` 语音灵动岛），实现基于正则剥离 `[sticker:...]` 后的实时字数与配图达标反馈；改造 `DiarySaveUseCase.kt` 基于 L3 活动快照执行乐观奖励计算并触发同步后服务端权威余额对齐
- [x] 5.6 更新 `EnergyTransactionCard.kt`、`EnergyHistorySheet.kt` 与 `EnergyReceiptDialog.kt` 展示 `🔥 N×` 紧凑倍率胶囊及基础能量/活动名称/倍率/额外加赠拆解（验证在 Android 设备编译通过，且卡片不出现折行或高度跳动）

## 6. 全栈文档、代码健康门禁与验收验证

- [x] 6.1 撰写中文 Android 对接文档 `docs/android/蛋能量加倍活动接口与客户端对接文档.md`，并在 `docs/reusable_modules_guide.md` 同步登记新增可复用共享服务（`services/campaign_lifecycle.py`、`services/energy_boost/`）、前端组件及 Android 缓存/激励公共组件
- [x] 6.2 在仓库根目录执行三端单文件 500 行上限扫描命令，确认 `frontend/src/`、`backend/app/`、`android/app/src/main/java/` 下所有手写源码文件物理行数均 `<= 500` 行且无孤儿死代码
- [x] 6.3 依次执行全量回归验证：后端 `pytest` 全部通过、前端 `npm.cmd run build` 通过、Android `android/gradlew.bat assembleDebug` 编译构建 APK 成功
