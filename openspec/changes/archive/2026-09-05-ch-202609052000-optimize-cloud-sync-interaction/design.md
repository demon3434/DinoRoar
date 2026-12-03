# 技术架构与设计：全链路数据同步健壮性重构与安全闭环

## 1. 整体架构与时序图

```
                ┌────────────────────────┐
                │ UI 交互层              │
                │ MainTopBar / PersonCat │
                └───────────┬────────────┘
                            │ (调用 sync(isManual))
                            ▼
              ┌───────────────────────────┐
              │ SyncManager (全局互斥调度) │
              │   syncMutex.tryLock()     │
              └─────────────┬─────────────┘
                            │
       ┌────────────────────┼────────────────────┐
       ▼                    ▼                    ▼
┌──────────────┐    ┌──────────────┐     ┌──────────────┐
│  阶段 0:     │    │  阶段 1:     │     │  阶段 2:     │
│ 个人信息/配置 │    │ 关系人与分类  │     │ 日记与画布    │
│ 修复时序与冗余 │    │ 优雅降级容错  │     │ 物理删除闭环  │
└──────────────┘    └──────────────┘     └──────┬───────┘
                                                │
                                                ▼
                                         ┌──────────────┐
                                         │  阶段 3:     │
                                         │ 附件与MD5秒传 │
                                         │ 结构化结果感知 │
                                         └──────┬───────┘
                                                │
                                                ▼
                                         ┌──────────────┐
                                         │  阶段 4:     │
                                         │ 贴纸与资产同步 │
                                         │ 移除二次配置  │
                                         └──────────────┘
```

---

## 2. 核心组件与数据模型设计

### 2.1 附件同步结果模型 (`AttachmentSyncResult`)

为解决底层异常被吞导致的伪报全局 Success 隐患，在 `AttachmentFileSyncer.kt` 中设计不可变结果模型：

```kotlin
data class AttachmentSyncResult(
    val totalPending: Int,
    val successCount: Int,
    val failedCount: Int,
    val skippedCount: Int,
    val errors: List<String> = emptyList()
) {
    val isAllSuccess: Boolean get() = failedCount == 0
}
```

- `syncAttachments(isManual: Boolean): AttachmentSyncResult`
- 在 `SyncManager` 阶段 3 接收此结果：若日记同步成功但附件存在上传失败（`failedCount > 0`），则将全局同步状态设置为明确的警告信息（或携带细粒度失败信息），让上层 Toast 提示："日记已同步，有 $failedCount 个附件待上传"，彻底避免用户误删原图。

### 2.2 物理多媒体安全清理闭环 (`DiaryLogSyncer.kt`)

在 `DiaryLogSyncer.kt` 中抽取并统一物理文件清理私有函数：

```kotlin
private suspend fun cleanupLogPhysicalAndDbAttachments(logUuid: String) {
    val attachments = attachmentDao.getAttachmentsForLog(logUuid)
    attachments.forEach { att ->
        att.localFilePath?.let { path ->
            try {
                val file = File(path)
                if (file.exists()) {
                    file.delete()
                    Log.i(TAG, "Deleted physical file for attachment ${att.uuid}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete physical file $path: ${e.message}")
            }
        }
    }
    attachmentDao.deleteAttachmentsForLog(logUuid)
}
```
**复用点**：
1. 用户删除日记成功上报云端后的清理点（原 81-88 行）；
2. 云端层叠删除本地不在活跃列表的孤儿日记点（原 226-246 行）；
确保所有分支的日记清理都遵循**“先物理文件 delete、后数据库记录 delete”**的原则，消除内存和磁盘泄露。

---

## 3. UI 交互与“假阳性”彻底根除

### 3.1 关系人管理界面 (`PersonCategoryManageScreen.kt`)
- 废弃局部脆弱的 `isSyncing` 逻辑，直接对齐 `MainTopBar` 的全局 `syncState`；
- 改造点击同步按钮事件处理：
  ```kotlin
  IconButton(
      onClick = {
          coroutineScope.launch {
              val result = syncManager.sync(isManual = true)
              when (result) {
                  is SyncState.Success -> {
                      Toast.makeText(context, "云端拉取同步成功！", Toast.LENGTH_SHORT).show()
                  }
                  is SyncState.Error -> {
                      Toast.makeText(context, "同步失败: ${result.error}", Toast.LENGTH_LONG).show()
                  }
                  else -> {}
              }
          }
      },
      enabled = syncState !is SyncState.Syncing
  )
  ```
- 当处于 `SyncState.Syncing` 状态时，展示统一的加载动效，杜绝重复点击与误报成功。

---

## 4. 健壮性与自愈设计

### 4.1 关系人同步优雅降级 (`RelationshipSyncer.kt`)
- 将原本直接 `throw e` 的行为改造为受控的降级捕获；
- 若分类或人物在同步时网络超时或解析异常，打出明确的错误日志，并向调用方返回局部失败状态，而不是抛出未捕获异常腰斩整个同步链条，确保日记核心数据的上传机会不被牺牲。

### 4.2 本地失效文件的智能校准 (`AttachmentFileSyncer.kt`)
- 当发现 `file.exists() == false` 时：
  - 若 `att.remoteUrl` 已经存在（云端已持有原文件，仅本地缓存丢失），直接调用 `attachmentDao.markSynced(att.uuid)` 帮助该记录自愈，不再阻塞未同步队列；
  - 若 `att.remoteUrl` 不存在（文件彻底物理丢失且未上报过），记录 Warning 日志并标记为已处理，防止其永久死循环停留在 `getUnsyncedAttachments` 列表中。

### 4.3 网络监听重复触发优化 (`SyncManager.kt`)
- 改造 `registerNetworkCallback` 的 `onAvailable`：移除外部重复的 `syncUserProfile()`，直接委托给受 `syncMutex` 保护的 `sync()` 方法，全流程单一事实源。
