# 提案：日记预拉取防旧覆盖自卫加固（Safeguard Unsynced Edit）

## 1. 背景与隐患描述

在上一轮落地了“编辑前云端预拉取（Fetch-Before-Edit）”机制后，系统成功杜绝了在线状态下载入旧缓存导致覆盖云端新日记的问题。然而，在深度代码审计与极端并发推演中，我们捕获了一个可能导致数据丢失的边界缺陷：

- **场景复现**：
  1. 用户在离线状态（如地铁、飞行模式）下编辑了日记 A 并保存，本地 Room 数据库已保存了包含最新修改的数据（`isSynced = false`, `version = 2`）；
  2. 随后用户回到有网络环境，手机刚恢复网络连接（`syncManager.isOnline()` 立即变为 `true`）；
  3. 此时后台同步尚未完成，用户立即再次点击进入日记 A 进行编辑；
  4. 编辑页面发起 `fetchAndPersistLatestLog(uuid)` 请求云端；
  5. 云端由于尚未收到本地最新的修改，返回的依然是服务端的**陈旧旧版本（version = 1）**；
  6. 客户端在无前置检查的情况下直接调用了 `persistServerLog`，将云端的陈旧旧版本写入了 Room 库，**导致用户刚刚在离线时写好的最新心血被反向覆盖抹除**！

## 2. 解决方案与核心原则

- **本地未同步心血自卫原则（Self-Defense Guard）**：
  在 `fetchAndPersistLatestLog` 执行覆盖前，必须先查询本地是否存在尚未同步的修改（`localLog != null && !localLog.isSynced`）：
  - 只有当服务端的版本号真正大于本地（`serverLog.version > localLog.version`）或者更新时间确实晚于本地（`serverLog.updated_at > localLog.updatedAt`）时，才允许云端覆盖；
  - 若服务端的版本号并不更新（`serverLog.version <= localLog.version`）且更新时间早于或等于本地，**坚决放弃覆盖，绝对保护本地未同步心血**，确保用户继续在自己最新修改的基础上进行编辑。

## 3. 质量承诺（不引入任何新 Bug）
- **零结构改动**：不改动任何数据库 schema、Entity 字段或网络协议；
- **纯防御门禁**：仅在 `fetchAndPersistLatestLog` 内部增加一个轻量级的前置 `if` 判决门禁；
- **平滑兼容**：已同步日记（`isSynced=true`）或新拉取日记（`localLog=null`）完全不受影响，原流程 100% 保持不变。
