## 1. 贴纸数据模型扩展与适配

- [x] 1.1 修改 [DinoHelper.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/DinoHelper.kt) 中的 `StickerInfo` 数据类，为其新增 `val isNew: Boolean = false` 字段。
- [x] 1.2 在 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt) 中修改从正文 `content` 解析出已有贴纸的代码，解析时生成的贴纸其 `isNew` 显式设为 `false`。

## 2. 贴纸防回收扣减逻辑实现

- [x] 2.1 修改 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt) 中的贴纸删除事件监听器：检查贴纸的 `isNew` 状态，当且仅当其为 `true` 时，才退回本地贴纸库存 `tempStickerInventory[dinoId] = count + 1`。
- [x] 2.2 修改 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt) 中的贴纸点击添加事件：当添加新贴纸时，调用 `StickerInfo` 构造函数，将参数 `isNew` 设为 `true`，以标记为“本次编辑新加的贴纸”。

## 3. 玩法说明 UI 及童趣说明弹窗实现

- [x] 3.1 在 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt) 的“装饰我的手账贴纸”标题 Row 中，在右侧添加一个玩法说明按钮（问号图标）。
- [x] 3.2 实现玩法说明状态：在 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt) 中增加一个 `var showStickerGuideDialog by remember { mutableStateOf(false) }` 的状态变量，点击问号图标将其置为 `true`。
- [x] 3.3 创建玩法说明 `AlertDialog` 弹窗：展示定制的恐龙贴纸获取、消耗及“撕下作废”机制的儿童化说明文案，确认按钮点击后关闭 Dialog。
- [x] 3.4 检查文案与排版细节：微调 Dialog 样式以契合系统现有的 neon 暗黑霓虹主题，确认文字内容生动幽默、对儿童极其友好。

## 4. 客户端与服务端同步联调（重点）

- [x] 4.1 在 [DinoApiService.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/network/DinoApiService.kt) 中定义贴纸与能量库存的同步数据模型，添加 `GET api/stickers/inventory` 和 `POST api/stickers/inventory` 接口。
- [x] 4.2 在 [SyncManager.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/sync/SyncManager.kt) 的全量同步/登录同步逻辑中，增加 `GET` 资产拉取逻辑，并将结果覆盖写入本地 `SecurePrefs`。
- [x] 4.3 在 [SyncManager.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/sync/SyncManager.kt) 中封装资产推送逻辑，在保存/同步日记成功后，异步触发库存 `POST` 接口，将本地最新资产推送到服务端。

## 5. 验证测试

- [x] 5.1 在手机/模拟器上编译运行，测试新建日记并消耗/撤销贴纸，验证未保存前撕下能正常恢复库存。
- [x] 5.2 测试修改已有日记，尝试撕下已有旧贴纸，验证本地库存不会增加。
- [x] 5.3 混合测试：在一篇已有日记的编辑中混合删除旧贴纸 and 添加/删除新贴纸，验证保存后本地及云端上传的数据正确无误。
- [x] 5.4 同步测试：断开网络离线增加/消耗贴纸，保存后查看本地；联网后验证 `SyncManager` 能否成功将数据同步至服务端数据库中。
- [x] 5.5 漫游恢复测试：在新账号首次登录或清除本地缓存后，验证能够自动通过 `GET` 拉取云端保存的贴纸与蛋能量资产进行恢复。
