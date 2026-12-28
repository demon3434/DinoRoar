## ADDED Requirements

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

