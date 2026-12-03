## Why

当前的日记编辑页 `LogCreateScreen` 存在明显的架构缺陷：其状态完全在 Composable 内部使用 `remember` 声明，而在页面跳转或切换路由时（例如跳转到关系人选择页面），由于路由会卸载该页面，这些状态会被全部销毁。为了保存和恢复这些状态，代码中引入了全局的 `mediaCacheMap` 以及复杂的 `LaunchedEffect(Unit)` / `DisposableEffect(Unit)` 进行草稿的“自愈”。
这引发了以下核心问题：
1. **多源竞态（时序竞态）**：外部回调（如 `onPersonsSelected`）触发的写入与页面的 `onDispose` 销毁写入以及 Room 数据加载，在毫秒级时序上会冲突，导致关系人修改失效。
2. **极高的心智与开发负担**：任何新增日记属性，都需要在“定义 remember、初次加载、暂存草稿、加载草稿、清空草稿”这 5 处地方同步编写和维护代码，漏写一处即发生 Bug。

为了彻底解决这一痛点，需要将编辑大表单的状态下沉至 Jetpack ViewModel 中托管，让状态生命周期与宿主 Activity 绑定，实现真正的“单事实源（SSOT）”。

## What Changes

* **[NEW] 引入 `LogCreateViewModel`**：托管日记编辑页的所有状态（如标题、内容、多媒体附件列表、已选人物等）及数据的初始化异步加载，使其在页面重构/重新挂载时天然保持。
* **[MODIFY] 重构 `LogCreateScreen.kt`**：
  * 引入并绑定 `LogCreateViewModel`，将原有的 Composable 内部 `remember` 变量全面代理/替换为 ViewModel 的属性存取。
  * 彻底移除 `mediaCacheMap` 以及所有相关的 `LaunchedEffect` 与 `DisposableEffect` 状态备份与恢复代码。
  * 简化关系人选择完毕后的回调逻辑，直接在回调中修改 ViewModel 状态。
  * 统一在保存成功或用户在物理后退/返回键弹窗中确认放弃修改时，显式调用 ViewModel 重置清理 Session。

## Capabilities

### New Capabilities
<!-- Capabilities being introduced. -->
无

### Modified Capabilities
<!-- Existing capabilities whose REQUIREMENTS are changing. -->
- `dino-android`: 增强日记本地数据暂存与编辑状态管理规范，明确其需由 ViewModel 统一托管单事实源。

## Impact

* **影响文件**：
  * `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt`：重构其状态机制。
* **新增文件**：
  * `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateViewModel.kt`：用于状态持久与业务逻辑封装。
