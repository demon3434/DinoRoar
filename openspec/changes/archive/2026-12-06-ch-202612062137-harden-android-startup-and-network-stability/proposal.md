## Why

2026 年 12 月 6 日傍晚 17:30~17:38 期间，手机端在户外外网状态下触发 153 MB 离线语音模型下载（`GET /api/stt/models/sensevoice_small_int8/download`），回家接入家庭 Wi-Fi 切换内网并提交日记后，应用界面卡死，且杀掉 App 重开后持续停留在系统默认白底恐龙启动占位窗，直至重启手机才恢复。结合玩客云（`192.168.7.52`）服务端日志与 Android 客户端全链路代码审计，共定位到以下需立即根治的故障根因与隐性缺陷：

1. **主线程同步初始化 `EncryptedSharedPreferences`/Keystore 与高频锁竞争**：`MainActivity` 通过 Hilt 在主线程同步构造 `SecurePrefs`（连续触发 1 次 `MasterKey` + 2 次 `EncryptedSharedPreferences` 跨进程 Binder IPC），叠加 `MainScreen` 每 500ms 主线程轮询 `eggEnergy`、`NetworkRouteManager` 高频写 `serverUrl.commit()` 与保存日记写盘，极易在切网高压下引发主线程阻塞或系统 `keystore2` 会话挂死，导致强杀重开后仍无法完成首帧渲染。
2. **切网测线风暴、假取消与双头同步抢跑**：`NetworkRouteManager.onCapabilitiesChanged` 未过滤 Wi-Fi 信号强度（RSSI）与带宽波动，导致 50 秒内每 3~6 秒成对打出双轨 `/api/health` 探测；`ConnectionManager` 同步阻塞请求未绑定协程取消，内网胜出后仍未能中断外网 socket；`SyncManager` 独立注册 `NetworkCallback` 在切网 0ms 携旧线路与 `NetworkRouteManager` 300ms 防抖撞车。
3. **大体积离线模型下载切网挂死**：153 MB 模型流式下载 `readTimeout` 长达 10 分钟，外网切内网后半开 TCP 流长期挂死且不会自动切至内网高速重下，外网点击下载亦无流量/大文件二次提醒。
4. **并发状态写入、生产日志缓冲与设置子菜单状态丢失隐患**：`LogCreateMediaManager` 在 `Dispatchers.IO` 线程直接改写 Compose `SnapshotStateList`；`NetworkModule` 全局开启 `HttpLoggingInterceptor.Level.BODY` 带来大附件内存缓冲与敏感信息泄露风险；`SettingsScreen` 使用 `remember` 而非 `rememberSaveable` 保存 `menuState`，从设置二级/三级页面切至桌面并返回解锁后无法恢复原二级菜单；同时缺少跨重启落盘的诊断黑匣子。

## What Changes

- **采用方案 A 重构 `SecurePrefs` 分级存储并实现冷启动异步预热**：
  - 按敏感度物理拆分：L1 设备区（`dinoroar_device_plain_prefs`）与 L3 高频非敏感业务区（`dinoroar_session_plain_prefs`）使用普通 `MODE_PRIVATE` `SharedPreferences`（零 Keystore 阻塞），仅 `jwt_token` 与 `lock_pattern` 保留在独立加密库 `dinoroar_session_secret_prefs` 中；退登/换号/切服时同时整文件全清 L3 明文与加密两区。
  - 抽离 `SecurePrefsMigration.kt` 承载 v1 → v2 一次性幂等无损迁移；抽离 `SecretPrefsVault.kt` 隔离 Keystore 打开、3 秒超时看门狗及 `AEADBadTagException`/`KeyStoreException` 自愈重建降级。
  - 在 `DinoApplication` 启动期后台异步预热 `SecurePrefs`，`MainActivity` 立刻绘制带主题色的轻量首帧过渡视图并订阅 `isReadyFlow`（告别无限白底启动卡死）；为 `eggEnergy` 新增响应式 `eggEnergyFlow` 彻底移除 `MainScreen` 500ms 主线程轮询；为高频读取键建立内存镜像缓存。
- **治理 `NetworkRouteManager` 测线风暴、真取消与同步统一驱动**：
  - 在 `NetworkRouteManager` 引入 `NetworkSignature` 去重过滤纯信号/带宽波动，增加自动探测与 `onResume` 冷却节流（手动点击顶栏测线豁免冷却）。
  - 为 `ConnectionManager.probeHealth` 绑定协程取消句柄 `Call.cancel()`，双轨并发给予内网 200ms 先发窗口，避免内网秒通后仍打扰外网。
  - 移除 `SyncManager` 内独立的 `NetworkCallback`，改由 `NetworkRouteManager` 在选线稳定后发布 `routeReadyEvents` 统一触发同步。
