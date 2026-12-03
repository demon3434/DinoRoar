# Change Proposal: ch-202607232211-multi-user-lock-sync

## Why

在 DinoRoar Android 端当前的架构中，存在两个影响数据隐私与同步可靠性的核心痛点：

1. **单设备多账号数据隔离与切换状态残留（全页面深度审查缺陷）**：
   - 原 Room 数据库实体、关联交叉表（`LogPersonCrossRef`）以及 `SecurePrefs` 部分偏好设置（如 `unlockedDinos`）缺乏按 `userId` / `username` 强逻辑隔离。
   - 在“单设备多账号切换”（如 A 账号登出，B 账号登入）场景下，全盘页面实测均存在严重的数据串号与状态残留：
     - **关系人群岛卡片**：B 账号未配置关系人，但在“关系人群岛”卡片上显示了 A 账号的人物统计，点击进管理页却为空。
     - **首页看板“日记中的ta”**：显示了上一个 A 账号的人物。
     - **日记筛选页面**：人物筛选列表中罗列了上一个 A 账号的人物。
     - **贴纸商店与恐龙解锁**：`unlockedDinos` 未加用户后缀，A 账号解锁的恐龙样式直接泄露给 B 账号；`StickerConfigCache` 静态单例缓存切号未清空。
     - **日记创作草稿**：若未在登出时重置，可残留上个账号选中人物/草稿状态。
   - **根因**：`DataRepository` 的 Reactive Flow 未基于动态 `currentUserIdFlow` 执行 `flatMapLatest` 重订阅，且 ViewModel / 单例缓存在账号切换时未响应 `userId` 变更执行 Reset / Clear。

2. **跨设备恐龙解锁序列同步与离线解锁矛盾**：
   - 当用户在 Web 端或 A 手机上修改了恐龙解锁序列时，B 手机缺乏实时/离线静默同步机制。若 B 手机处于断网或公网环境，可能因未及时收到推送而将孩子卡在九宫格门外。我们需要支持“**旧序列离线可解锁 + 联网静默自愈拉新 + 输入中途防竞争**”的安全防护机制。

## What

本次变更将对 Android 端进行全方位的多用户隔离、全页面 ViewModel 状态重置与解锁序列同步架构改造：

1. **全盘多用户隔离与 Dynamic Flow 自动重绑定**：
   - 数据库与交叉表全量引入 `userId`（`LogEntity`, `AttachmentEntity`, `PersonEntity`, `PersonCategoryEntity`, `LogPersonCrossRef`）。
   - 在 `SecurePrefs` 修复 `unlockedDinos` 按 `username` 隔离，并暴露 `currentUserIdFlow`。
   - 在 `DataRepository` 中使用 `flatMapLatest` 包装所有全量 Flow，响应切号动态更新。
   - 登出时触发全盘 ViewModel 与单例缓存（`StickerConfigCache`）清空重置。

2. **恐龙解锁序列双轨同步与离线自愈**：
   - 服务端与客户端本地扩展 `lock_version` 单调递增版本号。
   - 允许在 B 手机未收包或断网时，使用本地已有的旧序列顺利解锁进入 App。
   - 解锁成功进入前台后，后台静默唤醒网络校验；若发现云端版本更高，自动拉取最新 `lock_pattern` 覆盖本地，并渲染温和的儿童化提示卡片。
   - 九宫格划图输入中途冻结序列变更，防止解锁尝试中途被新推送打断导致误判定为失败。

## Impacted Specs
- `dino-android` (更新九宫格解锁与多用户隔离规范)
