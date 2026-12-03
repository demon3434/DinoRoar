## Context

详见 [proposal.md](./proposal.md) 中的问题溯源以及已定稿架构标准 [ADR-0003](../../../docs/adr/0003-android-storage-tier-and-public-asset-standard.md)。当前系统在单设备日常使用中存在三类合法切换场景，但底层存储与网络/导航生命周期尚未将其严格区分：

1. **同服务器内外网切线**（家庭 WiFi ↔ 蜂窝网络 / 路由器重拨改 IP）：同一后台数据库实例，必须无感保持登录态与全部本地缓存；
2. **同服务器切换账号**（账号 A → 账号 B，含主动登出重登与 401 弹窗重登）：L1 设备级离线模型与 L2 大体积公共素材磁盘文件可安全保留免重下，但所有轻量业务数据、会话首选项、隐私媒体与页面 ViewModel 必须彻底清空隔离；
3. **切换服务器环境**（例如 194 生产库 ↔ 186 测试库）：两套数据库自增 ID、账号体系与上传文件相互独立，仅 L1 设备级静态资产（`filesDir/stt_models/` 与设备级配置）可跨服保留，其余所有业务表、会话键值以及 L2/L3 缓存目录必须彻底清空并重登。

同时，项目后续还会迭代类似“画布商城”的公共素材模块（如背景音乐商城、页面装饰商城），设计上采用 **“规范对外分 3 级 + Room/Prefs 轻量持久化默认一锅端全清 + 磁盘大文件物理 3 分区”** 的务实策略，做到即使未来开发者遗忘隔离规则也绝不发生跨号/跨服污染。

## Goals / Non-Goals

**Goals:**
- 建立服务端实例指纹（`server_id`）与 JWT `iss` 跨服防穿透校验，彻底区分“同服换线”和“切换服务器”，并兼容 `sync_194_to_186.py` 克隆数据库的场景。
- 建立 Android L1 / L2 / L3 物理存储隔离体系（`SecurePrefs` 双分区 + `StorageDirs` 三目录分区），确保 `filesDir/stt_models/` 离线语音模型在退登、换号、切服下 **100% 保留**。
- 实现 Room 数据库与 `dinoroar_session_prefs` 在重置时的 **Fail-Closed 一锅端全清**，并配套自动化单元测试守卫设备永久区白名单边界，消除未来新增表或字段的遗漏风险。
- 实现原子化、代际安全的 `SessionResetCoordinator`，覆盖主动退出、断开连接、主动切服、401 换号/换服重登四条链路，并挂载 Navigation3 `ViewModelStoreNavEntryDecorator` 彻底消除跨号内存残留。
- 修复 `serverBaseUrl` / `stickerConfigMap` 静态绑定、主同步管线缺画布同步、贴纸/恐龙表只增不删、`DiaryLogSyncer` 不更新已有画布 URL、`RelationshipSyncer` 漏对账临时路人等 5 处基础缓存缺陷。

**Non-Goals:**
- 不改造服务器后端多租户隔离架构（后端单机仍按单实例部署，通过 `server_id` 与 JWT `iss` 识别实例边界）。
- 不支持同一部手机同时免清理并行保存多个服务器的离线未同步草稿（切服前必须显式确认清理或先同步，降低数据归属复杂度）。
- 本次变更不改变任何业务功能 UI 布局或数据库原有表字段名（除必要的新增会话锚点键值与局部方法签名调整）。

---

## 核心架构总览

### 1. 存储物理分区与清理粒度（规范 3 级 + 轻量全清）

