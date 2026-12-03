## Context

参见 `proposal.md`。当前 DinoRoar 是典型的 Polyrepo（多仓隔离）结构，开发工作区被拆分为 `E:\code\DinoRoar`（后端、前端、STT）与 `E:\code\DinoRoar-Android`（Android 客户端）。开发者只在 Antigravity 中打开 `E:\code\DinoRoar` 作为唯一的根工作区，不使用 Android Studio 编写代码，Android Studio 仅充当 SDK 与编译环境提供者。另外，无需保留历史 Git Commit，重点在于代码完整迁移、本地 SDK 编译接通、文档规范治理与 OpenSpec 历史资产汇聚。

## Goals / Non-Goals

**Goals:**
1. 在 `E:\code\DinoRoar/android` 建立完整的 Android 移动端工程，包含所有核心代码、资源文件、Gradle 构建配置及 `local.properties`。
2. 保持并融合 Android 端与服务端的 OpenSpec 资产（将 Android 端的 55 个已归档 changes 与 10 个能力 specs 汇聚至主仓库）。
3. 建立统一的文档中心 `docs/android/`，并一次性清理过时的代码备份（`.bak`）、旧前端 zip 残留及早期草稿文档。
4. 在主仓库根目录支持通过脚本（如 `scripts/build_apk.bat`）直接调用 Gradle 进行 Debug APK 构建。
5. 完善根目录 `.gitignore` 与 `.dockerignore`，杜绝 Android 临时编译文件污染。
6. 更新 `.agents/AGENTS.md` 协同约定，对齐单体仓库路径。

**Non-Goals:**
1. 追溯重写 Git 提交历史（用户明确无需保留 Git 历史，直接进行干净的文件迁移）。
2. 修改 Android 端内部的业务代码逻辑或 API 调用逻辑。
3. 改造服务端的 Docker 部署容器结构（服务端依然只打包后端与前端编译产物，不包含 Android 代码）。

## Decisions

### 1. 迁移方式：直接目录平移并规范化命名为 `android/`
- **选择**：将 `E:\code\DinoRoar-Android` 的核心内容完整平移到 `E:\code\DinoRoar/android/`。
- **原因**：符合现代全栈 Monorepo 的通用标准（如 `backend/`, `frontend/`, `android/`, `stt/` 处于同级并列关系），结构清晰对称。
- **替代方案**：使用 `git subtree` 或 `git filter-repo`。因用户明确表示无需保留历史记录，采用平移方式更轻量、无任何 Git 孤儿节点和冲突包袱。

### 2. 本地 SDK 路径保持与 Gradle Wrapper 支持
- **选择**：迁移原 Android 根目录下的 `local.properties`（内容为 `sdk.dir=D\:\\Android\\Sdk`）至 `android/local.properties`，并保留 `gradlew.bat` 与 `gradle/wrapper/`。
- **原因**：Antigravity 终端可以直接通过批处理或 powershell 脚本免唤起 Android Studio 执行编译构建，实现“无感知”打 APK。

### 3. OpenSpec 资产合并策略
- **选择**：
  - 将 `DinoRoar-Android/openspec/changes/archive/` 下所有 `YYYY-MM-DD-ch-...` 目录复制到 `DinoRoar/openspec/changes/archive/`。
  - 将 `DinoRoar-Android/openspec/specs/` 下的独有能力目录（如 `checkin-and-energy-ledger`, `diary-voice-input`, `dino-android`, `energy-ledger-ui`, `media-preview`, `person-management`, `shop-and-canvas-cleanup`, `web-child-dashboard-redesign` 等）平移到 `DinoRoar/openspec/specs/`。
- **原因**：两端的 OpenSpec 变更编号和规范名称均天然具备前缀区分，合并后不会产生重名覆盖，完整保留整个项目的演化脉络。

### 4. 文档瘦身与过时清理策略
- **选择**：
  - 删除 `DinoRoar/docs/legacy_frontend_vanilla_backup.zip`。
  - 删除 `DinoRoar-Android/docs/backup/`（内含大量 `.bak` 代码和旧 html 预览）。
  - 删除 `DinoRoar-Android/docs/backend-implementation-plan.md` 和 `backend-walkthrough.md`。
  - 删除已被更完整文档覆盖的过渡碎片 `promotions_and_shop_integration_guide.md` 和 `promotions_dashboard_dialog_guide.md`。
  - 将剩余 20 余篇高质量设计文档统一放入 `docs/android/`。
- **原因**：减少文档库体积与无效检索干扰，使 AI 和开发者在单一仓库内高效获取最权威的技术事实。

## Risks / Trade-offs

- **[Risk] Docker 构建上下文过大** → **Mitigation**: 在根目录 `.dockerignore` 中显式添加 `android/`、`android/.gradle/`、`android/app/build/`，确保 Docker 构建镜像时不传输任何 Android 代码与二进制文件。
- **[Risk] Git 仓库被 Android 大体积缓存与 APK 污染** → **Mitigation**: 在根目录 `.gitignore` 中合并 Android 过滤规则（包括 `.gradle/`、`build/`、`*.apk`、`local.properties`、`.idea/` 等）。
- **[Risk] 编译命令依赖 Windows 环境变量** → **Mitigation**: 提供独立的 `scripts/build_apk.bat`，并在 `docs/compile_env.md` 中记录标准编译指令与 SDK 路径。

## Migration Plan

1. **Step 1 - 版本库防污染准备**：更新 `.gitignore` 与 `.dockerignore`。
2. **Step 2 - 代码平移与 SDK 配置**：平移 `app/`、`gradle/`、`build.gradle.kts`、`settings.gradle.kts`、`gradlew.bat`、`local.properties` 到 `android/`。
3. **Step 3 - 文档清理与归并**：清理废弃文件，迁移有效文档到 `docs/android/`。
4. **Step 4 - OpenSpec 历史与能力规格合并**：合并 `changes/archive` 和 `specs`。
5. **Step 5 - 编译验证与脚本编写**：编写 `scripts/build_apk.bat`，在终端运行 Gradle 编译测试生成 APK。
6. **Step 6 - 协同规范更新**：更新 `.agents/AGENTS.md`。
