## 1. 数据库与实体类改造

- [x] 1.1 修改 `Entities.kt` 中的 `LogEntity` 结构（移除 scolder、errorIndex、fireLevel 字段，并新增 `updatedAt` 字段）。
- [x] 1.2 在 `Entities.kt` 中新增关系人物实体类 `PersonEntity`。
- [x] 1.3 在 `Entities.kt` 中新增多对多交叉引用实体类 `LogPersonCrossRef`。
- [x] 1.4 在 `DinoDatabase.kt` 中将数据库版本升级为 2，注册新实体 `PersonEntity` 与 `LogPersonCrossRef`。
- [x] 1.5 在 `DinoDatabase.kt` 中编写数据库从版本 1 升级到 2 的 Migration 迁移脚本，使用临时表逻辑保存现有日志。

## 2. 数据访问对象与仓库层重构

- [x] 2.1 修改 `Daos.kt` 中的 `LogDao`：实现与 `LogEntity` 结构对应的日志插入与更新。
- [x] 2.2 在 `Daos.kt` 中新增 `PersonDao`，支持插入、查询全部人物、查询未同步人物。
- [x] 2.3 在 `Daos.kt` 中新增 `LogPersonDao`，支持维护和查询日志与人物的交叉引用关联（CrossRef）。
- [x] 2.4 修改 `DataRepository.kt`：暴露 `allPersons` 和 `getPersonsForLog` 方法，实现日志写入与人物关联写入的数据库事务。

## 3. 网络接口与数据同步逻辑重构

- [x] 3.1 在 `DinoApiService.kt` 中重构日志同步的数据模型 `LogCreate` 和 `LogResponse`，移除被批评字段，添加 `updated_at` 和 `person_uuids` 字段。
- [x] 3.2 在 `DinoApiService.kt` 中新增人物同步接口所需的 `PersonSyncPayload` 和 `PersonResponse`，并声明 `syncPersons` 接口。
- [x] 3.3 修改 `SyncManager.kt`：重构同步流程为双阶段，第一阶段增量同步关系人物库，第二阶段增量同步日志库。
- [x] 3.4 在 `SyncManager.kt` 中实现日志 LWW 冲突合并机制，支持更新本地日志并更新对应的多对多关联关系。

## 4. Compose UI 视图与体验改造

- [x] 4.1 修改 `LogCreateScreen.kt`：替换旧的心情与批评人打星控件，改为 11 档童趣心情卡片。
- [x] 4.2 在 `LogCreateScreen.kt` 中增加关联人物多选复选框列表，支持快捷弹窗新建关系人物。
- [x] 4.3 改造 `LogCreateScreen.kt` 满足日志编辑模式，支持传入已有日志 UUID 并反填数据和关联人，点击保存时更新 `updatedAt` 时间戳。
- [x] 4.4 修改 `MainScreen.kt`：添加横向滚动筛选条，支持过滤关联人日志；修改日志卡片隐藏火苗爪印，展示关联人胶囊。
- [x] 4.5 升级 `Components.kt`：更新 `MoodChart` 统计图表，使其适配 11 档童趣心情分值的彩色过渡折线。
