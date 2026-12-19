# Tasks

## 1. 后端 APK 托管、校验与公开分发

- [x] 1.1 新增纯 Python APK 解析器 `backend/app/services/apk_parser.py`（解析 UTF-8/UTF-16LE AXML 提取 `packageName`、`versionCode`、`versionName`、ABI 与可选证书 SHA-256），不修改 `backend/requirements.txt`
- [x] 1.2 新增 `backend/app/schemas/app_update.py` 并在 `backend/app/schemas/__init__.py` 聚合导出
- [x] 1.3 新增 `backend/app/services/app_update_service.py`（`data/app_releases/` 原子托管、降级冲突检查、更新说明修改、下架清理）
- [x] 1.4 新增 `backend/app/routers/app_update.py` 并在 `backend/app/main.py` 注册（免登录 `/latest`、`/download` 与管理员 CRUD/流式上传）
- [x] 1.5 新增 `backend/app/templates/app_download.html` 并在 `backend/app/routers/pages.py` 新增 `GET /app/download`（含微信/QQ 内置浏览器引导）
- [x] 1.6 新增 `backend/tests/test_app_update.py` 并运行 `pytest` 验证全量后端单测通过

## 2. Vue 3 管理端与 Web 登录页

- [x] 2.1 在 `frontend/` 安装 `qrcode` 与 `@types/qrcode` 并验证安装成功
- [x] 2.2 新增 `frontend/src/api/appUpdate.ts` 与可复用二维码组件 `frontend/src/components/common/QrCodeBox.vue`
- [x] 2.3 在 `frontend/src/constants/navMenu.ts` 与 `frontend/src/router/index.ts` 注册 `/admin/app-update`
- [x] 2.4 新增 `frontend/src/views/settings/AppUpdateView.vue`（上传进度、409 `showConfirm()` 覆盖确认、版本详情、编辑说明、下架、扫码卡片与域名切换）
- [x] 2.5 改造 `frontend/src/views/login/LoginView.vue` 静默探测并在有包时展示 `BaseModal.vue` 客户端下载弹窗
- [x] 2.6 运行 `cd frontend && npm run build` 验证类型检查与 Vite 构建通过

## 3. Android 客户端自更新

- [x] 3.1 更新 `AndroidManifest.xml`（`REQUEST_INSTALL_PACKAGES`）与 `StorageDirs.kt`（L2 `app_updates` 缓存目录）
- [x] 3.2 新增 `network/AppUpdateDtos.kt` 并在 `DinoApiService.kt` 新增 `getLatestAppRelease()`
- [x] 3.3 新增 `appupdate/{AppUpdateModels,AppUpdateDownloadHelper,AppUpdateInstaller,AppUpdateManager}.kt`
- [x] 3.4 新增 `ui/common/{AppUpdateDialog,AppUpdateHost}.kt` 与 `ui/settings/SettingsAppUpdateRow.kt`
- [x] 3.5 接入 `MainActivity.kt`、`Navigation.kt`、`NavigationRouteEntries.kt`、`SettingsScreen.kt`、`SessionResetCoordinator.kt`
- [x] 3.6 新增 `AppUpdateDownloadHelperTest.kt` 并扩展 `SessionResetCoordinatorTest.kt`，执行 `gradlew.bat testDebugUnitTest` 验证全量单测通过
- [x] 3.7 执行 `scripts\build_apk.bat release` 编译签名 Release APK，并用 `apk_parser.py` 实测校验包名、`versionCode`、`versionName`、`abi_list`

## 4. 文档同步与代码门禁

- [x] 4.1 新增中文对接文档 `docs/android/Android应用内自更新与扫码下载对接文档.md`
- [x] 4.2 更新 `docs/nginx_waf_media_optimization.md`（补充 `/api/app-update/` 反代豁免）与 `docs/reusable_modules_guide.md`（登记新增可复用模块）
- [x] 4.3 运行三端单文件 500 行扫描命令确认无超限新增/修改源码

## 5. 部署与线上验收

- [x] 5.1 执行 `deploy_186.py` 部署 186 测试服并冒烟验证健康与自更新接口
- [x] 5.2 执行 `deploy_186.py --skip-build --push-multiarch` 构建三架构镜像并双标签推送阿里云 CR（不重建 `stt`）
- [x] 5.3 执行 `deploy_onecloud.py` 部署玩客云（52）并冒烟验证健康与自更新接口
