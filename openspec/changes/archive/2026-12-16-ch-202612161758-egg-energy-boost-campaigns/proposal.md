## Why

目前 DinoRoar 的节日优惠活动仅覆盖“手账商城花钱打折”，且儿童写日记的蛋能量奖励固定为纯文字 `+10`、图文/音视频 `+30`，长期使用后对孩子持续写日记的激励弹性不足。家长/管理员需要一套能灵活创建限时**蛋能量加倍活动**（如 `1.5×`、`2×`、`3×` 甚至更高倍率，支持周末自动翻倍与反刷护栏）的运营能力，在不破坏商城经济平衡的前提下直接激发孩子多写日记、多用图文记录的积极性；同时解决当前部分链路硬编码 `10/30` 能量计算导致的流水与看板账目脱节隐患。

## What Changes

- **新增蛋能量加倍活动领域模型与服务端引擎（`energy_boost_campaigns`）**
  - 在数据库新增 `energy_boost_campaigns` 表（独立数字主键 **`9001`** 起步）与定向孩子关联表 `energy_boost_target_users`（复合主键 `campaign_id + user_id`）。
  - 在 `egg_energy_transactions` 表平滑新增 3 个可空留痕列：`base_amount`、`boost_campaign_id`（外键 `ON DELETE SET NULL`）、`boost_multiplier`（入账瞬间锁定倍率快照），避免将单篇日记拆分为多笔碎片流水。
  - **严格作用域（仅写日记）**：支持 `DIARY_ALL`（全部日记：纯文字 `10` 与配图加成 `20` 统一加倍）与 `DIARY_MEDIA_ONLY`（仅含图片/视频/音频附件的日记加倍）；**Non-goal：明确不包含每日敲蛋签到（`CheckInService`）**。
  - **精确数学规则与多活动冲突择优**：支持 `1.1× ~ 10.0×`（最多 1 位小数）；使用 `Decimal` 精确乘法 + `ROUND_CEILING` 向上取整（绝不因浮点误差多算或吞掉半个能量）；多活动时间重叠时**取最高倍率（Max Multiplier）**，绝不连乘叠加。
  - **真实提交时间判定 + 离线宽限窗防穿越**：结合 Android 上报的不可篡改 `incident_date` 与服务端时间交叉校验——活动进行中同步直接生效；若活动结束后 **48 小时内** 才联网同步，且日记 `incident_date` 落在该活动有效窗内（含星期掩码）且不晚于 `server_now + 10 分钟`（防修改系统时间穿越历史活动），仍予以补发加倍。
  - **两阶段同步倍率锁定与反刷护栏**：解决 `SyncManager` 先同步正文后上传附件跨越活动截止点的问题（`DIARY_ALL` 由配图加成继承正文流水锁定的活动倍率，`DIARY_MEDIA_ONLY` 按整篇图文基数 `30` 补齐 `ceil(30 × M) - 10`，同时封堵给历史老日记补图薅羊毛）；提供可选星期掩码（如仅周末 `6,7`）、每人每日加倍上限（基于不可篡改流水表按日记去重计数，超限后温和降级发放基础能量）、日记纯文本最低字数门槛（统计前自动剥离 `[sticker:...]` 标签）及定向孩子筛选。

- **顺手修复 3 项存量隐藏缺陷**
  - 修复 `backend/app/services/energy_repair.py` 中硬编码 `change_amount == 30` 的判断逻辑，改为按 `COALESCE(base_amount, change_amount) >= 30` 校验，彻底避免开启加倍活动后服务重启误补发 `+20` 能量。
  - 修复 `backend/app/services/log_helpers.py` 中孩子端 Web 看板“今日/本周/上周/本月蛋能量增量”硬算 `10/30` 的逻辑，改为直接聚合 `egg_energy_transactions` 真实 `EARN` 流水。
  - 升级 Android `MainScreenViewModel.kt` 首页能量增量计算，在线优先拉取服务端真实入账汇总（离线降级本地估算），确保账本与看板数值完全闭环一致。

- **Web 管理端（Vue 3）运营台、看板与账本升级**
  - 侧边栏「🎉 活动运营」分组下在「🏷️ 商城优惠活动管理」之后新增 **`⚡ 蛋能量加倍活动`（`/admin/energy-boosts`）**：包含状态/关键字筛选、快捷倍率和自定义倍率配置 + **实时收益试算条**（纯文字 `10 → X`、图文 `30 → Y`）、作用范围与星期掩码选择、防刷护栏配置、快捷启停 Switch、删除（软删）及**活动战报统计**（触发日记篇数 / 累计加赠能量）。
  - 首页看板 `DashboardOpsPanel.vue` 拆出独立卡片组件展示进行中与即将开始的蛋能量加倍活动及倒计时。
  - 蛋能量流水表与电子回单抽屉展示倍率徽章（如 `🔥 2×`）及原始能量、倍率、加赠金额明细。

