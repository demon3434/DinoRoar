## Context

本次变更针对 2026 年 12 月 6 日傍晚线上暴露的客户端假死及冷启动白屏问题进行全链路加固（问题复盘见 `proposal.md`）。现有约束与底座基线如下：
- **三层存储隔离标准（ADR-0003）**：L1（`filesDir/stt_models/` 与全局配置）、L2（`cacheDir/server_scoped/`）、L3（Room 数据库、`dinoroar_session_*`、`cacheDir/user_scoped/`、`MediaCacheManager` 与路由级 ViewModel）不可破坏，必须保持 `StorageIsolationGuardTest` 白名单门禁通过。
- **单文件 500 行硬上限（`AGENTS.md`）**：当前 `SecurePrefs.kt` 已 493 行、`SyncManager.kt` 已 502 行、`NetworkRouteManager.kt` 已 426 行，本次设计必须在拆分/瘦身层面提前消除超行风险，严禁先膨胀后拆分。
- **零服务端改动边界**：已确认不引入服务端代码改造或 HTTP `Range` 断点续传，所有网络鲁棒性与下载自愈能力均在 Android 端完成。

## Goals / Non-Goals

**Goals:**
- 彻底消除主线程同步等待 Android Keystore / `EncryptedSharedPreferences` 导致的冷启动白屏阻塞及高压锁竞争。
- 消除 Wi-Fi 信号波动导致的 3 秒高频双轨测线风暴，消除 `SyncManager` 与 `NetworkRouteManager` 切网撞车抢跑，并实现落败 HTTP 探针的底层真取消。
- 实现 153 MB 离线 STT 模型下载的 30 秒短读超时保护、切入内网自动中断半开连接并重下自愈，以及外网下载二次确认。
- 修复媒体压缩跨线程写 Compose 状态、生产环境 HTTP 全量 Body 缓冲以及设置子菜单解锁后回退一级菜单的状态丢失问题。
- 落地 L1 磁盘双文件环形诊断“黑匣子”，支持跨强杀/崩溃留存与设置页一键复制。

**Non-Goals:**
- 不修改玩客云后端代码、不新增服务端接口、不实现 HTTP `Range` 模型断点续传。
- 不替换 `EncryptedSharedPreferences` 为第三方非标准加密库；仍沿用 Jetpack Security 对敏感凭据（`jwt_token`、`lock_pattern`）加密，仅调整分层策略（方案 A）。
- 不改变既有九宫格/伪装游戏安全返回死锁防御与 `ExternalProtectedActivity` 计数模型。

## Decisions

### Decision 1：`SecurePrefs` 方案 A 分级存储与冷启动异步预热

采用**方案 A（分级明文 + 敏感隔离加密）**替代旧版全量同步加密双文件：

1. **三份物理首选项划分与文件拆分**：
   - `dinoroar_device_plain_prefs`（L1 设备永久区，普通 `MODE_PRIVATE`）：仅存白名单键值（`server_url`、`intranet_url`、`extranet_url`、`is_stt_enabled`、`selected_stt_engine`、`prefs_migration_version`）。零 Keystore 依赖，切网写 `serverUrl` 与读写零阻塞。
   - `dinoroar_session_plain_prefs`（L3 会话业务区，普通 `MODE_PRIVATE`）：存放高频非敏感业务与锚点键（`current_username`、`nickname`、`active_server_id`、`cached_anchor_*`、`egg_energy_*`、`sticker_inventory_*`、`canvas_inventory_*`、`sticker_config_cache`、`unlocked_dinos_*`、`has_synced_stickers_*`、`last_synced_inventory_*`、`lock_version_*`、`is_camouflage_enabled_*`、`is_wifi_only_*`、`current_theme_id_*`、`global_video_quality_*`）。
   - `dinoroar_session_secret_prefs`（L3 敏感凭据区，加密）：由新增 `SecretPrefsVault.kt` 托管，**仅存放 `jwt_token` 与 `lock_pattern_*`**。
   - **架构拆分防超 500 行**：新增 `SecurePrefsMigration.kt` 承载 v0/v1 → v2 一次性幂等无损迁移；新增 `SecretPrefsVault.kt` 承载 `MasterKey` / `EncryptedSharedPreferences` 打开、3 秒超时看门狗与自愈重建逻辑；`SecurePrefs.kt` 聚焦统一门面、白名单校验、高频键内存镜像与响应式 `StateFlow` 暴露。
