> **执行门禁规范**：本变更划分为 4 个受控阶段。每完成一个阶段的开发与验证后，需汇报验证结果并确认通过，再进入下一阶段。

## 1. 阶段一：后端服务器实例指纹与 JWT 跨服防穿透

- [x] 1.1 在 `backend/app/config.py` 新增可选配置 `server_instance_id: str = ""`（映射 `SERVER_INSTANCE_ID` 环境变量）并更新 `.env.example` 说明；新增 `backend/app/services/server_identity.py` 实现独立于 `dinoroar.db` 的 `server_id` 解析与 `data_dir/.server_instance_id` 持久化，确保重启稳定且拷贝数据库文件不撞车，在 `backend/app/main.py` 的 `GET /api/health` 中返回 `server_id` 字段，并通过本地调用与单元测试验证返回一致性
- [x] 1.2 修改 `backend/app/routers/auth.py` 在登录签发 JWT 时注入 `"iss": get_server_id()`，并在 `backend/app/auth.py` 的 `get_current_user` 与 `get_optional_current_user` 中校验 `payload.get("iss")`：存在 `iss` 且不等于当前 `server_id` 时返回 401（或返回 `None`），对无 `iss` 的存量旧令牌保持向下兼容放行
- [x] 1.3 新增 `backend/tests/test_server_identity_and_jwt.py` 单元测试，覆盖独立指纹文件生成/重启幂等、环境变量覆盖、`/api/health` 输出 `server_id`、同私钥异服 JWT `iss` 拦截（401）以及无 `iss` 旧令牌兼容场景，执行 `pytest` 确认全部通过
- [x] 1.4 撰写中文对接文档 `docs/android/服务器指纹与会话隔离对接文档.md`（说明 `/api/health` 新字段、JWT `iss` 校验规则及客户端隔离约定），并部署后端至 186 测试服务器验证 `/api/health` 与鉴权拦截行为正常

## 2. 阶段二：Android 三层目录底座、双分区 Prefs 与 `SessionResetCoordinator`

- [x] 2.1 新增 `android/app/src/main/java/com/example/dinoroar/data/local/StorageDirs.kt`，集中划分 L1 `sttModelsDir`（`filesDir/stt_models`）、L2 `serverCacheDir`（`cacheDir/server_scoped`）与 L3 `userMediaCacheDir`（`cacheDir/user_scoped`），并将新建媒体下载与临时采集写入收口至 `userMediaCacheDir`，编译验证零报错
- [x] 2.2 重构 `SecurePrefs.kt` 为 L1（`dinoroar_device_prefs`，严格白名单）与 L3（`dinoroar_session_prefs`，支持一键整文件清空）两个物理隔离分区，将 `serverUrl` / `intranetUrl` / `extranetUrl` 改为设备级全局配置，新增 `activeServerId`、`cachedAnchorServerId`、`cachedAnchorUsername` 及老版 `dinoroar_secure_prefs` 一次性幂等无损迁移逻辑，补充单元测试验证迁移不丢数据且按分区清理互不误伤
- [x] 2.3 新增 `StorageIsolationGuardTest.kt`（JUnit 守门员单元测试）：通过校验 `dinoroar_device_prefs` 键集严格处于设备级白名单内（禁止写入业务/账号键），并验证退登/换号/切服重置后 Room 全表与 `dinoroar_session_prefs` 均被彻底清空，而 `filesDir/stt_models/` 下的离线模型文件 100% 完好留存；执行 `./gradlew test` 验证通过
- [x] 2.4 为 `MediaCacheManager.kt` 新增安全的 `clearCache(context)`（基于 `cache.keys` 逐项 `removeResource` 避免文件锁冲突），并在 `DataRepository.kt` 与 `Daos.kt` 中扩展全维度未同步统计 `UnsyncedDataSummary`（涵盖未同步活跃日记、待同步删除日记、待上传/待删除附件、未同步人物与分类）并确保 `clearAllData()` 在挂起事务内执行 `database.clearAllTables()` 一锅端全清
- [x] 2.5 改造 `SyncManager.kt` 与各 Syncer（`DiaryLogSyncer`、`RelationshipSyncer`、`StickerAssetSyncer`、`AttachmentFileSyncer`）：引入 `AtomicLong sessionGeneration` 代际令牌与 `cancelAndAwaitIdle()`，确保落库前校验代际与会话一致性；新增 `SessionResetCoordinator.kt` 实现退登/换号/切服 6 步原子重置（取消 WorkManager → 停止等待 SyncManager → 切服时中断下载中 STT 任务并 **100% 保留 `filesDir/stt_models/`** → `await` 执行 `database.clearAllTables()` → 清空 `dinoroar_session_prefs` 与 `StickerConfigCache` → 清理 L3 `user_scoped`/根目录散落媒体/ExoPlayer（切服或断连额外清理 L2 `server_scoped` 与 Coil 缓存）），补充单测验证清库竞态下旧响应被丢弃且 STT 已下载模型完好无损