- **孩子端 Web 门户激励体验升级**
  - 孩子端 Web 首页看板（`/dashboard`）新增独立金橙色 **「⚡ 蛋能量翻倍中」** 横幅（与商城特惠横幅共存不互相覆盖），展示当前倍率、收益换算与剩多久结束。
  - 蛋能量流水账本与拟物电子回单补齐原始基础能量、活动倍率、活动名称及活动加赠提示；蛋能量说明书弹窗补充说明“遇到翻倍活动时写日记可拿更多蛋能量”。

- **Android 孩子端激励闭环与语音灵动岛评估**
  - **首页看板**：`StickerEnergyPouchPanel` 新增金橙色流光胶囊 **`⚡ N× 能量`**（与紫粉商城 `🔥 特惠` 区分），点击弹出只读详情弹窗 `EnergyBoostDetailDialog`（展示活动倍率、适用范围、收益换算、今日剩余加倍次数、倒计时及底部「✍️ 立刻写日记赚翻倍」按钮）。
  - **写日记页面（`LogCreateScreen` / `LogCreateContent`）**：在日记编辑器顶部新增轻量动态激励条，实时显示当前倍率、今日剩余加倍次数及字数/配图达标进度，并在保存成功时给出加倍奖励反馈；`DiarySaveUseCase` 读取 L3 会话级活动缓存（遵循 ADR-0003 落入 `dinoroar_session_prefs`）做即时乐观结算，待同步后由服务端权威余额对齐。
  - **账本与电子回单**：`EnergyHistorySheet`、`EnergyTransactionCard` 与 `EnergyReceiptDialog` 展示 `🔥 N×` 活动徽章、基础能量与活动加赠拆解。
  - **Android 语音灵动岛规范评估**：本次 Android 端新增的 `EnergyBoostDetailDialog` 与顶部写日记激励条均为**纯只读信息展示与快捷跳转控件，不含任何新增文本输入框或搜索框**，故无需额外挂载语音灵动岛；既有的写日记页面 `LogCreateScreen` 已完整接入通用语音灵动岛，新增顶部激励条位于滚动内容区顶部，不影响底部输入框焦点的 `imePadding()` 与语音灵动岛避让。

- **商城优惠活动与蛋能量加倍活动统一生命周期管控（逾期自动停用 + 改时间段自动联动启停）**
  - 抽取全站共享活动生命周期服务 `backend/app/services/campaign_lifecycle.py`（同步登记 `docs/reusable_modules_guide.md`），同时服务于商城优惠活动（`promotions`）与蛋能量加倍活动（`energy_boost_campaigns`）。
  - **逾期自动落库停用**：在服务启动、管理端列表/看板查询、C 端活动查询与计价/发奖结算前，惰性批量将所有 `end_time < now` 且 `is_active = True` 的活动自动更新为 `is_active = False`（蛋能量加倍活动同步标记 `auto_expired = True`，以区分自然到期与管理员中途手动停用，从而**确保 48 小时离线宽限窗对自然到期活动依然生效、但对人工中途停用活动严格失效**）。
  - **四态口径修正**：后端筛选与前端徽标统一以 `end_time < now` 最高优先级归口「⚪ 已结束」（右侧开关同步呈灰色停用态），仅当 `end_time >= now && is_active == False` 才归口「🔴 已停用」（人工停用），杜绝“已结束活动开关仍亮绿启用”或“逾期自动停用后筛选已结束返回空”的语义错乱。
  - **改时间段自动联动启停**：创建或编辑保存时，若结束时间已逾期（`end_time <= now`）强制置为 `is_active = False`；编辑保存时若管理员**修改了开始或结束时间段**且新结束时间在未来（`end_time > now`），自动将 `is_active` 更新为 `True`（并重置 `auto_expired = False`），同时前端 Toast 明确反馈启停状态变化；若仅修改名称/文案/规则且未改动时间段，则保留人工停用状态不被误翻。
  - **逾期禁止直接点亮开关**：对已过结束时间的活动点击快捷启用开关时，后端返回 `HTTP 400` 友好提示（前端同步拦截提示），引导管理员先点击「编辑」顺延时间段以自动重新启用。

- **Non-Goals（明确不包含的范围）**
  - 每日敲蛋签到（`CheckInService`）不参与本次蛋能量加倍活动。
  - 不对历史已入账且未带加倍活动标记的存量日记追补翻倍奖励。
  - 孩子端 Web 仅展示横幅与流水账本/回单明细，暂不开放 Web 端写日记功能（孩子端 Web 本身无写日记入口）。

## Capabilities

### New Capabilities
- `energy-boost-campaigns`: 蛋能量加倍活动全栈领域能力（`energy_boost_campaigns` `9001` 起步与定向表、流水表倍率快照字段、`Decimal` 向上取整与取最高倍率引擎、真实 `incident_date` 48h 离线宽限窗防穿越判定、两阶段同步一致性、反刷护栏、Admin CRUD 与活动战报、C 端活跃活动摘要接口、历史自愈与看板真实流水聚合修复）。

