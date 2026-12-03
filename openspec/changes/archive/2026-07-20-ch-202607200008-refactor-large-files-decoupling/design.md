## Context

在先前的探索检查中，我们在 DinoRoar 双端代码库中发现了 17 个手写代码文件超过了 500 行的红线限制。这 17 个文件构成了系统重构的“硬骨头”。文件行数超标的主要原因为：
1. **路由中夹带复杂业务**：后端 `logs.py` 直接承载了图表聚合和词云分析。
2. **多合一的 JS/HTML 大杂烩**：前端页面将样式、脚本和复杂 SVG 渲染直接嵌入到单文件。
3. **Android UI 超量嵌套与业务耦合**：贴纸 Canvas 的手势监听、附件管理、二级三级子设置等全部塞在主屏 Composable 中；日记 Card 中耦合了数据同步冲突解决 Dialog。
4. **巨无霸同步器**：`SyncManager.kt` 串联了 9 个同步阶段。

## Goals / Non-Goals

**Goals:**
*   严格按照 **“后端服务 -> web端 -> Android端”** 的重构和验证顺序，逐步将这 17 个文件进行模块解耦拆分，使手写代码文件均控制在 500 行以内（不影响生成的代码或外部依赖库）。
*   保持双端现有的 API 契约和数据类型 100% 一致性，接口直传直收，不引入任何多余的转换映射器。
*   在拆分 `LogCreateScreen.kt` 后，必须保障 **“手账贴纸最多 6 张”** 的上限校验逻辑完备，防止脏数据入库。
*   保证重构完成后的代码在 186 服务器上能够正常部署并编译 Release 成功。

**Non-Goals:**
*   不变更现有的数据库表结构或业务存储模型。
*   不引入任何新业务功能、新页面或新交互流。
*   不引入额外的第三方 UI 框架（继续使用 Vanilla CSS 和 Android Jetpack Compose）。

## Decisions

*   **决策 1: 后端 logs.py 的服务化下沉**
    *   在 `backend/app/services/` 下创建或使用服务类，把 logs.py 中的高频词分析提取到 `analytics_service.py`，将同步日志中的自愈落库逻辑和图表聚合计算提取到 `log_service.py`。
*   **决策 2: 网页端的前端模块化拆分与动静分离**
    *   将 HTML 中所有的内联 `<style>` 抽取至独立的 `.css`，将 `<script>` 脚本抽取至同名的 `.js` 静态文件中，实现标准的动静分离。
    *   将 `overview.js` 的 SVG 绘图功能拆分成 `mood-jar.js`、`galaxy-map.js`、`balloon-charts.js`、`word-cloud.js` 独立模块；将 `kanban.js` 拆分出拖拽机制 `kanban-drag-drop.js` 和表单 `kanban-modals.js`。
*   **决策 3: Android UI 与 Dialog 模块解耦**
    *   将 `LogCreateScreen` 中的贴纸手势画布提取为 `StickerEditorCanvas.kt`，控制最多 6 张的上限；将图片/视频/音频的重命名和拍摄列表提取为 `MediaAttachmentSection.kt`；心情抽屉独立为 `MoodSelectorDrawer.kt`。
    *   将 `DiaryLogCard.kt` 尾部用于同步比对的 `ConflictResolutionDialog` 彻底剥离出卡片。
    *   将 `SettingsScreen.kt` 的多个子设置项抽离为独立的 Screen Composable 文件。
*   **决策 4: Android SyncManager 复合阶段拆解**
    *   将 `SyncManager.kt` 按照业务划分，把人物分类、日志合并 LWW 算法、多媒体秒传、贴纸库存这四个独立的同步阶段封装在 `RelationshipSyncer`、`DiaryLogSyncer`、`AttachmentFileSyncer` 和 `StickerAssetSyncer` 中，由 `SyncManager` 负责高层串联及异常捕获。
*   **决策 5: MediaCompressor.kt 妥协放宽规范**
    *   由于 MediaCodec 转码循环内部存在极紧密的数据通道，强行拆分会破坏其高并发自愈逻辑。决定对其行数进行放宽（建议保留 400-500 行左右），仅把外层的图片压缩和 MD5 移出到 `FileUtils.kt`。

## Risks / Trade-offs

*   **[Risk] 网页端或后端重构后无法正常运行**
    *   *Mitigation*: 每拆分完一个后端/Web 文件，即时在本地启动 uvicorn 测试网页控制台输出，确保无 HTTP 500 或 JS `ReferenceError` 报错。
*   **[Risk] Android 端组件拆分后编译失败或多端联调出错**
    *   *Mitigation*: 在 Android Studio 或 Gradle 命令行环境下执行 `./gradlew assembleRelease` 确保混淆及编译完全正常。
*   **[Risk] 数据同步在重构后丢失或逻辑异常**
    *   *Mitigation*: 冲突解决 Dialog 和 LWW 算法在抽取时必须完美复现原有的本地树洞与云端基地覆写逻辑，并由 API Payload 直传测试对齐。