2. **异步预热、超时看门狗与安全降级**：
   - 在 `DinoApplication.onCreate()` 立即启动 `applicationScope`（`Dispatchers.IO`）调用 `securePrefs.warmUpAsync()`，并在其中打开两份明文库、执行 v1→v2 迁移、在 `withTimeoutOrNull(3000L)` 保护下初始化 `SecretPrefsVault`，完成后置位 `SecurePrefs.isReadyFlow = true`。
   - 若 `SecretPrefsVault` 3 秒超时（如系统 `keystore2` 进程挂死）或抛出 `AEADBadTagException` / `KeyStoreException` / `GeneralSecurityException`：记录黑匣子诊断日志，若为密钥损坏则删除损坏的 `dinoroar_session_secret_prefs.xml` 并尝试重建一次；若仍超时或不可用，则将内存 `token` 置空、`lockPattern` 回退默认值并释放 `isReadyFlow = true`，**严禁将 `jwt_token` 或 `lock_pattern` 降级明文落盘**。用户最坏情况下仅需重新登录，绝不会无限期卡死系统白屏。
   - **主界面首帧非阻塞**：`MainActivity.onCreate()` 先加载主题（从明文或预置主题立即读取，不阻塞 Keystore），第一时间渲染带应用主题背景色的轻量化过渡画面退出系统 SplashScreen，待 `isReadyFlow == true` 后挂载 `MainNavigation` 并调用 `networkRouteManager.startMonitoring()`。
3. **高频内存镜像与消除 500ms 主线程轮询**：
   - `SecurePrefs` 对 `serverUrl`、`token`、`username`、`activeServerId`、`eggEnergy`、`lockPattern` 维护 `@Volatile` / `MutableStateFlow` 内存镜像：读取直走内存，写入先更新内存流并用 `apply()`（或挂起/IO 线程落盘）替代热路径同步 `.commit()`，避免主线程或 OkHttp 拦截器竞争锁。
   - 为 `eggEnergy` 新增 `eggEnergyFlow: StateFlow<Int>`（随用户切换或 `clearSessionPrefs()` 联动刷新），彻底删除 `MainScreen.kt` 中的 `produceState + delay(500)` 主线程轮询死循环。
4. **测试兼容**：`SecurePrefs.createForTest(devicePrefs, sessionPrefs, legacyPrefs = null, secretPrefs = sessionPrefs)` 保持现有 3 参单测签名默认向后兼容，并在 `StorageIsolationGuardTest` 增补 v1→v2 迁移与 L3 敏感/明文双区全清断言。

*备选方案对比*：方案 B（保留全量加密仅做异步预热）在每次 `eggEnergy`/`serverUrl` 写入时仍需跨锁加解密全量高频 XML，且需要维护全量密钥缓存，复杂度与故障面均大于方案 A；方案 A 兼顾安全边界与零阻塞，用户已明确选择方案 A。

### Decision 2：`NetworkRouteManager` 去噪防风暴、`Call` 真取消与统一驱动 `SyncManager`

1. **拓扑签名去重（`NetworkSignature`）**：
   - 在 `NetworkRouteManager` 中引入 `NetworkSignature(networkHandle: Long, isWifi: Boolean, isCellular: Boolean, isVpn: Boolean, isValidated: Boolean)`。
   - `onCapabilitiesChanged`、`onAvailable`、`onLost` 先抽取当前活动网络签名；若新旧签名完全一致（典型场景：Wi-Fi RSSI 信号格数或上下行带宽评估每秒跳动），直接忽略不刷新防抖计时器。
2. **稳定内网与 `onResume` 冷却节流**：
   - 记录 `lastAutoProbeElapsedMs` 与上次命中通道状态：当当前拓扑签名未变化且距上次自动探测不足 `AUTO_PROBE_COOLDOWN_MS`（建议 `15_000L`）时跳过自动探测；`MainActivity.onResume()` 调用 `raceAndSwitchRoutes(isManualTrigger = false)` 时受 `RESUME_PROBE_COOLDOWN_MS`（建议 `10_000L`）节流；顶栏手动点击测线传 `isManualTrigger = true` 绕过冷却。