```
/data/data/com.example.dinoroar/
├── files/
│   └── stt_models/                         [L1 设备永久区] 离线语音模型（永不清）
│       ├── sensevoice_small_int8/
│       └── paraformer_zh_small_int8/
│
├── shared_prefs/
│   ├── dinoroar_device_prefs               [L1 设备永久区 · 严格白名单]
│   │                                         仅存: server_url / intranet_url / extranet_url (全局共享)
│   │                                               is_stt_enabled / selected_stt_engine / migration_ver
│   └── dinoroar_session_prefs              [L3 会话临时区 · 重置一律 clear() 整文件清空]
│                                             token / username / active_server_id / 锚点(server_id, username)
│                                             sticker_config_cache / 背包 / 蛋能量 / 主题 / 锁屏图案 / 未来商城键
│
├── databases/
│   └── dino_database                       [Room 12表 · 退登/换号/切服统一 clearAllTables() 全清]
│                                             不维护 L2/L3 删表白名单，新增表自动免疫遗漏；重登 0.2s 全量拉取
│
└── cache/                                  [磁盘物理三分区 · StorageDirs]
    ├── server_scoped/                      [L2 服务器公共素材大文件] 仅断连/切服整目录删除（同服换号复用）
    ├── user_scoped/                        [L3 用户私有媒体文件] 退登/换号/断连/切服整目录删除 + 根目录兜底扫除
    ├── dino_media_cache/                   [L3 ExoPlayer SimpleCache] 所有重置按 keys 逐项移出
    └── image_cache/                        [L2/L3 Coil DiskCache] 切服/断连必清（可选按重置清空）
```

### 2. `SessionResetCoordinator` 6 步原子重置管线

```
  触发点: 退出登录 / 断开连接 / 设置页切服 / 401重登换号或换服
                               │
                               ▼
  [Step 1] 全维度未同步守卫检查 (DataRepository.getUnsyncedSummary)
           • 活跃未同步日记 + 本地待删除日记 + 未同步附件 + 未同步人物与分类
           • 若任一项 > 0 -> 弹出详情弹窗，用户选「先去同步」或「强行放弃并清空」
                               │
                               ▼
  [Step 2] 冻结后台任务 & 同步代际隔离 (SyncManager + WorkManager)
           • WorkManager.cancelUniqueWork("DinoRoarSyncWork")
           • SyncManager.incrementSessionGeneration() -> 后续所有旧响应落库前校验失效直接丢弃
           • SyncManager.cancelAndAwaitIdle() (等待在途协程退出写库临界区)
           • 若为切服(FULL_SERVER_RESET): sttModelManager.cancelCurrentDownload() (仅停未完下载，不删已完模型)
                               │
                               ▼
  [Step 3] Room 数据库挂起同步全清 (await withTransaction)
           • 无论是 USER_ONLY 还是 FULL_SERVER_RESET：统一执行 database.clearAllTables()
           • 未来新增任何实体表无需登记白名单即可自动清光，彻底根治漏删
                               │
                               ▼
  [Step 4] 分层清空 SecurePrefs & 内存单例
           • 统一清空 dinoroar_session_prefs + StickerConfigCache.clear()
           • 完整保留 dinoroar_device_prefs（全局服务器地址与 L1 STT 偏好；仅用户点「断开连接」时可选清空生效 URL）
                               │
                               ▼
  [Step 5] 按 L1/L2/L3 清理磁盘媒体 & 解码器缓存 (严禁触碰 filesDir/stt_models/)
           • 所有重置必清: cacheDir/user_scoped/ + cacheDir 根目录历史散落媒体
                           (CAP_*, REC_*, IMG_*, VID_*, *_image.png, *_video.mp4, *.m4a)
                         + MediaCacheManager.clearCache(context)
           • 仅切服/断连(FULL_SERVER_RESET)额外清: cacheDir/server_scoped/ + Coil memoryCache/diskCache
                               │
                               ▼
  [Step 6] 导航栈清零回 Login，NavDisplay 自动销毁全部业务 ViewModel
           • backStack.clear(); backStack.add(Login)
           • ViewModelStoreNavEntryDecorator 自动释放 MainScreenViewModel / LogCreateViewModel / EnergyLedgerViewModel 等
```

### 3. `server_id` 切服与双轨校验状态机

