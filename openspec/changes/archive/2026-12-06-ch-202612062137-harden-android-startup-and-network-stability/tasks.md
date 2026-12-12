## 1. SecurePrefs 方案 A 分级存储与冷启动异步预热

- [x] 1.1 新增 `android/app/src/main/java/com/example/dinoroar/data/local/SecretPrefsVault.kt`，封装 `dinoroar_session_secret_prefs`（仅存取 `jwt_token` 与 `lock_pattern_*`）的后台初始化、3 秒 Keystore 超时看门狗与 `AEADBadTagException`/`KeyStoreException` 自愈重建降级（损坏或超时时置空敏感状态引导重登，严禁明文落盘敏感凭据），验证可在纯 JVM 单测环境下注入 mock 存储并模拟超时/损坏场景。
- [x] 1.2 新增 `android/app/src/main/java/com/example/dinoroar/data/local/SecurePrefsMigration.kt`，将原 `SecurePrefs.kt` 中旧版 `dinoroar_secure_prefs` 迁移逻辑抽离，并扩展为一次性、幂等、无损的 v1（加密双文件 `dinoroar_device_prefs` / `dinoroar_session_prefs`）→ v2（方案 A 分级三区）迁移器，验证升级后服务器地址、STT 设置、背包、蛋能量与令牌/锁屏序列完整保留且旧版持久化仅迁移一次。
- [x] 1.3 重构 `android/app/src/main/java/com/example/dinoroar/data/local/SecurePrefs.kt`（严格控制在 500 行内）：将 L1（`dinoroar_device_plain_prefs`）与 L3 非敏感业务区（`dinoroar_session_plain_prefs`）切换为普通 `MODE_PRIVATE` `SharedPreferences`，委托 `SecretPrefsVault` 异步管理敏感凭据；新增 `isReadyFlow`、`eggEnergyFlow` 与高频键内存镜像，替换热路径同步 `.commit()` 为内存更新加异步持久化；`clearSessionPrefs()` 同时原子清空 L3 明文与加密双区，保持 `createForTest` 签名向后兼容。
- [x] 1.4 改造 `DinoApplication.kt`、`MainActivity.kt` 与 `MainScreen.kt`：在 `DinoApplication.onCreate()` 后台启动 `securePrefs.warmUpAsync()`；`MainActivity.onCreate()` 首帧立刻渲染带主题配色的轻量化过渡画面退出系统白底占位窗，监听 `securePrefs.isReadyFlow == true` 后挂载 `MainNavigation` 并启动网络监听；在 `MainScreen.kt` 订阅 `securePrefs.eggEnergyFlow` 并删除 `produceState + delay(500)` 主线程轮询循环，验证冷启动主线程不再调用 `MasterKey` / `EncryptedSharedPreferences`。

## 2. 网络自适应路由防风暴与同步时序去重

- [x] 2.1 改造 `ConnectionManager.kt`：将 `probeHealth()` 与协程取消信号联动（通过 `invokeOnCompletion { call.cancel() }` 或 `suspendCancellableCoroutine`），确保协程被取消时实时中断底层 OkHttp Socket 连接，并通过单测验证取消外网探针后不再完成远端请求。
- [x] 2.2 改造 `NetworkRouteManager.kt` 与 `ServerHealthProbe.kt`（保持两文件均低于 500 行）：抽取 `NetworkSignature`（网络句柄 + Wi-Fi/蜂窝/VPN + Validated）并在 `onCapabilitiesChanged`/`onAvailable`/`onLost` 中去重过滤 RSSI/带宽波动；增加拓扑未变时的自动探测冷却（15 秒）与 `onResume` 冷却（10 秒，手动触发豁免）；双轨竞速给予内网 200ms 先发窗口再起外网探针；新增 `routeReadyEvents` 状态流在选线稳定后广播通知。
- [x] 2.3 改造 `MainActivity.kt` 与 `SyncManager.kt`（精简使 `SyncManager.kt` 物理行数低于 500 行）：`MainActivity.onResume()` 改为调用带冷却约束的路由检查入口；删除 `SyncManager` 内重复注册的 `registerNetworkCallback()`，改为订阅 `networkRouteManager.routeReadyEvents` 在已认证且非重置态下统一触发 `sync()`，验证切入 Wi-Fi 后不会与 300ms 防抖抢跑撞车。

## 3. 离线 STT 模型下载切网自愈与外网确认

