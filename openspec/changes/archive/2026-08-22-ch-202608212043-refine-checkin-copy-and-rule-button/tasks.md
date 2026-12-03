# 任务清单：签到文案与破壳暴击优化、侧边栏规则问号按钮及 Web 后台去梗化

- [x] 1. 独立创建签到规则说明弹窗组件
  - [x] 1.1 在 `app/src/main/java/com/example/dinoroar/ui/main/components/CheckInRuleDialog.kt` 中创建规则卡片弹窗
  - [x] 1.2 编写日常基础奖励 (10~25)、破壳暴击 (40~60)、连签阶梯 (3天/7天/14天) 以及 00:00 刷新规则的文案

- [x] 2. 侧边栏（抽屉菜单）集成签到规则入口
  - [x] 2.1 修改 `app/src/main/java/com/example/dinoroar/ui/main/components/MainDrawerContent.kt`，在签到按钮右侧添加问号 IconButton
  - [x] 2.2 维护 `showCheckInRuleDialog` 状态，点击问号弹出 `CheckInRuleDialog`

- [x] 3. 优化 Android 签到结果反馈文案与组件
  - [x] 3.1 修改 `app/src/main/java/com/example/dinoroar/ui/main/components/CheckInBubble.kt`，将暴击徽章文案替换为 `💥 触发破壳暴击！`
  - [x] 3.2 修改 `app/src/main/java/com/example/dinoroar/ui/main/MainScreen.kt` 的 `handleCheckInAction` 回调，完整拼接基础奖励、连签加成与破壳暴击文案
  - [x] 3.3 修改 `app/src/main/java/com/example/dinoroar/ui/main/components/CheckInDialog.kt`，将暴击文案更新为“破壳暴击”

- [x] 4. 同步更新 Web 管理后台与服务端去梗化（DinoRoar）
  - [x] 4.1 修改 `e:\code\DinoRoar\frontend\src\views\settings\CheckinConfigView.vue`，将“欧皇大暴击”改为“暴击奖励机制”、“随机暴击”
  - [x] 4.2 修改 `e:\code\DinoRoar\backend\app\services\checkin_service.py` 与 `energy_service.py`，去除“欧皇”字样
  - [x] 4.3 修改 `e:\code\DinoRoar\backend\app\models.py` 注释

- [x] 5. 编译与运行验证
  - [x] 5.1 执行 Android Gradle 代码编译检查，确保无语法与类型错误
  - [x] 5.2 全量检索确认工程中无“欧皇”遗留