```
               用户在 SettingsServerSection 点击「保存配置地址」
                               │
                               ▼
         并发探测可达的内网 /api/health 与外网 /api/health
                               │
        ┌──────────────────────┼──────────────────────┐
        ▼                      ▼                      ▼
  两端均可达但             均不可达 / 无           至少一端可达且
  intra.server_id !=      server_id 字段          有效 server_id 一致
  extra.server_id         (老版本服务端)                │
        │                      │                      ▼
        ▼                      ▼             比较 targetServerId vs activeServerId
  ⛔ 直接拦截保存          提示确认「未检测到             │
  提示“内外网指向          服务器指纹，无法确定    ┌─────────┴─────────┐
  不同服务器”              是否同服”，按保守处理    ▼                   ▼
                          提供保留或重置选项   相同 (同服换线)      不同 (切换服务器!)
                                                  │                   │
                                                  ▼                   ▼
                                            ✅ 直接更新设备级      ⚠️ 弹出切服防丢确认弹窗
                                            URL，零清库、保Token    确认 -> 走 SessionResetCoordinator
                                                                   (FULL_SERVER_RESET) 并跳 Login
```

---

## Decisions

### Decision 1: `server_id` 持久化于 `data_dir/.server_instance_id` 而非 `dinoroar.db`
- **选择**：后端新增 `backend/app/services/server_identity.py`，优先级为 `settings.server_instance_id`（环境变量 `SERVER_INSTANCE_ID`） > 读取/原子生成 `os.path.join(settings.data_dir, ".server_instance_id")` 中的 UUIDv4 字符串；在 `GET /api/health` 返回 `"server_id": get_server_id()`。
- **原因**：项目中存在 `sync_194_to_186.py` 等运维脚本，可能将 194 生产库 `dinoroar.db` 直接拷贝到 186 测试机。若把 `server_id` 存进 `dinoroar.db`，拷贝后两台服务器将拥有相同的 `server_id`，彻底失去环境隔离意义。存入独立隐式文件 `.server_instance_id`（配合 `.env` 中显式可配置的 `SERVER_INSTANCE_ID`）可确保拷贝 DB 文件时两机指纹仍天然不同，且容器正常重启时保持恒定。
- **替代方案**：存入 `dinoroar.db` 的系统配置表（否决，拷贝 DB 即失效）；每次启动随机生成（否决，容器重启会被手机误判为切换了新服务器导致每次重启都要清库重登）。

### Decision 2: JWT `iss` 签发与向后兼容校验
- **选择**：`routers/auth.py` 登录签发 Token 时在 payload 注入 `"iss": get_server_id()`。`auth.py` 中 `get_current_user` 与 `get_optional_current_user` 解析 JWT 后，检查 `token_iss = payload.get("iss")`：若 `token_iss` 存在且 `token_iss != get_server_id()`，在 `get_current_user` 抛出 401（在 `get_optional_current_user` 返回 `None`）；若 `token_iss is None`（存量老客户端升级前签发的 Token），保留兼容放行。
- **原因**：防止 194 与 186 使用相同默认 `SECRET_KEY`（`backend/app/config.py:8`）时发生 JWT 跨服穿透；同时避免服务刚上线瞬间把所有老版本 App 存量用户的 30 天有效期 Token 全部踢下线。
- **替代方案**：强制要求两台部署机器配置不同 `SECRET_KEY`（易在测试环境遗漏，且无主动错误语义）；强制拒收无 `iss` Token（影响老客户端平滑升级）。

### Decision 3: `SecurePrefs` 物理双分区拆分与一次性幂等迁移
- **选择**：经深度复盘，放弃容易在未来维护时出错的 3 分区拆分，在 `SecurePrefs` 内部物理拆分为 **2 个** `EncryptedSharedPreferences` 文件（共享同一 `MasterKey`）：
  1. **`dinoroar_device_prefs`（L1 设备级 · 严格白名单）**：仅允许保存 `server_url`、`intranet_url`、`extranet_url`（全部**去掉 `_$user` 后缀**改为全局设备级共享）、`is_stt_enabled`、`selected_stt_engine`、`prefs_migration_version`；
  2. **`dinoroar_session_prefs`（L3 会话临时区 · 退登/换号/切服整文件 `clear()`）**：保存 `jwt_token`、`current_username`、`active_server_id`、`cached_anchor_server_id`、`cached_anchor_username`、`nickname`、`sticker_config_cache`、`egg_energy`、`sticker_inventory`、`canvas_inventory`、`last_synced_inventory`、`has_synced_stickers`、`lock_pattern`、`lock_version`、`is_camouflage_enabled`、`is_wifi_only`、`current_theme_id`、`global_video_quality`、`unlocked_dinos`。
