## Context

参见 [proposal.md](./proposal.md) 获取业务动机与需求范围。当前代码库已有以下直接相关基础设施与历史约束：
1. **写日记奖励链路（单阶段与两阶段分离同步）**：
   - 服务端 `backend/app/services/log_service.py` 在首次同步新日记时计算基础 `+10` 能量（若同批已存在附件则 `+30`），通过 `EnergyEngineService.apply_transaction(..., request_uuid=f"log_reward_{new_log.uuid}")` 入账。
   - 若 Android 端采用两阶段同步（`SyncManager` 阶段 2 先调用 `/api/logs/sync`，阶段 3 再调用 `/api/attachments/upload` 或 `/check-md5`），则附件接口 `backend/app/routers/attachments.py` 的 `_reward_media_bonus_if_first_attachment` 会补发差额并写 `request_uuid=f"log_media_reward_{log.uuid}"`。
   - Android `DiarySaveUseCase.kt` 在点击保存时将 `incidentDate` 锁定为 `DateUtils.nowIsoLocal()`（用户界面不可修改日期），`DiaryLogSyncer.kt` 随 `/api/logs/sync` 上报至服务端。
2. **时区基线（关键现状）**：
   - 经核查 `promotions.py`、`checkin_service.py`、`energy_service.py`、`energy_repair.py` 与 Android `DateUtils.nowIsoLocal()`，全站交易流水与活动时间窗判定均以服务器本地 Naive `datetime.datetime.now()`（北京时间）为基准；若混用 `datetime.utcnow()` 会引发 8 小时偏移。
3. **存量 3 处硬编码耦合隐患**：
   - `backend/app/services/energy_repair.py` L49-56 依赖 `change_amount == 30` 判断是否已发过图文满额奖励；
   - `backend/app/services/log_helpers.py` L85-108 按日记数硬算 `10/30` 生成孩子端 Web 看板增量；
   - `android/.../ui/main/MainScreenViewModel.kt` L164-203 同样按本地日记篇数硬算 `10/30` 生成首页能量增量。
4. **单文件 500 行红线迫近预警**：
   - 现有 `models.py`（442 行）、`system_init.py`（491 行）、`DashboardOpsPanel.vue`（485 行）、`SecurePrefs.kt`（457 行）、`MainScreenViewModel.kt`（457 行）已接近 500 行，本次必须按模块化拆分子文件，严禁在原巨石文件内直接堆砌超行。

---

## Goals / Non-Goals

**Goals:**
- 构建完整、防刷、离线友好且两阶段数学闭环的「蛋能量加倍活动」全栈体系。
- 确保多活动重叠、小数倍率向上取整、跨午夜两阶段同步、48h 离线宽限窗、历史自愈与看板增量统计 100% 自洽。
- 所有新增与改造源码文件物理行数严格 `<= 500` 行，最大化复用 `docs/reusable_modules_guide.md` 既有公共底座。

**Non-Goals:**
- 不改造每日敲蛋签到（`CheckInService`）倍率与结算规则。
- 不追补修改历史无活动标记的存量日记奖励流水。
- 不对 Android 新增任何文本输入或搜索弹窗（本变更内 Android 新增 UI 均为只读展示，故仅评估并确保不干扰写日记页既有语音灵动岛与 IME 避让）。

---

## Decisions

### Decision 1: 独立活动表（9001 起步）+ 流水表 3 个可空快照列（替代拆碎多笔流水）
- **决策**：
  - 新增 `energy_boost_campaigns`（自增 ID 从 **`9001`** 起步）与 `energy_boost_target_users`（复合主键 `campaign_id + user_id`），表定义置于独立模块 `backend/app/models_boost.py` 并通过 `backend/app/models.py` 汇总导出。
  - 在 `egg_energy_transactions` 新增 3 个可空列：
    - `base_amount` (`INTEGER`, nullable)：未加倍原始基数（例如 `10`、`20`、`30` 或差额基数）；
    - `boost_campaign_id` (`INTEGER`, nullable, `FOREIGN KEY REFERENCES energy_boost_campaigns(id) ON DELETE SET NULL`)；
    - `boost_multiplier` (`FLOAT`, nullable)：入账时刻锁定的倍率快照。
