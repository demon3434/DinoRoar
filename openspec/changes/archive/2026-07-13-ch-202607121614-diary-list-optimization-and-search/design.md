## Context

当前客户端 `MainScreen.kt` 一次性拉取并渲染所有日记，当日志多达数百条且每篇日记包含长文、多个多媒体大图/视频/音频附件时，列表的渲染开销、内存占用以及滚动的物理长度均无法承受，导致明显的流畅度下降和操作不便。同时，大量的原图视频直接保存在本地，占用了过多的手机存储空间。

此外，Web 端日记展现形式也缺乏设计，直接拉取全量同步包在前端渲染。当数据量增加，前端浏览器将因渲染过多 DOM 和解码过多图片/视频导致页面卡顿崩溃。因此需要统一在 API 层实现后端分页过滤，并在 Web 端实现经典的搜索筛选分页及详情弹窗展示。

## Goals / Non-Goals

**Goals:**
- 实现 Android 客户端日记列表卡片的轻量化改造（文本截断、媒体网格简化），提高滑动性能。
- 引入独立的 Android 日记详情页（`LogDetailScreen`），并配合平滑的水平左右划屏（Slide）出入场动效。
- 日记实体和后端同步协议新增 `title` 属性，并在 Android 列表页加入针对标题和内容的联合关键字搜索及多维过滤。
- 建立本地已同步多媒体附件的一键/自动清理策略，优化手机存储空间，并在详情页按需动态拉取或播放。
- **[NEW]** 后端新增分页筛选查询接口 `/api/logs/list`，支持传统关键字、人际关系、心情恐龙、时间区间的组合过滤。
- **[NEW]** 改造 Web 端，将原先在前端排序过滤的逻辑迁移至后端，实现经典的分页器表格/卡片展现。
- **[NEW]** 网页端列表卡片展示摘要（不超过 100 字并截断，隐藏“悄悄话”和音频视频大预览），点击后弹窗（Modal）展示完整多媒体和详细文本。

**Non-Goals:**
- 重新设计或开发底层的同步协议（仅对现有协议做 title 字段兼容扩展）。
- 重新设计多媒体的压缩算法。

## Decisions

### 1. 数据库表扩展与平滑迁移
- **设计选择**：将 `LogEntity` 的 `title` 字段定义为 `String?` 以保证旧日记的向下兼容性。
- **Android Room 迁移**：在 `DinoDatabase.kt` 中添加 `MIGRATION_1_2`（或者当前数据库版本号相对应的 MIGRATION 逻辑）。
  ```kotlin
  val MIGRATION_1_2 = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE logs ADD COLUMN title TEXT")
      }
  }
  ```
- **服务端数据库迁移**：后端 FastAPI 在 `Log` 模型中对应新增 `title = Column(String, nullable=True)` 字段，并生成相应的 Alembic 迁移脚本或进行自动同步。

### 2. 列表-详情双层重构与平滑滑动过渡 (Android)
- **日记列表卡片重构**：
  - 正文只展示前 3 行，设置 `maxLines = 3, overflow = TextOverflow.Ellipsis`。
  - 多媒体展示由目前加载高清图/视频缩略图调整为紧凑的低分辨率图片宫格，对多余媒体显示数量标记（例如：`+3张图片`）。
  - 卡片不提供音频播放器，仅显示“🎙️ 语音留言 15s”的灰色药丸按钮。
- **页面导航与划屏过渡**：
  - 新增 `LogDetailScreen` 组件。
  - 采用 Compose Navigation 进行页面跳转，全局配置进场从右向左划屏滑入，回退时从左向右划回（Slide 后退退场），以契合“页面后退视觉规范”：
  ```kotlin
  composable(
      route = "log_detail/{logUuid}",
      enterTransition = { slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left) },
      exitTransition = { slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right) },
      popEnterTransition = { slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left) },
      popExitTransition = { slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right) }
  ) { ... }
  ```

