# checkin-and-energy-ledger Specification

## Purpose
构建 DinoRoar 服务端权威蛋能量变动引擎与每日敲蛋签到激励系统，引入零硬编码的双维度字典表（事件类型 + 实体元数据），统一所有业务表物理主键为整型强类型，全量记录每一笔蛋能量收支明细并支持图鉴式精准溯源，同时为 Android 端提供沉浸式敲蛋领奖弹窗与能量历史时光轴。

---

## Requirements

### Requirement: 服务端权威蛋能量引擎与防作弊事务机制
服务端必须（MUST）作为蛋能量变动的唯一权威计算与操作主体。客户端绝不能（MUST NOT）在任何公开请求中传递 `change_amount`（变动金额）；客户端只能发起语义化业务意图（如：签到请求、商品兑换请求、日记同步请求）。服务端能量引擎必须（MUST）在原子数据库事务中完成幂等校验（基于 `request_uuid` 唯一约束）、余额充足性断言、流水记录插入以及用户余额更新。

#### Scenario: 客户端发起商品兑换时由服务端权威扣除
- **WHEN** 客户端发送 `POST /api/shop/exchange` 请求，携带 `shop_item_id: 7001` 与 `request_uuid`
- **THEN** 服务端查询 `shop_items` 数据库确定该商品有效实付价为 50 蛋能量，核验用户当前余额 $\ge 50$，原子插入一条变动值为 `-50` 的交易流水并扣减 `users.egg_energy`，返回最新余额 `140`

#### Scenario: 余额不足时事务回滚并拦截透支
- **WHEN** 用户当前蛋能量为 20，客户端请求兑换价格为 50 能量的背景画布
- **THEN** 服务端断言余额不足，抛出异常并回滚事务，流水表不产生记录，用户余额不发生变化，返回友好错误码及提示

#### Scenario: 弱网重试时的幂等保护
- **WHEN** 客户端因网络超时对同一签到请求重发了相同的 `request_uuid`
- **THEN** 服务端触发 `uq_energy_request` 唯一约束，拦截重复加能量，直接返回初次生成的交易结果，绝不发生二次充值

---

### Requirement: 严格强类型的全量流水账本与双维度元数据驱动
数据库必须（MUST）彻底摒弃 SQLite 动态类型（Type Affinity），所有业务物理主键（商品表、签到表、日记表、奖品表）必须（MUST）统一使用 `id INTEGER PRIMARY KEY`。蛋能量流水事实表（`egg_energy_transactions`）中的 `target_id` 必须（MUST）声明为纯整型 `INTEGER NOT NULL`，并通过 `egg_energy_target_types`（实体元数据字典）与 `egg_energy_event_types`（事件行为字典）实现零硬编码的动态扩展。

#### Scenario: 新增日记自动关联强整型主键并产生流水
- **WHEN** Android 客户端离线新建日记并在联网时同步至云端
- **THEN** 服务端在 `logs` 表生成自增整型 `id = 58`，并在 `egg_energy_transactions` 中插入 `target_type_id = 3 (LOG)`、`target_id = 58`、`change_amount = 30` 的流水，同时将 `logs.id = 58` 随响应下发回填给客户端本地 Room 数据库

#### Scenario: 账本列表请求动态物化解析富媒体展示信息
- **WHEN** 用户在客户端或 Web 端拉取蛋能量账本明细
- **THEN** 服务端根据流水记录中的 `target_type_id` 和 `target_id` 动态解析目标表中的标题和图片 URL，组装为包含 `title`、`badge_label`、`image_url`、`theme_color` 的富媒体 DTO 返回给前端

---

### Requirement: 每日敲蛋签到随机算法与连续签到加成
服务端必须（MUST）提供每日敲蛋签到服务。单用户自然日内必须（MUST）且只能签到一次。签到随机算法必须（MUST）基于 Admin 配置的基础区间（`base_min` ~ `base_max`）、暴击概率（`crit_rate`）、暴击区间（`crit_min` ~ `crit_max`）以及连续签到阶梯奖励规则计算。

#### Scenario: 普通签到触发基础区间奖励
- **WHEN** 用户当日首次点击签到，随机数掷出未触发暴击
- **THEN** 服务端在 `[base_min, base_max]` 区间内随机生成蛋能量（如 `+12`），`is_crit` 标记为 `false`，更新连续签到天数并入库

#### Scenario: 幸运签到触发欧皇大暴击
- **WHEN** 用户签到时随机数小于 `crit_rate` (如 15%)
- **THEN** 服务端在 `[crit_min, crit_max]` 区间内随机生成高额蛋能量（如 `+52`），`is_crit` 标记为 `true`，客户端展示金色暴击粒子动效

#### Scenario: 满足连签天数触发额外阶梯加成
- **WHEN** 用户达成连续签到第 3 天，后台配置了 `{"3": 5}` 奖励
- **THEN** 服务端计算 `total_reward = base_reward + 5`，记录 `streak_bonus = 5`，并在结果中明确提示包含连签加成

#### Scenario: 同一天重复签到拦截
- **WHEN** 用户在已完成签到的状态下再次调用签到接口
- **THEN** 服务端触发 `(user_id, check_in_date)` 唯一索引约束，返回 `HTTP 400` 提示“今日已完成签到”

---

### Requirement: Admin Web 签到与资产调控管理面板
FastAPI 服务端管理后台（`admin.html`）必须（MUST）提供可视化的签到参数调控面板，支持配置基础区间、暴击概率、暴击区间与连签奖励，并内置蒙特卡洛/期望收益模拟器，允许管理员在保存前实时测算单次期望能量与每周全勤总能量。

#### Scenario: 管理员修改参数并在保存前进行期望演算
- **WHEN** 管理员将暴击率从 15% 上调至 25%，并点击“模拟 1000 次签到”
- **THEN** 前端运行蒙特卡洛模拟算法，即时渲染平均单次收益与暴击次数，供管理员评估经济体系平衡

#### Scenario: 参数合法性校验拦截异常输入
- **WHEN** 管理员误将 `base_min` 设为大于 `base_max` 的数值或将 `crit_rate` 设为大于 1
- **THEN** 页面阻止提交并弹出高亮红字提示错误原因

---

### Requirement: Android 客户端敲蛋弹窗与图鉴账本交互
Android 客户端必须（MUST）在首页看板蛋能量卡片中增加每日签到入口；必须（MUST）提供沉浸式敲蛋弹窗（`CheckInDialog.kt`）与富媒体时光轴抽屉（`EnergyHistorySheet.kt`）；必须（MUST）严格执行离线断网防御，离线时点击签到或兑换直接拦截并友好提示。

#### Scenario: 看板根据签到状态展示差异化微动效
- **WHEN** 客户端进入首页看板，拉取到今日未签到
- **THEN** 蛋能量卡片上的恐龙蛋按钮展示轻微呼吸发光脉冲动效；签到成功后变为破壳孵化打勾状态

#### Scenario: 离线断网状态下点击签到拦截
- **WHEN** 手机处于飞行模式或无法连接局域网基站
- **THEN** 点击签到按钮直接弹出 Toast 提示“⚠️ 请连接恐龙风暴基站进行敲蛋签到”，禁止本地虚增蛋能量
