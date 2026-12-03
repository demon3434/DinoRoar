## Context

Android 客户端目前对于日记保存时的蛋能量计算逻辑与服务端不一致，使用的是已废弃的旧版本逻辑（悄悄话、多媒体、日常记录三级计分）。同时，主页用于展示进度的“能量收集进度”与说明弹窗也显示了旧版本的话术，导致用户体验不一致，数据不匹配。

## Goals / Non-Goals

**Goals:**
- 将 Android 客户端保存日记时的蛋能量积分从本地计算逻辑直接对齐至：写日记 10 分，有多媒体附件的 30 分。
- 重新实现 Android 客户端主页中 `totalEnergy` 孵化进度条的分数累加计算规则，并采用最新的 `10/30` 计分。
- 废除 Android 端已废弃的“悄悄话”20分说明及弹窗展示。
- 更新主页的规则介绍文案和说明话术。

**Non-Goals:**
- 不涉及服务端计分规则及 API 结构的改动。
- 不修改贴纸兑换的划扣逻辑。

## Decisions

### 1. 统一日记创建时的蛋能量本地累加规则
在 [LogCreateScreen.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt#L1900-L1904) 保存日记段，移去对 `ownThoughts` 字数的判断，直接通过附件大小计算奖励：
```kotlin
val energyReward = if ((tempAttachments.size + recordedFiles.size) > 0) 30 else 10
```

### 2. 进度条的运行时静态统计重构
在 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt#L50-L57) 中，修改 `totalEnergy` 等级进度计算：
* `mediaLogCount`：为拥有附件的日志总数。
* `normalCount`：为其余普通日志总数。
* `totalEnergy` 计算变更为 `mediaLogCount * 30 + normalCount * 10`。

### 3. 玩法说明弹窗内容简化
在 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt#L197-L200) 中，将玩法弹窗从三项合并更新为符合最新 `10/30` 规定的两项说明话术。

## Risks / Trade-offs

- **[Risk]** 历史日记如果以前包含有“悄悄话”却未带有多媒体（原计 20 分），当用户升级后，主页进度条 `totalEnergy` 的总和会重新按照新规则重算（无附件仅计为 10 分），导致进度条或等级发生微小的向下修正。
- **[Mitigation]** 此现象仅发生在主页静态等级和进度的视觉重新统计上，由业务规则演进导致。用户实际在 `SecurePrefs` 中已通过累加获得的蛋能量余额（可用于兑换贴纸的余额）并不会被重置，这是安全的，且数据体验上与服务器最终完成一致性同步。
