# 技术设计：日记预拉取防旧覆盖自卫加固

## 1. 架构流程与防御门禁

```mermaid
flowchart TD
    Start([用户进入编辑日记]) --> CheckOnline{设备是否在线?}
    CheckOnline -- 否 --> LoadLocal[读取本地 Room 缓存直接进入编辑]
    CheckOnline -- 是 --> CallAPI[请求云端 GET /api/logs/detail/{uuid}]
    
    CallAPI --> QueryLocal[查询本地当前记录 localLog]
    QueryLocal --> CheckUnsynced{本地存在未同步修改<br>!localLog.isSynced ?}
    
    CheckUnsynced -- 否 (已同步或全新) --> Overwrite[安全落库云端最新数据并渲染]
    CheckUnsynced -- 是 (离线新写) --> CompareVersion{云端版本是否真正更新?<br>server.version > local.version ||<br>server.updated_at > local.updatedAt}
    
    CompareVersion -- 是 (其他端写了更新版本) --> Overwrite
    CompareVersion -- 否 (云端尚处于旧版本) --> ProtectLocal[🛡️ 阻断覆盖! 保护本地心血继续编辑]
    
    ProtectLocal --> Render[载入表单供用户编辑]
    Overwrite --> Render
```

## 2. 核心代码变更

在 [`DiaryLogSyncer.kt`](file:///e:/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/sync/DiaryLogSyncer.kt) 的 `fetchAndPersistLatestLog` 中部署门禁：

```kotlin
suspend fun fetchAndPersistLatestLog(uuid: String): Boolean = withContext(Dispatchers.IO) {
    val userId = securePrefs.currentUserId
    val token = securePrefs.token ?: return@withContext false
    try {
        val localLog = logDao.getLogByUuid(uuid)
        val serverLog = apiService.getLogDetail(uuid)

        // 自卫检查：若本地存在尚未同步上报的心血修改（!localLog.isSynced），绝不能被陈旧的云端数据覆盖！
        if (localLog != null && !localLog.isSynced) {
            val isServerReallyNewer = serverLog.version > localLog.version || 
                    serverLog.updated_at > localLog.updatedAt

            if (!isServerReallyNewer) {
                Log.i(TAG, "Fetch-Before-Edit: Protected local unsynced draft for $uuid (local v${localLog.version} >= server v${serverLog.version}).")
                return@withContext true
            }
        }

        persistServerLog(serverLog, userId)
        syncAttachmentsMetadata(serverLog, userId)
        Log.i(TAG, "Fetch-Before-Edit: Successfully fetched and persisted latest log $uuid (version ${serverLog.version}) from server.")
        true
    } catch (e: Exception) {
        Log.w(TAG, "Fetch-Before-Edit: Failed to fetch latest log $uuid from server, will fallback to local Room: ${e.message}")
        false
    }
}
```

## 3. 稳健性保障
- **不引入新依赖**：全链路均使用已有注入对象（`logDao`、`apiService`、`database`）；
- **行数控制**：代码增加不到 15 行，`DiaryLogSyncer.kt` 保持在 310 行左右，严格遵守低于 500 行的架构标准；
- **日志同步**：更新的日志输出同步记录到 `docs/Android日志使用分布与清理备查表.md`。
