## 1. 移除旧看板组件与基础配置

- [x] 1.1 从项目中删除未被使用的旧有面板组件，包括 `DinoGardenPanel.kt`、`ThoughtHatcheryPanel.kt`、`MemoryCinemaPanel.kt`、`MediaCapsulesRow.kt` 和 `QuickCallArchipelago.kt`。
- [ ] 1.2 清理 [DashboardTab.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/DashboardTab.kt) 里面的 import 和老组件调用，只保留最基础的结构体参数。

## 2. ViewModel 层与数据计算实现

- [x] 2.1 在 `MainScreenViewModel.kt` 中设计根据日历自然周（周一至周日）和自然月的区间日期计算过滤算法，并用于日志的时间范围筛选。
- [x] 2.2 在 `MainScreenViewModel.kt` 中实现蛋能量“今日、本周、上周、本月”的增量计算方法。判定日志在该时间段内是否有附件：若有附件计 30 点能量，无附件计 10 点能量，并封装为 StateFlow 吐给前端。
- [x] 2.3 在 ViewModel 中实现回顾统计的数据源流：汇总选定自然周/月内的日志篇数、心情占比（红蓝绿不同得分心情出现的频次和比例）、以及最常提到（提及频次最高）的关系人前三名。
- [x] 2.4 在 ViewModel 中实现各分类下关系人的日记数及最近 5 次心情的糖豆列表计算流。

## 3. UI 看板组件编写与联调

- [x] 3.1 编写“蛋能量储蓄罐”卡片 `StickerEnergyPouchPanel.kt`。展示当前余额并横向对比今日、本周、上周和本月新增的能量。添加去贴纸商店 `StickerExchangeActivity` 的跳转动作。
- [x] 3.2 编写“自然周期回顾卡片” `NaturalPeriodReviewPanel.kt`。提供周/月切换选项卡，用彩色堆叠进度条绘制本周情绪占比，并绘制最常提及小伙伴。
- [x] 3.3 编写“小伙伴分类晴雨表” `CategoryPersonsPagerPanel.kt`。使用 `HorizontalPager` 实现分类左右滑动。卡片内部绘制关系人列表，并在右侧横向排布最近 5 次心情糖豆（🟢🔵🔴）。
- [x] 3.4 整合全部新组件到 [DashboardTab.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/DashboardTab.kt) 中进行最终编译调试，并验证 UI 和点击联动跳转效果。

## 4. 首页看板迭代与体验优化

- [x] 4.1 解决跳转页面无返回键问题：在 `MainScreen.kt` 的 TopAppBar 逻辑中，当为贴纸商店 Tab 时展示返回按钮并绑定回退到 Dashboard 动作；同时添加系统 `BackHandler` 以便在其他 Tab 手势后退时先切换至 Dashboard。
- [x] 4.2 优化储蓄罐“去兑换”按钮：在 `StickerEnergyPouchPanel.kt` 中将原按钮文本替换为圆形的 `ShoppingCart` 购物图标以防文字换行。
- [x] 4.3 扩充快乐时光机板块：在 ViewModel 和 `NaturalPeriodReviewPanel.kt` 中增加“上月”及“本年”的自然周期统计，并将选择切换器扩展为 4 个选项。
- [x] 4.4 优化分类关系人展示：在 `CategoryPersonsPagerPanel.kt` 中将标题修改为“日记中的ta”；将小伙伴后面的最近心情点改造成汇总的心情统计胶囊（😊/😐/😢 + 对应次数）。
- [x] 4.5 解决“日记中的ta”进入笔记页无返回问题：在 `MainScreen.kt` 中，若当前为笔记 Tab 且关系人过滤项不为空，则 TopAppBar 导航图标显示为返回键，点击清除过滤并切换回 Dashboard；同时同步更新 BackHandler 物理手势的处理逻辑。
- [x] 4.6 优化“日记中的ta”心情微标样式：重构 `CategoryPersonsPagerPanel.kt` 中的 `MoodCountBadge`，改为固定宽度 (36.dp) 且高度 (38.dp) 适中的 Column 布局，第一行为 Emoji，第二行为居中对齐的次数。
- [x] 4.7 重构蛋能量卡片细节：将标题缩减为“我的蛋能量”，余额修改为“⭐ 余额：$eggEnergy”；缩小去兑换按钮至 32.dp并改用购物袋图标 `LocalMall`；在标题右侧增加小巧的问号按钮，点击弹出详细的蛋能量获取与兑换规则小弹层。




