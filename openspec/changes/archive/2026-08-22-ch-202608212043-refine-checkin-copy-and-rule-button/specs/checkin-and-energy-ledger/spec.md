# checkin-and-energy-ledger Specification

## MODIFIED Requirements

### Requirement: 每日敲蛋签到随机算法与连续签到加成
服务端必须（MUST）提供每日敲蛋签到服务。单用户自然日内必须（MUST）且只能签到一次。签到随机算法必须（MUST）基于 Admin 配置的基础区间（`base_min` ~ `base_max`）、暴击概率（`crit_rate`）、暴击区间（`crit_min` ~ `crit_max`）以及连续签到阶梯奖励规则计算。

#### Scenario: 幸运签到触发破壳暴击
- **WHEN** 用户签到时随机数小于 `crit_rate` (如 15%)
- **THEN** 服务端在 `[crit_min, crit_max]` 区间内随机生成高额蛋能量（如 `+52`），`is_crit` 标记为 `true`，客户端展示金色暴击粒子动效与“破壳暴击”徽章与提示文案

#### Scenario: 客户端查看签到规则与明细
- **WHEN** 用户在侧边栏抽屉中点击签到右侧的小问号按钮
- **THEN** 客户端展示规则说明卡片弹窗，呈现日常区间、破壳暴击、连签梯度及 00:00 刷新规则