- **权衡理由**：
  - **对比方案（拆笔流水：1 条基础 `+10` + 1 条加赠 `+10`）**：写 1 篇带附件日记若再遇两阶段同步将刷出 4 条流水，严重污染儿童账本阅读体验，且无法与单条日记一一对应回单。
  - **采用单笔 + 快照列**：账本列表保持 1 条入账干净直观，同时通过 `boost_multiplier` 快照确保活动日后改倍率/停用/软删时历史回单仍 100% 还原当时真实加赠计算过程（`bonus_amount = change_amount - base_amount`）。
- **时间统一策略**：`start_time`、`end_time` 接收与持久化均标准化为服务器本地 Naive `datetime`（若前端或调用方传入带时区 ISO 字符串则转换至本地时区后剥离 `tzinfo`），与 `EnergyEngineService.apply_transaction` 及 `Promotion` 保持完全一致。

### Decision 2: `Decimal` 向上取整与多活动取最大值策略
- **决策**：
  - 使用 Python `decimal.Decimal` 执行高精度乘法与 `ROUND_CEILING`：
    ```python
    scaled = int((Decimal(str(base_amount)) * Decimal(str(multiplier))).to_integral_value(rounding=ROUND_CEILING))
    ```
  - 当多个启用中、在生效时间窗且通过用户定向/星期/护栏校验的活动同时命中时，按 `(multiplier DESC, id DESC)` 择优选取唯一最高倍率活动，绝不连乘叠加。
- **权衡理由**：规避 `10 * 1.1 == 11.000000000000002`、`math.ceil()` 误输出 `12` 的 IEEE 754 浮点坑；择优不叠加防止管理员误配导致 10 倍以上经济崩盘。

### Decision 3: 双时间交叉判定（实时 + 48 小时离线宽限窗 + 10 分钟防穿越）
- **决策**：设服务器当前事务时间为 $T_{\text{now}}$，日记上报 `incident_date`（规范化为本地 Naive 时间）为 $T_{\text{log}}$。先执行自然逾期惰性同步（`auto_expire_campaigns`，将 `end_time < T_now` 且 `is_active=True` 的活动置为 `is_active=False, auto_expired=True`）。在宽限窗口检索时，**显式限定候选活动为 `is_deleted == False AND (is_active == True OR auto_expired == True)`**（既包含生效中活动，也包含自然到期但非人工中途停用的活动）：
  1. **实时命中**：活动当前 `is_active == True`、$S \le T_{\text{now}} \le E$ 且 $T_{\text{now}}$ 星期满足 `weekdays_mask` → 基准日期 $D_{\text{quota}} = T_{\text{now}}.\text{date}()$；
  2. **离线宽限命中**：不满足实时命中，但 `(is_active == True OR auto_expired == True)` 且满足：
     - $S \le T_{\text{log}} \le E$ 且 $T_{\text{log}}$ 星期满足 `weekdays_mask`；
     - $T_{\text{now}} \le E + 48\text{h}$（48 小时离线宽限窗口）；
     - $T_{\text{log}} \le T_{\text{now}} + 10\text{min}$（防终端故意调快时间穿越未来活动）；
     → 判定命中，每日限额按基准日期 $D_{\text{quota}} = T_{\text{log}}.\text{date}()$ 统计（使用真实日记发生日计数，防止离线攒了 3 天在周一早上集中联网时全挤占周一或误占同一日额度）。
- **权衡理由**：既回应用户“贴近真实提交时间”的期待（覆盖周末出游无网、回家联网的真实儿童场景），又通过 `auto_expired` 区分自然过期与人工中途停用——自然过期不误杀周末离线日记，人工中途停用立即可切断宽限窗，同时彻底阻断修改手机系统日期刷历史活动。

