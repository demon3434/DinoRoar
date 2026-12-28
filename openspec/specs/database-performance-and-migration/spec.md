# database-performance-and-migration Specification

## Purpose

为 DinoRoar 提供高性能 SQLite 数据库运行参数调优、大文本大字段隔离、基于覆盖索引的范围检索与游标分页、按日预聚合指标体系以及 194 正式服务器数据库无损平滑迁移与多重备份恢复支持，确保在未来 5~10 年海量数据规模下实现 < 5ms 的极速查询响应，并对用户珍贵的历史心血数据实施最高等级的安全保全。

## Requirements

### Requirement: SQLite 数据库运行时高并发与稳定性保障
系统在连接并初始化 SQLite 数据库时，SHALL 强制配置并持久化关键运行时 PRAGMA 参数，包含 WAL 预写日志、NORMAL 同步安全级别、5000 毫秒忙等待超时以及外键级联约束，且连接池超时 SHALL 设置为 15 秒以上。

#### Scenario: 并发写入事务不阻塞读与避免锁超时
- **WHEN** 客户端或服务端进行多并发日记同步、签到和能量流水写入
- **THEN** 数据库读写互不阻塞，读操作保持微秒/毫秒级返回，且在瞬时写冲突时自动重试等待至 5000ms 而不抛出 database is locked 异常

#### Scenario: 极端断电与崩溃下的数据安全
- **WHEN** 服务器或容器发生意外重启或断电
- **THEN** 在 synchronous=NORMAL 与 WAL 机制保障下，数据库文件结构保持完好，事务具备 ACID 持久性保障

### Requirement: 蛋能量流水覆盖索引与无内存全量扫描查询
蛋能量流水账本 SHALL 在 `(user_id, id DESC)` 上建立联合覆盖索引；用户与管理员流水列表接口的统计指标 SHALL 完全在数据库端通过 SQL 聚合函数计算，严禁将全量数据拉入应用内存循环遍历。

#### Scenario: 能量流水列表快速分页与聚合统计
- **WHEN** 用户或管理员请求能量流水列表第一页或深度翻页
- **THEN** 接口通过 `order_by(id.desc())` 精准命中覆盖索引，且本月/本周/今日收支指标通过单次 SQL 聚合瞬间完成计算，响应时间低于 5ms

#### Scenario: 基于自增主键游标的分页检索
- **WHEN** 客户端传入上一页锚点 `last_id` 请求下一页流水
- **THEN** 系统通过 `WHERE user_id = :userId AND id < :lastId ORDER BY id DESC LIMIT :pageSize` 进行常数级检索，性能不随翻页深度增加而衰减

### Requirement: 日记大字段隔离与日期区间索引查询
日记分页列表与搜索摘要接口 SHALL 排除正文（`content`）与随想（`own_thoughts`）大文本字段，仅在获取单篇日记详情时加载全部正文字段；所有按日期/月份的筛选查询 SHALL 使用前闭后开的区间比对取代 `LIKE` 模糊匹配。

#### Scenario: 日记分页列表轻量高效加载
- **WHEN** 用户在 Web 仪表盘或移动端请求日记历史缩略列表
- **THEN** 服务端延迟加载（defer）大文本正文字段，避免读取 SQLite 磁盘溢出页（Overflow Pages），单页加载耗时减少 80% 以上

#### Scenario: 按月度筛选日记精准命中索引
- **WHEN** 用户选择特定月份（如 "2026-10"）查看日记
- **THEN** 系统生成 `incident_date >= '2026-10-01' AND incident_date < '2026-11-01'` 的区间查询条件，完全命中 `(user_id, is_deleted, incident_date)` B-Tree 联合索引

### Requirement: 首页指标与热力图按日预聚合加速
系统 SHALL 维护独立的按日事实聚合表 `daily_summary`，记录每日的有效日记数与能量获取量；首页核心指标（总记日记天数、本周能量、近30天心情热力图）SHALL 优先基于预聚合表查询。

#### Scenario: 首页控制台秒级唤醒
- **WHEN** 用户打开主页或控制台概览页面
- **THEN** 系统读取 `daily_summary` 极简行记录完成计算，避免在几万条日记与全部 attachments 之间执行全表扫描关联

### Requirement: 194 实机数据库零停机风险无损迁移与回滚
系统 SHALL 提供独立的自动化迁移运维脚本 `scripts/migrate_194_db.py`，用于对 194 正式服务器执行升级；脚本执行流程 MUST 遵循“暂停容器 -> 生成全量 tar 冷备与 SQLite 快照双重备份 -> 迁移前完整性与数据行数校验 -> 显式事务 DDL 升级与数据回填 -> 迁移后核心表行数 100% 对齐校验 -> 重启容器”，若有任何异常 SHALL 自动秒级原样回滚。

#### Scenario: 迁移成功与数据完全对齐
- **WHEN** 运维人员执行迁移脚本对 194 服务器进行升级
- **THEN** 脚本成功完成备份，添加新覆盖索引与预聚合表，回填历史每日统计，且核验 `users`、`logs`、`attachments`、`egg_energy_transactions` 行数与迁移前完全一致，新容器无感恢复运行

#### Scenario: 发生异常时自动无损回滚
- **WHEN** 迁移过程中因网络中断或 SQL 异常触发失败
- **THEN** 脚本捕获异常并自动用备份文件覆盖还原数据库，重启原版容器，原数据库文件与数据记录无任何变更

### Requirement: 高性能 SQLite 架构技术文档与开发规范沉淀
系统 SHALL 在 `docs/sqlite_high_performance_guide.md` 输出一份详尽、专业的技术指南，涵盖 PRAGMA 调优、大字段溢出页原理、游标分页设计、防全表扫描实践、多重备份运维方案，供后续开发者参考借鉴并同步至 GitHub。

#### Scenario: 知识共享与规范落地
- **WHEN** 团队成员或开源贡献者需要新增数据模型或复杂统计报表时
- **THEN** 开发者可对照本架构指南遵循规范设计索引与聚合逻辑，保证系统技术栈演进的高水准

### Requirement: 资产域关联列与商城映射索引幂等补齐
系统 MUST 在服务启动迁移阶段幂等创建资产域查询所需索引：`sticker_configs(series_id, is_deleted)`、`canvas_sets(series_id, is_deleted)`、`canvas_instances(canvas_set_id, is_deleted, is_active)` 与 `shop_items(item_type, target_id)`，重复启动 MUST NOT 报错或重复建索引。

#### Scenario: 旧库启动后自动补齐资产索引
- **WHEN** 服务端连接一个尚不存在上述索引的运行中 SQLite 数据库并完成启动迁移时
- **THEN** 4 条索引 SHALL 全部存在，且再次重启不产生任何错误或重复索引。

#### Scenario: 按系列批量查询命中索引
- **WHEN** 系统按 `series_id` 集合批量查询未删除的贴纸或画布套件时
- **THEN** 查询计划 SHALL 使用上述关联索引而非对资产表做全表扫描。

### Requirement: 同步数据库只读热路径不阻塞事件循环
系统 MUST 保证内部仅使用同步数据库访问、不含 `await` 的资产与合集只读接口由线程池执行，使并发请求不会因单个慢查询而全部串行等待。

#### Scenario: 并发请求合集列表与资产配置互不串行
- **WHEN** 管理端同时发起合集列表与资产配置两个只读请求，且其中一个查询耗时较长时
- **THEN** 另一个请求 SHALL 不必等待前者完成即可返回。
