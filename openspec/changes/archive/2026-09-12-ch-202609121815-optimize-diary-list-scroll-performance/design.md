## Context

当前日记列表页面 `DiaryListTab` 在向下滑动时存在明显的掉帧与视效抖动，详见 `proposal.md`。
核心问题在于 Compose 列表规范违背（无 key、伪分页频繁重组）、单项协程拉取 Room 数据库导致异步高度跳动、以及在 UI 滚动路径中存在反射查找和 SharedPreferences 反序列化。
优化重点在于将数据准备与状态聚合前置收拢至 `MainScreenViewModel`，将 Composable 还原为纯粹、高度确定性的轻量渲染组件。

## Goals / Non-Goals

**Goals:**
- **丝滑滚动体验**：彻底消除日记列表在连续滑动和惯性滚动下的掉帧卡顿，达到 60/120Hz 稳定帧率。
- **列表节点高效复用**：为 `LazyColumn` 提供全局唯一稳定的 Key（`log.uuid`）。
- **零 UI 级数据库 I/O 与确定性尺寸**：将附件按 `logUuid` 分组的映射收敛在 ViewModel 线程中完成，卡片进入视口时附件状态一次性就绪，尺寸绝对恒定。
- **去除卡片内部重度运算**：移除反射 `getIdentifier`、移除卡片内的 SharedPreferences 读写与字符串分割、将嵌套 `LazyRow` 降级为轻量 `Row`。
- **严格符合项目架构规范**：遵循 `AGENTS.md` 单一职责与 ViewModel 托管状态规范。

**Non-Goals:**
- 不变更 Room 数据库表结构、Entity 字段或数据迁移版本。
- 不改动日记卡片外部展示的视觉风格、颜色、排版及交互功能（UI 视觉完全无缝保持一致）。
- 不触及其他非卡顿页面（如首页看板、人物管理、手账商城等）。

## Decisions

### 1. 在 ViewModel 中聚合 `logAttachmentsMap` 与 `stickerConfigMap`
- **方案**：
  在 `MainScreenViewModel` 中，利用现有的 `allAttachments` 流：
  ```kotlin
  val logAttachmentsMap: StateFlow<Map<String, List<AttachmentEntity>>> = allAttachments.map { list ->
      list.filter { !it.isDeleted }.groupBy { it.logUuid }
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
  ```
  在 ViewModel 初始化或跟随配置暴露已解析的 `stickerConfigMap: Map<String, String>` 与 `serverBaseUrl: String`。
- **理由**：
  将 O(N) 的数据转换与分组放到后台计算，UI 渲染时仅需 O(1) 的 Map 查询，杜绝卡片渲染时启动数十个协程去查 Room。
- **替代方案**：
  在 Room DAO 中为 `LogWithConfig` 新增 `@Relation` 附带 `attachments`。
  *放弃理由*：多对多与一对多复合嵌套查询在大数据量下会产生额外笛卡尔积开销，且需修改数据库层实体类；在 ViewModel 进行内存 Combine 成本极低、改动纯粹且安全。

### 2. 彻底移除 `DiaryListTab` 中的客户端内存伪分页
- **方案**：
  删除 `var pageSize by remember { mutableStateOf(10) }`、`filteredLogs.take(pageSize)` 以及底部的 `LaunchedEffect(Unit) { pageSize += 10 }`。
  直接使用 `items(filteredLogs, key = { it.log.uuid })`。
- **理由**：
  `filteredLogs` 数据本就已经全量加载在内存 List 中，Compose 的 `LazyColumn` 原生已实现仅测量和绘制可见视口区域（包含 prefetch）的虚拟化能力。上层的 `pageSize` 纯属负优化，每逢 10 项扩容便强行重组整个 Tab，破坏滚动稳定性。
- **替代方案**：
  保留分页并将步长由 10 改为 50。
  *放弃理由*：治标不治本，依然会在滑动至第 50 条时引发瞬间卡顿，且增加了不必要的状态维护。

### 3. 恐龙图片资源映射杜绝反射，使用预热表或静态映射
- **方案**：
  在 `DinoHelper.kt` 中完善针对 `dinoConfig.legacyKey` 的直接映射方法或预热 Map（例如 `getDinoResourceByLegacyKey(key: String): Int`），彻底替代 `context.resources.getIdentifier(resourceName, "drawable", context.packageName)`。
- **理由**：
  Android 官方文档指出 `getIdentifier` 会进行高开销的符号表反射扫描，在列表惯性滑动时频繁调用是典型的 CPU 掉帧诱因。
- **替代方案**：
  保留反射但在内存做 LRU 缓存。
  *放弃理由*：恐龙类型总共只有 11 种预设类型，直接静态分支或静态 Map 映射代码极其清晰、耗时趋近于 0，无需引入额外的缓存复杂度。

### 4. 贴纸展示容器由 `LazyRow` 降级为标准 `Row`
- **方案**：
  在 `DiaryLogCard` 中，将宽度最大为 160dp、贴纸数量通常仅为 1~3 个的 `LazyRow` 改为 `Row(modifier = Modifier.horizontalScroll(rememberScrollState()))` 或直接 `Row`。
- **理由**：
  `LazyRow` 每一个都会初始化独立的懒布局管理系统、手势派发、子树测量。对于数量极少的内部微型组件，标准 `Row` 的创建与测量性能显著高于 `LazyRow`。

## Risks / Trade-offs

- **[风险] 内存中的 `logAttachmentsMap` 大小** → **缓解措施**：日记附件列表仅包含本地元数据实体，数千条记录的内存占用不超过几百 KB，比起原本无节制并发启动协程和数据库连接，内存和 CPU 压力反而大幅降低。
- **[风险] 贴纸配置若在运行时变更如何更新** → **缓解措施**：ViewModel 中订阅相应配置变更流，更新时自动通知 UI 刷新。
