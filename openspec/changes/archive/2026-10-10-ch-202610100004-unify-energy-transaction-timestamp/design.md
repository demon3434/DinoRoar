## Context

在 DinoRoar 架构中，蛋能量系统采用仿银行账本（Bank Ledger）设计：每笔交易生成不可篡改的事实记录（`EggEnergyTransaction`），并以链式 `balance_after` 记录变更后的最新快照。
移动端离线日记同步先触发 `apiService.syncLogs` 创建日记文本，后触发 `apiService.uploadAttachment` 上传图片附件。
此前 `log_service.py` 将客户端日记的业务发生时间 `new_log.incident_date` 作为记账时间传给能量引擎，导致流水时间戳与服务端实时生成的附件加成流水时间戳存在时钟差异，发生“时间倒挂”，在倒序查询时出现交错显示的严重视觉与逻辑 BUG。

## Goals / Non-Goals

**Goals:**
- 将日记奖励流水的入账时间统一为服务端物理入账时间（`datetime.datetime.now()`），彻底消除时序倒挂。
- 保障同一篇日记的基础奖励（+10）与附件加成奖励（+20）在时间戳和物理主键 ID 上均保持单调递增，确保倒序查询时结余平滑递进（先发生的在下方，后发生的在上方）。
- 提供历史存量倒挂流水的自动修复机制，修正已发生倒挂的记录时间戳。

**Non-Goals:**
- 不改变移动端两阶段离线同步的基本流程（先同步日记结构，后上传物理附件）。
- 不破坏账本 Append-Only 的金融级特性，严禁原地篡改交易金额或删除交易。

## Decisions

### 1. 流水时间戳严格遵守服务端物理入账时间规范
- **决策**：在 `backend/app/services/log_service.py` 中，调用 `EnergyEngineService.apply_transaction` 时，不再传入 `tx_time = new_log.incident_date ...`，而是直接传入 `datetime.datetime.now()`（或不传 `created_at`，由引擎默认采用当前时间）。
- **理由**：账本流水（Ledger）记录的是资金变动的“物理时刻”，而不是“业务记录对应的发生日期”。如果用户在今天补记上个月的日记，能量也是今天入账，必须记录为今天的流水，否则会导致整条历史账本的余额连续性断裂。

### 2. 依托数据库自增 ID 作为次级时序刚性保障
- **决策**：流水查询保持 `ORDER BY created_at DESC, id DESC`。
- **理由**：由于基础奖励事务必定在附件上传之前完成提交，基础奖励的物理主键 `id` 必然小于附件加成奖励的 `id`。在同一秒乃至同一毫秒发生的情况下，`id DESC` 能刚性保证加成奖励（后入账）稳定排在基础奖励（先入账）上方。

### 3. 历史倒挂流水自愈修复策略
- **决策**：在 `backend/app/services/energy_repair.py` 中增加检测逻辑：
  扫描同一篇日记（`target_type_id == 3` 且 `target_id` 相同）下的基础流水（`log_reward_*`）与加成流水（`log_media_reward_*`）。
  若发现基础流水的 `created_at` 晚于加成流水的 `created_at`（时钟倒挂），则将加成流水的 `created_at` 校正为基础流水的 `created_at` 之后（如增加 1 秒），使历史账本展示恢复顺畅。

## Risks / Trade-offs

- **[日期筛选体验]**：如果用户补记过去的日记，在账本按“今日”筛选时会看到该笔奖励，而在按“日记发生月份”筛选时不会显示在过去月份中。
  - *评估*：这是标准账务系统的正确行为（账单反映记账月，而非业务发生月），符合用户关于“今天获得了蛋能量”的心智。
- **[存量修复对报表的影响]**：微调历史加成流水的时间戳（仅微调数秒以解决倒挂）不会改变交易金额或账户余额，对账目总额零风险。

## Migration Plan

1. 修改 `backend/app/services/log_service.py`，移除 `new_log.incident_date` 作为记账时间。
2. 在 `backend/app/services/energy_repair.py` 中新增 `repair_inverted_log_reward_timestamps(db)` 并在系统初始化/修复流程中调用。
3. 执行单元测试验证记账时间与排序正确性。