## 3. 阶段三：Android 切服/切号全链路守卫与 ViewModel 生命周期修复

- [x] 3.1 在 `Navigation.kt` 的 `NavDisplay` 中配置 `entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator())`，确保清栈退登/换号/切服时 `MainScreenViewModel`、`LogCreateViewModel`、`LogDetailViewModel`、`EnergyLedgerViewModel` 等全部页面 ViewModel 自动销毁；验证多账户进程内切换不再残留筛选器、签到状态或未保存草稿
- [x] 3.2 扩展 `DinoApiService.kt` / 网络探针解析 `HealthCheckResponse(server_id: String?)`；改造 `SettingsServerSection.kt` 保存流程：并发探测内外网 `server_id`，若两端均可达且 `server_id` 不一致则阻断保存，若 `server_id` 与当前活跃会话不一致则弹出全维度未同步提醒并确认后调用 `SessionResetCoordinator` 触发完整重置并跳转登录页，同 `server_id` 则无感保存地址；同时适配无 `server_id` 老版后端的手动确认兜底弹窗
- [x] 3.3 改造 `NetworkRouteManager.kt` 与 `AuthInterceptor.kt`：路由竞速与异常容灾降级时校验候选线路的 `server_id` 与当前会话 `activeServerId` 一致性（在 `ConnectionManager` 或路由配置缓存记录同指纹外网信息），拒绝向异服端点自动切换或重试带鉴权业务请求，并补充对应单元测试验证通过
- [x] 3.4 改造 `LoginScreen.kt`、`SessionAndLogoutDialogs.kt` 与 `Navigation.kt`：401 弹窗跳转登录仅清 Token 而保留 `(cachedServerId, cachedUsername)` 会话锚点并自动回显原用户名；登录提交前校验目标 `(targetServerId, inputUsername)`，仅完全一致时零清理保留离线日记，若变更账号或变更服务器则弹出防丢确认并通过 `SessionResetCoordinator` 原子清空前序残余数据（含无 `userId` 历史行与 `log_canvases`）；主动登出与断连统一接入全维度未同步详情弹窗及 `SessionResetCoordinator`

## 4. 阶段四：Android 响应式缓存与同步管线缺口修补、文档复核与最终回归

- [x] 4.1 在 `SecurePrefs` 暴露响应式 `serverUrlFlow` 与 `stickerConfigCacheFlow`，改造 `MainScreenViewModel.kt`、`DiaryListTab.kt`、`LogDetailViewModel.kt`、`LogCreateViewModel.kt` 等消费方实时订阅更新，同时移除 `LogCreateScreen.kt` 局部 `SecurePrefs(context)` 构造改用 Hilt 注入单例
- [x] 4.2 修补同步管线 4 处缺陷：在 `SyncManager.doSyncPipeline()` 阶段 0 接入 `CanvasRepository.syncCanvasesAndInventory()`；在 `DiaryLogSyncer.persistServerLog()` 中修正本地已存在同 `canvasInstanceId` 时同步覆写最新的 `imageUrl` 与 `aspectRatio`；将 `StickerAssetSyncer.syncStickerConfigDown()` 与 `SyncManager.syncDinoConfig()` 改为单事务全量替换；将 `RelationshipSyncer` 本地比对集合更换为 `getAllPersonsWithTemporary(userId)` 覆盖临时路人；补充或更新相关单元测试验证通过
- [x] 4.3 复核已前置定稿的 `docs/adr/0003-android-storage-tier-and-public-asset-standard.md` 与 `.agents/AGENTS.md`（若实施过程中类名、键名或测试文件名有微调则同步修正保持单一事实中心）
- [x] 4.4 **【最终集成验证】** 运行后端 `pytest` 全部测试、Android `./gradlew test` 全部单元测试（含 `StorageIsolationGuardTest`）以及 `scripts\build_apk.bat` 编译验证零报错；完成真机/模拟场景全链路验证（194 ↔ 186 切换后贴纸/画布/日记/关系人无错位且 STT 离线模型保留、同服 A ↔ B 切换与 401 换号无内存与数据库串库、同服同号 401 重登离线日记零丢失）
