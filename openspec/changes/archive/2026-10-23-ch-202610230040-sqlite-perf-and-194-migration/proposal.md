## Why

随着 DinoRoar 长期运行，日记篇数与蛋能量流水预计将累积至数万至数十万条。当前系统在 SQLite 运行时参数（缺少 busy_timeout 与 synchronous=NORMAL）、能量流水统计（在 Python 内存中对全表遍历计算）、日记列表查询（未隔离正文大字段且日期使用 LIKE 模糊匹配）以及首页聚合（全量扫描 attachments 表）等方面存在明显性能瓶颈。为了在未来 5~10 年数据规模下仍能实现 < 5ms 的极速查询响应，并对 194 正式服务器上存储的孩子珍贵历史心血数据进行绝对安全的无损平滑迁移，特提出本次架构优化与专项迁移方案。

## What Changes

- **SQLite 运行时核心参数调优**：开启 WAL 模式、配置 `PRAGMA synchronous = NORMAL;`、`PRAGMA busy_timeout = 5000;`、`PRAGMA foreign_keys = ON;` 以及连接池 `timeout = 15`，消除高频并发写锁冲突与提升磁盘 I/O 吞吐。
- **蛋能量流水查询重构与覆盖索引**：为 `egg_energy_transactions` 增加 `(user_id, id DESC)` 覆盖索引；移除列表接口在 Python 内存全量拉取的反模式，下沉为 SQL 条件聚合；支持基于自增主键游标的毫秒级分页。
- **日记大字段 I/O 隔离与区间时间索引**：列表查询排除 `content` 与 `own_thoughts` 正文大文本字段（避免 SQLite 溢出页 Overflow Pages 磁盘 I/O 开销），仅在单篇详情页加载；将日记与流水的日期检索从 `LIKE '%...%'` 升级为前闭后开区间数值/时间比对，精准命中 B-Tree 索引。
- **引入按日预聚合事实表 `daily_summary`**：维护按天汇总的日记篇数与能量获取量，单表全年仅 365 行，消除首页统计指标与热力图的全表 COUNT/SUM 扫描。
- **194 实机数据库无损迁移与自动化升级脚本**：开发独立运维工具 `scripts/migrate_194_db.py`，执行“停止容器 -> 双重冷热快照备份 -> 完整性与行数前置校验 -> 事务执行加法 DDL 与数据历史回填 -> 行数 100% 对齐校验 -> 容器重启（异常秒级原样回滚）”，确保孩子数据零损毁、用户完全无感。
- **输出高性能 SQLite 数据库实战架构技术文档**：在 `docs/sqlite_high_performance_guide.md` 总结应对数据暴涨与大字段的毫秒级查询设计指南，作为优秀工程范本供开发者参考并同步至 GitHub。

## Capabilities

### New Capabilities
- `database-performance-and-migration`: 覆盖 SQLite 运行时优化、大字段隔离、覆盖索引、预聚合表架构设计、194 实机数据无损迁移脚本与技术文档规范。

### Modified Capabilities
（无需求层破坏性修改，现有 API 响应结构向下兼容）

## Impact

- **受影响代码**：
  - `backend/app/database.py`：PRAGMA 与连接参数设置
  - `backend/app/models.py`：增加覆盖索引与 `DailySummary` 模型
  - `backend/app/services/energy_service.py`：流水聚合与分页重构
  - `backend/app/routers/logs.py` 与 `log_helpers.py`：大字段延迟加载、日期区间查询、附件过滤边界约束
  - `scripts/migrate_194_db.py`：新增 194 实机无损迁移脚本
  - `docs/sqlite_high_performance_guide.md`：新增技术指导文档
- **系统安全性**：通过双重备份与校验回滚机制，194 数据库历史数据零风险。
