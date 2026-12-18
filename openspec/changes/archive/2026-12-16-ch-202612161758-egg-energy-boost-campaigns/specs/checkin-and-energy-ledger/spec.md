## MODIFIED Requirements

### Requirement: 服务端权威蛋能量引擎与防作弊事务机制
服务端必须（MUST）作为蛋能量变动的唯一权威计算与操作主体。客户端绝不能（MUST NOT）在任何公开请求中传递 `change_amount`（变动金额）；客户端只能发起语义化业务意图（如：签到请求、商品兑换请求、日记同步请求、附件上传请求）。服务端能量引擎必须（MUST）在原子数据库事务中完成幂等校验（基于 `request_uuid` 唯一约束）、余额充足性断言、流水记录插入、活动倍率快照留痕（`base_amount`、`boost_campaign_id`、`boost_multiplier`）以及用户余额更新。禁止任何业务绕过能量引擎直接操作 `user.egg_energy`。对于日记由于客户端分阶段同步导致多媒体附件延后上传的场景，多媒体加成差额必须（MUST）通过统一能量引擎原子记账与更新余额，并严格遵守与基础流水一致的活动倍率锁定规则。

#### Scenario: 客户端发起商品兑换时由服务端权威扣除
- **WHEN** 客户端发送 `POST /api/shop/exchange` 请求，携带 `shop_item_id: 7001` 与 `request_uuid`
- **THEN** 服务端查询 `shop_items` 数据库确定该商品有效实付价为 50 蛋能量，核验用户当前余额 $\ge 50$，原子插入一条变动值为 `-50` 的交易流水并扣减 `users.egg_energy`，返回最新余额 `140`

#### Scenario: 余额不足时事务回滚并拦截透支
- **WHEN** 用户当前蛋能量为 20，客户端请求兑换价格为 50 能量的背景画布
- **THEN** 服务端断言余额不足，抛出异常并回滚事务，流水表不产生记录，用户余额不发生变化，返回友好错误码及提示

#### Scenario: 弱网重试时的幂等保护
- **WHEN** 客户端因网络超时对同一签到请求重发了相同的 `request_uuid`
- **THEN** 服务端触发 `uq_energy_request` 唯一约束，拦截重复加能量，直接返回初次生成的交易结果，绝不发生二次充值

#### Scenario: 日记多媒体附件补发奖励通过能量引擎入账流水
- **WHEN** 客户端同步日记后上传首个图片/多媒体附件，日记此前未获得多媒体奖励（`media_rewarded = False`）
- **THEN** 服务端调用能量引擎服务生成幂等单号为 `log_media_reward_{log.uuid}` 的流水记录（无加倍活动时变动值为 `+20`；若基础流水或日记命中写日记加倍活动 `M` 倍，则按两阶段闭环规则补足至总计 $\lceil 30 \times M \rceil$ 并留痕 `base_amount`、`boost_campaign_id` 与 `boost_multiplier`），更新用户余额并设置 `log.media_rewarded = True`

## ADDED Requirements

### Requirement: 流水账本兼容加倍活动快照字段与自愈兼容校验
蛋能量流水账本（`egg_energy_transactions`）及启动历史自愈检查 MUST 全面兼容加倍活动带来的非 `10/30` 入账数值：
1. 流水表新增可空列 `base_amount`、`boost_campaign_id` 与 `boost_multiplier`（未命中活动的历史与常规流水可为空或等价于原值），并在用户端/管理端流水 DTO 与 `detail_info` 中透出 `base_amount`、`boost_campaign_id`、`boost_multiplier`、`boost_campaign_name` 与 `bonus_amount`；
2. 历史多媒体奖励自愈检查（扫描 `media_rewarded = True` 的日记是否缺失对应多媒体流水时）MUST 基于原始基础基数 `COALESCE(base_amount, change_amount) >= 30` 或显式校验基础流水状态，**MUST NOT** 仅凭 `change_amount == 30` 判断，防止命中加倍活动后得到 `45`/`60` 等金额的日记在服务重启时被误判漏发而重复补发 `+20` 能量。

#### Scenario: 开启 2 倍活动获得 60 能量的图文日记在服务重启后不误补发
- **WHEN** 用户在 `2×` 活动期间一次同步一篇带附件日记获得单笔 `+60` 流水（`base_amount = 30`, `boost_multiplier = 2.0`），随后重启后端服务触发启动自愈检查
- **THEN** 自愈服务识别该流水原始基础金额 `base_amount >= 30`，不再额外生成 `log_media_reward_{uuid}` 的 `+20` 补发流水，用户余额保持绝对守恒
