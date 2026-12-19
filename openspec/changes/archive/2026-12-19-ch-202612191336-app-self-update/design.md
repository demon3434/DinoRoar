# Design

## Context

详见 `proposal.md` 的背景与动机。本仓库已有成熟的「服务端托管大文件 → 手机端流式校验下载」先例（`backend/app/routers/stt.py` 与 `android/.../stt/SttModelDownloadHelper.kt`），并受以下既有约束支配：
- 三端手写源码单文件物理行数 `≤ 500` 行，新增底座须登记至 `docs/reusable_modules_guide.md`；
- 不修改 `backend/requirements.txt`，确保 186 BuildKit 多架构依赖缓存命中；
- Android 遵循 ADR-0003 三层存储隔离与 `ActivityStateTracker` 锁屏豁免约定；
- Web 端严禁原生弹窗 API，复用 `BaseModal.vue`、`showConfirm()`、`showToast()`；
- Android 更新弹窗与设置行无自然语言文本输入/搜索框，豁免接入语音灵动岛。

## Goals / Non-Goals

**Goals:**
- 使用纯 Python 标准库 + 既有 `cryptography` 完成 APK 校验解析与流式原子托管，兼容玩客云低内存运行。
- 全链路打通免登录版本查询、支持 Range 断点续传的流式下载、微信友好扫码落地页、Vue 3 管理端与登录页入口。
- Android 端实现防伪装穿帮的启动静默检测、内存态本次启动忽略、L2 缓存复用、可取消/可后台化的流式下载、防误锁屏安装与设置页手动检查。

**Non-Goals:**
- 不引入新数据库表或历史版本仓库，不做强制更新或增量补丁。
- 不重建或推送未改动的 `stt` 容器/镜像。

## Decisions

1. **单版本文件系统托管（`data/app_releases/`）替代 SQLite 表**
   - 与 `data/.server_instance_id`、`data/stt_models` 同级持久化，不因数据库从生产拷贝到测试机产生“有记录无文件”的错位，也不会被 `cleanup.py` 误删或从 `/static/uploads` 裸露。
   - 上传时先流式写入 `.upload_<uuid>.tmp` 并边写边算 SHA-256（限 500 MB），解析校验与降级判断全部通过后再 `os.replace` 替换 APK 与 `latest.json`，最后清理旧 APK。
2. **纯 Python 二进制 AXML 解析（`backend/app/services/apk_parser.py`）**
   - 备选方案是引入 `androguard` / `pyaxmlparser`，但会破坏 `requirements.txt` 缓存并增大 ARMv7 镜像体积。
   - 采用标准库 `zipfile` + `struct` 解析 `RES_XML_TYPE`、`RES_STRING_POOL_TYPE`（兼容 UTF-8 与 UTF-16LE）、`RES_XML_RESOURCE_MAP_TYPE` 与 `<manifest>` 起始标签，配合 `cryptography` 读取 `META-INF/*.RSA/*.DSA/*.EC` 证书 SHA-256（v2/v3 签名安全降级为空串）。
3. **二维码指向 `/app/download` 落地页而非 `.apk` 直链**
   - 微信/QQ 扫一扫会拦截 APK 直链；指向服务端渲染的零外部 CDN 落地页可展示版本详情并在内置浏览器中给出右上角引导遮罩。
   - 前端引入轻量 `qrcode` 包绘制 DataURL，抽离通用组件 `QrCodeBox.vue` 供管理端与登录页复用。
4. **Android L2 存储与防穿帮/防锁屏宿主架构**
   - APK 缓存在 `StorageDirs.appUpdatesCacheDir()`（`cacheDir/server_scoped/app_updates/`），符合 ADR-0003；同服换号保留，切服/断连在 `SessionResetCoordinator` 中取消下载并整目录清空。
   - `AppUpdateManager` 独立维护长超时 `OkHttpClient`（挂载 `LanBypassProxySelector` 与 `AuthInterceptor`）与内存级 `dismissedVersionCodeInSession`。
   - `AppUpdateHost` 挂载在 `MainNavigation` 根部，仅当栈顶不是 `CamouflageGame`/`NineGridLock` 时渲染 `AppUpdateDialog`，并集中托管 `ActivityResultLauncher`（未知来源授权）与 `ActivityStateTracker` 豁免。
5. **500 行文件拆分边界**
   - Backend：`apk_parser.py`（≤250）、`app_update_service.py`（≤250）、`schemas/app_update.py`（≤80）、`routers/app_update.py`（≤220）、`templates/app_download.html`（≤280）。
   - Frontend：`api/appUpdate.ts`（≤120）、`components/common/QrCodeBox.vue`（≤160）、`views/settings/AppUpdateView.vue`（≤450）、`views/login/LoginView.vue`（保持 ≤400）。
   - Android：`network/AppUpdateDtos.kt`（≤60）、`appupdate/AppUpdateModels.kt`（≤90）、`appupdate/AppUpdateDownloadHelper.kt`（≤260）、`appupdate/AppUpdateInstaller.kt`（≤100）、`appupdate/AppUpdateManager.kt`（≤350）、`ui/common/AppUpdateDialog.kt`（≤260）、`ui/common/AppUpdateHost.kt`（≤160）、`ui/settings/SettingsAppUpdateRow.kt`（≤120），避免已有 454 行的 `SettingsScreen.kt` 突破 500 行。

## Risks / Trade-offs

- [Debug 与 Release 签名不一致导致无法覆盖安装] → 在文档与管理端明确提醒统一使用 Release 签名包（`dinoroar.jks`），并在管理端展示可选的证书 SHA-256 摘要。
- [外网经过宝塔云 WAF 反代大体积 APK 上传/下载可能受限制] → 同步更新 `docs/nginx_waf_media_optimization.md`，给出 `/api/app-update/` 专属反代豁免配置。
- [pure Python AXML 解析遇极端混淆清单] → 对本仓构建的真实 `app-arm64-v8a-release.apk` 执行端到端解析校验，并在单元测试中覆盖 UTF-8/UTF-16LE 字符串池夹具。
- [下载中恰逢锁屏页压栈] → `TriggerInstall` 与后台下载完成态统一经由 `AppUpdateHost` 判断当前栈顶是否安全页，不安全时仅置 `showDialog = true` 延后至解锁后提示。

