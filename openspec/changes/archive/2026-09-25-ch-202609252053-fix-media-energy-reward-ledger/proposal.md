## Why

在 DinoRoar 经济体系中，记录带图/音视频日记可获得 30 蛋能量（10 基础 + 20 多媒体加成）。由于 Android 客户端在同步流水线中先同步日记（阶段 2）后上传附件（阶段 3），服务端在初次创建日记时无法感知附件，因而只发放了 10 基础能量；而在后续附件上传成功触发补发奖励时，服务端仅直接累加了 `user.egg_energy += 20`，漏掉了通过 `EnergyEngineService.apply_transaction` 写入 `egg_energy_transactions` 流水事实表。
这导致用户总余额实际已到账，但在客户端及管理后台的蛋能量流水明细账本中无法看到这笔 +20 记录，且导致流水总账与实际余额脱节。

## What Changes

- **服务端附件上传奖励补记流水**：在 `/api/attachments/upload` 与 `/api/attachments/check-md5` 的 `_reward_media_bonus_if_first_attachment` 补发逻辑中，接入 `EnergyEngineService.apply_transaction`，正式生成事件类型为 `201`（手账日记奖励）或新增的多媒体奖励事件、金额为 `+20` 的流水记录，幂等单号采用 `log_media_reward_{log.uuid}`。
- **账本回单富媒体展示优化**：完善多媒体补发流水在电子凭证回单与账本明细中的展示（关联日记标题、多媒体标签）。
- **历史脱节流水对账修复**：提供历史对账修正逻辑，检测并自动为历史存在多媒体补发但未写入流水的用户（如李润遥）回填补发流水记录，使账户余额与流水事实累计严格数学闭环。

## Capabilities

### Modified Capabilities
- `checkin-and-energy-ledger`: 强化蛋能量引擎全量流水事务机制，将日记后续多媒体附件上传的补发奖励纳入权威流水事实表（`egg_energy_transactions`），杜绝绕过能量引擎直接修改 `user.egg_energy` 的行为，确保每一笔能量变动均有据可查并保证流水总和与用户余额的数学一致性。

## Impact

- **服务端代码**：
  - `backend/app/routers/attachments.py`：使用 `EnergyEngineService.apply_transaction` 替代直接修改 `user.egg_energy`。
  - `backend/app/services/energy_service.py`：确保 `log_media_reward_*` 幂等单号与多媒体补发流水的富媒体展示正常解析。
  - `backend/app/services/energy_backfill.py` / `system_init.py`：对账与修复历史缺失流水。
- **数据库**：
  - `egg_energy_transactions` 表补充多媒体奖励流水事实，保证与 `users.egg_energy` 一致。
- **客户端与 Web 管理端**：
  - 客户端蛋能量流水明细及 Web 端账本可完整展示 +10（日记）与 +20（日记配图加成）明细与电子凭证。