### Modified Capabilities
- `shop-and-promotions`: 补充商城优惠活动逾期自动落库停用、四态筛选口径修正（已结束 vs 人工停用）、编辑修改时间段自动联动启停状态及逾期禁止直接点亮启用开关。
- `admin-vue3-refactor`: 管理后台「🎉 活动运营」分组新增 `⚡ 蛋能量加倍活动`（`/admin/energy-boosts`）配置与战报页，统一商城优惠活动与加倍活动四态列表开关与时间修改联动反馈，并升级管理端蛋能量流水表与回单抽屉展示倍率徽章与加赠明细。
- `admin-dashboard`: 管理后台首页看板运维侧栏新增「⚡ 蛋能量加倍活动」独立卡片（拆分出独立子组件确保单文件 `<= 500` 行），展示当前进行中与待开始活动及倒计时。
- `checkin-and-energy-ledger`: 扩展写日记蛋能量流水（`target_type_id=3`）支持活动倍率锁定、两阶段同步补齐与 `base_amount`/`boost_campaign_id`/`boost_multiplier`/`boost_campaign_name` DTO 透传，并修复 `energy_repair.py` 硬编码 `30` 能量判定隐患。
- `child-web-portal`: 孩子端 Web 首页看板新增金橙色「⚡ 蛋能量翻倍中」横幅、真实流水增量统计以及流水账本和电子回单的倍率明细展示。
- `home-dashboard`: Android 首页看板蛋能量面板新增金橙色 `⚡ N× 能量` 胶囊与详情弹窗（含直达写日记快捷按钮），并升级首页能量增量同步服务端真实入账汇总（离线降级本地估算）。
- `energy-ledger-ui`: Android 蛋能量快速抽屉、账本列表卡片与电子回单详情弹窗支持展示活动倍率徽章、基础能量与活动额外加赠拆解。
- `dino-android`: Android 写日记页新增顶部活动激励条与实时达标反馈，`DiarySaveUseCase` 支持按 L3 会话活动快照执行乐观奖励结算并在同步后以服务端权威余额对齐。

## Impact

- **后端 (`backend/app/`)**：新增独立模型模块 `models_boost.py`（于 `models.py` 汇总导出）、共享生命周期服务 `services/campaign_lifecycle.py`、服务模块 `services/energy_boost/` 包（`crud.py`、`calculator.py`、`summary.py`、`schema_sync.py`）、路由 `routers/energy_boosts.py` 与对应 Pydantic Schema；修改 `system_init.py`、`services/shop/promotions.py`、`routers/shop.py`、`log_service.py`、`routers/attachments.py`、`energy_repair.py`、`energy_display.py`、`log_helpers.py`、`admin_dashboard_service.py`、`admin_dashboard_ops.py`、`main.py`；新增后端单元与集成测试验证生命周期自动停用、改时间段自动启停、离线宽限窗、防穿越、两阶段同步、防刷上限、取最高倍率与重启不误补发。
- **管理端 (`frontend/src/`)**：新增 `types/energyBoost.ts`、`api/energyBoosts.ts`、`views/energyBoosts/` 列表与弹窗组件、`views/dashboard/components/DashboardBoostCard.vue`；修改 `constants/navMenu.ts`、`router/index.ts`、`api/dashboard.ts`、`api/energy.ts`、`views/promotions/PromotionListView.vue`、`views/promotions/components/PromotionTable.vue`、`views/promotions/components/PromotionFormModal.vue`、`views/dashboard/components/DashboardOpsPanel.vue`、`views/energy/components/EnergyLedgerTable.vue`、`views/energy/components/ReceiptDrawer.vue`。
- **孩子端 Web (`backend/app/templates/` & `static/js/`)**：修改 `dashboard.html`、`overview.js`、`overview_ledger.js`、`overview_receipt.js`。
- **Android (`android/app/src/main/java/`)**：新增 `EnergyBoostDtos`、L3 活动缓存助手、`EnergyBoostDetailDialog.kt` 与写日记激励横幅组件；修改 `DinoApiService.kt`、`SecurePrefs.kt`、`SessionResetCoordinator.kt`、`SyncManager.kt`、`DiaryLogSyncer.kt`、`MainScreenViewModel.kt`、`DashboardTab.kt`、`StickerEnergyPouchPanel.kt`、`LogCreateScreen.kt`、`LogCreateContent.kt`、`DiarySaveUseCase.kt`、`EnergyTransactionCard.kt`、`EnergyReceiptDialog.kt`、`EnergyHistorySheet.kt`。
- **文档与规范**：同步更新 `docs/reusable_modules_guide.md` 与新增 `docs/android/蛋能量加倍活动接口与客户端对接文档.md`。
