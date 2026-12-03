# 任务清单：Atomic LWW 与 Fetch-Before-Edit

- [x] 1. 接入网络层单篇日记详情接口
  - [x] 1.1 在 `app/src/main/java/com/example/dinoroar/network/DinoApiService.kt` 中接入 `@GET("api/logs/detail/{uuid}") suspend fun getLogDetail(@Path("uuid") uuid: String): LogResponse`

- [x] 2. 重构同步引擎为纯粹 Atomic LWW 与单篇拉取能力
  - [x] 2.1 修改 `app/src/main/java/com/example/dinoroar/data/sync/DiaryLogSyncer.kt`：彻底废除 `isConflictDetected` 分支与 `isConflict = true` 赋值
  - [x] 2.2 在 `DiaryLogSyncer.kt` 中落实云端最新（`version` 较大或 `updated_at` 较新）无条件静默覆盖本地（`isSynced = true, isConflict = false`）
  - [x] 2.3 在 `DiaryLogSyncer.kt` 中新增 `fetchAndPersistLatestLog(uuid: String): Boolean`，支持单篇日记拉取与 ACID 落库
  - [x] 2.4 在 `app/src/main/java/com/example/dinoroar/data/sync/SyncManager.kt` 中暴露 `isOnline()` 与 `refreshSingleLog(uuid: String)` 代理方法

- [x] 3. 编辑日记页面实施 Fetch-Before-Edit 预拉取
  - [x] 3.1 在 `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateViewModel.kt` 的 `setupSession` 中，针对 `editingLogUuid != null` 优先在线拉取云端最新数据并刷新 Room 库，随后载入最新表单数据
  - [x] 3.2 在 `LogCreateViewModel.kt` 中添加 `isRefreshingRemote` 状态支持
  - [x] 3.3 在 `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt` 中优雅展现拉取过渡，防止误操作

- [x] 4. UI 层彻底移除冲突弹窗与告警
  - [x] 4.1 在 `app/src/main/java/com/example/dinoroar/ui/main/components/DiaryLogCard.kt` 中移除 `isConflict` 相关角标、按钮与弹窗调用
  - [x] 4.2 彻底删除 `app/src/main/java/com/example/dinoroar/ui/main/components/ConflictResolutionDialog.kt`

- [x] 5. 编译、功能回归与日志备查表核对
  - [x] 5.1 运行 Gradle 执行完整编译检查，确保 0 错误
  - [x] 5.2 同步更新 `docs/Android日志使用分布与清理备查表.md`
