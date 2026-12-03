# Design Document: ch-202607232211-multi-user-lock-sync

## 1. 架构目标

彻底解决 Android 端的单设备多孩子切号隐私泄漏与全页面状态残留问题（修复关系人群岛、日记中的ta、日记筛选页、贴纸商店 unlockedDinos 恐龙解锁等全盘串号 Bug），并建立一套高度容错、离线可用的恐龙解锁序列跨设备同步与自愈机制。

---

## 2. 详细技术方案

### 2.1 Room 数据库、SecurePrefs 与 Dynamic Flow 动态绑定架构

#### ① 实体类、交叉表与 SharedPrefs 全量隔离 (`Entities.kt` & `SecurePrefs.kt`)
给所有用户私有业务实体、关联交叉表及 SharedPreferences 配置增加 `userId` / `username` 字段隔离：

- **`LogPersonCrossRef` 交叉关联表**：
  ```kotlin
  @Entity(
      tableName = "log_person_cross_ref",
      primaryKeys = ["logUuid", "personUuid"],
      indices = [Index("logUuid"), Index("personUuid"), Index("userId")]
  )
  data class LogPersonCrossRef(
      val logUuid: String,
      val personUuid: String,
      val userId: String = "" // 👈 增加 userId 逻辑隔离
  )
  ```
- **`SecurePrefs.unlockedDinos` 恐龙解锁隔离**：
  ```kotlin
  var unlockedDinos: String
      get() {
          val user = username
          val key = if (user.isBlank()) "unlocked_dinos" else "unlocked_dinos_$user"
          return sharedPrefs.getString(key, "T-Rex_proud,Triceratops,Pterodactyl_happy") ?: "..."
      }
      set(value) {
          val user = username
          val key = if (user.isBlank()) "unlocked_dinos" else "unlocked_dinos_$user"
          sharedPrefs.edit().putString(key, value).apply()
      }
  ```

#### ② DataRepository 动态 Reactive Flow 切换机制 (`DataRepository.kt`)
使用 `currentUserIdFlow` 和 `flatMapLatest` 实现全盘数据库 Flow 的响应式重新绑定：

```kotlin
// 监听 currentUserId 变化的 StateFlow/Flow
val currentUserIdFlow = securePrefs.currentUserIdFlow

override val allPersons: Flow<List<PersonEntity>> = currentUserIdFlow.flatMapLatest { userId ->
    personDao.getAllActivePersonsFlow(userId)
}

override val allCategories: Flow<List<PersonCategoryEntity>> = currentUserIdFlow.flatMapLatest { userId ->
    personDao.getAllCategoriesFlow(userId)
}

override val allCrossRefsFlow: Flow<List<LogPersonCrossRef>> = currentUserIdFlow.flatMapLatest { userId ->
    logPersonDao.getAllCrossRefsFlow(userId)
}

override val allLogsWithConfig: Flow<List<LogWithConfig>> = currentUserIdFlow.flatMapLatest { userId ->
    logDao.getAllActiveLogsWithConfigFlow(userId)
}
```

#### ③ 全盘切换账号与 Session 清理 (Full-App Session Cutoff)
当发生账号切换（`A 账号 ➔ B 账号`）时：

```
[用户点击退出登录 / 登录新账号]
       │
       ▼
 1. 检查 `getUnsyncedLogsForUser(A_userId)` 是否为空（弹窗拦截提醒）
 2. 更新 SecurePrefs.currentUserId = B_userId（触发 currentUserIdFlow 发射新值）
 3. 重置 ViewModel 与单例缓存：
    - MainScreenViewModel.resetState()（重置 selectedFilterPersonUuids, searchQuery 等）
    - StickerConfigCache.clear()（清空内存贴纸静态缓存）
    - LogCreateViewModel.clearDraft()（清空创建日记草稿与选中关系人）
 4. 由于 Repository 的 Flow 均绑定了 currentUserIdFlow.flatMapLatest，
    MainScreen, PersonsTab, StickerExchangeScreen 自动接收到 B 账号的空/最新数据。
 5. 清理 Auth Session Token。
```

---

## 2.2 恐龙解锁序列同步与离线自愈架构

#### ① 数据结构拓展 (`SecurePrefs` & API Payload)
本地存储保存序列内容及版本：
- `lock_pattern`: `"1,2,3"` (或恐龙 ID 序列)
- `lock_version`: `105` (整数单调递增)

#### ② 解锁与同步双轨流程
允许在 B 手机未收包或断网时使用本地旧序列顺利解锁，进入 App 后后台发起 GET `/api/auth/me` 或锁版本接口静默自愈拉新。

#### ③ 输入中途防竞争保护 (In-Flight Freeze)
在 `CamouflageGameScreen` 九宫格选择触发期间，冻结背景重置，直至本次滑动解锁结束。

---

## 3. 核心受影响代码文件

1. **`data/local/Entities.kt`**: 增加 `LogPersonCrossRef` 的 `userId` 属性及索引。
2. **`data/local/Daos.kt`**: 为 `LogPersonCrossRefDao` 改造 `userId` 查询。
3. **`data/local/SecurePrefs.kt`**: 修复 `unlockedDinos` 的 `username` 隔离，暴露 `currentUserIdFlow`。
4. **`data/DataRepository.kt`**: 使用 `currentUserIdFlow.flatMapLatest` 包装全量 Flow。
5. **`network/StickerConfigCache.kt`**: 增加 `clear()` 方法并在切号登出时调用。
6. **`ui/main/MainScreenViewModel.kt`**: 增加状态重置逻辑。
7. **`ui/main/components/PersonsTab.kt`**: 修复关系人群岛计数与来源数据流。
8. **`ui/lock/CamouflageGameViewModel.kt`**: 离线旧序列校验与自愈同步唤醒。