- **401 锚点保留机制**：401 令牌过期时仅将 `jwt_token` 置 `null`，完整保留 `dinoroar_session_prefs` 里的 `cached_anchor_server_id` 与 `cached_anchor_username`（及 `current_username` 供登录页自动回显）；当 `LoginScreen` 校验到登录成功或提交前目标 `(targetServerId, inputUsername)` 与锚点不匹配时，再经确认弹窗后整文件清空 `dinoroar_session_prefs`。
- **老版本无损迁移**：初始化时检查 `prefs_migration_version < 1`，若存在旧版 `dinoroar_secure_prefs`，按 `current_username` 将该账号的旧值及全局地址迁入新双分区并标记版本（不立即物理删除旧文件，保证幂等安全）。
- **收益**：未来开发新商城（如 `bgmInventory`、`decorConfigCache`）按惯例写入 `dinoroar_session_prefs`，任何重置自动整文件清光，零记忆成本。

### Decision 4: `StorageDirs` 磁盘物理三分区（L1 保护 + L2 公共素材 + L3 隐私媒体）
- **选择**：新增 `com.example.dinoroar.data.local.StorageDirs` 统一管理磁盘缓存目录，为未来大体积公共素材留出标准化高速复用区，同时兜底清理根目录散落文件：
  - **L1 设备永久区**：`StorageDirs.sttModelsDir(context)` → `File(context.filesDir, "stt_models")`（任何清理流程严禁触碰）；
  - **L2 服务器公共素材大文件**：`StorageDirs.serverCacheDir(context)` → `File(context.cacheDir, "server_scoped")`（供未来背景音乐音频包、装饰动画包等大文件使用，同服换号保留、换服/断连整删）；
  - **L3 账号会话私有媒体**：`StorageDirs.userMediaCacheDir(context)` → `File(context.cacheDir, "user_scoped")`（存放日记照片/视频/录音下载及临时采集文件，退登/换号/切服均整目录删除）。
- **根目录兜底清理**：`SessionResetCoordinator` 清理 L3 磁盘文件时，除清空 `user_scoped/` 外，同步扫描 `context.cacheDir` 根目录下历史遗留与未按规范放入子目录的临时媒体文件（`*_image.png`, `*_video.mp4`, `*.m4a`, `CAP_*`, `REC_*`, `IMG_*`, `VID_*`, `temp_VID_*`, `imported_*.m4a`）予以一并删除，确保即便未来偶尔忘写子目录也不会跨号泄漏。

### Decision 5: Room 统一 `clearAllTables()` 全清 + 设备永久区白名单单测门禁
- **选择**：放弃早期设想的“按表区分 L2/L3 选择性删表 + 12 张实体反射逐个登记”的方案，改为 **Room 任何重置均统一执行 `database.clearAllTables()`**。
- **原因**：Room 内目前所有配置表加起来仅几十 KB，同服换号极其低频，重新全量拉取贴纸/画布/恐龙配置仅需约 0.2 秒。与其维护一套脆弱的删表白名单（未来新加 `bgm_tracks` 或 `decor_items` 表一旦漏登记就可能遗留污染），不如直接在退登/换号/切服时一锅端全清整库。
- **防线互补**：配合编写 `StorageIsolationGuardTest` JUnit 单元测试，直接守卫：
  1. `dinoroar_device_prefs` 仅包含明确登记的设备级白名单键（`server_url` / `intranet_url` / `extranet_url` / `is_stt_enabled` / `selected_stt_engine` / `prefs_migration_version`），严禁出现业务键；
  2. `SessionResetCoordinator` 无论执行 `USER_ONLY` 还是 `FULL_SERVER_RESET`，均触发 `database.clearAllTables()` 且 `filesDir/stt_models/` 下的测试模型文件 100% 完好存在。

