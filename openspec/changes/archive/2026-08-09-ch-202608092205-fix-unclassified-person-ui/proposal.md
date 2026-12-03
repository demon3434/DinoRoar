## Why

在目前的系统设计中，正式关系人有可能存在没有关联任何分类的情况（例如：在没有任何分类时在顶栏新增正式关系人，或者在选择日记关系人页面进行快捷正式人创建且没有分配分类）。由于关系人管理页面只根据已有的分类列表循环渲染关系人，这些“未分类”的正式关系人将在分类管理页面完全隐藏，沦为“失联”的幽灵数据，无法对其进行编辑、修改或停用操作。为了彻底消除这一缺陷，保证关系人“修改、停用、新增”操作生命周期的完整性，我们需要在管理界面对这些未分类正式人予以展示。

## What Changes

- 在 `PersonCategoryManageScreen` 中，检测是否存在 `categoryUuid == null` 且未停用的正式关系人。
- 若存在，在分类列表的自定义分类后，追加一个虚拟的“未分类”卡片板块。
- 该“未分类”卡片为只读分类（不允许编辑分类名和停用分类本身），但允许在该分类下新增人，以及编辑、停用其中的人物。
- 在 `CategorySection` 中添加针对 `UNCLASSIFIED` 虚拟分类的隐藏编辑与停用分类按钮的过滤逻辑。

## Capabilities

### New Capabilities
无

### Modified Capabilities
- person-management: 提供对未分类（无分类）正式关系人的展示与操作支持，消除管理漏洞。

## Impact

- 影响客户端文件：
  - `app/src/main/java/com/example/dinoroar/ui/person/PersonCategoryManageScreen.kt`
- 本地 Room 数据库：无表结构修改。
- 服务端：无任何修改。
