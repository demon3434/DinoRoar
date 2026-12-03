## 1. 数据库与数据层改造

- [x] 1.1 修改 `Entities.kt`：在 `PersonCategoryEntity` 中增加 `val isSynced: Boolean = false` 字段。
- [x] 1.2 修改 `DinoDatabase.kt`：将数据库版本从 15 升级为 16，并编写 `MIGRATION_15_16` 添加 `isSynced` 列（默认值为 1）。
- [x] 1.3 扩充 `Daos.kt`：在 `PersonDao` 中增加 `getUnsyncedCategories`、`markCategorySynced`、`markCategoriesSynced`、`softDeleteCategoryWithSync` 等 DAO 查询方法。
- [x] 1.4 修改 `DataRepository.kt`：在分类的新增、编辑、删除、排序等方法中正确设置 `isSynced = false`。

## 2. 同步器重构

- [x] 2.1 重构 `RelationshipSyncer.kt` 的分类同步阶段：仅查询并上传 `isSynced == false` 的本地分类（活跃项进 `categories`，删除项进 `deleted_uuids`）。
- [x] 2.2 重构 `RelationshipSyncer.kt` 的下发写入逻辑：精准消费服务端返回的 `is_deleted`，将服务端分类和人物实体写入 Room 时均设置 `isSynced = true`，并对缺失项标记 `isDeleted = true, isSynced = true`。

## 3. UI 与 ViewModel 防御性过滤

- [x] 3.1 检查并强化 `PersonSelectScreen.kt`：确保点击各分类、全部、最近常用以及全局搜索时均严格过滤 `activeCategoryUuids` 与 `!it.isDeleted`。
- [x] 3.2 优化 `MainScreenViewModel.kt`：在 `sortedPersonsForFilter` 中剔除已停用分类下属的人物。

## 4. 验证与构建

- [x] 4.1 编译 Android 工程，确保 Kotlin 编译及 Room 迁移无报错。
- [x] 4.2 验证 Web 端停用分类/人物后，Android 端触发同步能准确同步停用，且不发生反向复活。
- [x] 4.3 验证写日记选择关系人界面及主页筛选面板不显示停用分类及人员。
