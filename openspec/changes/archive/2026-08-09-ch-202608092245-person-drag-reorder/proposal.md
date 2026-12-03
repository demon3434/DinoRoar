## Why

目前客户端的人物排序依赖于顶栏“全局排序模式”双向箭头按钮的点击。当开启时，所有分类卡片以及卡片下的人员条目均会展示繁琐的上下箭头，不但操作不够直观（缺乏明确的中文入口），且会对整个管理页产生较强的视觉负荷。为了带给用户更加现代和高级的微动效体验，我们需要实现方案二“长按拖拽排序”，使用户可以直接在卡片内部通过手势自由调整人物的先后顺序。

## What Changes

- 在 `PersonCategoryManageScreen.kt` 的自定义分类下，每个人物条目右侧增加一个常驻或处于拖拽激活态的排序手柄图标 `⠿` (Icons.Default.DragHandle)。
- 移除目前全局顶栏上的 `isReorderMode` 双向箭头排序开关，改为卡片内完全的手势或局部的流畅长按触发交互。
- 引入支持分类内人物拖动交换的手势处理逻辑（或在非全局模式下引入单卡片编辑排序模式），并基于 `repository.updatePersonsOrder` 事务批量更新写入数据库和同步给云端。

## Capabilities

### New Capabilities
无

### Modified Capabilities
- person-management: 优化分类内部关系人的排序人机交互，将传统的点击按钮上下移位升级为直观、高级的手势长按换位。

## Impact

- 影响客户端文件：
  - `app/src/main/java/com/example/dinoroar/ui/person/PersonCategoryManageScreen.kt`
- 数据库与服务端：无任何结构性修改。
