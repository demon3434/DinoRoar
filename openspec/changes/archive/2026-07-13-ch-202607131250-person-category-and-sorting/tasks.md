## 1. 数据库与数据模型适配

- [ ] 1.1 修改 Android 端 `Entities.kt`：
  - 新增 `PersonCategoryEntity` 分类实体
  - 在 `PersonEntity` 中增加 `categoryUuid: String?`、`sortOrder: Int`、`colorTag: String?`、`isTemporary: Boolean` 属性
- [ ] 1.2 修改 Android 端 `DinoDatabase.kt`：
  - 将 `PersonCategoryEntity` 注册进 `@Database`
  - 编写 `MIGRATION_7_8` 版本迁移脚本以升级 `persons` 表并新增 `person_categories` 表
- [ ] 1.3 修改 Android 端 `Daos.kt`：
  - 在 `PersonDao` 中增加对分类（Category）的增删改查操作
  - 更新查询接口，在获取正式关系人时过滤 `isTemporary = 0`，并按 `sortOrder` 升序排列
- [ ] 1.4 修改 Android 端 `DataRepository.kt`：
  - 封装分类管理的数据存取方法
  - 封装批量更新分类及人物 `sortOrder` 的事务方法

## 2. 独立关系人选择页面 (`PersonSelectScreen`) 开发

- [ ] 2.1 声明 `PersonSelectScreen` 的导航路由及 Slide Transitions 进退场动画
- [ ] 2.2 实现 `PersonSelectScreen` 顶部的“最近选择（5人）”列表，编写 Room SQL 动态查询该统计数据
- [ ] 2.3 开发分类横向滚动 Tab 栏，展示由用户自定义排序的正式分类，支持“全部”与“未分类”兜底
- [ ] 2.4 在 `PersonSelectScreen` 实现输入框，支持根据姓名及拼音首字母（`abbreviation`）过滤人物
- [ ] 2.5 在独立页面中提供“记为一次性临时人物”快速新增入口，直接落库并分配灰色 tag

## 3. 关系人分类管理菜单升级

- [ ] 3.1 创建“分类管理”二级页面，注册 Slide 左右滑动导航动效
- [ ] 3.2 渲染“分类 - 人物”层级列表，支持分类的新增、重命名和删除（删除分类时将其下属人物设为未分类）
- [ ] 3.3 在 Compose 中利用带拖拽功能的 LazyColumn 实现：
  - 分类横向/纵向重新排序并批量更新 `sortOrder`
  - 某分类内部人物的纵向拖动排序并批量更新 `sortOrder`
- [ ] 3.4 完善“人物编辑属性”弹窗：
  - 增加分类下拉切换
  - 提供高亮颜色调色盘（6色）
  - 关系描述输入框下方增设常用快捷推荐气泡（如 爸爸、妈妈、同桌 等），点击一键填充
- [ ] 3.5 在管理页或选择器中实现“临时人物转正”功能，修改其 `isTemporary = false` 并允许选择分类与配色

## 4. 日记编辑端与展示端配色适配

- [ ] 4.1 修改日记编辑页面 `LogCreateScreen.kt`，点击“关联人物”跳转到独立的 `PersonSelectScreen`，返回时接收选中的人物 UUID 集合
- [ ] 4.2 定义恐龙配色主题库映射（背景与文本的前景色），在 `DiaryLogCard`（列表卡片）和 `LogDetailScreen`（详情页）中对关联的人物 Chip 根据其 `colorTag` 进行多彩高亮渲染
- [ ] 4.3 修改主页筛选 Chips 栏，使其展示按照自定义分类和自定义顺序排列的关系人物

## 5. 后端同步 API 与 Web 看板看板重构

- [ ] 5.1 修改后端 `models.py` 与同步数据模型（Pydantic Schema），适配新增的分类表及人物表的 `category_uuid`, `sort_order`, `color_tag`, `is_temporary` 等属性
- [ ] 5.2 升级服务端同步处理器（LWW 算法部分），确保在多设备同步时能妥善处理分类的防冲突合并与物理排序合并
- [ ] 5.3 在 Web 管理端重构关系人页面为看板（Kanban）式三栏/多栏布局
- [ ] 5.4 基于 Drag and Drop 实现 Web 端人物卡片的跨分类栏拖动排序、横向分类栏拖动排序，并保存至后端
