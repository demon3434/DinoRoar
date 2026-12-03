## MODIFIED Requirements

### Requirement: 严格强类型的全量流水账本与双维度元数据驱动
数据库必须（MUST）彻底摒弃 SQLite 动态类型（Type Affinity），所有业务物理主键（商品表、签到表、日记表、奖品表）必须（MUST）统一使用 `id INTEGER PRIMARY KEY`。蛋能量流水事实表（`egg_energy_transactions`）中的 `target_id` 必须（MUST）声明为纯整型 `INTEGER NOT NULL`，并通过 `egg_energy_target_types`（实体元数据字典）与 `egg_energy_event_types`（事件行为字典）实现零硬编码的动态扩展。所有流水事实的 `created_at` 必须（MUST）代表资金变动的物理入账时间，严禁借用业务实体的历史发生日期。用户账户余额（`users.egg_energy`）必须与全量流水事实表变动累计值保持严格数学闭环一致。

#### Scenario: 新增日记自动关联强整型主键并按物理入账时间产生流水
- **WHEN** Android 客户端离线新建日记并在联网时同步至云端
- **THEN** 服务端在 `logs` 表生成自增整型 `id = 58`，并在 `egg_energy_transactions` 中插入 `target_type_id = 3 (LOG)`、`target_id = 58`、`change_amount = 10` 的基础流水，其 `created_at` 统一使用服务端当前物理事务入账时间，禁止直接借用日记记录的历史 `incident_date`

#### Scenario: 多媒体附件延后补发流水与基础流水时间戳严格单调递增
- **WHEN** 客户端先同步日记文本获得基础奖励，随后上传首张图片附件触发 `+20` 补发奖励
- **THEN** 服务端生成的加成奖励流水的时间戳 `created_at` 必须大于或等于日记基础奖励流水时间戳，且加成流水的物理主键 `id` 大于基础流水 `id`，在 `ORDER BY created_at DESC, id DESC` 查询倒序排列时加成奖励排在基础奖励上方，结余严格连续平滑展示

#### Scenario: 历史倒挂流水自愈消除结余交错展示
- **WHEN** 系统执行流水对账与自愈修复逻辑
- **THEN** 自动检测并校正因时差导致基础流水时间晚于加成流水的历史记录，对齐时序，消除移动端与 Web 端的结余交错