- **强化客户端离线 STT 模型下载切网自愈与外网确认（不改服务端、不做 HTTP Range 断点续传）**：
  - 将 `SttModelManager` 流式下载 `readTimeout` 从 10 分钟缩减为 30 秒；下载期间订阅 `serverUrlFlow`，检测到外网切入内网时主动中断旧半开流并自动通过内网高速重新下载。
  - 在「语音识别设置」页面处于外网或蜂窝线路点击下载模型时，弹窗二次确认提示。
- **修复客户端并发、生产网络日志缓冲与设置二级页面锁屏后丢失缺陷**：
  - `LogCreateMediaManager.updateCompressedAttachment` 切回 `Dispatchers.Main` 更新 `tempAttachments`。
  - `NetworkModule` 将生产环境 `HttpLoggingInterceptor.Level` 降级为 `NONE`。
  - `SettingsScreen` 将 `menuState` 改为 `rememberSaveable`，确保进入设置二级/三级页面切后台解锁后精准恢复原菜单页。
- **落地 L1 磁盘双文件环形诊断“黑匣子”日志**：
  - 新增 `DiagnosticFileStore.kt` 配合 `DiagnosticLogger` 异步写盘至 L1 目录 `filesDir/logs/diag_current.log`（超 256 KB 轮转 `diag_prev.log`），记录冷启动耗时、切网与模型下载关键节点及未捕获异常堆栈；设置页诊断模块支持切换查看与复制本次/上次运行日志。

## Capabilities

### New Capabilities
- `android-startup-and-diagnostics`: 定义客户端冷启动非阻塞首帧渲染、敏感加密存储异步预热与 Keystore 超时/损坏自愈降级，以及 L1 磁盘双文件环形诊断黑匣子与崩溃留痕能力。

### Modified Capabilities
- `android-storage-layer-isolation`: 细化方案 A 分级首选项存储介质划分（L1/L3 非敏感明文私有存储 + L3 敏感凭证独立加密文件 + L1 诊断日志保留）、v1→v2 无损幂等迁移、`eggEnergyFlow` 响应式订阅与高频键内存镜像。
- `android-network-adaptive-routing`: 增加 `NetworkSignature` 波动去重过滤、自动探测与 `onResume` 冷却节流、内网 200ms 错峰先发与底层 `Call.cancel()` 真取消，以及由 `routeReadyEvents` 统一驱动自动同步。
- `hybrid-stt-model-hosting`: 增加客户端离线语音模型流式下载 30 秒短读超时、切入内网自动中断旧流并重下（不依赖服务端 Range 断点续传），以及外网/蜂窝下载前二次确认弹窗。
- `dino-android`: 新增设置二级/三级菜单状态跨安全锁屏恢复要求，以及多媒体压缩结果主线程安全回写与生产 HTTP Body 日志关闭要求。

## Impact

- **Android 客户端（`android/app/src/main/java/com/example/dinoroar/` & `android/app/src/test/`）**：
  - 核心变更涉及 `DinoApplication.kt`、`MainActivity.kt`、`data/local/`（`SecurePrefs.kt`、新增 `SecurePrefsMigration.kt` 与 `SecretPrefsVault.kt`、`StorageDirs.kt`）、`network/`（`NetworkRouteManager.kt`、`ConnectionManager.kt`）、`data/sync/SyncManager.kt`、`di/NetworkModule.kt`、`stt/`（`SttModelManager.kt`、`SttModelDownloadHelper.kt`）、`media/`（`DiagnosticLogger.kt`、新增 `DiagnosticFileStore.kt`）与 `ui/`（`MainScreen.kt`、`LogCreateMediaManager.kt`、`SettingsScreen.kt`、`SettingsVoiceSttSection.kt`、`SettingsAppearanceAndDiagnosticsSection.kt`）。
  - 严格遵守单文件 500 行上限与 ADR-0003 三层存储隔离；现有老版本配置无损升级，已有隔离单元测试保持兼容并新增专项回归单测。
- **服务端与 Web 端**：无任何修改，不需要升级玩客云服务端镜像或调整数据库表结构。
- **工程文档（`docs/`）**：需同步更新 `docs/adr/0003-android-storage-tier-and-public-asset-standard.md` 与 `docs/reusable_modules_guide.md`。

