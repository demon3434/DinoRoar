# 架构与技术设计：Atomic LWW 与 Fetch-Before-Edit

## 1. 总体架构图

```
┌─────────────────────────────────────────────────────────────┐
│                      用户交互层 (UI)                         │
│  ┌────────────────────────────┐  ┌───────────────────────┐  │
│  │   DiaryLogCard (无弹窗)    │  │  LogCreateScreen      │  │
│  │   - 移除 isConflict 红色角标│  │  - Fetch-Before-Edit  │  │
│  │   - 移除冲突解决按钮与弹窗 │  │  - 云端预拉取中状态提示│  │
│  └────────────────────────────┘  └───────────┬───────────┘  │
└──────────────────────────────────────────────┼──────────────┘
                                               │
                                               ▼
┌─────────────────────────────────────────────────────────────┐
│                      状态管理 (ViewModel)                   │
│  LogCreateViewModel.setupSession(editingLogUuid)             │
│  - 检查 syncManager.isOnline()                              │
│  - 若在线: 先 syncManager.refreshSingleLog(uuid) 更新本地库 │
│  - 若离线: 异常平滑捕获降级                                  │
│  - 从已落库最新的 Room 中解析加载正文/贴纸/人物/附件         │
└──────────────────────┬──────────────────────────────────────┘
                       │
                       ▼
┌─────────────────────────────────────────────────────────────┐
│                      同步协调层 (Sync Engine)                │
│  SyncManager: isOnline(), refreshSingleLog(uuid)            │
│  DiaryLogSyncer:                                            │
│  - fetchAndPersistLatestLog(uuid): 单篇云端拉取并 ACID 落库  │
│  - syncLogs(isManual):                                      │
│    * Atomic LWW 合并判决:                                    │
│      - serverLog.version > local.version ||                 │
│        serverLog.updated_at >= local.updatedAt              │
│        => 全量静默覆盖本地, isSynced=true, isConflict=false  │
│      - localLog.updatedAt > server.updated_at && !isSynced  │
│        => 本地保持最新, 本轮推上服务端                       │
│    * 彻底拔除 isConflict = true 写入                        │
└──────────────────────┬──────────────────────────────────────┘
                       │
       ┌───────────────┴───────────────┐
       ▼                               ▼
┌──────────────┐              ┌─────────────────┐
│ Room 数据库  │              │ 后端 REST API   │
│ (ACID 事务)  │              │ (GET /detail/)  │
└──────────────┘              └─────────────────┘
```

## 2. 关键组件与详细设计

### 2.1 网络层：DinoApiService
在 `DinoApiService` 声明单篇日记详情接口：
```kotlin
@GET("api/logs/detail/{uuid}")
suspend fun getLogDetail(@Path("uuid") uuid: String): LogResponse
```
后端已支持该接口（位于 `e:\code\DinoRoar\backend\app\routers\logs.py` 的 `@router.get("/detail/{uuid}")`），返回完整的 `LogResponse`，涵盖内容、人物关联、贴纸背景和附件列表。

### 2.2 同步引擎：DiaryLogSyncer
1. **合并策略纯粹化（Atomic Document LWW）**：
   在遍历 `activeServerLogs` 时：
   - 比较本地现有日志 `localLog`：
     - 若 `localLog == null` 或 `localLog.isSynced`：调用 `persistServerLog(serverLog, userId)` 全量覆盖；
     - 若 `!localLog.isSynced`：
       - 若 `serverLog.version > localLog.version || serverLog.updated_at >= localLog.updatedAt`：云端较新或同时，直接调用 `persistServerLog(serverLog, userId)` 覆盖本地，标记 `isSynced = true, isConflict = false`；
       - 若本地内容与服务端内容完全一致（`isContentIdentical == true`）：直接调用事务更新 `isSynced = true, isConflict = false`；
       - 若本地修改时间较新（`localLog.updatedAt > serverLog.updated_at`）：本地保持未同步状态，将在本轮推上服务端自增入库；
   - 彻底删除 `isConflict = true`、`serverContent`、`isConflictDetected` 等任何导致冲突状态的代码。
2. **单篇日记拉取与持久化（fetchAndPersistLatestLog）**：
   ```kotlin
   suspend fun fetchAndPersistLatestLog(uuid: String): Boolean = withContext(Dispatchers.IO) {
       val token = securePrefs.token ?: return@withContext false
       val userId = securePrefs.currentUserId
       try {
           val serverLog = apiService.getLogDetail(uuid)
           persistServerLog(serverLog, userId)
           syncAttachmentsMetadata(serverLog, userId)
           true
       } catch (e: Exception) {
           Log.w(TAG, "Fetch single log $uuid failed, will fallback to local Room: ${e.message}")
           false
       }
   }
   ```

### 2.3 状态管理层：LogCreateViewModel
在 `setupSession(sessionUuid: String, editingLogUuid: String?, cacheDir: File)` 中：
```kotlin
if (editingLogUuid != null) {
    if (syncManager.isOnline()) {
        isRefreshingRemote = true
        try {
            syncManager.refreshSingleLog(editingLogUuid)
        } catch (e: Exception) {
            Log.w(TAG, "Pre-fetch log failed, using local: ${e.message}")
        } finally {
            isRefreshingRemote = false
        }
    }
    // 接下来从本地 Room 数据库中读取必定最新的数据填充表单
    val log = repository.getLogByUuid(editingLogUuid)
    ...
}
```

### 2.4 UI 展现层：彻底移除冲突打扰
1. **`DiaryLogCard.kt`**：
   - 移除 `when` 分支中的 `log.isConflict`；
   - 移除卡片底部的黄色/红色“整理与秘密基地的冲突记忆”按钮及 `ConflictResolutionDialog` 渲染。
2. **`ConflictResolutionDialog.kt`**：
   - 删除该文件，彻底移除冲突弹窗。
3. **`LogCreateScreen.kt`**：
   - 当 `viewModel.isRefreshingRemote` 为 `true` 时，在界面顶部呈现细腻的加载提示条，避免用户误操作旧数据。

## 3. 架构合规性自查 (AGENTS.md)
- **单文件行数规范**：
  - `DiaryLogSyncer.kt`：保持在 260 行左右（远低于 500 行）；
  - `DiaryLogCard.kt`：删除冲突代码后精简到约 420 行（低于 500 行）；
  - `ConflictResolutionDialog.kt`：彻底删除，降低维护成本。
- **日志规范**：
  - 修改的日志调用同步更新至 `docs/Android日志使用分布与清理备查表.md`。
