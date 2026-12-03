## Why

用户在 Web 端停用了关系人或关系人的分类后，在 Android 端写日记选择关系人时，仍然能看到停用的分类或属于停用分类的关系人。
经过深入分析，根本原因在于：
1. 关系人分类实体 `PersonCategoryEntity` 缺乏 `isSynced` 状态标记，导致 Android 客户端在每次同步时都会将本地全部未删除分类通过 `categories` 列表全量上报给服务端。
2. 服务端在收到客户端上报的 `categories` 列表后，因数据默认未删除（`is_deleted = false`），会将数据库中已被 Web 端停用的分类覆盖恢复为活跃状态（死而复生），并作为活跃分类下发给 Android 客户端写入本地 Room 数据库。
3. 同步拉取云端人物与分类时，未精确应用增量状态变更，且日记点选界面（`PersonSelectScreen`）及主页筛选面板（`MainScreenViewModel`）对已停用分类及其人员的过滤逻辑需要更周全的防御性保障。

为了保证双端数据一致性，彻底消除已停用分类和人物在日记点选时的错误透出，需要对 Android 端的分类实体增量同步机制及选人过滤进行全面改造。

## What Changes

- **实体与数据库升级**：在 `PersonCategoryEntity` 中新增 `isSynced: Boolean = false` 字段；升级 Room 数据库版本至 16，并新增 `MIGRATION_15_16` 数据库迁移脚本。
- **DAO 与 Repository 层改造**：
  - 在 `PersonDao` 中新增 `getUnsyncedCategories`、`markCategorySynced`、`markCategoriesSynced` 等未同步分类管理方法；
  - 在 `DataRepository` 中对分类的新增、更新、重新排序等操作标记 `isSynced = false`。
- **同步器逻辑重构**：
  - 改造 `RelationshipSyncer` 中的分类同步逻辑，只上报本地未同步（`isSynced = false`）的分类数据，避免全量重推导致云端已停用数据复活；
  - 准确接收云端下发的分类和人物的 `is_deleted` 字段，并同步置本地状态为已删除并标记 `isSynced = true`；
  - 确保人物同步也具备精准的双向增量同步保障。
- **UI 与 ViewModel 防御性过滤**：
  - 在 `PersonSelectScreen` 中确保左侧分类栏、全部人物、最近常用以及右侧分类内容均强制受活跃分类集合（`activeCategoryUuids`）严格约束；
  - 在 `MainScreenViewModel.sortedPersonsForFilter` 中过滤掉已停用分类下属的人物，防止筛选面板残留显示。

## Capabilities

### New Capabilities
无

### Modified Capabilities
- `person-management`: 关系人与关系人分类的双端增量同步机制及停用状态一致性，保证 Web 端停用后 Android 客户端同步及时生效且不发生反向复活，日记选人和筛选界面不再展示已停用内容。

## Impact

- **客户端代码**：
  - `data/local/Entities.kt` (实体新增字段)
  - `data/local/DinoDatabase.kt` (Room 版本升级至 16 并添加 Migration)
  - `data/local/Daos.kt` (DAO 方法扩充)
  - `data/DataRepository.kt` (分类修改标记未同步)
  - `data/sync/RelationshipSyncer.kt` (分类与人物增量同步核心重构)
  - `ui/person/PersonSelectScreen.kt` (选人界面严格防御过滤)
  - `ui/main/MainScreenViewModel.kt` (日记筛选人员列表严格过滤停用分类)
- **本地数据库**：Room 数据库由版本 15 升级至 16（通过 `ALTER TABLE person_categories ADD COLUMN isSynced INTEGER NOT NULL DEFAULT 1` 自动平滑迁移）。
- **服务端**：保持既有 `/api/categories/sync` 与 `/api/persons/sync` 接口规范，无需更改服务端代码。
