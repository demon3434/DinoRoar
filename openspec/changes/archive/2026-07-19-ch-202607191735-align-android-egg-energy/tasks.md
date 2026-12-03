## 1. 客户端计分逻辑修改

- [x] 1.1 修改 [LogCreateScreen.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt#L1900-L1904) 中的蛋能量本地计分奖励逻辑。移除对悄悄话的判断，变更为根据多媒体附件的有无奖励 30 或 10 蛋能量。

## 2. 主页进度条与玩法说明更新

- [x] 2.1 修改 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt#L50-L57) 的 `totalEnergy` 能量统计，对齐最新的写日记 10 分与多媒体 30 分规则。
- [x] 2.2 修改 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt#L153) 的描述小字，移除已废弃的“悄悄话”相关描述。
- [x] 2.3 修改 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt#L198-L200) 中问号按钮所弹出的玩法说明对话框（`AlertDialog`）话术，将其中的悄悄话、多媒体、日常记录三级计分修改为与最新规则一致的两级话术（日记 10 点，含多媒体附件 30 点）。
