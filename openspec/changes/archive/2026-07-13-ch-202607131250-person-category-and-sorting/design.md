## Context

目前客户端与服务端均只存储了扁平的人物关系信息（人物姓名、拼音简写、关系描述）。当用户积累了几十个关联人物时，写日记点选体验极差，且没有分组统计能力；多媒体和日常中记录的一次性陌生人也会污染常驻名单。为此，必须在本地及云端进行数据模型重构，并为 Android 与 Web 分别提供极佳的交互（Android 端采用独立的滑动选择页面+最近常用，Web 端采用大屏 Kanban 看板）。

## Goals / Non-Goals

**Goals:**
- 在 Room 与服务端数据库中新增分类实体，并将人物表改造成支持所属分类、自定义排序、高亮颜色与临时人标识的结构。
- 编写稳定、无损的 `MIGRATION_7_8` 数据库迁移脚本。
- 实现 Android 独立的关系人选择页（`PersonSelectScreen`），包含 5 个最近选择人置顶、分类横向滚动 Tab、拼音简写搜索、一次性临时人快速新建等功能。
- 实现所有关系人相关二级页面的平滑左右滑动（Slide）后退过渡动效。
- 实现 Android 关系人管理菜单，支持分类增删改及排序、组内成员拖动排序。
- 在 Web 端实现看板（Kanban）式管理菜单，支持跨栏拖拽改分类、左右拖拽分类排序、上下拖拽人物排序。
- 支持人物设置不同的突出显示颜色，在日记卡片与详情页中适配多彩 Chip 展示。
- **关系描述快捷录入**：支持自由文本输入，并在输入框下方提供一键填写的常用关系建议词气泡。

**Non-Goals:**
- 支持无限多层级的嵌套分类（本需求仅支持一层分类结构）。
- 更改日记本身的同步基准协议（仅做外键和新增属性的同步兼容扩展）。

## Decisions

### 1. 数据库模型扩展 (Android Room)

#### 1.1 新增分类实体 `PersonCategoryEntity`
```kotlin
@Entity(tableName = "person_categories")
data class PersonCategoryEntity(
    @PrimaryKey val uuid: String,
    val name: String,
    val sortOrder: Int,            // 自定义顺序
    val createdAt: String,
    val isDeleted: Boolean = false
)
```

#### 1.2 升级人物实体 `PersonEntity`
```kotlin
@Entity(tableName = "persons")
data class PersonEntity(
    @PrimaryKey val uuid: String,
    val name: String,
    val abbreviation: String,
    val categoryUuid: String?,     // 关联分类 UUID，为 null 代表未分类
    val relationship: String?,     // 保留原关系属性（自由输入文本）
    val sortOrder: Int,            // 分类内部的自定义顺序
    val colorTag: String?,         // 高亮颜色标签 ("red", "green", "blue" 等)
    val isTemporary: Boolean = false, // 是否为一次性临时人物
    val createdAt: String,
    val isDeleted: Boolean = false,
    val isSynced: Boolean = false
)
```

### 2. 数据库迁移 `MIGRATION_7_8` (Android)
为了保护旧版本中已存在的 3 个关系人数据，我们需要建立如下迁移策略：
```kotlin
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // 1. 创建分类表
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `person_categories` (
                `uuid` TEXT NOT NULL, 
                `name` TEXT NOT NULL, 
                `sortOrder` INTEGER NOT NULL, 
                `createdAt` TEXT NOT NULL, 
                `isDeleted` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`uuid`)
            )
        """.trimIndent())
        
        // 2. 临时表升级 persons（SQLite 不支持直接 ALTER ADD 多个带非空约束的字段）
        db.execSQL("ALTER TABLE persons ADD COLUMN categoryUuid TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE persons ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE persons ADD COLUMN colorTag TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE persons ADD COLUMN isTemporary INTEGER NOT NULL DEFAULT 0")
    }
}
```

### 3. Android 端独立选择页面 (`PersonSelectScreen`) 交互设计

#### 3.1 导航过渡与物理后退规范
采用 Compose Navigation，配置页面左右水平滑动进退场。确保回退时统一使用平滑的左右滑动（Slide）过渡动效：
```kotlin
composable(
    route = "person_select?logUuid={logUuid}",
    enterTransition = { slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left) },
    exitTransition = { slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right) },
    popEnterTransition = { slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left) },
    popExitTransition = { slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right) }
) { ... }
```

