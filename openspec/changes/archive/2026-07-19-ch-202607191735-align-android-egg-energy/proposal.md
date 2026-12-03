## Why

Android 客户端在计算保存日记所获得的蛋能量（Egg Energy）时仍采用旧规则（悄悄话 20 分、多媒体 10 分、日常记录 5 分），这与服务端及最新规定的计分规则（写日记 10 分，有多媒体附件的 30 分）不一致，导致本地与云端的蛋能量数据出现同步差异。同时，客户端主页的蛋能量玩法说明话术以及孵化进度计算仍显示旧的计分规则，需要与最新规则进行同步对齐。

## What Changes

- 修改 Android 客户端日记创建时的蛋能量计分逻辑：无多媒体附件的加 `10` 分，有任何多媒体附件（包括图片、视频、音频）的加 `30` 分。
- 重新对齐 Android 客户端主页恐龙蛋孵化进度的计算规则，使其与最新的 `10/30` 计分分值相匹配。
- 更新 Android 客户端主页问号按钮的弹窗说明话术，删除已废弃的“悄悄话能量”概念，改写为最新规则的简明介绍。
- 更新 Android 客户端主页蛋能量进度条的描述小字。

## Capabilities

### New Capabilities

*(无)*

### Modified Capabilities

- `sticker-exchange-and-management`: 增加 Android 客户端蛋能量计分规则与说明话术对齐的要求。

## Impact

- 影响 Android 客户端日记保存逻辑 [LogCreateScreen.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt)。
- 影响 Android 客户端主页组件 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt)。
