## Context

目前关系人管理页面使用全局顶栏的双向箭头触发全局排序模式。一旦开启，全部分类及其下属的人员右侧都会暴露出调整按钮，造成页面混乱，人机交互不聚焦。我们需要取消全局排序，将其下放到单个分类卡片的局部操作中。

## Goals / Non-Goals

**Goals:**
- 取消全局顶栏的全局排序模式开关。
- 在每个分类卡片标题栏右侧添加局部排序开关按钮（显示为双向箭头 `↕`）。
- 点击某分类卡片的排序按钮时，**仅该分类卡片**进入“局部排序模式”。
- 在该局部排序模式下：
  - 分类卡片标题栏隐藏 `➕` 按钮，显示“完成” `✓` 图标按钮。
  - 该分类下属的关系人条目右侧仅暴露该人物的 `▲` (上移) 和 `▼` (下移) 按钮，可直接点击交换位置并保存同步。
  - 其他分类卡片保持常规非排序状态，不受影响，确保视觉极为聚焦。

**Non-Goals:**
- 不使用复杂的 Drag & Drop 长按手势，避免手势冲突和嵌套滚动失效风险。

## Decisions

1. **废除全局 `isReorderMode`**：
   在 `PersonCategoryManageScreen` 顶栏中删除排序动作按钮及对应的全局布尔变量 `isReorderMode`。
2. **定义卡片局部排序状态**：
   在 `PersonCategoryManageScreen` 中，引入一个记录当前正在进行人员排序的分类 UUID 变量：
   ```kotlin
   var reorderingCategoryUuid by remember { mutableStateOf<String?>(null) }
   ```
3. **卡片内逻辑控制**：
   当 `reorderingCategoryUuid == category.uuid` 时，当前分类处于排序态。
   - 传给 `CategorySection` 的 `isReorderMode = true`。
   - 分类标题栏的右侧操作按钮变化：原 `➕` 按钮变为 `✓` 按钮。
   - 卡片内的点击事件接管：
     - 上移人物：
       ```kotlin
       onMovePersonUp = { personIndex ->
           coroutineScope.launch {
               val mutable = personsInCategory.toMutableList()
               val temp = mutable[personIndex]
               mutable[personIndex] = mutable[personIndex - 1]
               mutable[personIndex - 1] = temp
               repository.updatePersonsOrder(mutable)
               launch(Dispatchers.IO) { syncManager.sync() }
           }
       }
       ```
     - 下移同理。

## Risks / Trade-offs

- **权衡**：放弃了手势长按拖动，换取了绝对的运行期稳定性和极低的性能开销。局部激活箭头不仅视觉噪音为零，且逻辑异常可靠。