#### 3.2 最近 5 个常用人计算逻辑
通过 Room SQL 查询最近 10 篇非删除日记中出现频率最高且未被删除、非临时的 5 个关系人 UUID：
```sql
SELECT p.* FROM persons p
INNER JOIN log_person_cross_ref ref ON p.uuid = ref.personUuid
INNER JOIN logs l ON ref.logUuid = l.uuid
WHERE p.isDeleted = 0 AND p.isTemporary = 0 AND l.isDeleted = 0
GROUP BY p.uuid
ORDER BY MAX(l.createdAt) DESC
LIMIT 5
```

#### 3.3 拼音首字母过滤
人物在输入时通过 `abbreviation` 字段进行模糊匹配。用户在输入框打字时，同时检索 `name` 和 `abbreviation`（如输入 `XM` 匹配 `name="小明", abbreviation="XM"`）。

#### 3.4 临时人物防污染与转正
- **快捷创建**：若输入的人名在库中不存在，提供“记为一次性临时人物”选项。落库时 `isTemporary = 1`。
- **关系人管理隐藏**：在“关系人管理”页面加载人物时，追加过滤 `isTemporary = 0`。
- **转正逻辑**：在选择器或日记详情中，点击临时人物 Chip 弹出卡片，允许点击“转为正式人物”，弹窗修改名字、选择分类和配色，保存时执行 `isTemporary = 0` 写入。

#### 3.5 关系描述快捷推荐与输入优化
- 在创建/编辑人物的属性弹窗中，对于关系输入框 `relationship`，程序在输入框下方提供一组常用的快捷气泡建议（Suggestions）：`["爸爸", "妈妈", "爷爷", "奶奶", "老师", "同学", "同桌", "朋友", "死党", "邻居"]`。
- UI 上使用 FlowRow 进行换行排列，当用户点击任一气泡时，该文本即刻填充到 `relationship` 的文本编辑框中。同时用户依然可以通过软键盘对该文本进行任意的二次修改，以保障最大表达灵活性与输入高效率。

### 4. 排序重计逻辑 (Android & Web)
为防止拖拽排序出现顺序冲突，采用“绝对编号覆盖”方案。
- 在管理页面中，当用户拖动某一项完成排序后：
  1. 获取当前页面显示的最新有序 List（分类列表或某分类内人物列表）。
  2. 遍历该 List，将其在列表中的物理索引 `0, 1, 2, ..., N` 分别赋值给对应实体的 `sortOrder`。
  3. 通过 Room 的 `@Update` 接口（或 Web 端批量保存 API）执行事务级的批量更新入库。

### 5. Web 端多栏 Kanban 看板交互设计
- **布局**：一栏对应一个分类。最右侧固定一栏“未分类”（`categoryUuid = null` 的正式人物）及“临时人物”折叠区。
- **拖拽**：
  - 基于成熟的 Dnd（如 HTML5 原生或前端框架 dnd 库），将人物卡片从 A 栏拖入 B 栏时，触发 API 更新其 `categoryUuid = B_UUID`。
  - 在栏内上下拖动，重新计算该栏内所有人物的 `sortOrder` 并保存。
  - 在横向上拖动栏头部，重新计算所有分类的 `sortOrder` 并保存。

### 6. 配色规范设计 (Color Theme)
设计 6 种符合 DinoRoar 应用氛围的恐龙主题糖果色盘：
- **霸王红 (Dino Red)**: 背景 `#FFEBEE`，文字/图标 `#D32F2F`
- **副栉黄 (Dino Yellow)**: 背景 `#FFFDE7`，文字/图标 `#FBC02D`
- **三角绿 (Dino Green)**: 背景 `#E8F5E9`，文字/图标 `#388E3C`
- **翼龙蓝 (Dino Blue)**: 背景 `#E3F2FD`，文字/图标 `#1976D2`
- **雷龙紫 (Dino Purple)**: 背景 `#F3E5F5`，文字/图标 `#7B1FA2`
- **路人灰 (Dino Gray - 临时人物专用)**: 背景 `#F5F5F5`，文字/图标 `#616161`

在 Compose 与 CSS 中统一将 `colorTag`（如 `"red"`, `"blue"`, `"gray"`）映射为上述配置进行 Chip 渲染。

## Risks / Trade-offs

*   **[Risk] 排序批量更新在高延迟网络下的 Web 端同步冲突**
    *   *Mitigation*：Web 端在拖动排序时加入 Loading 遮罩，或者采用乐观更新（Optimistic Update）机制。在完成排序后，向后端发送有序 UUID 数组，由后端在事务中安全更新 `sortOrder` 并上报最新的版本号以触发同步。
*   **[Risk] 临时人物在多设备间的同步开销**
    *   *Mitigation*：由于临时人物数量可能较多且不显示在管理端，同步时他们需要同步到云端以保证多端日记显示一致，但我们在本地清理旧日记附件时，可以对无任何日记引用的“僵尸临时人物”进行物理删除，避免本地数据库无限膨胀。
