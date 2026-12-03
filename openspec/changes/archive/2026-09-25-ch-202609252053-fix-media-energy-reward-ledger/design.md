## Context

参见 `proposal.md`。在 DinoRoar 离线优先同步机制下，Android 端日记同步分阶段执行：先同步日记记录本身，随后分批上传图片、音频等物理附件。在服务端收到日记时无法立即感知附件存在，发放基础 10 蛋能量；待附件上传成功后，在 `attachments.py` 的 `_reward_media_bonus_if_first_attachment` 补发 20 蛋能量。原逻辑直接更新了 `user.egg_energy`，未通过 `EnergyEngineService.apply_transaction` 写入账本流水，导致明细缺失与账实脱节。

## Goals / Non-Goals

**Goals:**
- 将附件上传时的多媒体奖励补发完全纳入 `EnergyEngineService` 统一事务管理，确保生成幂等的流水记录。
- 流水在 Android 端与 Web 管理后台正常展示为日记配图加成。
- 提供历史对账回填脚本，扫描已标记 `media_rewarded=True` 但流水表中缺失对应补发记录的日记，精准补全流水，使账本累计与 `user.egg_energy` 严格一致。

**Non-Goals:**
- 不改变客户端分阶段同步的基本架构（仍保持先同步日记主体、后上传附件的轻量流程）。
- 不调整现有的签到、商城兑换等其他能量规则。

## Decisions

### 1. 采用独立的幂等请求键与统一事件类型
- **决策**：多媒体奖励补发使用 `request_uuid = f"log_media_reward_{log.uuid}"`，事件类型沿用 `201` (LOG_REWARD / 手账日记奖励) 或根据需要配置特定说明。
- **理由**：新建日记的基础奖励流水单号为 `log_reward_{log.uuid}`，多媒体补发使用 `log_media_reward_{log.uuid}` 可天然实现两笔流水的正交与幂等，多次上传附件或网络重试绝不会重复加能量。
- **备选方案**：更新原有的 `log_reward_{log.uuid}` 流水金额从 10 改为 30。已被否决，因为流水事实表必须是 Append-Only（只追加不修改），才能保证银行级审计和前后余额（`balance_after`）连续性。

### 2. 流水富媒体展示（Asset Display）增强
- **决策**：在 `EnergyEngineService.resolve_transaction_asset` 中，识别 `request_uuid` 以 `log_media_reward_` 开头的记录，富媒体标题解析为 `日记配图加成奖励`，副标题保留 `📖 关联日记: 《${title}》`。
- **理由**：用户在打开电子回单与明细时光轴时，能清晰区分“写日记基础奖励（+10）”与“配图/音频加成（+20）”。

### 3. 历史数据平滑对齐策略
- **决策**：编写一键式对账修复脚本，查询 `logs` 中 `media_rewarded = True` 但在 `egg_energy_transactions` 中不存在 `log_media_reward_{log.uuid}` 的历史日记。如果用户当前余额已经包含了这 20 能量（即流水总和正好比用户余额少 20），则直接插入流水事实补全账本，不再重复给 `user.egg_energy` 累加；若用户余额未包含，则通过统一引擎补发并累加。

## Risks / Trade-offs

- **[并发上传同一日记的多个图片]** → 通过 `request_uuid` 数据库唯一约束与事务锁拦截，只有首张图片生效，后续直接幂等跳过。
- **[历史回填时重复累加余额风险]** → 回填脚本必须先比对流水账累加和与用户当前 `user.egg_energy` 差值，差额等于缺失奖励时仅补写流水记录，绝不二次给用户增加余额。

## Migration Plan

1. 在开发环境完成 `backend/app/routers/attachments.py` 和 `backend/app/services/energy_service.py` 修复。
2. 运行单元测试与本地模拟验证。
3. 遵循 `docs/server_info.md` 将修复部署至 194 服务器（使用带 `.env` 的显式 compose 命令）。
4. 在 194 执行数据回填脚本，修复李润遥（及其他受影响账号）的历史流水，验证账本与余额完全闭环。