3. **底层 OkHttp `Call` 实时取消与内网 200ms 先发窗口**：
   - `ConnectionManager.probeHealth` 改造为 `suspendCancellableCoroutine`（或绑定 `coroutineContext[Job]?.invokeOnCompletion { call.cancel() }`）调度 OkHttp 异步 `enqueue` / 可取消执行，保证上层 `extraDeferred.cancel()` 时毫秒级关闭底层 Socket。
   - 双轨并发测线时，`intraDeferred` 立即发起，`extraDeferred` 先 `delay(200L)` 再发起（Happy Eyeballs 偏置）：家庭内网通常在 20~50ms 返回并直接取消 `extraDeferred`，从而根本不向公网转发器发出多余 `/api/health` 请求。
   - 为控制 `NetworkRouteManager.kt` 物理行数严格 < 500 行，可将 `NetworkSignature` 提取逻辑与探针辅助结构拆入 `ServerHealthProbe.kt`。
4. **单一网络监听源驱动自动同步**：
   - 删除 `SyncManager.kt` 中重复的 `registerNetworkCallback()`（同时使 `SyncManager.kt` 从 502 行降至 500 行以内）。
   - `NetworkRouteManager` 新增 `routeReadyEvents: SharedFlow<String>`，在防抖与选线仲裁成功（含 0ms 蜂窝快轨与双轨选线切入可用线路）后发射事件；`SyncManager` 在初始化作用域内订阅 `routeReadyEvents`，仅当已登录且非重置态时执行 `sync()`，彻底消除“第 0ms 携旧地址同步与第 300ms 切网撞车”。

### Decision 3：153 MB 离线 STT 模型下载切网自愈与外网确认

1. **短读超时**：将 `SttModelManager.downloadHttpClient` 的 `readTimeout` 由 `10 MINUTES` 缩减为 `30 SECONDS`，遇到网络黑洞半开连接时快速超时并由 `SttModelDownloadHelper` 删除 `.download.tmp` / `.extract.tmp` 残留。
2. **下载中监听切入内网自动重下**：
   - 在 `SttModelManager.startModelDownload()` 作用域内并行收集 `securePrefs.serverUrlFlow`：当下载开始时基地址处于外网，而在途期间 `serverUrlFlow` 切换为符合 `networkRouteManager.isCurrentIntranet()` 的内网地址时，置位内部重试标记 `isRouteSwitchRestartRequested = true` 并调用 `activeDownloadCall?.cancel()`。
   - 下载协程捕获中断并识别为路由切内网重下后（限自动重下 1 次防循环），清空旧 `.tmp`、不向 UI 抛失败 Toast、直接用新内网地址重新拉取流式包并在进度文案提示“已切入家庭内网，正在高速重下...”。
3. **外网下载二次确认**：在 `SettingsVoiceSttSection.kt` 点击模型下载/更新按钮时，通过 `networkRouteManager.isCurrentIntranet()`（或检查当前基地址与网络状态）判断：非内网时先弹 `AlertDialog` 提示模型约占用较大流量、建议回家连接 Wi-Fi 后下载，用户确认后再调用 `startModelDownload()`。

### Decision 4：并发、生产日志与设置子菜单状态修复

1. **主线程写 Compose 状态**：将 `LogCreateMediaManager.updateCompressedAttachment` 声明为 `suspend` 函数并使用 `withContext(Dispatchers.Main)` 包裹 `tempAttachments[index] = ...`，杜绝 `Dispatchers.IO` 并发修改 Compose Snapshot 列表。
2. **关闭生产全量 Body 日志**：在 `NetworkModule.provideLoggingInterceptor()` 中将日志级别设为 `HttpLoggingInterceptor.Level.NONE`，彻底消除大附件上传时的全量请求体内存缓冲与 Token/日记泄露风险。
3. **设置子菜单跨锁屏恢复**：在 `SettingsScreen.kt` 将 `var menuState by remember { mutableStateOf(SettingMenuState.MAIN) }` 替换为 `rememberSaveable { mutableStateOf(SettingMenuState.MAIN) }`。`SettingMenuState` 枚举自带 `Bundle` 序列化支持，配合全局 `rememberSaveableStateHolderNavEntryDecorator()`，在切桌面压入伪装游戏/九宫格锁屏并解锁退栈后，自动恢复原二级或三级菜单状态（注：伪装/九宫格是压在 `Settings` 之上的新栈顶，`Settings` 被装饰器移出组合树但保留 `SaveableStateRegistry`，因此 `remember` 丢失而 `rememberSaveable` 保留）。