### Decision 4: 两阶段同步数学恒等闭环与封堵老日记补图套利
设某篇图文日记总基数为 $30$（正文 $10$ + 媒体 $20$），若命中活动倍率 $M$，最终总应得为 $T(M) = \lceil 30 \times M \rceil$：
1. **单阶段同步（正文随带已有附件同时同步）**：
   - 对 `DIARY_ALL` 与 `DIARY_MEDIA_ONLY` 均直接在 `log_reward_{uuid}` 一次入账 `change_amount = T(M)`，`base_amount = 30`，锁定 `boost_campaign_id` 与 `boost_multiplier = M`。
2. **两阶段分离同步（阶段 2 先同步正文 → 阶段 3 再上传首个附件）**：
   - **情形 A（阶段 2 命中 `DIARY_ALL` 活动 $C_1$，倍率 $M_1$）**：
     - 阶段 2（`log_reward_{uuid}`）：入账 $A_1 = \lceil 10 \times M_1 \rceil$，`base_amount = 10`，锁定 `boost_campaign_id = C_1.id`、`boost_multiplier = M_1`。
     - 阶段 3（`log_media_reward_{uuid}`）：直接查询该日记对应的 `log_reward_{uuid}` 流水，发现已锁定 $C_1$，则**无条件继承 $C_1$（即使此刻已跨过截止时间或当日其他日记已满限额）**，补发 $A_2 = T(M_1) - A_1$，记录 `base_amount = 20`、`boost_campaign_id = C_1.id`、`boost_multiplier = M_1`。
     - 两阶段合计：$A_1 + A_2 = A_1 + (T(M_1) - A_1) = T(M_1)$，恒等闭环！
   - **情形 B（阶段 2 未命中任何活动或仅命中 `DIARY_MEDIA_ONLY` 活动）**：
     - 阶段 2（`log_reward_{uuid}`）：仅发基础 $A_1 = 10$，`boost_campaign_id = None`。
     - 阶段 3（`log_media_reward_{uuid}`）：
       - 先判断是否存在 `DIARY_MEDIA_ONLY` 活动命中（使用 Decision 3 判定该日记的 $T_{\text{log}}$ 与 $T_{\text{now}}$ 是否符合 `DIARY_MEDIA_ONLY` 且满足字数/每日上限，**且要求 `log.created_at` 或 `log.incident_date` 落在活动周期内，老日记不可借补图套利**）。
       - 若命中 `DIARY_MEDIA_ONLY` 活动 $C_2$（倍率 $M_2$）：补发 $A_2 = T(M_2) - 10$，记录 `base_amount = 20`（注：或记录 `base_amount` 为当前差额基准 `20`，而实际加赠表现为 `(T(M_2) - 10) - 20 = T(M_2) - 30`；即单笔流水明细展示：`基础配图 +20 ⚡ + 活动补齐图文整篇 M_2× 加赠 +(T(M_2)-30) ⚡ = +A_2 ⚡`！这样两阶段总和同样严格为 $10 + (T(M_2) - 10) = T(M_2)$！）。
       - 若阶段 2 时无活动且当前仅存在 `DIARY_ALL` 活动，但该日记属于非活动期已落库的老日记（`log_reward_{uuid}` 创建时未命中活动且 `log.incident_date` 不在活动期），则阶段 3 仅发常规 `+20`，彻底封死给历史老日记补图套利漏洞。

### Decision 5: 反刷护栏具体口径
- **`weekdays_mask`**：可空字符串，存储 `1..7`（对应 Python `weekday() + 1`，`1`=周一 .. `7`=周日），逗号分隔如 `"6,7"`；空或 `NULL` 表示全周 7 天均有效。
- **`daily_limit_per_user`**：`0` 表示不限；`> 0` 时，查询 `egg_energy_transactions` 中满足：
  `user_id == U`, `boost_campaign_id == campaign.id`, `created_at` 或日记归属日落在该活动判定自然日内，统计 `COUNT(DISTINCT target_id)`（限定 `target_type_id == 3`）。用 `DISTINCT target_id` 保证同一篇日记两阶段两条流水仅计 1 次，且用户删除日记后 `egg_energy_transactions` 记录仍在，无法“删了重写”刷新当日额度！
- **`min_content_length`**：`0` 表示不限；`> 0` 时，先对 `log.content` 执行 `re.sub(r"\[sticker:[^\]]*\]", "", content)`（Android 端使用相同正则 `Regex("\\[sticker:[^\\]]*\\]")`），再 `.strip()` 统计有效字符数（`len(...) >= min_content_length`）。

