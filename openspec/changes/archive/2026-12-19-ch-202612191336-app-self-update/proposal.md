# Proposal

## Why

目前 DinoRoar Android 客户端更新版本时，用户必须前往 GitHub 手动下载 APK 再安装，既依赖外网可达性，也无法在应用内及时获知新版发布。通过改造服务端、Vue 3 管理端/登录页与 Android 客户端，可直接在家庭自托管服务器上传托管最新 APK，支持免登录检查、扫码落地页直下与手机端自动检测/后台下载/安全安装，彻底脱离对 GitHub 的日常依赖。

## What Changes

- **服务端 APK 托管与解析分发（FastAPI）**：
  - 在 `data/app_releases/` 仅保留最新 1 份 APK 及原子替换的 `latest.json` 元数据（不新增数据库表，避免污染业务库及被孤儿文件清理误删）。
  - 使用纯 Python 标准库与既有 `cryptography` 解析 APK 二进制 `AndroidManifest.xml`，自动提取并校验 `packageName == "com.example.dinoroar"`、`versionCode`、`versionName`、`abi_list` 与可选签名指纹，流式落盘边写边算 `SHA-256`（兼容玩客云低内存）。
  - 提供免登录公开接口：`GET /api/app-update/latest`、`GET /api/app-update/download`（支持 `Range` 断点续传与 `X-Apk-Sha256` 头）与公开扫码下载落地页 `GET /app/download`（含微信/QQ 内置浏览器引导）。
  - 提供管理员接口（`Depends(get_current_admin)`）：查询当前包、流式上传覆盖（同版本/降级返回 409 需显式确认）、单独修改更新说明、一键下架清理。
- **Web 前端（Vue 3 管理后台与登录页）**：
  - 在管理端「系统维护」下新增「📱 客户端更新」（`/admin/app-update`），支持拖拽上传 APK + 实时进度条、版本信息展示、行内编辑更新说明、一键下架删除及扫码下载二维码卡片（支持切换访问域名、复制链接与保存二维码图片）。
  - 在登录页（`/login`）底部静默探测是否有已发布 APK，仅在已发布时渲染下载入口，点击通过 `BaseModal.vue` 弹出扫码二维码与直接下载按钮。
  - 复用 `BaseModal.vue`、`showConfirm()`、`showToast()`，严禁原生 `alert`/`confirm`/`prompt`。
- **Android 客户端应用内自更新**：
  - 新增 `REQUEST_INSTALL_PACKAGES` 权限，下载文件统一落盘 L2 公共缓存目录 `cacheDir/server_scoped/app_updates/`（同服换号复用、切服/断连自动清空并取消下载、冷启动清理残片及 `<= 当前版本` 的旧 APK）。
  - 网络路由就绪后启动静默检查一次；弹窗显式避开 `CamouflageGame` 与 `NineGridLock` 防止伪装穿帮；用户点击「暂不更新」仅在内存记录「本次启动不再弹，下次重开再提醒」。
  - 弹窗内支持进度条、网速显示、取消下载及「后台下载」（后台下载完成后回到安全页面自动弹出安装提示）。
  - 未知来源安装授权与 `FileProvider` 拉起系统安装器全程接入 `ActivityStateTracker` 豁免，防止从系统设置页或安装器返回时误触发恐龙锁屏。
  - 设置页主菜单新增「🚀 检查应用更新」入口，动态展示当前版本号、新版本徽标或后台下载进度，支持随时手动强制检查。
  - **语音灵动岛评估**：本次新增的 Android 更新提示弹窗、未知来源权限引导弹窗与设置页检查更新行均不包含自然语言文本输入框或关键字搜索框，按规范豁免接入语音灵动岛。

## Non-goals

- 不维护多版本历史安装包列表或自动回滚仓库（仅托管最新 1 份，允许管理员确认后覆盖降级）。
- 不做强制更新阻断流程、静默无感安装或差分补丁（bsdiff）。
- 不集成服务端从 GitHub 自动拉取 Release 镜像功能。
- 不修改 `backend/requirements.txt`，不触碰或重建 `stt` 容器/镜像。

## Capabilities

### New Capabilities
- `app-self-update`: 提供服务端最新 APK 上传校验与免登录分发、公开扫码下载落地页、管理端/登录页入口，以及 Android 端启动静默检查、防穿帮弹窗、后台下载、防误锁屏安装与设置页手动检查能力。

### Modified Capabilities
- （无）

## Impact

- **Backend**：新增 `backend/app/services/apk_parser.py`、`backend/app/services/app_update_service.py`、`backend/app/schemas/app_update.py`、`backend/app/routers/app_update.py`、`backend/app/templates/app_download.html`、`backend/tests/test_app_update.py`；微调 `backend/app/main.py`、`backend/app/schemas/__init__.py`、`backend/app/routers/pages.py`。
- **Frontend**：新增依赖 `qrcode`（及 `@types/qrcode`）、`frontend/src/api/appUpdate.ts`、`frontend/src/components/common/QrCodeBox.vue`、`frontend/src/views/settings/AppUpdateView.vue`；微调 `frontend/src/constants/navMenu.ts`、`frontend/src/router/index.ts`、`frontend/src/views/login/LoginView.vue`。
- **Android**：新增 `network/AppUpdateDtos.kt`、`appupdate/{AppUpdateModels,AppUpdateDownloadHelper,AppUpdateInstaller,AppUpdateManager}.kt`、`ui/common/{AppUpdateDialog,AppUpdateHost}.kt`、`ui/settings/SettingsAppUpdateRow.kt` 及单测；微调 `AndroidManifest.xml`、`StorageDirs.kt`、`DinoApiService.kt`、`MainActivity.kt`、`Navigation.kt`、`NavigationRouteEntries.kt`、`SettingsScreen.kt`、`SessionResetCoordinator.kt`。
- **Docs & Deploy**：新增 `docs/android/Android应用内自更新与扫码下载对接文档.md`，更新 `docs/nginx_waf_media_optimization.md` 与 `docs/reusable_modules_guide.md`；依次部署 186 测试服、构建三架构镜像推送阿里云 CR、部署玩客云（52）。

