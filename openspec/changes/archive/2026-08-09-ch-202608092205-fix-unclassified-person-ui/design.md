## Context

正式关系人在创建时如果分类指向为空（如在无分类时由顶栏创建或快捷选择页面创建），则其 `categoryUuid` 为 `null`。当前 `PersonCategoryManageScreen` 仅循环遍历 `allCategories` 渲染每个分类下的人员，导致这批 `categoryUuid == null` 的正式关系人无法在管理界面展示，使用户无法停用或再次编辑他们。

## Goals / Non-Goals

**Goals:**
- 在管理页面中将所有 `categoryUuid == null` 的活跃正式关系人统一归入虚拟的“未分类”卡片板块中渲染。
- 对未分类虚拟卡片的“重命名”和“停用”功能进行禁用限制。
- 支持在“未分类”板块中对其中的关系人执行“编辑”和“停用”以及“快速添加”操作。

**Non-Goals:**
- 不创建真实物理的“未分类”数据库行，完全由 UI 虚拟计算展现。
- 不影响临时路人（`isTemporary == true`）的归档折叠展现。

## Decisions

1. **未分类关系人筛选与分组**：
   在 `PersonCategoryManageScreen.kt` 的 `LazyColumn` 渲染前，通过对 `groupedPersons[null]` 进行过滤：
   ```kotlin
   val unclassifiedPersons = remember(groupedPersons) {
       groupedPersons[null]?.filter { !it.isTemporary } ?: emptyList()
   }
   ```
2. **UI 列表追加虚拟分类项**：
   在自定义分类列表下方，如果 `unclassifiedPersons` 不为空，追加一个 `item(key = "STATIC_UNCLASSIFIED")`：
   ```kotlin
   CategorySection(
       category = PersonCategoryEntity(
           uuid = "UNCLASSIFIED",
           name = "未分类",
           sortOrder = 9999,
           createdAt = ""
       ),
       persons = unclassifiedPersons,
       ...
   )
   ```
3. **卡片本身功能只读限制**：
   在 `CategorySection` 渲染中，通过 `category.uuid != "UNCLASSIFIED"` 条件将“编辑分类”及“停用分类”的 IconButton 按钮予以隐藏保护，防止对虚拟分类行做非法更新操作。

## Risks / Trade-offs

- **风险**：无物理数据库记录，未分类卡片无法支持排序（Move Up/Down）。
- **缓解**：未分类卡片本来就是个临时蓄水池卡片，其最大作用是让用户看见并重新把人归入正式分类，故不支持跨分类排序完全符合设计预期。