### Decision 6: 修复 3 项存量隐藏缺陷
1. **`backend/app/services/energy_repair.py`**：
   - 将 L49-56 判定是否已获图文满额奖励的查询从 `change_amount == 30` 修正为 `func.coalesce(EggEnergyTransaction.base_amount, EggEnergyTransaction.change_amount) >= 30`（或显式存在 `log_media_reward_{uuid}` 流水，或 `log_reward_{uuid}` 的 `base_amount >= 30`）。
2. **`backend/app/services/log_helpers.py`**：
   - 将 L85-108 按日记数硬算 `10/30` 的逻辑替换为直接聚合 `EggEnergyTransaction` 中 `user_id == current_user.id` 且 `change_amount > 0` 的流水按 `created_at` 划分今日/本周/上周/本月/本年增量，确保与账本 100% 一致（同时保留返回 DTO 字段结构不变，向后兼容）。
3. **Android `MainScreenViewModel.kt` 增量数据源升级**：
   - 在 `MainScreenViewModel` 中暴露从服务端 `GET /api/energy/transactions?page=1&page_size=1`（已有 `summary` 字段：`today_income`、`week_income`、`month_total_income`，若缺上周入账可在 `EnergySummaryDto` 扩展可选字段 `last_week_income: int = 0`！）拉取的权威 `serverEnergySummary` StateFlow，并在每次 `SyncManager` 同步成功或回到首页时自动刷新；在线获取到权威 `summary` 时优先使用服务端真实入账，离线或未就绪时优雅回退至本地估算。

### Decision 7: 既有底座复用与三端文件 ≤ 500 行拆分规划

