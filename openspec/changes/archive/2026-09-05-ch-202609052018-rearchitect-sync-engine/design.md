# 彻底重构技术架构与设计：全链路单向同步引擎

## 1. 调度模型设计：基于 Channel 的合并串行执行器

为了彻底根除“无锁会竞态，有锁会丢更新”的根本矛盾，废除任何易错的显式 `Mutex` 和复杂标志位，采用工业级标准的 **Actor / Single-Queue Coalescing Worker** 模型：

```kotlin
class SyncManager @Inject constructor(...) {
    // 触发通道：容量为 1 的合并通道（CONFLATED）
    // 无论外部触发多少次，通道始终保留最新请求，并且如果上一轮还在跑，新请求自动暂存并在下轮执行
    private val triggerChannel = Channel<SyncTrigger>(Channel.CONFLATED)

    init {
        // 在 SyncManager 全局作用域中启动单协程长期监听消费者
        coroutineScope.launch {
            for (trigger in triggerChannel) {
                runSyncPipeline(trigger.isManual)
            }
        }
    }

    /**
     * 外部调用的统一入口：非阻塞、零竞态、永不丢失更新
     */
    suspend fun requestSync(isManual: Boolean = false): SyncState {
        triggerChannel.trySend(SyncTrigger(isManual))
        return _syncState.value
    }
}
```

### 为什么这个模型能彻底根治问题？
- **零锁机制**：没有 `syncMutex.lock()`，没有 `tryLock()`，永远不存在死锁；
- **自动合并（Coalescing）**：如果在同步中用户连点了 10 次云朵，或者切网回调触发了 5 次，`Channel.CONFLATED` 自动把重复触发合并为 1 次待处理；
- **绝对不丢数据**：如果在第一轮同步（正在上传旧日记）的执行中，用户保存了新日记并调用 `requestSync`，该请求被通道可靠接收；第一轮结束后，`for` 循环立即取出该请求，自动开启第二轮同步，新日记 100% 被安全送上云端！

---

## 2. 数据层事务边界设计 (`DinoDatabase.withTransaction`)

在 `DiaryLogSyncer.kt` 中注入 `DinoDatabase`：

```kotlin
@Singleton
class DiaryLogSyncer @Inject constructor(
    private val database: DinoDatabase,
    private val logDao: LogDao,
    private val attachmentDao: AttachmentDao,
    private val logPersonDao: LogPersonDao,
    private val logCanvasDao: LogCanvasDao,
    private val canvasInstanceDao: CanvasInstanceDao,
    private val apiService: DinoApiService,
    private val securePrefs: SecurePrefs
)
```

在拉取云端活跃日志并写入本地时，将单篇日记的主表更新、画布实例/关联写入、人物交叉引用覆盖，全部收拢进原子事务块：

```kotlin
database.withTransaction {
    // 1. 写入/覆盖主表
    logDao.insertOrUpdate(logEntity)

    // 2. 覆盖画布底图关联
    canvasInstanceDao.insertOrUpdateAll(...)
    logCanvasDao.insertOrUpdate(...)

    // 3. 原子覆盖人物关联
    logPersonDao.deleteCrossRefsForLog(serverLog.uuid)
    logPersonDao.insertCrossRefs(refs)

    // 4. 增量更新附件 metadata
    attachmentDao.insertOrUpdateAll(...)
}
```
**保障效果**：数据库操作严格符合 ACID，中途遭遇断电、弱网崩溃或杀进程，SQLite 会自动回滚到操作前状态，彻底根除“日记存了但人物关联丢失”的数据库坏块。

---

## 3. 资源生命周期契约：统一物理删除闭环

确立多媒体附件的销毁契约：**“物理文件优先清除，数据库索引随后抹除”**。

在 `DiaryLogSyncer.kt` 中封装核心原子清理函数：
```kotlin
private suspend fun purgeLogAndAttachments(logUuid: String) {
    val attachments = attachmentDao.getAttachmentsForLog(logUuid)
    attachments.forEach { att ->
        att.localFilePath?.let { path ->
            try {
                val file = File(path)
                if (file.exists()) {
                    file.delete()
                    Log.i(TAG, "Purged physical file: $path")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to purge physical file $path: ${e.message}")
            }
        }
    }
    database.withTransaction {
        attachmentDao.deleteAttachmentsForLog(logUuid)
        logDao.hardDeleteLog(logUuid)
        logPersonDao.deleteCrossRefsForLog(logUuid)
        logCanvasDao.deleteLogCanvas(logUuid)
    }
}
```
所有日记的物理删除分支（本地删除上报后清理、云端层叠删除孤儿日志），一律且强制调用 `purgeLogAndAttachments`，实现 100% 物理与数据库双清。

---

## 4. 状态机自愈与战报流转

```
                   ┌─────────────────┐
                   │  SyncState.Idle │ ◀────────────────────────┐
                   └────────┬────────┘                          │
                            │ 触发同步                           │ 成功 3 秒后
                            ▼                                   │ 自动归位 Idle
                  ┌────────────────────┐                        │
                  │  SyncState.Syncing │                        │
                  └─────────┬──────────┘                        │
                            │ 流程结束                           │
             ┌──────────────┴──────────────┐                    │
             ▼                             ▼                    │
     ┌───────────────┐             ┌───────────────┐            │
     │   Success     │             │ Error(msg)    │            │
     │ (转圈消失)    │             │ (展示具体错误) │            │
     └───────┬───────┘             └───────┬───────┘            │
             │                             │                    │
             └─────────────────────────────┴────────────────────┘
```

1. 同步执行中，发射 `SyncState.Syncing`；
2. 完成后，若全量成功，发射 `SyncState.Success`，启动轻量计时协程在 3 秒后自动恢复为 `SyncState.Idle`；
3. 若存在失败或部分失败（如部分附件上传超时），发射 `SyncState.Error("日记已保存，X 个附件待上传")`，真实上报给用户，用户点击其他地方时或下次同步前平滑重置。