- [x] 3.1 改造 `SttModelManager.kt` 与 `SttModelDownloadHelper.kt`：将 `downloadHttpClient` 流式 `readTimeout` 由 `10 MINUTES` 缩短为 `30 SECONDS`；在 `startModelDownload()` 下载期间并行监听 `securePrefs.serverUrlFlow`，检测到外网切换至内网（`networkRouteManager.isCurrentIntranet()`）时置位切轨标志并取消当前半开 `Call`，清空临时碎片后自动以高速内网重新发起一次下载并平滑更新进度提示（不依赖服务端 HTTP Range）。
- [x] 3.2 改造 `SettingsVoiceSttSection.kt`（确保物理行数不超过 500 行）：点击模型下载或热更新前检查网络通道，若非内网（处于外网/蜂窝线路）先弹出二次确认对话框提示模型体积与流量建议，用户确认后再调用 `startModelDownload()`，验证取消弹窗时不触发下载、内网直接下载无多余弹窗。

## 4. 客户端并发、日志与设置二级菜单状态修复

- [x] 4.1 改造 `LogCreateMediaManager.kt`：将 `updateCompressedAttachment` 调整为 `suspend` 函数并用 `withContext(Dispatchers.Main)` 包裹 `tempAttachments[index] = ...` 更新逻辑，确保图片与视频压缩完成后在主线程安全刷新 Compose 快照列表。
- [x] 4.2 改造 `NetworkModule.kt`：将 `provideLoggingInterceptor()` 的日志级别调整为 `HttpLoggingInterceptor.Level.NONE`，防止生产环境上传多媒体附件时全量缓冲请求体与泄露认证令牌或日记正文。
- [x] 4.3 改造 `SettingsScreen.kt`：将 `var menuState by remember { mutableStateOf(SettingMenuState.MAIN) }` 修改为 `rememberSaveable`，验证停留在设置二级或三级菜单退至手机桌面并返回完成恐龙序列解锁后，界面直接恢复原二级/三级菜单。

## 5. 磁盘环形诊断黑匣子与崩溃留痕

- [x] 5.1 更新 `StorageDirs.kt` 与新增 `android/app/src/main/java/com/example/dinoroar/media/DiagnosticFileStore.kt`：在 `StorageDirs` 增加 `logsDir`（`filesDir/logs/`，归属 L1 设备永久区）；在 `DiagnosticFileStore` 实现单线程后台队列追加写入与 256 KB 双文件轮转（`diag_current.log` ↔ `diag_prev.log`）及当前/上次日志读取与清理 API。
- [x] 5.2 改造 `DiagnosticLogger.kt`、`DinoApplication.kt` 与核心模块打点：在 `DinoApplication.onCreate()` 初始化磁盘黑匣子并安装 `UncaughtExceptionHandler` 同步落盘崩溃栈；在 `SecurePrefs` 预热/降级、`MainActivity` 首帧就绪、`NetworkRouteManager` 签名变更/切线结果、`SttModelManager` 下载起止/切轨及 `SyncManager` 阶段耗时处补充脱敏打点。
- [x] 5.3 改造 `SettingsAppearanceAndDiagnosticsSection.kt`：在「诊断与调试日志」卡片支持切换查看和一键复制“本次运行日志”与“上次/历史运行留存日志”，验证强杀重启后仍能读取上次黑匣子记录且复制内容完整。

## 6. 单元测试、规范门禁与文档同步

- [x] 6.1 扩充并运行 Android 单元测试：更新 `StorageIsolationGuardTest.kt`（覆盖方案 A 三区物理隔离、v1→v2 无损迁移、敏感库超时/损坏降级且不写明文、L1 诊断日志不随重置删除），在 `NetworkAndLoginIsolationTest.kt` 新增 `NetworkSignature` 波动去重、冷却节流与探针协程取消单测，新增 `DiagnosticFileStoreTest.kt` 校验 256 KB 轮转；执行 `.\gradlew.bat testDebugUnitTest` 确认全部通过。
- [x] 6.2 更新架构与复用文档：同步更新 `docs/adr/0003-android-storage-tier-and-public-asset-standard.md`（反映方案 A 首选项分层与 L1 `filesDir/logs/`）与 `docs/reusable_modules_guide.md`（登记 `SecretPrefsVault`、`SecurePrefsMigration`、`DiagnosticFileStore` 与 `SecurePrefs` 新增导出流）。
- [x] 6.3 执行全仓质量门禁与真机 APK 构建校验：运行 `docs/reusable_modules_guide.md` 中的三端 500 行上限扫描脚本确认所有修改与新增 `.kt` 文件均严格 `<= 500` 行，并执行 `scripts/build_apk.bat`（或 `.\gradlew.bat assembleDebug`）确认调试版 APK 编译产出无误。

