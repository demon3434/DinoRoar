## 1. 运行时参数配置与模型索引扩展

- [x] 1.1 在 `backend/app/database.py` 中配置 SQLite PRAGMA 参数（`journal_mode=WAL`, `synchronous=NORMAL`, `busy_timeout=5000`, `foreign_keys=ON` 以及 `timeout=15`），并启动应用验证连接建立无异常
- [x] 1.2 在 `backend/app/models.py` 中为 `EggEnergyTransaction` 增加 `(user_id, id DESC)` 覆盖索引，并新增 `DailySummary` 模型定义与联合索引，运行模型导入脚本验证无语法错误

## 2. 蛋能量流水查询重构与 SQL 条件聚合

- [x] 2.1 重构 `backend/app/services/energy_service.py` 中的 `get_user_transactions`，彻底移除全表拉入内存的 Python 循环，使用 SQL `func.coalesce(func.sum(case(...)))` 执行今日/本周/本月/上月/本年统计，并验证单次查询响应时间 < 5ms
- [x] 2.2 在 `get_user_transactions` 中将月份与时间过滤从 `LIKE '%...'` 改造为闭开区间时间比对，并确保按 `id.desc()` 命中自增主键覆盖索引
- [x] 2.3 重构 `get_admin_transactions`，消除 `query.all()` 全表内存 SUM 计算，改用 SQL 原生条件聚合统计总收入与总支出，并验证对账汇总数值准确无误

## 3. 日记大文本 I/O 隔离与范围检索优化

- [x] 3.1 在 `backend/app/routers/logs.py` 的 `list_logs` 列表接口中使用 `options(defer(Log.content), defer(Log.own_thoughts))` 排除长文本大字段，并在 `detail/{uuid}` 中保持全量加载，验证列表查询排除溢出页 I/O 开销
- [x] 3.2 将 `list_logs` 中的 `incident_date` 月度筛选从 `LIKE '%...%'` 升级为前闭后开区间比对（`>= month_start` 且 `< next_month_start`），通过日志或执行计划验证命中 B-Tree 索引
- [x] 3.3 优化 `backend/app/services/log_helpers.py` 中的 `media_log_ids` 查询，添加当前用户 `user_id` 过滤约束，杜绝扫描整库全部附件

## 4. 194 实机数据库安全迁移与回滚自动化脚本

- [x] 4.1 编写 `scripts/migrate_194_db.py` 迁移脚本，实现容器安全停止、目录全量冷备 tar.gz 打包、快照 .db 复制的双重备份流程
- [x] 4.2 在迁移脚本中集成前置 `PRAGMA integrity_check` 与核心表（users, logs, attachments, egg_energy_transactions）基准行数统计
- [x] 4.3 在显式事务内编排增量 DDL 脚本（创建新覆盖索引、初始化 `daily_summary` 表）以及从现有日记回填历史统计的 Backfill SQL 逻辑
- [x] 4.4 编写迁移后完整性复验与行数 100% 对齐校验逻辑，实现异常时自动复制备份还原数据库并重启容器的原样安全回滚

## 5. 高性能 SQLite 数据库实战架构技术文档

- [x] 5.1 在 `docs/sqlite_high_performance_guide.md` 撰写《DinoRoar 高性能 SQLite 数据库架构与查询优化指南》，系统总结应对未来海量数据与大字段的毫秒级查询架构方法
- [x] 5.2 在文档中详细梳理 PRAGMA 核心组合、自增主键游标分页、大字段溢出页原理与 ORM 列裁剪、按日预聚合设计以及生产环境零损毁迁移范式，排版规范精美，确保具有高质量参考价值并适合发布至 GitHub

## 6. 综合测试与端到端验证

- [x] 6.1 运行后端现有单元测试与端到端测试，验证优化后日记、签到与蛋能量账本全部功能正常
- [x] 6.2 检查修改的 Python 文件行数（单个不超过 500 行）与架构分层规范，确保代码整洁高质量
