## Why

为防止用户在修改日记时通过重复删除贴纸来无限刷取（回收）贴纸库存，我们需要限制贴纸的回收规则。同时，为了引导小读者/孩子们理解贴纸只能使用一次的机制，我们需要在手账装饰区域提供一个通俗易懂的贴纸玩法说明。最后，为了防止用户重新安装应用或更换设备导致本地贴纸与能量清零，必须在服务端持久化存储贴纸库存与蛋能量，实现多端同步与跨机恢复。

## What Changes

- **贴纸回收策略限制**：修改已有日记时，如果撕下（删除）已经在日记上保存过的贴纸，本地贴纸库存不加一（即“撕下作废”）。只有在本次编辑过程中新贴上且尚未保存的贴纸，在撕下时才可以回收加回库存。
- **贴纸玩法说明入口**：在日记编辑页面“装饰我的手账贴纸”标题右侧，增加一个“玩法说明”按钮（问号图标）。
- **贴纸玩法说明弹窗**：点击按钮后弹出对话框，使用富有童趣、易于孩子理解的语言解释贴纸的获取方法、使用消耗以及“撕下就不能二次利用”的“撕下作废”说明。
- **贴纸及能量云端同步**：在服务端建立存储机制（针对 `sticker_inventory` 和 `egg_energy` 的保存）。提供获取与更新的同步 API 路由。客户端在同步和保存日记时，将最新的本地数据推送至云端；在新装或换机登录时，从云端拉取恢复本地缓存。

## Capabilities

### Modified Capabilities

- `dino-android`: 调整 Android 端贴纸玩法的库存回收判定机制，新增贴纸玩法说明的 UI 界面，并增加与服务端的贴纸及能量库存同步拉取/上传逻辑。

## Impact

- 影响 Android 端的 [DinoHelper.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/DinoHelper.kt) 数据模型与 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt) 界面渲染及数据结算逻辑。
- 联动修改 Android 端网络层 [DinoApiService.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/network/DinoApiService.kt) 和 [SyncManager.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/sync/SyncManager.kt) 同步服务。
