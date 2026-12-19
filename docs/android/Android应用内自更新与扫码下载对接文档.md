# Android 应用内自更新与扫码下载对接文档

> **关联变更**：`ch-202612191336-app-self-update`  
> **适用端**：Android（Kotlin / Compose）、FastAPI 后端、Vue 3 管理端与登录页

---

## 1. 功能概览

支持家庭自托管服务器直接托管最新 1 份签名的 Android Release APK，手机端无需再前往 GitHub 手动下载更新：
- **服务端**：`data/app_releases/` 物理目录仅保存最新 1 份 `.apk` 与原子替换的 `latest.json` 元数据（不新增 SQLite 表）。
- **免登录公开接口与扫码落地页**：`GET /api/app-update/latest`、`GET /api/app-update/download`（支持 `Range` 206 断点续传）与移动端落地页 `GET /app/download`（自动识别微信/QQ/微博内置浏览器并引导在默认浏览器打开）。
- **Android 端**：启动网络就绪后静默检测一次、避开伪装游戏与九宫格锁屏弹窗、本次启动内存态忽略、弹窗内进度条/取消/后台下载、L2 缓存复用与冷启动自动回收、未知来源授权及 `FileProvider` 安装全程接入 `ActivityStateTracker` 防误锁屏，以及设置主菜单手动检查更新入口。

---

## 2. 接口契约（零登录鉴权）

### 2.1 查询最新版本
- **请求**：`GET /api/app-update/latest`（免 Token，响应头含 `Cache-Control: no-store`）
- **响应（未发布）**：
  ```json
  { "has_release": false }
  ```
- **响应（已发布）**：
  ```json
  {
    "has_release": true,
    "version_code": 33,
    "version_name": "1.5.0",
    "package_name": "com.example.dinoroar",
    "abi_list": ["arm64-v8a"],
    "file_name": "DinoRoar-v1.5.0.apk",
    "file_size": 45678901,
    "sha256": "64位小写hex...",
    "release_notes": "1. 优化体验\n2. 修复已知问题",
    "uploaded_at": "2026-12-19T13:30:00",
    "download_url": "/api/app-update/download"
  }
  ```

### 2.2 流式下载 APK
- **请求**：`GET /api/app-update/download`（免 Token，支持标准 `Range` 请求头）
- **响应头**：
  - `Content-Type: application/vnd.android.package-archive`
  - `X-Apk-Sha256: <sha256>`
  - `X-Apk-Version-Code: <int>`
  - `X-Apk-Version-Name: <str>`
  - `Cache-Control: no-store`
- **异常**：未发布包时返回 `HTTP 404`。

### 2.3 管理端接口（均需 `Depends(get_current_admin)`）
- `GET /api/app-update/admin/current`：查询当前包完整详情（含 `cert_sha256`、`uploaded_by`、`download_page_path`）。
- `POST /api/app-update/admin/upload`：`multipart/form-data`（`file`、`release_notes`、`allow_downgrade`）。流式分块写 `.tmp` 并自动校验解析 `AndroidManifest.xml`。若 `version_code <= 当前版本` 且 `allow_downgrade=false`，返回 `HTTP 409`（`detail.code == "VERSION_NOT_HIGHER"`）。
- `PATCH /api/app-update/admin/release-notes`：JSON `{"release_notes": "..."}`，不重传 APK 单独修改说明。
- `DELETE /api/app-update/admin/current`：下架并清理物理 APK 与元数据。

---

## 3. Android 端关键实现与约束

### 3.1 权限与 `FileProvider`
- `AndroidManifest.xml` 新增 `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />`。
- 复用既有 `com.example.dinoroar.fileprovider` 与 `res/xml/file_paths.xml`（`<cache-path>`）。

### 3.2 ADR-0003 存储分层
- **L2 公共缓存目录**：`StorageDirs.appUpdatesCacheDir(context)` → `cacheDir/server_scoped/app_updates/`。
  - 文件名格式：`dinoroar-v{versionName}-{versionCode}.apk`（下载中临时文件为 `*.download.tmp`）。
  - 同服换号保留，切服/断连（`ResetScope.FULL_SERVER_RESET`）由 `SessionResetCoordinator` 调用 `appUpdateManager.onServerReset()` 中断下载并整目录清理。
  - 冷启动时自动清除 `.tmp`/`.part` 残片及 `versionCode <= 当前安装版本` 的旧 APK。
  - 若目标 APK 已存在于缓存且 `SHA-256` 校验一致，直接跳过下载进入 `ReadyToInstall`。
- **L1/L3 首选项零污染**：「本次启动暂不更新」仅保存在 `AppUpdateManager` 内存字段 `dismissedVersionCodeInSession`，进程杀掉重开后恢复提醒。

### 3.3 防伪装穿帮与防误锁屏
- **防穿帮**：`AppUpdateHost` 挂载于 `MainNavigation` 根层，仅当栈顶不是 `CamouflageGame` 与 `NineGridLock` 时展示 `AppUpdateDialog` / `UnknownSourcesPermissionDialog`。
- **防误锁屏**：
  - 跳转系统「允许安装来自此来源的应用」设置页前调用 `ActivityStateTracker.onSystemExternalJumpStarted()`，在 `ActivityResultContracts.StartActivityForResult` 回调中调用 `onSystemExternalJumpFinished()`，若已授权则自动续接拉起安装器；
  - `FileProvider` 发起 `ACTION_VIEW` 拉起系统安装器前调用 `ActivityStateTracker.markOneShotSystemExternalJump()`。

### 3.4 模块清单
- `network/AppUpdateDtos.kt` & `DinoApiService.getLatestAppRelease()`
- `appupdate/AppUpdateModels.kt`
- `appupdate/AppUpdateDownloadHelper.kt`（纯 JVM 可测下载与清理引擎）
- `appupdate/AppUpdateInstaller.kt`
- `appupdate/AppUpdateManager.kt`
- `ui/common/AppUpdateDialog.kt` & `ui/common/AppUpdateHost.kt`
- `ui/settings/SettingsAppUpdateRow.kt`（嵌入 `SettingsScreen.kt`）

> 语音灵动岛说明：更新弹窗、未知来源授权弹窗与设置行均不包含自然语言文本输入/搜索框，豁免接入语音灵动岛。

---

## 4. 发版与签名一致性注意事项

1. 每次发版前在 `android/app/build.gradle.kts` 递增 `versionCode` 与 `versionName`。
2. 务必执行 `scripts\build_apk.bat release` 编译签名 Release APK（使用 `android/app/dinoroar.jks`），产物位于 `android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`。
3. Android 要求覆盖安装新旧包签名完全一致，**严禁将 Debug 包上传到管理端**供已安装 Release 包的手机升级。
4. 首次切换到本自更新体系的手机，需先手动覆盖安装一次包含自更新能力的 Release 包，后续版本即可全程在管理后台上传后于手机端一键更新。

