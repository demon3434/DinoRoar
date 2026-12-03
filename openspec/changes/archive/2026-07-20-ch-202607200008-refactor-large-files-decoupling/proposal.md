## Why

当前双端代码库中，有 17 个文件超过了单文件 500 行的行数上限（其中 `LogCreateScreen.kt` 高达 2560 行）。这些文件普遍存在组件职责模糊、逻辑混杂（如展示卡片中嵌套复杂业务弹窗、路由中堆砌统计计算、HTML中塞入数百行内联脚本）等问题，严重违反了本项目的行数上限和解耦规范。本变更计划对这些超标的大型文件进行系统化解耦拆分，以实现“职责单一、模块清晰、代码短小”的维护要求。

## What Changes

本变更不影响任何已有的核心业务功能。主要对双端的大型手写代码文件进行以下重构与提取：
- **后端 (Python API)**: 将 `logs.py` 路由中的数据聚合统计、LWW冲突自愈、高频词处理逻辑抽取并下沉到服务层（Services），使路由只负责参数校验和响应控制。
- **后端 (网页端静态 JS)**: 将 `overview.js` 中复杂的多 SVG 计算绘制逻辑和 `kanban.js` 中的 HTML5 拖拽事件、弹窗管理分别拆分到专门的 JS 模块中。
- **后端 (网页端模板)**: 将 HTML 页面中数百行的内联 `<style>` 与 `<script>` 脚本完全剥离，转为引用独立的 CSS 与 JS 静态资源。
- **Android端 (数据与同步层)**: 将 `SyncManager.kt` 拆分为分类人物、日志合并、附件传输、贴纸资产等专注于具体领域的子同步器；将 `MediaCompressor.kt` 外部的工具方法剥离。
- **Android端 (UI与组件层)**: 
  - 从 `LogCreateScreen.kt` 和 `LogDetailScreen.kt` 提取手账贴纸 Canvas、多媒体展示、心情抽屉等独立组件，并在贴纸 Canvas 组件内严格校验和实现 **`6张贴纸的上限控制`**。
  - 从 `DiaryLogCard.kt` 剥离 `冲突解决整理 Dialog` 极其包含的对比模块。
  - 将 `SettingsScreen.kt` 的所有二级、三级子菜单设置项解耦并封装进单独的 Composable 文件。
  - 提取 `StickerExchangeActivity`、`StickerPickerActivity`、`PersonSelectScreen` 与 `PersonCategoryManageScreen` 的联动分类列表及购物车、弹窗。

## Capabilities

### New Capabilities
- 无：本变更为纯粹的重构解耦任务，不引入任何新的业务功能规格。

### Modified Capabilities
- 无：重构不影响现有的功能性规格要求，保留原有的业务表现和 API 数据直传直收原则。

## Impact

本重构受影响的代码文件范围较大，主要分布在：
- `backend/app/routers/` 及 `backend/app/static/` 目录。
- `DinoRoar-Android/app/src/main/java/com/example/dinoroar/` 下的各个 ui 包 and data 包。
重构属于渐进式调整，我们将按“后端服务 -> web端 -> Android端”的顺序分批拆分和局部集成验证，确保编译、编译 Release 与部署运行始终正常，不破坏任何已有的数据库关系和双端数据接口。
