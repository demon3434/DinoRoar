# 任务清单：全链路单向同步引擎彻底重构

- [x] 1. 调度模型彻底重构（Actor / Conflated Channel）
  - [x] 1.1 在 `app/src/main/java/com/example/dinoroar/data/sync/SyncManager.kt` 中废除易错的 Mutex / tryLock，引入 `Channel<SyncTrigger>(Channel.CONFLATED)` 串行合并调度队列
  - [x] 1.2 在 `SyncManager` 构造中启动独立消费者循环处理触发，彻底消除并发竞态与丢失更新（Lost Trigger）隐患
  - [x] 1.3 实现状态机生命周期自动归位：`SyncState.Success` 在 3 秒后自动平滑重置为 `SyncState.Idle`
  - [x] 1.4 修改 `scheduleBackgroundSync`，将 WorkManager 策略从 `REPLACE` 调整为 `KEEP`，防止掐死正在传输大附件的 Worker

- [x] 2. 数据层事务原子化（ACID 级容灾）
  - [x] 2.1 修改 `app/src/main/java/com/example/dinoroar/data/sync/DiaryLogSyncer.kt`，构造注入 `DinoDatabase`
  - [x] 2.2 使用 `database.withTransaction` 包裹每篇云端日志及其外键（人物关联、画布关联、附件元数据）的入库操作，确保半同步异常时自动回滚

- [x] 3. 物理资源生命周期契约与自愈
  - [x] 3.1 在 `DiaryLogSyncer.kt` 中将 `purgeLogAndAttachments(logUuid)` 升级为受 `withTransaction` 保护的物理文件与数据库事务清理
  - [x] 3.2 保持 `AttachmentFileSyncer.kt` 中的 `AttachmentSyncResult` 细粒度统计与缺失本地原图的自愈逻辑

- [x] 4. UI 真实反馈与交互对齐
  - [x] 4.1 确认 `MainTopBar.kt` 云朵按钮由 `syncState` 驱动转圈与禁用（已落地，保持优雅）
  - [x] 4.2 确认 `PersonCategoryManageScreen.kt` 彻底废除局部布尔值，基于 `syncManager.sync()` 真实返回值弹出对应 Toast（已落地，保持优雅）

- [x] 5. 编译、功能回归与审计校验
  - [x] 5.1 执行完整 Gradle 编译，确保 0 错误
  - [x] 5.2 确保 `docs/Android日志使用分布与清理备查表.md` 与最终代码完全对应
