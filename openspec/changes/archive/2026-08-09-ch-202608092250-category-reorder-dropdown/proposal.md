## Why

上一轮修改中我们移除了全局顶栏的排序开关，代之以针对单个卡片的局部人员排序。但这导致“分类之间的顺序调整”功能缺失。为了在支持分类排序的同时避免以往全局大排序模式带来的界面杂乱与视觉污染，我们重新设计了卡片的标题栏交互：将分类卡片的“重命名”、“停用”、“上移”、“下移”及“人员排序”整合到一个优雅的“更多”下拉菜单中。这不仅保证了所有维度排序功能的完整性，也让界面在视觉上达到了极致的简洁。

## What Changes

- 在 `PersonCategoryManageScreen.kt` 中，将 `CategorySection` 卡片右上角平铺的“编辑分类” `Edit` 图标和“停用分类” `Block` 图标移除，合并为一个“更多选项” `⋮` 图标按钮。
- 点击 `⋮` 时弹出 `DropdownMenu` 下拉菜单，包含：
  1. ✏️ 重命名分类
  2. 🚫 停用分类
  3. 🔼 上移分类 (在 `index > 0` 时启用)
  4. 🔽 下移分类 (在 `index < totalCategories - 1` 时启用)
  5. ↕️ 调整人物顺序 (点击后将 `reorderingCategoryUuid` 设为当前 UUID 开启局部人员排序)
- 这样用户既能快速调整分类顺序，又能在需要时一键激活局部成员排序，实现全功能覆盖。

## Capabilities

### New Capabilities
无

### Modified Capabilities
- person-management: 优化分类与关系人的排序逻辑，通过卡片下拉功能菜单（DropdownMenu）统一管理分类层级的位移和关系人层级的局部激活。

## Impact

- 影响客户端文件：
  - `app/src/main/java/com/example/dinoroar/ui/person/PersonCategoryManageScreen.kt`
- 数据库与服务端：无任何结构性修改。
