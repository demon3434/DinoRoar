## Why

在当前 Android 客户端的日记列表页面（`DiaryListTab`）中，用户向下滑动列表时存在显著的“一卡一卡”（帧率急剧下降、微卡顿和视觉跳动）现象。
经代码与运行时机理排查，卡顿根源为多项设计与实现缺陷并发导致：
1. `LazyColumn` 中的 `items` 缺失稳定唯一键（Stable Key），导致滑动回收与复用机制失效；
2. 每个日记卡片独立在 Composable 中通过 `LaunchedEffect` 开启协程监听 Room 数据库的附件 Flow，当异步查询完成时回写 State 触发二次重组，同时由于附件徽章异步出现导致卡片高度突增（Jank），引发滑动时的重新测量与滚动脱节；
3. 存在无意义的客户端“内存伪分页”（`pageSize = 10`），当滑到第 10 项底部时通过指示器触发分页扩容，导致外层页面全量重组；
4. 卡片内高频执行反射查找资源（`getIdentifier`）、反复反序列化 SharedPreferences（`SecurePrefs`）及嵌套 `LazyRow` 等额外开销。

因此，需要针对日记列表页面进行系统性性能优化与架构治理，彻底解决滚动掉帧，恢复 60/120Hz 丝滑体验。

## What Changes

1. **LazyColumn 虚拟化复用与稳定 Key 支持**：为 `DiaryListTab` 中的 `items` 显式声明 `key = { it.log.uuid }`，彻底利用 Compose 节点复用池。
2. **彻底移除客户端内存伪分页**：移去无意义的 `pageSize` 截断逻辑以及列表底部的自动递增触发器，由 `LazyColumn` 原生高效管理可见视口。
3. **数据预聚合移入 ViewModel（架构治理）**：在 `MainScreenViewModel` 中将所有活跃附件预先按 `logUuid` 分组并转换为 `StateFlow<Map<String, List<AttachmentEntity>>>`，将贴纸配置解析移入 ViewModel，Composable 彻底变为纯渲染展示，卡片高度在首次测量时即保持恒定，消除任何运行时高度跳变。
4. **移除卡片内的反射与多余 Prefs 读取**：恐龙图片资源映射改用直接查表或常量方法，禁止使用反射 `getIdentifier`；将贴纸配置 Map 通过参数直接下发。
5. **精简卡片布局开销**：将 `DiaryLogCard` 内宽度受限的嵌套 `LazyRow` 降级为轻量的标准 `Row`，降低嵌套懒布局容器的测量和组合开销。

## Capabilities

### New Capabilities
<!-- 无新增全新顶层 capability -->

### Modified Capabilities
- `dino-android`: 优化日记列表在滑动过程中的渲染与数据流订阅机制，增加关于虚拟化稳定 Key、附件与贴纸状态预聚合、高度恒定及流畅滚动的规范要求。

## Impact

- **受影响的代码文件**：
  - `app/src/main/java/com/example/dinoroar/ui/main/components/DiaryListTab.kt`
  - `app/src/main/java/com/example/dinoroar/ui/main/components/DiaryLogCard.kt`
  - `app/src/main/java/com/example/dinoroar/ui/main/MainScreenViewModel.kt`
  - `app/src/main/java/com/example/dinoroar/ui/main/MainScreen.kt`
- **依赖与系统**：无新增依赖，符合现有 Room、Jetpack Compose 及 Kotlin Coroutines 体系；严格遵循单一职责和状态单向数据流规范。
