# monorepo-workspace Specification

## Purpose
提供 DinoRoar 统一单体大仓库（Monorepo）工作区治理规范，统筹 Android 客户端、Python 服务端、Vue3 管理前端与 STT 语音识别服务的多端工程协同、本地编译命令执行与版本库防污染隔离。

## Requirements

### Requirement: Android 移动端工程结构收敛与隔离
系统 SHALL / 必须将 Android 客户端工程统一纳管于 `android/` 子目录，同时在根目录版本控制中严密隔离 Android 构建产物。

#### Scenario: 成功隔离 Android 编译缓存与临时生成文件
- **WHEN** 开发者或自动化构建在 `android/` 目录下执行 Gradle 编译
- **THEN** 根目录 `.gitignore` 与 `.dockerignore` 必须忽略 `.gradle/`、`build/`、`app/build/`、`*.apk` 以及 `local.properties`，确保 Git 仓库与 Docker 镜像上下文不受构建垃圾污染

### Requirement: 本地编译与构建自动化支持
系统 SHALL / 必须支持在无需启动 Android Studio 完整界面的前提下，直接通过 Antigravity 终端或辅助脚本完成 Android APK 的本地编译与打包。

#### Scenario: 终端执行自动化 Debug APK 构建
- **WHEN** 开发者或 AI 工具在主工程终端执行 `android/gradlew.bat assembleDebug` 或根目录打包脚本
- **THEN** 系统能够基于本地 `local.properties` 中配置的 Android SDK 路径成功编译生成 Debug APK，并输出产物文件路径

### Requirement: 跨端文档与 OpenSpec 资产统筹
系统 SHALL / 必须建立全栈统一的文档中心与规格说明书体系，废止跨工程相对路径依赖，并彻底清理过时废弃文件。

#### Scenario: 统一文档与 OpenSpec 检索
- **WHEN** 开发者或 AI 在当前工作区检索 Android 端的开发指导文档或历史业务变更
- **THEN** 所有 Android 核心设计文档必须在 `docs/android/` 目录下直接可读，且 `openspec/changes/archive/` 包含完整的双端历史变更记录
