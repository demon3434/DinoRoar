## MODIFIED Requirements

### Requirement: 关系人物管理与本地存储
Android 客户端必须（MUST）支持在本地 SQLite (Room) 数据库中管理“关系人物分类”（`PersonCategoryEntity`）与“关系人物”（`PersonEntity`）实体。两者均必须（MUST）包含删除状态（`isDeleted`）与同步状态（`isSynced`）。当用户在本地新增、编辑属性、调整排序或软删除分类与人物时，本地数据库必须（MUST）将相应记录的 `isSynced` 设置为 `false`。

#### Scenario: 本地修改分类顺序触发未同步状态
- **WHEN** 客户端用户在管理界面调整了分类排序
- **THEN** 本地数据库更新被调整分类的 `sortOrder` 并将其 `isSynced` 标记为 `false`

### Requirement: 关系人物数据双向增量同步
Android 客户端在触发同步时，必须（MUST）仅上报本地未同步（`isSynced == false`）的分类与人物记录；必须（MUST）根据服务端下发的最新列表，准确更新本地实体的 `isDeleted` 与 `isSynced = true` 状态。客户端绝不能（MUST NOT）无差别全量上报已有分类导致服务端已停用（`is_deleted = true`）的数据被误覆盖激活。

#### Scenario: Web 端停用分类后 Android 端同步不反向复活
- **WHEN** 用户在 Web 端停用了某个分类，随后 Android 客户端触发关系人同步
- **THEN** Android 客户端不会将该分类作为活跃新增分类上报，并且根据服务端返回的删除状态将本地该分类更新为 `isDeleted = true` 且 `isSynced = true`

### Requirement: 日记选择与筛选界面的停用数据屏蔽
Android 客户端在写日记关联关系人物（`PersonSelectScreen`）及主页筛选面板（`FilterBottomSheet`）中，必须（MUST）严格过滤已停用的分类以及归属于已停用分类的关系人物，绝不能（MUST NOT）穿透展示任何已停用内容。

#### Scenario: 写日记选择关系人时不展示已停用分类和人物
- **WHEN** 用户在写日记过程中打开关系人选择弹窗
- **THEN** 左侧分类导航及右侧人物列表仅展示当前处于活跃状态（`isDeleted == false`）的分类及属于活跃分类的人物
