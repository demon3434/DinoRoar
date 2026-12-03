## Why

当前 DinoRoar 项目的 Android 移动端独立存放在同级目录 `E:\code\DinoRoar-Android` 中，而服务端 API（FastAPI）、管理端（Vue3）和语音服务（STT）存放在 `E:\code\DinoRoar` 中。这种双仓结构导致跨端接口与数据契约对齐困难、文档多头维护、协同规约需要依赖脆弱的相对路径，且无法在 Antigravity 单一工作区内一站式完成全栈开发与编译构建。

为了消除多仓割裂、提升 AI 结对编程协同效率并建立全项目单一事实来源（Single Source of Truth），需要将 Android 端工程、历史 OpenSpec 变更、规格说明书与核心文档完整合并至主仓库中，形成规范标准的单体大仓库（Monorepo）。

## What Changes

1. **移动端工程并入**：将 `E:\code\DinoRoar-Android` 下的完整代码、Gradle 配置及本地 SDK 环境（`local.properties`）平移至主仓库的 `android/` 目录。
2. **构建与防污染隔离**：更新根目录 `.gitignore` 与 `.dockerignore`，严密防御 Android 的构建产物（`.gradle/`、`build/`、`*.apk`）污染代码版本库或拖慢 Docker 构建。
3. **OpenSpec 资产融合**：
   - 将 Android 端 55 个历史归档变更（`archive/`）合入主仓库 `openspec/changes/archive/`。
   - 将 Android 端的专属能力规格（Specs）平移合并至主仓库 `openspec/specs/`。
4. **统一文档中心与过时清理**：
   - 彻底清理两端的过时草稿、历史代码备份（`.bak`）与打包残留垃圾（如 `legacy_frontend_vanilla_backup.zip`、`backup/` 等）。
   - 将 Android 端权威设计文档收拢至主仓库 `docs/android/`。
5. **AI 编译辅助支持**：在根目录提供便携编译命令支持，AI 与终端可直接在 Antigravity 内部调用 Gradle 完成 APK 自动化编译与打包输出，无需打开 Android Studio。
6. **协同规范对齐**：更新 `.agents/AGENTS.md`，废止旧的跨工作区相对路径文档规范，统一为单仓内的相对路径标准。

## Capabilities

### New Capabilities
- `monorepo-workspace`: 定义 Android、Backend、Frontend、STT 多端统筹工程结构、本地 SDK 编译命令、静态资源防污染与统一事实来源标准。

### Modified Capabilities
<!-- 本次变更属于工程目录结构迁移、文档治理与 OpenSpec 资产汇聚，不修改现有业务系统 API 与数据模型行为 -->

## Impact

- **项目目录结构**：新增 `android/` 目录；`docs/` 目录结构更加清晰，清理了无用垃圾文件；`openspec/` 汇聚了两端全部历史。
- **构建与部署**：Docker 部署和打包流程保持对 `backend/`、`frontend/`、`stt/` 的定向打包不变，不受 Android 代码影响；Android 端可随时在根目录通过 Gradle 独立编译。
- **开发工作流**：用户仅需在 Antigravity 中打开 `E:\code\DinoRoar`，全栈代码、文档与规格一览无余。
