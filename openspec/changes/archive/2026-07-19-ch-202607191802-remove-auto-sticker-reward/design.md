## Context

当前的代码虽然引入了手动的蛋能量在线兑换系统，但在日记保存的代码中仍旧残存着原本的“每满 100 蛋能量自动获赠随机贴纸”的逻辑，且在主页的说明话术中还描述了“破壳随机召唤恐龙入住乐园”。这不仅与现在的“蛋能量在线兑换贴纸”业务不符，还会产生多设备离线/在线状态下的资产冲突（服务端完全没有这个逢百送贴纸逻辑）。

## Goals / Non-Goals

**Goals:**
- 移除保存日记时的“逢百送随机贴纸”本地奖励代码。
- 替换主页恐龙蛋玩法说明中的文案，强调蛋能量的兑换作用，移除破壳召唤的内容。
- 更新进度条提示。

**Non-Goals:**
- 不改变蛋能量进度值 `totalEnergy` 的数值计算（它依然作为用户当前累计精进度的历史数据指标被显示在主页上）。
- 不破坏本地 `stickerInventory` 原有的结构。

## Decisions

### 1. 移除日记保存时的自动赠送逻辑
在 [LogCreateScreen.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt#L1905) 中，删除 `if (newEnergy / 100 > oldEnergy / 100) { ... }` 逻辑段。不再随机赠送任何贴纸。

### 2. 更新主页说明话术与提示文案
在 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt) 中进行以下修改：
* **153行小字提示**修改为：
  `"添加多媒体附件的日记可以提供更多蛋能量哦！积攒的蛋能量可用于兑换精美贴纸！🦖"`
* **202行与203行的 AlertDialog 内容描述**修改为：
  - 202行：`🥚 蛋能量的作用：写日记和添加多媒体可以为你积累宝贵的蛋能量，它可在【兑换贴纸】页面中兑换解锁新的手账贴纸哦！`
  - 203行：`🎨 丰富你的日记：兑换贴纸后，写日记时可以把精美、可爱的恐龙贴纸贴在日记中，发挥创意装扮你的手账本！`

## Risks / Trade-offs

*(无)*
