# 任务清单：日记预拉取防旧覆盖自卫加固

- [x] 1. 部署预拉取本地心血自卫门禁
  - [x] 1.1 在 `app/src/main/java/com/example/dinoroar/data/sync/DiaryLogSyncer.kt` 的 `fetchAndPersistLatestLog` 中，在落库覆盖前查询 `localLog` 并判断 `!localLog.isSynced`
  - [x] 1.2 若本地未同步且版本/时间不落后于云端，放弃覆盖并安全返回 `true`，保护本地离线心血

- [x] 2. 编译与审计验证
  - [x] 2.1 运行 Gradle 执行完整编译检查，确保 0 错误
  - [x] 2.2 核对 `docs/Android日志使用分布与清理备查表.md`，确保条目与代码一致
