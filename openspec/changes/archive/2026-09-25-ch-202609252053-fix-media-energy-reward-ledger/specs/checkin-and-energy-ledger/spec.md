## MODIFIED Requirements

### Requirement: 服务端权威蛋能量引擎与防作弊事务机制
服务端必须（MUST）作为蛋能量变动的唯一权威计算与操作主体。客户端绝不能（MUST NOT）在任何公开请求中传递 `change_amount`（变动金额）；客户端只能发起语义化业务意图（如：签到请求、商品兑换请求、日记同步请求、附件上传请求）。服务端能量引擎必须（MUST）在原子数据库事务中完成幂等校验（基于 `request_uuid` 唯一约束）、余额充足性断言、流水记录插入以及用户余额更新。禁止任何业务绕过能量引擎直接操作 `user.egg_energy`。对于日记由于客户端分阶段同步导致多媒体附件延后上传的场景，多媒体加成差额必须（MUST）通过统一能量引擎原子记账与更新余额。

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
- **THEN** 服务端调用能量引擎服务生成幂等单号为 `log_media_reward_{log.uuid}`、变动值为 `+20` 的流水记录，更新用户余额并设置 `log.media_rewarded = True`

### Requirement: 严格强类型的全量流水账本与双维度元数据驱动
数据库必须（MUST）彻底摒弃 SQLite 动态类型（Type Affinity），所有业务物理主键（商品表、签到表、日记表、奖品表）必须（MUST）统一使用 `id INTEGER PRIMARY KEY`。蛋能量流水事实表（`egg_energy_transactions`）中的 `target_id` 必须（MUST）声明为纯整型 `INTEGER NOT NULL`，并通过 `egg_energy_target_types`（实体元数据字典）与 `egg_energy_event_types`（事件行为字典）实现零硬编码的动态扩展。用户账户余额（`users.egg_energy`）必须与全量流水事实表变动累计值保持严格数学闭环一致。

#### Scenario: 新增日记自动关联强整型主键并产生流水
- **WHEN** Android 客户端离线新建日记并在联网时同步至云端
- **THEN** 服务端在 `logs` 表生成自增整型 `id = 58`，并在 `egg_energy_transactions` 中插入 `target_type_id = 3 (LOG)`、`target_id = 58`、`change_amount = 10` 的基础流水（若已有附件则直接发放 `+30`），同时将 `logs.id = 58` 随响应下发回填给客户端本地 Room 数据库

#### Scenario: 账本列表请求动态物化解析富媒体展示信息
- **WHEN** 用户在客户端或 Web 端拉取蛋能量账本明细
- **THEN** 服务端根据流水记录中的 `target_type_id` 和 `target_id` 动态解析目标表中的标题和图片 URL，组装为包含 `title`、`badge_label`、`image_url`、`theme_color` 的富媒体 DTO 返回给前端。对于多媒体附件补发流水，标题明确标识为“日记配图/多媒体奖励”，副标题展示关联日记名称

#### Scenario: 历史数据对齐消除余额与账本流水差额
- **WHEN** 服务端执行对账回填检查
- **THEN** 系统自动扫描所有 `media_rewarded = True` 但在 `egg_energy_transactions` 中缺失对应 `+20` 流水的历史日记，为其补全交易流水事实，确保流水变动累计与用户余额完全一致
