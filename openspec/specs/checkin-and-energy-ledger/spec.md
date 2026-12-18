# checkin-and-energy-ledger Specification

## Purpose
构建 DinoRoar 服务端权威蛋能量变动引擎与每日敲蛋签到激励系统，引入零硬编码的双维度字典表（事件类型 + 实体元数据），统一所有业务表物理主键为整型强类型，全量记录每一笔蛋能量收支明细并支持图鉴式精准溯源，同时为 Android 端提供沉浸式敲蛋领奖弹窗与能量历史时光轴。

---

## Requirements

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

### Requirement: 严格强类型的全量流水账本与双维度元数据驱动
数据库必须（MUST）彻底摒弃 SQLite 动态类型（Type Affinity），所有业务物理主键（商品表、签到表、日记表、奖品表）必须（MUST）统一使用 `id INTEGER PRIMARY KEY`。蛋能量流水事实表（`egg_energy_transactions`）中的 `target_id` 必须（MUST）声明为纯整型 `INTEGER NOT NULL`，并通过 `egg_energy_target_types`（实体元数据字典）与 `egg_energy_event_types`（事件行为字典）实现零硬编码的动态扩展。所有流水事实的 `created_at` 必须（MUST）代表资金变动的物理入账时间，严禁借用业务实体的历史发生日期。用户账户余额（`users.egg_energy`）必须与全量流水事实表变动累计值保持严格数学闭环一致。

#### Scenario: 新增日记自动关联强整型主键并产生流水
- **WHEN** Android 客户端离线新建日记并在联网时同步至云端
- **THEN** 服务端在 `logs` 表生成自增整型 `id = 58`，并在 `egg_energy_transactions` 中插入 `target_type_id = 3 (LOG)`、`target_id = 58`、`change_amount = 10` 的基础流水，其 `created_at` 统一使用服务端当前物理事务入账时间，禁止直接借用日记记录的历史 `incident_date`，同时将 `logs.id = 58` 随响应下发回填给客户端本地 Room 数据库

#### Scenario: 账本列表请求动态物化解析富媒体展示信息
- **WHEN** 用户在客户端或 Web 端拉取蛋能量账本明细
- **THEN** 服务端根据流水记录中的 `target_type_id` 和 `target_id` 动态解析目标表中的标题和图片 URL，组装为包含 `title`、`badge_label`、`image_url`、`theme_color` 的富媒体 DTO 返回给前端。对于多媒体附件补发流水，标题明确标识为“日记配图/多媒体奖励”，副标题展示关联日记名称

#### Scenario: 多媒体附件延后补发流水与基础流水时间戳严格单调递增
- **WHEN** 客户端先同步日记文本获得基础奖励，随后上传首张图片附件触发 `+20` 补发奖励
- **THEN** 服务端生成的加成奖励流水的时间戳 `created_at` 必须大于或等于日记基础奖励流水时间戳，且加成流水的物理主键 `id` 大于基础流水 `id`，在 `ORDER BY created_at DESC, id DESC` 查询倒序排列时加成奖励排在基础奖励上方，结余严格连续平滑展示

#### Scenario: 历史数据对齐与倒挂流水自愈消除余额与账本流水差额
- **WHEN** 服务端执行对账回填检查或系统启动初始化
- **THEN** 系统自动扫描所有 `media_rewarded = True` 但在 `egg_energy_transactions` 中缺失对应 `+20` 流水的历史日记并为其补全交易流水事实；同时自动检测并校正因时差导致基础流水时间晚于加成流水的历史倒挂对，确保流水变动累计与用户余额完全一致且账本展示完全自洽

### Requirement: 每日敲蛋签到随机算法与连续签到加成
服务端必须（MUST）提供每日敲蛋签到服务。单用户自然日内必须（MUST）且只能签到一次。签到随机算法必须（MUST）基于 Admin 配置的基础区间（`base_min` ~ `base_max`）、暴击概率（`crit_rate`）、暴击区间（`crit_min` ~ `crit_max`）以及连续签到阶梯奖励规则计算。

#### Scenario: 普通签到触发基础区间奖励
- **WHEN** 用户当日首次点击签到，随机数掷出未触发暴击
- **THEN** 服务端在 `[base_min, base_max]` 区间内随机生成蛋能量（如 `+12`），`is_crit` 标记为 `false`，更新连续签到天数并入库

#### Scenario: 幸运签到触发破壳暴击
- **WHEN** 用户签到时随机数小于 `crit_rate` (如 15%)
- **THEN** 服务端在 `[crit_min, crit_max]` 区间内随机生成高额蛋能量（如 `+52`），`is_crit` 标记为 `true`，客户端展示金色暴击粒子动效与“破壳暴击”徽章与提示文案

#### Scenario: 客户端查看签到规则与明细
- **WHEN** 用户在侧边栏抽屉中点击签到右侧的小问号按钮
- **THEN** 客户端展示规则说明卡片弹窗，呈现日常区间、破壳暴击、连签梯度及 00:00 刷新规则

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
Android 客户端必须（MUST）在抽屉与顶层弹窗中提供沉浸式签到交互；必须（MUST）提供富媒体时光轴抽屉（`EnergyHistorySheet.kt`）与账本明细；必须（MUST）严格执行离线断网防御，离线时点击签到或兑换直接拦截并友好提示。

#### Scenario: 客户端离线时拦截签到并友好提示
- **WHEN** 客户端检测到当前处于断网离线状态，用户点击敲蛋签到按钮
- **THEN** 客户端拦截网络请求并弹出友好提示，防止产生无效流水

### Requirement: 流水账本兼容加倍活动快照字段与自愈兼容校验
蛋能量流水账本（`egg_energy_transactions`）及启动历史自愈检查 MUST 全面兼容加倍活动带来的非 `10/30` 入账数值：
1. 流水表新增可空列 `base_amount`、`boost_campaign_id` 与 `boost_multiplier`（未命中活动的历史与常规流水可为空或等价于原值），并在用户端/管理端流水 DTO 与 `detail_info` 中透出 `base_amount`、`boost_campaign_id`、`boost_multiplier`、`boost_campaign_name` 与 `bonus_amount`；
2. 历史多媒体奖励自愈检查（扫描 `media_rewarded = True` 的日记是否缺失对应多媒体流水时）MUST 基于原始基础基数 `COALESCE(base_amount, change_amount) >= 30` 或显式校验基础流水状态，**MUST NOT** 仅凭 `change_amount == 30` 判断，防止命中加倍活动后得到 `45`/`60` 等金额的日记在服务重启时被误判漏发而重复补发 `+20` 能量。

#### Scenario: 开启 2 倍活动获得 60 能量的图文日记在服务重启后不误补发
- **WHEN** 用户在 `2×` 活动期间一次同步一篇带附件日记获得单笔 `+60` 流水（`base_amount = 30`, `boost_multiplier = 2.0`），随后重启后端服务触发启动自愈检查
- **THEN** 自愈服务识别该流水原始基础金额 `base_amount >= 30`，不再额外生成 `log_media_reward_{uuid}` 的 `+20` 补发流水，用户余额保持绝对守恒