### Decision 6: `SyncManager` 代际令牌与 `cancelAndAwaitIdle()` 防竞态
- **选择**：在 `SyncManager` 中新增 `private val sessionGeneration = AtomicLong(0)` 与受互斥锁/Job 追踪保护的 `activeSyncJob: Job?`：
  - `doSyncPipeline` 开始时捕获 `val capturedGen = sessionGeneration.get()` 与 `val capturedUser = securePrefs.username`；
  - 在 `SyncManager`、`DiaryLogSyncer`、`RelationshipSyncer`、`StickerAssetSyncer`、`AttachmentFileSyncer` 每个阶段网络请求返回后、**写入 Room 或 `SecurePrefs` 前**，调用 `ensureGenerationValid(capturedGen, capturedUser)`；若代际已变化或账号已变更，立即抛出 `CancellationException("Session changed during sync")` 中止后续落库。
  - `SessionResetCoordinator` 调用 `syncManager.cancelAndAwaitIdle()` 时，先递增 `sessionGeneration.incrementAndGet()`，再取消 `activeSyncJob` 并 `join()` 等待其退出（附带合理超时保护后强制继续），确保清库后绝无残余协程回写。

### Decision 7: `MediaCacheManager` 与 `Coil` 安全清理
- **选择**：`MediaCacheManager`（ExoPlayer `SimpleCache` 单例）在进程存活期间始终持有目录锁，直接 `cacheDir.deleteRecursively()` 在有锁时会抛异常或损坏 `.exi` 索引。因此为其新增 `clearCache(context: Context)` 方法：通过 `getCache(context)` 遍历 `cache.keys.toList()` 并调用 `cache.removeResource(key)` 安全移除所有流媒体缓存分片，**不销毁 `SimpleCache` 单例且不锁死后续播放器使用**。图片侧在 L2 切服/断连清理时通过 `context.imageLoader.memoryCache?.clear()` 与 `context.imageLoader.diskCache?.clear()`（在 IO 线程）清理 Coil 缓存。

### Decision 8: Navigation3 `ViewModelStoreNavEntryDecorator` 接入
- **选择**：在 `Navigation.kt` 的 `NavDisplay` 中显式配置：
  ```kotlin
  entryDecorators = listOf(
      rememberSaveableStateHolderNavEntryDecorator(),
      rememberViewModelStoreNavEntryDecorator()
  )
  ```
  验证当前 `libs.versions.toml` 已引入 `androidx-lifecycle-viewmodel-navigation3:2.10.0` 与 `nav3Core:1.0.1`，无需新增第三方依赖。配置后，当 `executeLogout` 或切服清空 `backStack` 移出 `Main` / `LogCreate` / `LogDetail` / `EnergyLedger` 时，对应路由的 `ViewModelStore.clear()` 将由 Navigation3 框架自动触发。

### Decision 9: 单服同步与响应式缓存 5 处缺口集中修复
1. `SecurePrefs` 暴露 `serverUrlFlow: StateFlow<String>` 与 `stickerConfigCacheFlow: StateFlow<String>`（写入属性时同步更新 `_flow.value`）；`MainScreenViewModel`、`LogDetailViewModel`、`LogCreateViewModel` 订阅 `StateFlow` 派生的 `serverBaseUrl` 与 `stickerConfigMap`；`LogCreateScreen.kt` 第 79 行移除 `remember { SecurePrefs(context) }`，改为直接复用从 `MainNavDependencies` 透传下来的 Hilt 单例 `SecurePrefs`。
2. `SyncManager.doSyncPipeline()` 阶段 0 增加 `canvasRepository.syncCanvasesAndInventory()`（优雅容错同贴纸同步，不因单接口异常阻断日记主体同步）。
3. `DiaryLogSyncer.persistServerLog()` 中修正画布实例写入逻辑：即使 `canvasInstanceDao.getInstanceById(canvasInstanceId)` 已存在，只要服务端返回的 `imageUrl` 与本地 `dbInstance.imageUrl` 不同（或 `aspectRatio` 不同），就构造更新后的 `CanvasInstanceEntity` 在同一事务中覆写更新。
4. `StickerAssetSyncer.syncStickerConfigDown()` 与 `SyncManager.syncDinoConfig()` 改用 `database.withTransaction { dao.deleteAll(); dao.insertOrUpdateAll(...) }` 事务全量替换（与 `CanvasRepository` 现有模式保持一致）；`RelationshipSyncer` 获取本地待比对全集时使用 `personDao.getAllPersonsWithTemporary(userId)` 替代 `getAllActivePersons(userId)`，使 `isTemporary = true` 的临时路人同样参与服务端缺失回收对账。

