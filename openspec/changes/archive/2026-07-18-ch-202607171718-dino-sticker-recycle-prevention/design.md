## Context

本项目的贴纸玩法是一个消耗品机制。用户通过写日记、做任务获得“蛋能量”，以此兑换贴纸。目前存在两个待改进的设计：
1. **防回收漏洞**：在修改日记撕下原本已经保存在日记中的贴纸时，该贴纸会被错误地加回到用户本地的贴纸库存中，产生了“刷贴纸”的无限回收漏洞。
2. **多端同步与漫游缺失**：目前的贴纸库存与蛋能量数据仅保存在 Android 端本地的 `SecurePrefs` 缓存中，不支持云端存储。一旦用户卸载重装或更换手机，资产将清零丢失。
3. **缺少交互说明**：用户界面缺乏直观简易的规则说明，小读者/孩子们不清楚贴纸的产出、消耗以及“撕下作废”这一硬性规则。

---

## Goals / Non-Goals

**Goals:**
- 在 `StickerInfo` 数据模型中增加一个标识，用于在编辑时区分哪些是“已保存的历史贴纸”，哪些是“当前会话新贴上的贴纸”。
- 修改 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt) 里的贴纸删除事件：仅回收新贴贴纸的库存，对历史贴纸撕下时不加回库存。
- 在写日记页面的“装饰我的手账贴纸”标题右侧添加一个问号 (?) 图标作为贴纸玩法说明入口。
- 点击问号图标后弹出一个童趣十足的对话框（Dialog），文字需经过定制，让孩子们能够读懂，明示“撕下贴纸会碎掉作废”这一设想。
- 实现贴纸库存与蛋能量的云端同步机制，打通本地与服务端的双向联调，实现换机登录资产不丢。

**Non-Goals:**
- 不涉及 Web 端的编辑和库存计算变更（Web 端本就只支持只读渲染贴纸）。

---

## Decisions

### 决策 1：如何低成本区分历史贴纸与新贴贴纸？
- **选择**：直接修改 `StickerInfo` 定义，利用 Kotlin 支持的默认构造函数值 `val isNew: Boolean = false`，可以做到零破坏性的完全兼容。
- **理由**：其他使用到 `StickerInfo` 的地方（如详情页 [LogDetailScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogDetailScreen.kt)）不需要对此字段显式传递或处理，代码开销最小，且非常清晰。

### 决策 2：贴纸玩法童趣说明文案设计
- **拟定文案**：
  > **🎨 恐龙贴纸的秘密玩法**
  >
  > 嗨！小勇士，这些可爱的恐龙贴纸是属于你的独家勋章哦！
  >
  > * **怎么得到贴纸？**
  >   写日记或者悄悄话，都可以孵化我们的恐龙守护蛋，能量满了就会随机送你一只可爱的小恐龙贴纸！
  > * **贴纸怎么用？**
  >   点一下底部的恐龙，它就会跑到你的手账里。每贴一次，就会扣除一张库存，好好珍惜它哦！
  > * **小贴士（特别重要）：**
  >   贴纸是非常神奇且脆弱的魔法，一旦你**保存日记（把秘密存入秘密基地）**之后，贴纸就和这篇日记合为一体啦！
  >   如果你在以后修改日记时**撕下它**，小恐龙魔法就会消失碎掉，**不能退回你的手账仓库**哦。所以在贴上去之前，要先想好把它摆在哪个最合适的位置哟！

### 决策 3：UI 交互与弹窗实现
- 在 “装饰我的手账贴纸” 标题的 Row 中添加一个 `IconButton`（图标为 `androidx.compose.material.icons.filled.Info`，大小限制在 `20.dp` 左右）。
- 使用 Compose 的 `AlertDialog` 展示上述童趣说明。标题为 `🎨 恐龙贴纸的秘密玩法`，确认按钮为 `我知道啦`，文字样式采用高对比度，色彩搭配契合 Neon 暗黑霓虹主题。

### 决策 4：客户端与服务端同步时序及策略设计
为兼容离线优先的写日记体验，同时实现云端恢复：
- **数据传输模型**：
  在网络层 [DinoApiService.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/network/DinoApiService.kt) 中定义 `StickerInventorySyncDto` 传输结构，包含 `sticker_inventory: String` 与 `egg_energy: Int`。
- **获取资产逻辑 (GET)**：
  - 新设备登录或全量拉取同步时，[SyncManager.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/sync/SyncManager.kt) 发起 `GET /api/stickers/inventory` 请求。
  - 成功后将返回的数据保存并覆写本地的 `SecurePrefs` 缓存，实现跨机漫游恢复。
- **更新资产逻辑 (POST)**：
  - 离线使用时，数据只实时变更在 `SecurePrefs` 中。
  - 当触发同步任务或保存日记成功后且网络可用，[SyncManager.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/sync/SyncManager.kt) 提交完日记内容后，自动发起 `POST /api/stickers/inventory` 请求，将本地最终结算后的最新贴纸库存与蛋能量推送到服务端，覆盖云端，确保云端始终是最终正确的已消费进度。

---

## Risks / Trade-offs

- **[Risk] 多端离线操作引发的覆盖冲突**：如果用户用多台设备完全离线使用贴纸并累加能量，在上线后因为“后写覆盖”会有一定的损耗。但考虑到主要场景是以单机为主的多账号多设备漫游，串行保存情况下以最新的客户端提交数据覆盖云端是兼顾可用性与实现成本的稳妥策略。
- **[Risk] 云端未拉取成功时的本地预占**：如果登录拉取失败，本地会降级使用原有规则的默认分配数。在成功拉取后再进行无缝覆盖。
