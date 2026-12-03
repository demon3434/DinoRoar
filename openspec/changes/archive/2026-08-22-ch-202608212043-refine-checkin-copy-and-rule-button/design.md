# 技术架构与设计：签到文案优化、规则弹窗与全端去梗化

## 1. 架构与组件设计

```
[MainScreen.kt]
   │
   ├── (1) 顶层签到结果弹窗 [CheckInBubble.kt]
   │       ├── 标题：🎉 敲蛋签到成功！ (💥 触发破壳暴击！)
   │       ├── 徽章：💥 触发破壳暴击！
   │       └── 详情：细化基础奖励、连签加成 (streak_bonus) 与总能量 (total_reward)
   │
   └── (2) 侧边栏抽屉 [MainDrawerContent.kt]
           ├── 蛋能量余额
           ├── [ 🥚 签到 / ✅ 已签 ] 按钮
           └── (?) 小问号按钮 (24dp)
                   │ (点击触发)
                   ▼
               [CheckInRuleDialog.kt] (NEW 独立组件)
               └── 优雅展示日常区间、破壳暴击、连签梯度与规则贴士
```

---

## 2. 界面与交互细节设计

### 2.1 规则问号按钮与弹窗 (`CheckInRuleDialog.kt`)

* **问号按钮定位**：
  在 `MainDrawerContent.kt` 的蛋能量栏中，与签到按钮紧邻放置：
  ```kotlin
  IconButton(
      onClick = { showCheckInRuleDialog = true },
      modifier = Modifier.size(24.dp)
  ) {
      Icon(
          imageVector = Icons.Default.HelpOutline,
          contentDescription = "签到规则说明",
          tint = appColors.textSecondary.copy(alpha = 0.6f),
          modifier = Modifier.size(14.dp)
      )
  }
  ```
* **独立组件 `CheckInRuleDialog` 规范**：
  按照项目架构规范，独立放置在 `app/src/main/java/com/example/dinoroar/ui/main/components/CheckInRuleDialog.kt` 中，避免污染主组件。
  - 使用 `AlertDialog` 实现卡片弹窗；
  - 包含四段式清晰说明：
    1. ⭐ 什么是敲蛋签到？
    2. 🎁 每日基础奖励（10 ~ 25 点）
    3. 💥 破壳暴击奖励（40 ~ 60 点超额能量）
    4. 👣 连续签到加成（3天 +5、7天 +15、14天 +30）
    5. 💡 规则小贴士（每日 00:00 刷新，永久有效）

---

### 2.2 签到结果动态文案组装逻辑 (`MainScreen.kt`)

在 `handleCheckInAction` 成功回调中，根据服务端返回的 `res: CheckInResultResponse`（字段：`base_reward`, `streak_bonus`, `total_reward`, `streak_days`, `is_crit`）：

```kotlin
val (title, message) = when {
    res.is_crit -> {
        val titleText = "敲蛋签到成功！ 💥 触发破壳暴击！"
        val msgText = if (res.streak_bonus > 0) {
            "已连续打卡 ${res.streak_days} 天 · 破壳暴击 (+${res.base_reward}) + 连签奖励 (+${res.streak_bonus})，共获得 +${res.total_reward} 蛋能量！"
        } else {
            "破壳大惊喜！触发暴击获得超额奖励 +${res.total_reward} 蛋能量！"
        }
        titleText to msgText
    }
    res.streak_bonus > 0 -> {
        val titleText = "敲蛋签到成功！"
        val msgText = "已连续打卡 ${res.streak_days} 天（含连签奖励 +${res.streak_bonus}）· 共获得 +${res.total_reward} 蛋能量！"
        titleText to msgText
    }
    else -> {
        val titleText = "敲蛋签到成功！"
        val msgText = "今日打卡完成 · 获得 +${res.total_reward} 蛋能量！"
        titleText to msgText
    }
}
```

---

## 3. Web 端与服务端调整

### 3.1 Web 管理后台 (`CheckinConfigView.vue`)
- 将 `🔥 欧皇大暴击机制` 替换为 `🔥 暴击奖励机制 (Critical Hit 随机惊喜)`
- 将 `2️⃣ 欧皇大暴击（抽大奖的小惊喜）` 替换为 `2️⃣ 随机暴击（抽大奖的小惊喜）`
- 将配置说明中 `手机跳出“欧皇暴击! 💥”` 替换为 `手机跳出“触发破壳暴击! 💥”`

### 3.2 后端服务 (`checkin_service.py` & `energy_service.py`)
- `msg = "💥 触发暴击！" if is_crit else "🎉 敲蛋成功！"`
- `crit_text = " (暴击! 💥)" if checkin.is_crit else ""`