### 3. 日记标题的生成与搜索检索 (Android)
- **录入端**：在 `LogCreateScreen.kt` 编辑器首行新增一个“给记忆起个标题吧（选填）”输入框。
- **缺省逻辑**：用户保存时如标题为空，客户端调用辅助函数 `generateDefaultTitle(content)` 自动截取正文第一行或前 15 个字作为缺省标题落库。
- **搜索与过滤**：
  - 列表顶部引入带有清除按钮的 SearchBar。
  - 逻辑层使用 Kotlin Flow 的 `debounce(300)` 机制在用户停止输入时触发过滤，避免输入时卡顿。
  - SQL 层目前直接使用 `LIKE` 联合查询实现：`title LIKE :query OR content LIKE :query`。

### 4. 存储优化：已同步多媒体清理与动态拉取 (Android)
- **清理逻辑**：在“设置”页新增一个“优化手机存储（清理已传送附件）”入口。触发时，客户端过滤数据库中 `isSynced = true` 且 `remoteUrl` 不为空的 `AttachmentEntity` 记录，将本地大文件物理删除，并将 `localFilePath` 设置为 `null`。
- **拉取逻辑**：在 `LogDetailScreen` 详情页渲染时，如果检测到附件的 `localFilePath == null`，则后台调用协程通过 `remoteUrl`（或通过后端 API `GET /api/attachments/download`）拉取，并缓存在应用的 Cache 目录下，拉取成功后即时解码渲染；视频附件直接通过 `remoteUrl` 传入视频播放器进行流式加载播放。

### 5. Backend `/api/logs/list` 后端分页与多维筛选接口
- **接口路径**：`GET /api/logs/list`
- **实现机制**：
  - 根据接收的 `query`、`person_uuid`、`mood_dino`、`start_date`、`end_date` 参数，在 SQLite 中动态组装 SQL 查询语句的 `WHERE` 条件。
  - 利用 SQLAlchemy 的 `.filter()` 和 Python 的条件判断追加过滤条件。
  - 对满足条件的日志调用 `.count()` 获取 `total` 计数以返回给前端渲染分页器。
  - 使用 `.order_by(Log.incident_date.desc()).offset((page - 1) * page_size).limit(page_size)` 执行分页数据库抓取。

### 6. Web 端分页查询、过滤与详情弹窗设计
- **搜索过滤栏扩展**：在 `dashboard.html` 顶部筛选行增加：
  - 一个关键字输入框（绑定 `input` 事件，设置 debounce 检索）。
  - 心情恐龙筛选下拉框（绑定 `change` 监听）。
  - 日期范围过滤输入框（`start_date` 和 `end_date`）。
- **分页器组件（Pagination Widget）**：
  - 在日记列表正下方添加一个分页容器，显示“上一页”、“下一页”以及当前的“第 X 页 / 共 Y 页”信息，并支持页码按钮点击。
  - 维护全局状态变量 `currentPage` 和 `pageSize`。每次用户变更筛选条件或点击翻页时，均重置并调用 `fetchLogsFromServer()` 访问 `/api/logs/list` 刷新列表。
- **日记列表卡片摘要裁切**：
  - 渲染列表时，日记正文仅展示前 100 字：`log.content.length > 100 ? log.content.substring(0, 100) + '...' : log.content`。
  - 卡片隐藏“悄悄话”（own_thoughts）及物理音视频预览，仅显示附件数量提示（例如：`📷 2张图片 🎙️ 1个录音`）。
- **详情弹窗（Modal Dialog）**：
  - 在 HTML 中添加一个默认隐藏的详情模态框 `#logDetailModal`（具有磨砂玻璃背景 `backdrop-filter: blur(5px)` 和高层级 `z-index: 1001`）。
  - 点击列表卡片后，将完整的 `log` 信息（包括正文换行、人物详情、媒体播放控件）填入模态框 DOM 并将其设置为 `display: flex` 展示。

## Risks / Trade-offs

*   **[Risk] 数据库升级导致旧客户端闪退**
    *   *Mitigation*：严格编写 Room 的 Migration 单元测试，或者在数据库升级初始化时捕获异常，并使用回滚策略，确保生产环境用户数据不丢失。
*   **[Risk] 离线查看已清理附件的体验下降**
    *   *Mitigation*：在列表卡片和详情页上，如果本地文件已被优化清理且当前无网，则将图片展示为暗灰色的占位图，并有文字提示“需联网后从基地拉取 🌐”。