| 端 | 文件路径（新建/修改） | 职责边界与复用策略 | 预期行数控制 |
| :--- | :--- | :--- | :--- |
| **后端** | `backend/app/models_boost.py`（**新增**） | `EnergyBoostCampaign`（`9001` 起步，含 `auto_expired` 布尔列）、`EnergyBoostTargetUser` 模型，并在 `models.py` 导入导出 + `EggEnergyTransaction` 增加 3 列 | ~75 行 |
| **后端** | `backend/app/services/campaign_lifecycle.py`（**新增**） | 共享活动生命周期引擎（逾期自动停用、四态筛选构造、改时间段自动启停计算、逾期禁启校验），同时服务商城优惠活动与蛋能量加倍活动 | ~95 行 |
| **后端** | `backend/app/models.py`（修改） | `EggEnergyTransaction` 新增 3 个可空列与反向关联，并 re-export 活动模型 | ~465 行（<500） |
| **后端** | `backend/app/schemas/energy_boost.py`（**新增**）+ `schemas/__init__.py` | 活动 CRUD、战报响应、C 端活跃摘要与收益预览 DTO（更新 `shop_energy.py` 的 `EnergySummaryDto` / `EnergyTransactionDto`） | ~120 行 |
| **后端** | `backend/app/services/energy_boost/`（**新增包**） | 拆分为 4 个高内聚子模块：<br>- `schema_sync.py`：DDL 迁移补列（含 `auto_expired` 与流水 3 列）、索引保障与 `9001` 起点分配（由 `system_init.py` 委托）<br>- `calculator.py`：`Decimal` 向上取整、48h 离线宽限窗（含 `auto_expired` 兼容）、星期掩码、贴纸剔除字数统计、防刷计数与两阶段闭环核心引擎<br>- `crud.py`：Admin 分页列表（接入生命周期同步）、批量战报聚合（无 N+1）、创建/编辑/启停/软删<br>- `summary.py`：C 端与管理看板 `active-summary` 组装（含今日已用/剩余与收益预览） | 每文件 ~100–220 行 |
| **后端** | `backend/app/routers/energy_boosts.py`（**新增**） | `/api/admin/energy-boosts*`（强制 `Depends(get_current_admin)`）与 `/api/energy-boosts/active-summary`（`Depends(get_current_user)`） | ~130 行 |
| **后端** | `backend/app/services/shop/promotions.py`、`routers/shop.py` | 接入 `campaign_lifecycle.py` 实现商城优惠活动逾期自动落库停用、四态筛选口径修正、编辑改时间段自动启停与逾期禁启 | < 360 行 / < 210 行 |
| **后端** | `backend/app/services/log_service.py`、`routers/attachments.py`、`energy_display.py`、`energy_repair.py`、`log_helpers.py`、`energy_service.py` | 接入 `energy_boost` 计算引擎、透出流水 `base_amount`/`boost_*`、修复重启误补发与真流水增量统计 | 均 ~200–410 行 |
| **后端** | `backend/app/services/admin_dashboard_service.py`、`admin_dashboard_ops.py` | 看板响应聚合 `active_boosts_count`/`upcoming_boosts_count` 与 `boost_items` 摘要 | 均 < 380 行 |
| **前端** | `frontend/src/types/energyBoost.ts`、`api/energyBoosts.ts`（**新增**） | 类型与 API 客户端封装，复用 `apiClient`（统一拦截提示，遵循不重复 Toast 规约） | ~80 / ~90 行 |
| **前端** | `frontend/src/views/energyBoosts/`（**新增目录**） | 拆分为：<br>- `EnergyBoostListView.vue`：页头、筛选条与交互编排（~240 行）<br>- `components/EnergyBoostTable.vue`：战报表格与复用 `PaginationBar.vue`（~260 行）<br>- `components/EnergyBoostFormModal.vue`：复用 `BaseModal.vue`，含快捷倍率胶囊、实时收益试算器、星期掩码与防刷护栏（~320 行）<br>- `components/EnergyBoostUserPicker.vue`：指定孩子勾选浮层（复用 `BaseModal.vue`）（~140 行） | 每文件 ≤ 330 行 |
| **前端** | `frontend/src/views/dashboard/components/DashboardBoostCard.vue`（**新增**）+ `DashboardOpsPanel.vue`（修改） | 将右栏蛋能量加倍活动概览拆成独立卡片组件，保证 `DashboardOpsPanel.vue` 不因追加卡片超 500 行（目前 485 行，改后 ~490 行内；如接近可将快捷通道或促销卡一并小幅精简至 ~360 行） | 新组件 ~140 行；`DashboardOpsPanel.vue` < 495 行 |
| **前端** | `frontend/src/views/energy/components/EnergyLedgerTable.vue`、`ReceiptDrawer.vue`、`views/promotions/`（`PromotionListView.vue`、`PromotionTable.vue`）、`constants/navMenu.ts`、`router/index.ts` | 在「🎉 活动运营」添加「⚡ 蛋能量加倍活动」；商城优惠活动同步支持四态开关与时间改期自动启停反馈；账本表格与回单抽屉增加 `🔥 N×` 徽章与加赠明细 | 均 < 410 行 |
| **孩子 Web** | `backend/app/templates/dashboard.html`、`static/js/overview.js`、`overview_ledger.js`、`overview_receipt.js` | 金橙色翻倍横幅、账本倍率徽章、回单拆解与说明书扩展 | 均 < 360 行 |
| **Android** | `network/EnergyBoostDtos.kt`、`data/local/EnergyBoostCacheStore.kt`（**新增**） | 独立 DTO 与 L3 `dinoroar_session_prefs` 快照读写助手，避免 `SecurePrefs.kt`（已 457 行）超 500 行；`SecurePrefs.clearSessionPrefs()` 一并清理该键 | ~80 / ~100 行；`SecurePrefs.kt` < 480 行 |
| **Android** | `ui/main/components/EnergyBoostDetailDialog.kt`（**新增**）+ `StickerEnergyPouchPanel.kt`、`DashboardTab.kt` | 金橙色 `⚡ N× 能量` 胶囊 + 只读详情弹窗（含「✍️ 立刻写日记赚翻倍」跳转），不破坏看板现有排版，无输入框豁免语音灵动岛 | ~220 行；原有文件 < 360 行 |
| **Android** | `ui/diary/components/EnergyBoostBanner.kt`（**新增**）+ `LogCreateScreen.kt`、`LogCreateContent.kt`、`DiarySaveUseCase.kt` | 新建模式顶部轻量激励条（剥离 `[sticker:...]` 实时计算字数与多媒体达标反馈），位于可滚动区顶部不改变既有同窗 `.imePadding()` 语音灵动岛；保存时依据本地 L3 活动快照乐观结算并提示 | ~140 行；原有文件 < 420 行 |
| **Android** | `ui/main/DashboardEnergyDeltaHelper.kt`（**新增**）+ `MainScreenViewModel.kt`、`SyncManager.kt` | 抽离首页真实入账同步/离线估算回退辅助逻辑，使 `MainScreenViewModel.kt` 控制在 480 行以内；`SyncManager` 在阶段 0 同步刷新活跃加倍活动缓存 | ~100 行；`MainScreenViewModel.kt` < 480 行 |
| **Android** | `ui/energy/components/EnergyTransactionCard.kt`、`EnergyReceiptDialog.kt`、`ui/main/components/EnergyHistorySheet.kt` | 展示 `🔥 N×` 紧凑胶囊与基础/倍率/加赠拆解 | 均 < 390 行 |

