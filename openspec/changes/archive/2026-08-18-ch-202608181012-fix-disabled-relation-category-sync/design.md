## 上下文

系统目前支持 Web 端与 Android 客户端双端管理关系人物及其分类。在日常使用中，用户可能在 Web 端对不再常联系的人物或已经过时的分类执行“停用”。
然而，Android 端的 `PersonCategoryEntity` 在最初设计时没有包含 `isSynced` 状态位，导致 `RelationshipSyncer` 在每次同步时都会全量上报本地未删除的分类。服务端接收到全量列表后，无差别地将其反写为 `is_deleted = false`，使得 Web 端的操作被冲刷复活。同时，如果分类复活或未被有效过滤，日记选人界面（`PersonSelectScreen`）及主页日记筛选（`FilterBottomSheet`）就会展示出停用的分类及人物。

## 目标 / 非目标

**目标：**
- 将 `PersonCategoryEntity` 纳入与 `PersonEntity`、`LogEntity`、`AttachmentEntity` 一致的离线优先增量同步体系，增加 `isSynced` 支持。
- 修复 `RelationshipSyncer` 分类与人物同步逻辑：仅上报本地发生变动（`isSynced == false`）的数据；根据服务端下发结果准确更新本地删除与同步标记。
- 确保 Web 端停用分类或关系人后，Android 端执行同步即可同步停用，且不会在后续同步中错误地将其复活。
- 在写日记选择关系人界面（`PersonSelectScreen`）与日记筛选面板中严格过滤掉已停用的分类及人物。

**非目标：**
- 不更改现有服务端 HTTP 接口的 URL 与通信协议。
- 不影响日记详情中历史日记对已停用人物的名称正常反显（历史日志数据保持完整）。

## 技术决策

### 1. Room 数据库迁移方案 (Migration 15 -> 16)
在 `DinoDatabase.kt` 中添加 `MIGRATION_15_16`：
```kotlin
val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `person_categories` ADD COLUMN `isSynced` INTEGER NOT NULL DEFAULT 1")
    }
}
```
*注：现有已有分类默认置为 `isSynced = 1`，避免升级后首次同步将旧数据全量重新上报。*

### 2. DAO 与 Repository 方法扩展
- 在 `PersonDao` 中增加：
  - `getUnsyncedCategories(userId: String): List<PersonCategoryEntity>`: `SELECT * FROM person_categories WHERE (userId = :userId OR userId = '') AND isSynced = 0`
  - `markCategorySynced(uuid: String)`: `UPDATE person_categories SET isSynced = 1 WHERE uuid = :uuid`
  - `markCategoriesSynced(uuids: List<String>)`: 批量标记同步
- 在 `DataRepository` 中：
  - `insertCategory`: 设 `isSynced = false`
  - `deleteCategory`: 设 `isDeleted = true, isSynced = false`
  - `updateCategoriesOrder`: 设 `sortOrder = index, isSynced = false`

### 3. `RelationshipSyncer.kt` 重构方案
- **阶段〇（分类同步）**：
  1. 获取 `unsyncedCategories = personDao.getUnsyncedCategories(userId)`；
  2. `toSyncCategories = unsyncedCategories.filter { !it.isDeleted }`；
  3. `deletedCategoryUuids = unsyncedCategories.filter { it.isDeleted }.map { it.uuid }`；
  4. 发送 `PersonCategorySyncPayload(categories = toSyncCategories, deleted_uuids = deletedCategoryUuids)`；
  5. 收到 `activeServerCategories` 后：
     - 将本次成功上报的分类标记 `markCategorySynced`；
     - 遍历 `activeServerCategories`，写入本地 Room：`isDeleted = serverCat.is_deleted, isSynced = true`；
     - 检查本地已同步但不在云端返回列表中的分类，标记为 `isDeleted = true, isSynced = true`。
- **阶段一（关系人同步）**：
  1. 获取 `unsyncedPersons = personDao.getUnsyncedPersons(userId)`；
  2. `toSyncPersons = unsyncedPersons.filter { !it.isDeleted }`；
  3. `deletedPersonUuids = unsyncedPersons.filter { it.isDeleted }.map { it.uuid }`；
  4. 发送 `PersonSyncPayload(persons = toSyncPersons, deleted_uuids = deletedPersonUuids)`；
  5. 收到 `activeServerPersons` 后：
     - 本地标记已上报人物 `isSynced = true`；
     - 写入服务端人物至本地 Room：`isDeleted = serverPerson.is_deleted, isSynced = true`；
     - 检查本地已同步但不在云端列表的人员，设 `isDeleted = true, isSynced = true`。

### 4. UI 层的防御性过滤加固
- **`PersonSelectScreen.kt`**：
  - `activeCategoryUuids = remember(allCategories) { allCategories.filter { !it.isDeleted }.map { it.uuid }.toSet() }`
  - 针对指定分类点击展示：
    `allPersons.filter { !it.isTemporary && !it.isDeleted && it.categoryUuid == activeCategoryUuid && activeCategoryUuids.contains(it.categoryUuid) }`
- **`MainScreenViewModel.kt`**：
  - `sortedPersonsForFilter`: 在结合 `allPersons` 和 `allCategories` 时，增加 `activeCategoryUuids` 过滤，排除属于已停用分类的人物。

## 风险与折中

- **风险**：旧版本客户端本地可能存留脏数据（已被 Web 端停用但本地曾标记为活跃的分类）。
- **缓解措施**：
  升级到新版本后，首次同步虽然不会全量上报（因为迁移默认 `isSynced = 1`），但会接收服务端下发的完整全量分类与人员列表（包含 `is_deleted = true`）。`RelationshipSyncer` 会根据服务端的实际状态自动纠正并覆盖本地脏数据，将停用标记正确写入本地数据库。
