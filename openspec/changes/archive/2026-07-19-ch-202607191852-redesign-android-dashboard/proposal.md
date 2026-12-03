## Why

当前 Android 客户端首页看板的设计过于花哨且概念较为文艺、抽象（例如“想法孵化器”、“快捷呼叫群岛”、“基地回忆放映室”等），充斥着复杂的粒子与黑胶旋转等动画，给孩子带来了不必要的视觉负荷。此外，“想法孵化器”所关联的“蛋能量”玩法已简化为直接的“积分兑换（兑换贴纸）”模式，原有的“孵化升级”和“进度条”设定已不再适用。
为了降低孩子在看板页面上的输入和操作负担，我们需要重构首页看板，使其专注于“纯展示回顾”与“蛋能量余额明细展示”。

## What Changes

1. **移除旧有组件**：
   - 彻底移出并删除：
     - 恐龙乐园气候 ([DinoGardenPanel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/DinoGardenPanel.kt))
     - 想法孵化器 ([ThoughtHatcheryPanel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt))
     - 基地回忆放映室 ([MemoryCinemaPanel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/MemoryCinemaPanel.kt))
     - 我的记忆胶囊 ([MediaCapsulesRow.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/MediaCapsulesRow.kt))
     - 我的关系人基地 ([QuickCallArchipelago.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/QuickCallArchipelago.kt))
2. **重构首页布局**：
   - 整合重构 [DashboardTab.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/DashboardTab.kt) 布局，新布局仅由以下三个卡片组件垂直排列构成：
     - **蛋能量储蓄罐 (Sticker Energy Pouch)**：展示余额、去兑换贴纸的直接入口卡片，并明细展示今日、本自然周、上自然周、本自然月新增的能量。所有新增能量通过已保存的日志/附件数据在内存中反向计算。
     - **自然周期回顾卡片 (Natural Period Review)**：支持以自然周（周一至周日）和自然月为粒度，纯展示悄悄话日记篇数变动、情绪占比堆叠条（以红蓝绿等色块代表心情比重）、以及提及次数最多的小伙伴前三名。
     - **小伙伴分类晴雨表 (Horizontal Category Cards)**：利用 `HorizontalPager` 实现关系人按分类进行左右滑动翻页。每张卡片展示该分类下所有小伙伴的名字、日记关联频次以及最近 5 次心情小糖豆（以🟢🔵🔴圆点代表高、平、低分心情）。

## Capabilities

### New Capabilities

无

### Modified Capabilities

- `sticker-exchange-and-management`：重新设计蛋能量在首页看板的呈现机制，从“等级孵化进度”改为直接的“储蓄罐余额”和各级时间段的新增明细对比展示。
- `person-management`：将原有的“关系人基地”升级为“小伙伴分类晴雨表”滑动卡片，结合心情指标提供直观的多分类维度展示。

## Impact

- 影响 `DinoRoar-Android` 项目中 `ui.main.components` 包下所有的面板组件。
- 不影响服务端 API 或数据库架构（能量增量数据全部基于已存在日志数据在客户端内存中进行反向推算，保证双端数据最终对齐）。