### Decision 5：L1 磁盘双文件环形诊断“黑匣子”

1. **存储定位与文件拆分**：在 `StorageDirs.kt` 增加 `logsDir(context)` 指向 `filesDir/logs/`（明确归属 ADR-0003 L1 设备永久区，退登/换号/切服不删除）。新增 `DiagnosticFileStore.kt` 封装单线程后台队列（`Executors.newSingleThreadExecutor()`）与双文件轮转（`diag_current.log` 达到 `256 * 1024` 字节时覆盖重命名为 `diag_prev.log` 后新建 `diag_current.log`）。
2. **关键链路打点与崩溃钩子**：
   - `DiagnosticLogger` 初始化时挂接 `DiagnosticFileStore`，所有 `trace()` / `traceStage()` / `"E"` 级别日志同步送入内存环形缓冲与后台磁盘写队列（仅写磁盘不阻塞调用线程）。
   - 在 `DinoApplication.onCreate()` 安装 `Thread.setDefaultUncaughtExceptionHandler` 兜底将崩溃堆栈同步冲刷写入 `diag_current.log` 后交还系统默认处理器；关键打点覆盖：进程启动、`SecurePrefs` 预热耗时与降级事件、`MainActivity` 首帧就绪耗时、`NetworkSignature` 变化与切线结果、STT 模型下载起止/切轨/失败、日记保存与同步阶段耗时。
3. **UI 查看与复制**：扩展 `SettingsAppearanceAndDiagnosticsSection.kt`，支持在“本次运行日志”与“上次/历史黑匣子日志”间切换预览和一键复制。

## Risks / Trade-offs

- **[Risk] Keystore 在异常手机上持续挂起导致降级重登** → **Mitigation**: 仅 `jwt_token` 与 `lock_pattern` 在加密库；超 3 秒或解密损坏时置空会话回到登录页引导重登，且不丢失设备服务器地址、STT 模型、未同步 Room 日记（若同账号重登则按会话锚点无损续传）。
- **[Risk] 方案 A 将非敏感业务状态移出加密文件后的隐私影响** → **Mitigation**: L3 明文文件采用 Android 沙盒 `Context.MODE_PRIVATE` 隔离，同设备其他无 Root 应用无法访问；真正涉及身份凭证的 `jwt_token` 与本地解锁密码 `lock_pattern` 依然由 Android Keystore AES256-GCM/SIV 加密保护，退登/换号/切服时明文与密文双文件同步整删。
- **[Risk] `NetworkRouteManager` 冷却窗口过长导致快速出入家门切换不及时** → **Mitigation**: 冷却仅作用于“拓扑签名完全未变”的重复事件；一旦发生 Wi-Fi 连接/断开/切换为蜂窝，签名必然变化，立即绕过冷却进入 300ms 防抖或 0ms 蜂窝快轨。
- **[Risk] 诊断黑匣子泄露用户日记正文或 Token** → **Mitigation**: 只打点状态、耗时、URL 基地址和异常摘要，禁止打印 `Authorization` 头、完整 HTTP Body 或日记正文；随着 `NetworkModule` 关闭 `Level.BODY`，进一步消除敏感明文进入日志通道的可能。

## Migration Plan

1. **老版本客户端平滑升级**：首次升级到新版本后，`SecurePrefsMigration` 在 IO 线程检测 `dinoroar_device_plain_prefs` 版本号 `< 2`：依次读取旧版 `dinoroar_device_prefs`、`dinoroar_session_prefs`（及极早期 `dinoroar_secure_prefs`），将非敏感键分流至明文分区、将 `jwt_token` 与 `lock_pattern` 写入新 `dinoroar_session_secret_prefs`，提交迁入版本标记后清理旧文件，全程用户无感且幂等。
2. **回滚策略**：本次变更全部局限在 Android 客户端本地存储兼容迁移与运行时调度，未改动服务端协议或数据库 Schema；如需回滚只需重新下发旧版 APK（注意回滚后可能需重新登录一次）。
3. **工程文档与门禁**：代码实施完毕后同步更新 `docs/adr/0003-android-storage-tier-and-public-asset-standard.md` 与 `docs/reusable_modules_guide.md`，运行 JUnit 全量单元测试、三端 500 行扫描脚本及 `scripts/build_apk.bat` 本地构建验证。

