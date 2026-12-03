## Why

为了让排序操作更加直接、可视和易用，我们需要弃用上一轮引入的隐藏式“更多下拉菜单（DropdownMenu）”交互。我们将重新恢复全局一键进入“排序模式”的设计，直接在各分类卡片标题栏上平铺暴露分类的上移/下移按钮，并且在各人物条目右侧直接平铺暴露人物在分类内部的上移/下移按钮。常规状态下则保留分类原有的编辑、停用与快速加人按钮，完全满足直观、所见即所得的人机交互需求。

## What Changes

- 在 `PersonCategoryManageScreen.kt` 中：
  - 恢复全局 `isReorderMode` 开关，在顶栏放置明显的双向箭头 `SwapVert` 图标按钮；恢复页面顶部的排序模式开启提示 Banner。
  - 清理 `CategorySection` 内部的 `DropdownMenu` 下拉菜单逻辑，删除 `showMenu` 状态及 `MoreVert` 图标按钮。
  - 恢复卡片标题动作区的渲染：
    - 常规态下：平铺展示 `➕` (在此分类下新增人)、`✏️` (编辑分类)、`🚫` (停用分类) 三个图标按钮。
    - 排序态下：平铺展示该分类的 `🔼` (上移分类) 和 `🔽` (下移分类) 按钮。
  - 恢复分类内部关系人条目的渲染：
    - 排序态下：每人右侧直接平铺展示 `🔼` 和 `🔽` 按钮，用于进行内部排序。
    - 常规态下：恢复常规只读及编辑跳转指示。

## Capabilities

### New Capabilities
无

### Modified Capabilities
- person-management: 恢复直观平铺的分类与关系人双重上下移位调整功能，消除多余的隐藏菜单层级。

## Impact

- 影响客户端文件：
  - `app/src/main/java/com/example/dinoroar/ui/person/PersonCategoryManageScreen.kt`
- 数据库与服务端：无任何修改。
