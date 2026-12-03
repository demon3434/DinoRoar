# Implementation Tasks: ch-202607232211-multi-user-lock-sync

## 1. Room 数据库与 SecurePrefs 多用户隔离重构

- [x] 1.1 修改 `Entities.kt`：在 `LogEntity`, `AttachmentEntity`, `PersonEntity`, `PersonCategoryEntity` 中增加 `userId: String` 字段并建立索引。
- [x] 1.2 更新 `DinoDatabase.kt`：升级数据库版本，添加数据库迁移策略 `MIGRATION_12_13`，确保老版本安装包平滑升级不丢失本地历史数据。
- [x] 1.3 重构 `Daos.kt`：改造 `LogDao`, `AttachmentDao`, `PersonDao` 中的 SQL 查询，全量追加 `userId = :userId` 条件。
- [x] 1.4 给 `LogPersonCrossRef` 交叉关联实体补齐 `userId` 字段，并在 `LogPersonDao` 中按 `userId` 逻辑隔离查询。
- [x] 1.5 修复 `SecurePrefs.kt` 中 `unlockedDinos`（解锁恐龙样式）偏好设置，按 `username` 拼接 Key 隔离；并暴露 `currentUserIdFlow: Flow<String>`。
- [x] 1.6 重构 `DataRepository.kt`：将 `allPersons`, `allCategories`, `allLogsWithConfig`, `allAttachmentsFlow`, `allCrossRefsFlow` 升级为 `currentUserIdFlow.flatMapLatest` 响应式数据流，彻底解决切换账号后 ViewModel 监听旧 Flow 导致的数据串号 Bug。

## 2. 全盘页面账号切换与 Session / ViewModel 彻底清理

- [x] 2.1 改造登出逻辑：在点击退出登录时，校验当前用户是否有未同步的离线日记（`isSynced = false`），若存在则弹窗提醒用户。
- [x] 2.2 重置全局缓存与 ViewModel：
  - 登出/切号时调用 `MainScreenViewModel.resetState()`（清空 `selectedFilterPersonUuids`、`searchQuery` 等）。
  - 调用 `StickerConfigCache.clear()` 清空贴纸单例内存缓存。
- [x] 2.3 修复 `PersonsTab.kt`：修正关系人群岛的计数来源与数据拉取，统一订阅 Repository 的动态关系人流。
- [x] 2.4 贴纸商店多账号隔离：检查并确保 `StickerExchangeScreen` 在切号后正确拉取新账号的 `stickerInventory` 与 `eggEnergy`。
- [x] 2.5 登录切号流转：在 `AuthInterceptor` / `LoginViewModel` 登录成功后，将最新的 `username` 设置为 `securePrefs.currentUserId`，广播全盘 Flow 监听。

## 3. 恐龙解锁序列同步与离线自愈

- [x] 3.1 扩展 `SecurePrefs` 存储：新增 `lockVersion`（解锁序列版本号）字段及其 Getter/Setter，以及重置到默认序列的方法。
- [x] 3.2 改造 `CamouflageGameViewModel`：实现本地旧序列校验逻辑。在无网或极弱网下，优先校验本地 `lock_pattern` 允许顺利解锁。
- [x] 3.3 实现后台静默自愈拉新：解锁成功或启动唤醒后，发起后台协程调用 `/api/auth/me` 或锁版本接口。若服务端的 `lock_version` 高于本地，自动更新本地存储，并向 UI 发送 `LockPatternUpdated` 事件。
- [x] 3.4 输入中途防竞争保护：在 `CamouflageGameScreen` 九宫格选择触发期间，锁定当前比对的 `lock_pattern`，避免输入中途被推送重置导致解锁失败。
- [x] 3.5 渲染儿童化 Toast 提醒：在解锁通过自动升级或主页顶部弹出醒目的守护卡片提示：`“💡 恐龙守护卡：秘密基地的解锁暗号已在其他设备更新，已为您自动同步！🦕”`。

## 4. 全盘验证与复现审计

- [x] 4.1 执行全页面单机多账号切号测试：
  - **关系人群岛与管理页**：验证 B 账号无人物时卡片与管理页均显示 0 人。
  - **首页看板与筛选**：验证“日记中的ta”与“日记筛选页面”绝不泄漏 A 账号人物。
  - **贴纸商店与解锁恐龙**：验证 A 账号解锁的恐龙样式在 B 账号下恢复默认加锁状态。
- [x] 4.2 执行离线解锁与跨设备修改测试：Web 端/A 手机修改解锁序列 ➔ B 手机切断网络使用旧密码解锁进入 ➔ B 手机开启网络，验证自动拉取新密码并弹出 Toast。
