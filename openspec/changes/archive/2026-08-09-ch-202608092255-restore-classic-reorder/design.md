## Context

用户需要分类和人员都拥有直接平铺的上下移动按钮进行排序，废除多余的 DropdownMenu 二级菜单，保持交互的最简与所见即所得。

## Goals / Non-Goals

**Goals:**
- 恢复顶栏全局排序状态开关 `isReorderMode`。
- 在 `isReorderMode` 激活时，各分类卡片头部右侧直接平铺展示该分类的“上移”与“下移”按钮。
- 在 `isReorderMode` 激活时，各人物条目右侧直接平铺展示该人物在分类内部的“上移”与“下移”按钮。
- 移除下拉更多菜单 `DropdownMenu`。

## Decisions

1. **状态恢复与切换**：
   - 重新声明全局变量：
     ```kotlin
     var isReorderMode by remember { mutableStateOf(false) }
     ```
   - 在 TopAppBar 中恢复 `SwapVert` 图标排序切换 IconButton。
   - 在 LazyColumn 列表上方恢复提示 Banner 提示：
     ```kotlin
     if (isReorderMode) {
         Surface(...) { Text("💡 排序模式已开启：使用右侧的 ▲ / ▼ 气泡微调分类和人物的顺序吧！") }
     }
     ```
2. **CategorySection 输入签名简化**：
   - 移除了上一轮添加的 `onToggleReorderMode`。
   - 传入的参数中，`isReorderMode` 为全局的 `isReorderMode` 状态。
3. **按钮平铺渲染**：
   - 分类卡片标题动作栏：
     ```kotlin
     if (isReorderMode) {
         Row {
             IconButton(onClick = onMoveCategoryUp, enabled = index > 0) { ... }
             IconButton(onClick = onMoveCategoryDown, enabled = index < totalCategories - 1) { ... }
         }
     } else {
         Row {
             IconButton(onClick = onAddPersonToCategory) { ... }
             IconButton(onClick = onEditCategory) { ... }
             IconButton(onClick = onDeleteCategory) { ... }
         }
     }
     ```
   - 关系人条目右侧：
     ```kotlin
     if (isReorderMode) {
         Row {
             IconButton(onClick = { onMovePersonUp(personIndex) }, enabled = personIndex > 0) { ... }
             IconButton(onClick = { onMovePersonDown(personIndex) }, enabled = personIndex < persons.size - 1) { ... }
         }
     } else {
         // 常规停用与编辑跳转按钮
     }
     ```

## Risks / Trade-offs

- **优点**：直接平铺的按钮交互完全消除了用户找不到入口或操作繁杂的疑虑，直观性达到最高。代码结构完全回到了先前的经典可靠架构，稳定性好。
