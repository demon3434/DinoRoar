## Context

参见 `proposal.md`。当前 DinoRoar 后端基于 FastAPI + SQLAlchemy + SQLite，Android 端基于 Room + SQLite。
194 正式服务器上承载了真实孩子长期记录的大量日记、照片、贴纸及能量流水数据。当前系统在 SQLite 运行时参数、流水聚合计算方式、大文本 I/O 读取以及全表扫描方面存在性能瓶颈。我们需要在代码层重构查询架构，并为 194 服务器定制专属的零停机风险数据库升级迁移方案。

## Goals / Non-Goals

**Goals:**
- 实现万级数据规模下核心读查询响应速度 < 5ms。
- 在 SQLite 连接层彻底消除高频写入下的 `database is locked` 异常。
- 保证 194 正式服务器数据库在整个升级迁移过程中零数据丢失、零损毁，且具备异常自动秒级回滚能力。
- 沉淀出一份高质量、具备行业参考价值的高性能 SQLite 架构设计与查询优化指南文档。

**Non-Goals:**
- 不替换底层存储引擎（不迁移至 MySQL / PostgreSQL，保持 SQLite 轻量嵌入式单文件优势）。
- 不破坏现有 Web 端与移动端 API 请求/响应接口契约（保持数据直传与类型对齐）。

## Decisions

### 1. SQLite 运行时参数组合策略 (PRAGMA Stack)
- **决策**：在每次连接建立时，通过 SQLAlchemy 事件监听器显式执行：
  - `PRAGMA journal_mode = WAL;`
  - `PRAGMA synchronous = NORMAL;`
  - `PRAGMA busy_timeout = 5000;`
  - `PRAGMA foreign_keys = ON;`
  并在 `create_engine` 时设置 `connect_args={"check_same_thread": False, "timeout": 15}`。
- **理由**：WAL 模式使读写互不阻塞；NORMAL 级别大幅减少磁盘同步开销且断电安全；5000ms 忙等待重试配合 15s 超时彻底杜绝瞬时锁争用报错；开启外键防止孤儿数据产生。
- **备选方案**：使用默认 Rollback Journal 或全同步 FULL（性能较慢且写锁互斥严重）。

### 2. 蛋能量流水覆盖索引与 SQL 条件聚合
- **决策**：
  - 在 `egg_energy_transactions` 建立 `(user_id, id DESC)` 覆盖索引。
  - 彻底移除 `get_user_transactions` 和 `get_admin_transactions` 中的 `all()` 内存遍历，采用 SQL `func.coalesce(func.sum(case(...)))` 单次完成今日/本周/本月/上月/本年的收支聚合。
  - 列表排序直接走自增主键 `order_by(id.desc())`。
- **理由**：自增整数主键单调递增，相比基于时间戳排序体积更小、速度更快且完美匹配 B-Tree 叶子节点物理顺序，消除临时排序（Filesort）。内存占用从几十兆降至零。

### 3. 日记大文本大字段垂直隔离 (Column Pruning)
- **决策**：日记分页列表 `list_logs` 使用 `options(defer(Log.content), defer(Log.own_thoughts))` 排除长文本，仅在获取详情 `detail/{uuid}` 时加载。
- **理由**：SQLite 页面大小通常为 4KB，长文本正文一旦超限会触发溢出页（Overflow Pages）。列表翻页若包含长正文，每次 I/O 都会读取大量无关页面。排除后，单页列表 I/O 降低 80% 以上。
- **备选方案**：物理垂直拆分为 `diaries` 与 `diary_contents` 两张表（因改动表结构涉及大量关联重写，使用 ORM `defer` 可零改动表结构达成等同的 I/O 隔离效果）。

### 4. 引入按日事实预聚合表 `daily_summary`
- **决策**：新增 `daily_summary (user_id, date_str, diary_count, energy_gained)` 表，联合唯一索引 `(user_id, date_str)`。新写日记或打卡时同步原子更新该表；首页统计、热力图优先读取此表。
- **理由**：即便用户记录 10 年，该表也仅有 3650 行，单用户每年仅 365 行，聚合计算从全表扫描变为常数级 $O(1)$。

### 5. 194 实机数据库“双重备份 + 事务前验后检 + 自动秒级回滚”升级范式
- **决策**：独立脚本 `scripts/migrate_194_db.py`：
  1. 暂停后端容器；
  2. 冷备打包 `/opt/docker/dinoroar/data/` 为 `tar.gz`，同时复制独立快照 `.db`；
  3. 执行 `PRAGMA integrity_check` 与核心表行数统计；
  4. 开启显式事务 `BEGIN TRANSACTION`，创建索引与 `daily_summary` 表，回填历史数据；
  5. 重新核验 `integrity_check` 与行数必须 100% 对齐；
  6. 异常时自动复制备份文件还原并启动容器。
- **理由**：孩子的数据是无价资产，此范式可确保在任何网络中断或 DDL 语法异常时绝对不丢数据。

## Risks / Trade-offs

- **[Risk]** 194 数据库若正在有客户端并发写入时迁移可能产生数据冲突。
  - **Mitigation**：脚本第一步即通过 `docker compose stop app` 安全暂停容器，强制 SQLite 将 WAL checkpoint 到主 db 文件中，在静态一致性状态下执行备份与迁移。
- **[Risk]** 历史日记若日期格式存在脏数据可能导致 `daily_summary` 回填日期截取失败。
  - **Mitigation**：回填 SQL 采用 `substr(incident_date, 1, 10)`，并结合 `COALESCE` 兜底保护；迁移前后校验核心表行数前后一致。

## Migration Plan

1. **测试机演练**：先通过 `sync_194_to_186.py` 同步数据至 186，在 186 测试环境运行迁移脚本与部署新版代码进行全量功能验证。
2. **正式机迁移**：在 194 服务器上执行 `python scripts/migrate_194_db.py`（耗时约 5~8 秒）。
3. **部署新版应用**：构建并部署包含优化代码的新版镜像，启动新容器无缝接入已升级的数据库。
