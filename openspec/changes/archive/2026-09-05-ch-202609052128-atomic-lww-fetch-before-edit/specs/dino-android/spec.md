# OpenSpec Delta: Atomic LWW & Fetch-Before-Edit

## ADD: 日记编辑前强制云端最新数据预拉取 (Fetch-Before-Edit)

### 需求描述
当用户打开某篇日记进行编辑时，若当前设备处于在线状态（有网络且用户已登录），应用必须先向服务端发起单篇日记查询请求，将云端最新的权威日记数据、关联人、贴纸背景和附件元数据写入本地 Room 数据库，然后再加载进编辑表单；若设备处于离线状态，则降级使用本地 Room 缓存进行离线编辑。

### 验收标准
1. **在线编辑场景**：
   - 保证进入编辑页面时呈现的是服务端的最新状态，杜绝覆盖其他设备已提交的新修改。
2. **离线平滑降级**：
   - 在飞行模式或网络连接超时情况下，自动捕获异常并降级使用本地 Room 缓存，允许用户正常编辑并在离线保存后待网络恢复自动同步。
3. **接口契约**：
   - `DinoApiService` 声明并正常调用 `@GET("api/logs/detail/{uuid}")`。

---

## MODIFY: 日记多端同步合并策略 (Atomic Document LWW)

### 需求描述
废除以弹窗为载体的交互式冲突解决机制（`ConflictResolutionDialog`），全面确立以日记整体最新版本号（`version`）和修改时间戳（`updated_at`）为唯一判决标准的原子文档最后写入胜出规则（Atomic Document Last-Write-Wins）。

### 验收标准
1. **零弹窗承诺**：
   - 彻底下线并删除 `ConflictResolutionDialog`，UI 层不再出现任何版本二选一弹窗。
2. **确定性状态收敛**：
   - 若 `serverLog.version > localLog.version` 或 `serverLog.updated_at >= localLog.updatedAt`：云端较新，直接全量覆盖本地 Room 数据库，`isSynced = true, isConflict = false`；
   - 若 `localLog.updatedAt > serverLog.updated_at` 且 `!localLog.isSynced`：本地保持最新未同步状态，在本轮同步中推向服务端自增入库。
3. **消除状态机死锁**：
   - 数据库中日志不再被标记为 `isConflict = true`，彻底消除僵死无法同步的缺陷。
