## Context

目前，DinoRoar Android 客户端的日记新建与编辑页面 `LogCreateScreen` 采用在 Composable 内部声明一系列局部 `remember` 变量来保存页面状态。
然而，由于本项目的路由切换逻辑在页面退栈/被遮挡时，会把前一个页面彻底卸载，导致 Composable 树内的状态生命周期强行结束而销毁。
为补救此行为，旧设计利用全局静态 Map `mediaCacheMap` 在 `onDispose` 拦截销毁，并在挂载时执行 `LaunchedEffect(Unit)` 恢复自愈。这引起了回调更新时序上的冲突（竞态），且带来了沉重的维护成本。

## Goals / Non-Goals

**Goals:**
* 引入 `LogCreateViewModel` 用以承载大表单和多媒体列表数据，将状态生命周期从瞬时的 Compose 挂载生命周期下沉到 Activity 的 ViewModel 生命周期。
* 彻底移除全局静态 `mediaCacheMap` 临时草稿缓存。
* 彻底解决从 `PersonSelectScreen` 选择关系人返回时，由于页面尚未挂载而发生数据被旧草稿覆写抹杀的竞态。
* 完美保留原有的页面平滑左右 Slide 滑动后退视觉规范。

**Non-Goals:**
* 改变底层的自定义路由机制（`backStack` 及 `NavDisplay`）。
* 重构除了日记编辑页之外的其他页面的状态流转。

## Decisions

### 决策 1：使用 Jetpack ViewModel 托管编辑页状态
* **决策**：将页面所有可变状态（如标题、正文、恐龙心情、已选人物 UUID、录音文件、图片视频 Uri 等）移至 `LogCreateViewModel` 中。
* ** rationale**：ViewModel 长青于内存中，页面在路由切换时被卸载销毁只影响 UI 展现，不影响背后的数据。

### 决策 2：ViewModel 挂载与 Factory 实例化
* **决策**：在 `LogCreateScreen` Composable 函数中，使用 `viewModel(...)` 辅助函数（默认绑定宿主 Activity 的 ViewModelStore）来获取 ViewModel，并使用 `ViewModelProvider.Factory` 进行依赖注入实例化（传递 `DataRepository`、`SyncManager` 等依赖）。
* ** rationale**：因为 Activity 生命周期长于页面路由，以此保证从子页面返回时获取的是相同的 ViewModel 实例。

### 决策 3：基于 Session UUID 的状态隔离与自愈
* **决策**：在 ViewModel 中维护 `currentSessionUuid`，并在 UI 层以 `LaunchedEffect(sessionUuid)` 进行 `setupSession`。如果 UUID 与当前一致，保持原样；如果不一致（新进入的新建/编辑页面），则清空旧数据并重新从数据库异步载入。
* ** rationale**：确保多次出入编辑页、编辑不同日记或新建日记时状态是隔离且正确清空的。

## Risks / Trade-offs

* **[Risk] ViewModel 强引 Context 造成内存泄漏**
  * **Mitigation**：ViewModel 不持有任何 Context 引用。原来需要 `cacheDir` 存放多媒体附件的逻辑，在 `setupSession` 时通过方法参数传入 `cacheDir: File`，确保 ViewModel 只和基本 Java/Android 数据结构打交道。
* **[Risk] 进程重建或强退 App 后状态丢失**
  * **Mitigation**：这属于常态的 App 被杀行为，本阶段非 Goals。如果后续需要防范后台进程被杀，可以在 ViewModel 中结合 `SavedStateHandle` 或对 Room 数据库存入本地临时 Draft 实体。
