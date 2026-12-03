## 1. 客户端逻辑修改

- [x] 1.1 修改 [LogCreateScreen.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt#L1905)，移除当 `newEnergy / 100 > oldEnergy / 100` 时赠送随机贴纸并写入本地 `stickerInventory` 的冗余代码。

## 2. 界面玩法话术更新

- [x] 2.1 修改 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt#L153) 的进度条提示小字，将破壳召唤改为兑换贴纸的说明。
- [x] 2.2 修改 [ThoughtHatcheryPanel.kt](file:///E:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/ThoughtHatcheryPanel.kt#L202-L203) 问号玩法说明中的两条描述信息，将其更正为蛋能量兑换和丰富日记的说明。
