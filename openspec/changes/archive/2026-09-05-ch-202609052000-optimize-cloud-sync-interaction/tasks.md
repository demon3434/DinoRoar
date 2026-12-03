# 任务清单：全链路数据同步健壮性重构与安全闭环

- [x] 1. UI 层全面防重与真状态反馈（根除假阳性）
  - [x] 1.1 修改 `MainTopBar.kt`：实现云朵同步按钮在 `Syncing` 状态下 20dp `CircularProgressIndicator` 转圈展示与 `enabled = false` 禁用，完成后恢复稳定琥珀金云朵
  - [x] 1.2 修改 `PersonCategoryManageScreen.kt`：使用全局 `syncState` 控制加载态，并根据 `syncManager.sync()` 的实际返回值弹出对应的成功与失败 Toast，彻底根除假阳性

- [x] 2. SyncManager 互斥调度与重复探测优化
  - [x] 2.1 在 `SyncManager.kt` 中添加 `syncMutex.tryLock()` 校验并发重入，确保全局单一流水线并在 `finally` 块中可靠释放
  - [x] 2.2 优化 `SyncManager.kt` 中的 `registerNetworkCallback`，移除 `onAvailable` 中外部冗余的 `syncUserProfile()`，统一由 `sync()` 调度
  - [x] 2.3 修复 `SyncManager.kt` 中 `syncUserProfile()` 先赋值后比较的时序缺陷

- [x] 3. 数据安全与物理多媒体清理闭环（根除存储泄漏）
  - [x] 3.1 在 `DiaryLogSyncer.kt` 中封装统一的 `cleanupLogPhysicalAndDbAttachments(logUuid)` 函数，在日记删除上报成功后优先物理删除所有本地附件文件，再清除数据库记录
  - [x] 3.2 改造层叠删除逻辑统一复用物理清理函数，确保多端删除同步均无孤儿多媒体文件残留

- [x] 4. 附件同步结果感知与失效文件自愈（根除虚报成功与队列卡死）
  - [x] 4.1 在 `AttachmentFileSyncer.kt` 中引入 `AttachmentSyncResult` 结构化返回值，准确统计成功、失败与跳过数量
  - [x] 4.2 增强对本地物理文件已丢失（`file.exists() == false`）的自愈校验，防止损坏记录永久阻塞未同步队列
  - [x] 4.3 在 `SyncManager.kt` 中接收 `AttachmentSyncResult`，当存在附件上传失败时准确向上反馈失败状态，杜绝虚假 Success

- [x] 5. 关系人容错降级与网络冗余清理
  - [x] 5.1 修改 `RelationshipSyncer.kt`，对分类与人物同步异常进行优雅捕获与降级，避免阻断后续日记和多媒体的同步通道
  - [x] 5.2 移除 `StickerAssetSyncer.kt` 中冗余的二次贴纸配置拉取

- [x] 6. 编译校验与审计合规
  - [x] 6.1 执行完整 Gradle 编译校验，确保 0 错误
  - [x] 6.2 同步更新 `docs/Android日志使用分布与清理备查表.md`
