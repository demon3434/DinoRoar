## 1. 版本控制与构建隔离守卫

- [x] 1.1 在主工程 `.gitignore` 中补充 Android 相关的构建与环境忽略规则（如 `.gradle/`、`build/`、`app/build/`、`*.apk`、`local.properties` 等），并验证 Git 状态不受无用缓存影响
- [x] 1.2 在主工程 `.dockerignore` 中添加 `android/`，确保 Docker 构建镜像上下文不会传输 Android 目录

## 2. Android 核心代码与 Gradle 工程平移

- [x] 2.1 将 `E:\code\DinoRoar-Android` 下的 `app/`、`gradle/`、`build.gradle.kts`、`settings.gradle.kts`、`gradle.properties`、`gradlew`、`gradlew.bat` 平移至 `E:\code\DinoRoar/android/`
- [x] 2.2 将包含本地 SDK 路径（`sdk.dir=D\:\\Android\\Sdk`）的 `local.properties` 复制到 `E:\code\DinoRoar/android/local.properties`
- [x] 2.3 验证 `android/` 目录结构完整性与 Gradle 配置文件语法正确

## 3. 文档中心统一与过时废弃文件清理

- [x] 3.1 删除主工程 `docs/` 下的旧前端备份压缩包 `legacy_frontend_vanilla_backup.zip`
- [x] 3.2 清理 Android 端废弃的旧代码备份（`docs/backup/`）与过时草稿（`backend-implementation-plan.md`、`backend-walkthrough.md`、`promotions_...` 碎片文档）
- [x] 3.3 在主工程创建 `docs/android/` 目录，将 Android 端剩余全部权威技术规范与接口文档完整平移，并验证文档链接与内容完整

## 4. OpenSpec 资产与规格说明书融合

- [x] 4.1 将 Android 端 55 个历史变更归档目录（`openspec/changes/archive/*`）平移合入主工程 `openspec/changes/archive/`
- [x] 4.2 将 Android 端独有的能力规格目录（`openspec/specs/*`，如 `checkin-and-energy-ledger`、`energy-ledger-ui`、`dino-android`、`media-preview` 等）合入主工程 `openspec/specs/`
- [x] 4.3 运行 `npx openspec validate` 验证主工程 OpenSpec 规范与历史变更的一致性

## 5. 本地编译支持与打包验证

- [x] 5.1 在主工程 `scripts/` 下创建 `build_apk.bat` 快捷构建脚本，支持一键切换至 `android/` 并执行 `gradlew.bat assembleDebug`
- [x] 5.2 在 Antigravity 终端中执行编译测试，验证能够直接通过命令行成功编译并生成 Debug APK 安装包

## 6. 协同规约更新与收尾

- [x] 6.1 更新 `.agents/AGENTS.md`，将旧的跨项目相对路径文档要求修改为仓库内部的 `docs/android/` 规范
- [x] 6.2 检查项目整体工作区，验证服务端（Backend/Frontend/Docker）与移动端（Android）在统一工程内和谐共存