---

## Risks / Trade-offs

- **[Risk] 194/186 老版服务端未升级（`/api/health` 暂未返回 `server_id`）时客户端尝试切服**
  → **Mitigation**：客户端将 `HealthCheckResponse.server_id` 设为可空字段；若目标端点连通但未返回 `server_id`，在 `SettingsServerSection` 弹出明确提醒（「当前服务端版本较旧未提供实例指纹，无法自动判断是否更换了数据库；若已切换至新服务器请勾选“重置本地缓存并重登”，若仅为同一服务器改 IP 可选择“仅保存地址”」），不强制卡死流程。
- **[Risk] 切服前如果用户先断开了网络无法探测新地址的 `/api/health`**
  → **Mitigation**：离线状态下在设置页修改服务器地址并保存时，若无法探测目标 `server_id` 且新地址字符串不同于原 `intranetUrl`/`extranetUrl`，弹窗让用户显式二选一（「仅切换路线地址」vs「切换至新服务器并清空本地缓存重登」），禁止静默绕过隔离。
- **[Risk] `MainActivity` 启动与 `SyncManager` 初始化时网络自动触发同步**
  → **Mitigation**：`SyncManager` 在 `token == null` 或 `activeServerId` 尚未与当前 `serverUrl` 匹配确认时拒绝自动同步；且登录成功后 `LoginScreen` 先锚定 `activeServerId` 与 `cached_anchor_*`，再触发导航进主页发起同步。
- **[Risk] 迁移旧版 `dinoroar_secure_prefs` 时如果用户在多个账号间切换过导致同一份文件里有多个 `_$user` 键**
  → **Mitigation**：迁移逻辑仅根据迁出瞬间记录的 `current_username` 确定唯一归属账号迁入 `dinoroar_session_prefs`；其旧版服务器地址迁入 `dinoroar_device_prefs`；迁移失败不清除老值并打诊断日志，保证数据零丢失。

---

## Migration Plan

1. **先发后端（186 测试 → 194 生产）**：
   - 先部署带 `server_id` 与向后兼容 JWT `iss` 校验的后端服务；
   - 确认 194 与 186 在 `.env` 中分别配置了不同的 `SERVER_INSTANCE_ID`（或依赖各自独立持久化目录生成不同的 `.server_instance_id`）；
   - 老版本 Android 客户端访问升级后的后端完全无感知（`/api/health` 多出字段被 `ignoreUnknownKeys = true` 忽略，无 `iss` 老 Token 仍被服务端兼容放行）。
2. **再发 Android 客户端**：
   - 老版本用户覆盖安装新 APK 冷启动时，`SecurePrefs` 构造期完成老数据向双分区的一次性幂等迁移；
   - 已登录存量用户在首次健康探测或 `SyncManager` 同步时自动从 `/api/health` 回填 `activeServerId` 与 `cachedAnchorServerId`（基于已有 `username` 回填 `cachedAnchorUsername`）；
   - 存量散落在 `context.cacheDir` 根目录的临时附件将在下次登出/切号/切服时由兼容清理逻辑一并回收，而 `filesDir/stt_models/` 中的离线模型完整延续无需重下。
3. **回滚策略**：
   - 若服务端发现 `iss` 校验异常，可通过环境变量或热更回退开关临时降级放行；
   - 客户端若需回退旧版，因旧 `dinoroar_secure_prefs` 键名在迁移首版可保留只读副本（仅新版本不读取），降级风险可控（不建议在已跨服重登后混用新旧 APK）。
