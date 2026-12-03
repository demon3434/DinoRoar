## Context

当前系统是一个注重“被批评日志”收集和分析的 DinoRoar Android 客户端。根据需求变更，我们将该系统转变为“心情与有趣事件记录为主”的童趣心情日记软件，旨在减少记录阻力、增强正向激励。为此，我们需要移除负面的日志评分与批评者字段，以 11 档童趣心情取而代之；同时，引入“关系人物库”概念，允许用户记录和同步人物，并在写日志时关联多个人物。

## Goals / Non-Goals

**Goals:**
- **重构本地数据库**：升级 SQLite 数据库至版本 2，移除 logs 表中批评相关字段，添加 `updatedAt`。新建 `persons` 人物表以及 `log_person_cross_ref` 交叉引用表以支持多对多关联。
- **重构同步协议**：修改日志同步格式，支持 `updated_at` 时间戳和 `person_uuids` 字段，并在同步时执行 LWW（最后写入胜出）冲突合并。
- **新增人物同步**：设计并实现关系人物库的同步接口 `POST /api/persons/sync` 及其增量双向同步。
- **重构 UI 界面**：
  - `LogCreateScreen`：重新设计心情点选（11 档恐龙心情）、添加人物关联组件（多选 + 新建人物快捷弹窗），适配日志编辑模式并能回显已有关联人。
  - `MainScreen`：增加人物过滤横条，卡片展示关联人胶囊。
  - `Components`：将折线图转换为 11 档童趣心情的多彩曲线图。

**Non-Goals:**
- 不涉及后台管理系统（Web 端）的页面开发，仅实现与最新服务端接口协议的对接。
- 不修改原有的局域网 mDNS 自动发现机制和九宫格解锁逻辑。

## Decisions

### 1. 数据库升级方案与 Migration
- **Decision**: 使用临时表迁移 logs 数据，并将数据库 version 升级为 2。
- **Rationale**: SQLite 不支持直接 DROP COLUMN。必须新建临时表 `logs_new`，从旧表中复制除了 `scolder`, `fireLevel`, `errorIndex` 外的其他字段，再删除旧表并重命名新表。
- **Alternative**: 不修改 logs 表结构、仅废弃不用旧字段。但这会造成垃圾字段遗留，增加未来数据维护和调试的混乱。因此选择彻底迁移升级。

### 2. 多对多关联在 Room 中的实现与 DataRepository 的事务处理
- **Decision**: 在本地使用 `LogPersonCrossRef` 表达多对多关联。而在插入/更新日志时，通过 Repository 中的数据库事务（`@Transaction`）进行“清除旧关联 + 写入新关联”的一体化原子操作。
- **Rationale**: 每次编辑日志时，关联人物可能会发生增删。先彻底删除该日志旧的所有交叉引用记录，再写入最新的关联记录，不仅逻辑清晰、利于去重，还能防止历史冗余关联数据的残留。
- **Alternative**: 在内存中做 Diff 并针对性增删。逻辑复杂，容易引入 Bug。对于少量关联人数据（一般 1-5 人），直接先删后插效率足够高，且健壮性更好。

### 3. 双阶段增量同步流程
- **Decision**: 同步时先同步人物库，再同步日志库。
- **Rationale**: 日志同步 payload 中包含关联人物的 UUID 列表 (`person_uuids`)。若不先同步人物，可能导致接收到的日志关联了本地不存在的人物。在阶段一同步人物库可确保本地拥有所有最新的人物定义。

### 4. 冲突合并规则 (LWW)
- **Decision**: 使用 `updated_at` 进行最后写入胜出合并。
- **Rationale**: 孩子或家长可能会在不同客户端/离线状态下编辑同一个日志。比较 ISO-8601 时间戳，服务端/客户端中时间戳较新者获胜。若服务端更新，客户端用服务端的更新本地；若本地较新，同步上报即可。

## Risks / Trade-offs

- **[Risk] 数据库迁移失败导致历史日志丢失**  
  *Mitigation*: 在 `Migration` 的 SQL 中，必须确保 `logs_new` 表字段类型与 `logs` 严格一致，使用 Room 架构检测 `migration` 并在迁移时将原数据安全 insert。
- **[Risk] 编辑时关联人更新未保存**  
  *Mitigation*: 保存日志的 insert 逻辑需由 Repository 层统一包装为 `@Transaction` 块。确保 logs 写入成功与 cross ref 写入成功具有原子性，任一失败则全部回滚。
