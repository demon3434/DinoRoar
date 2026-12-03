## Why

在当前的游戏设计中，贴纸应当全部在【兑换贴纸】页面中使用蛋能量手动兑换购买，而不再支持每次蛋能量累积达到 100% 时自动获赠随机贴纸的机制。目前 Android 端仍存留保存日记时“逢百送随机贴纸”的代码，且主页玩法说明中仍包含“蛋能量攒满 100% 自动破壳召唤”的话术，容易对用户造成误导并导致数据逻辑混乱。

## What Changes

- 移除 Android 客户端保存日记逻辑中“每增加 100 点蛋能量自动赠送随机贴纸”的本地计算与写入逻辑。
- 更新 Android 客户端主页玩法说明问号弹窗中的说明话术，明确说明蛋能量仅用于手动兑换贴纸，移除“破壳随机召唤野生恐龙”的相关旧描述。
- 更新 Android 客户端主页进度条底部的描述话术，移去“满 100% 破壳”的字样。

## Capabilities

### New Capabilities

*(无)*

### Modified Capabilities

- `sticker-exchange-and-management`: 移除关于蛋能量满 100% 自动获赠贴纸或破壳的规则定义，明确兑换贴纸是唯一的消耗途径。

## Impact

- 影响 Android 客户端日记保存逻辑 [LogCreateScreen.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt)。
- 影响 Android 客户端主页组件 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt)。