### Decision 8: Android 语音灵动岛与同窗 IME 避让专项审查
- `EnergyBoostDetailDialog`（首页弹窗）为纯展示型卡片（含活动标题、倍率、收益对照、倒计时与只读按钮），**无任何文本输入或搜索控件**，按 `AGENTS.md` 豁免边界无需挂载语音灵动岛。
- `EnergyBoostFormModal` / `EnergyBoostUserPicker` 属于 Vue 3 Web 管理端，复用 `BaseModal.vue`（防拖拽误触 + ESC 栈）。
- Android `LogCreateScreen` 中的写日记正文/标题/悄悄话输入框已完整挂载 `LogCreateSttComponents` / `VoiceInputController`；新增的 `EnergyBoostBanner` 仅在编辑器滚动区域顶部以只读卡片呈现，底部输入框获得焦点弹出软键盘时仍维持原有同窗容器避让逻辑，**绝不挡住语音灵动岛或保存按钮**。

### Decision 9: 商城优惠与蛋能量活动统一生命周期状态机（逾期自动停用 + 改时间段自动启停 + 48h 离线宽限兼容）
- **决策**：抽取全站共享的纯服务模块 `backend/app/services/campaign_lifecycle.py`（约 95 行，同时服务 `Promotion` 与 `EnergyBoostCampaign`，并在 `docs/reusable_modules_guide.md` 登记），取代仅依赖查询时现算状态而不落库更新 `is_active` 的旧模式：
  1. **`normalize_to_local_naive(dt)`**：所有入参时间与库内时间统一归一化至服务器本地 Naive `datetime`，防止带时区字符串引起偏差。
  2. **`auto_expire_campaigns(db, model_cls, now, mark_auto_expired=False)`**：
     - 通过单条批量 `UPDATE` 语句惰性落库停用：
       `UPDATE <table_name> SET is_active = 0 [, auto_expired = 1] WHERE is_deleted = 0 AND is_active = 1 AND end_time < :now`（仅当实际更新行数 `> 0` 时随当前会话提交）；
     - 统一在以下入口最前端调用：`system_init.py` 启动初始化、管理端分页列表查询、看板概览聚合（`admin_dashboard_ops.py`）、C 端生效规则/摘要查询（`get_active_promotion_targets`、`get_active_promotions_summary`、`energy_boost/summary.py`）以及发奖/计价结算逻辑；无需引入独立后台定时器或 Celery 任务即可保证数据库表真实 `is_active` 零延迟自愈。
  3. **四态优先级筛选与 UI 渲染对齐**：
     - 现有 `promotions.py` 筛选 `"ended"` 原写法为 `is_active == True & end_time < now`，`"disabled"` 为 `is_active == False`，一旦逾期自动置为 `is_active = False` 就会导致筛选「已结束」查空且历史已结束活动混入「已停用」。
     - 统一修正四态判定优先顺序（前后端完全一致）：
       - `active`（🟢 进行中）：`is_active == True AND start_time <= now AND end_time >= now`
       - `upcoming`（🟡 未开始）：`is_active == True AND start_time > now`
       - `ended`（⚪ 已结束）：`end_time < now`（**最高优先级**：无论 `is_active` 为 `True` 还是自动停用后的 `False`）
       - `disabled`（🔴 已停用）：`is_active == False AND end_time >= now`（仅代表未到期的管理员主动人工停用）
  4. **`resolve_active_state_on_time_change(old_start, old_end, old_active, old_auto_expired, new_start, new_end, requested_is_active, now)`**：
     - 若管理员在表单中传入 `end_time <= now` → 无论新建或编辑，强制返回 `(is_active=False, auto_expired=True)`（不可处于启用状态）；
     - 若属于**编辑操作**且检测到时间段被修改（`new_start != old_start or new_end != old_end`）且 `new_end > now` → 自动切换为 `(is_active=True, auto_expired=False)`；
     - 若编辑时时间段**未改动**且未明确切换启用态 → 完整保留 `old_active` 与 `old_auto_expired`（防止只修改名称/文案时误启用已被管理员人工停用的未过期活动）。
  5. **`assert_can_manual_enable(end_time, now)`**：
     - 快捷开关尝试启用时（`is_active = True`），若 `end_time <= now` 抛出 `HTTPException(400, "该活动已过结束时间，请先点击「编辑」延长有效时间段")`，前端列表点击已结束活动开关时同样提示并引导打开编辑弹窗。
- **权衡理由**：采用惰性批量 `UPDATE` + `system_init` 启动清理，既零外部依赖又避免引入后台轮询线程增加 SQLite 锁竞争；通过 `auto_expired` 标记精准解耦“自然到期”与“人工停用”，完美保住 48h 离线宽限窗体验。

---

## Risks / Trade-offs

- **[风险] 孩子离线先写了 2 篇日记，第 3 篇虽有 `incident_date` 在活动期内但同步顺序打乱导致限额判定与客户端本地乐观估算偏差** → **缓解**：服务端按日记 `incident_date` 正序处理 `payload.logs` 后依次入账，确保先写的日记优先占用每日限额；同时 `SyncManager` 阶段 4 同步完毕后强制用服务端权威 `egg_energy` 与最新 `/api/energy-boosts/active-summary` 覆盖本地缓存，保证最终一致性。
- **[风险] 时区不一致导致 48h 宽限窗误判** → **缓解**：严格约束全端活动时间与 `incident_date` 统一走服务器本地 Naive 时间转换工具函数（`normalize_to_local_naive`），并在单元测试覆盖带 `Z`/`+08:00` 后缀与无后缀字符串场景。
- **[风险] 接近 500 行的文件因直接加代码触碰规范红线** → **缓解**：显式拆出 `models_boost.py`、`services/energy_boost/`、`DashboardBoostCard.vue`、`EnergyBoostCacheStore.kt`、`DashboardEnergyDeltaHelper.kt`，并在 `tasks.md` 设置三端 500 行全量扫描作为硬门禁。

---

## Migration Plan

1. **数据库幂等升级（零停机平滑迁移）**：
   - `system_init.py` 启动时调用 `ensure_energy_boost_schema(db)`：
     - `Base.metadata.create_all(bind=engine)` 自动创建 `energy_boost_campaigns` 与 `energy_boost_target_users`；
     - 通过 `SELECT ... LIMIT 1` + `ALTER TABLE egg_energy_transactions ADD COLUMN ...` 幂等补齐 `base_amount`、`boost_campaign_id`、`boost_multiplier` 三个可空列，并创建复合索引 `(boost_campaign_id, user_id, created_at)`。
   - 历史已入账流水保持新列为 `NULL`，所有展示、统计与自愈逻辑对 `NULL` 自动回退 `base_amount = change_amount`、`multiplier = 1.0`，无需全表历史洗数。
2. **回滚策略**：若需紧急停用加倍玩法，管理员可在 `/admin/energy-boosts` 一键将活动 Switch 切换为停用，零停机恢复常规 `10/30` 奖励机制；数据库可空扩展列对旧版代码完全无害。
