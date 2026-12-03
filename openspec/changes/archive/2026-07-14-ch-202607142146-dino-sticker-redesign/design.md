## Context

目前项目在恐龙心情筛选、图片资源以及贴纸库存机制上存在如下技术现状：
1. **筛选逻辑不严谨**：Android 端的日记筛选目前提取自现有 `logs` 的 `moodDino`，且翼手龙的映射字段有逻辑 Bug，导致未记录的心情无法显示、已有心情显示错乱。
2. **美术资源瑕疵与重复**：大眼睛雷龙图片有双颈瑕疵。且现有恐龙中存在较多品种重复，如霸王龙（占得意和愤怒）、翼手龙（占兴奋和遗憾）、副栉龙（占后悔和伤心）。需要重构并替换为三只全新且独特的恐龙：
   - **细雨棘龙**（`Spinosaurus`） 😭 伤心：替换原细雨副栉龙（`Parasaurolophus`）
   - **叹气肿头龙**（`Pachycephalosaurus`） 🍃 遗憾：替换原叹气翼手龙（`Pterodactyl`，仅限遗憾档）
   - **怒火双脊龙**（`Dilophosaurus`） 😡 愤怒：替换原喷火霸王龙（`T-Rex`，仅限愤怒档）
3. **贴纸无限制**：手账贴纸由 `SecurePrefs.unlockedDinos` 数组控制解锁，解锁后可在单篇或多篇日记中无限次放置，破坏了“写日记挣积分换贴纸”的激励消耗闭环。

## Goals / Non-Goals

**Goals:**
1. 修复日记列表筛选的心情恐龙映射表，并支持静态展示 11 种恐龙的完整筛选。
2. 使用 AI 绘图重绘并覆盖大眼睛雷龙，以及生成新三只恐龙（棘龙、肿头龙、双脊龙）的 3D 卡牌图和心情图（支持 Android 的 webp 及 Web 的 png）。
3. 全面引入消耗性贴纸库存机制。通过 `sticker_inventory_${username}` 记录每种贴纸的数量，提供多账号数据隔离。
4. 在保存日记成功时，蛋能量每跨越 100 分自动随机兑换 1 张贴纸库存。
5. 在 `LogCreateScreen.kt` 编辑页中，以内存 Map 管理临时库存的扣减和退还，保存成功后覆写回 Prefs，保障编辑事务性安全。

**Non-Goals:**
1. 修改后端数据库结构与 API（为减少服务端改动及实现离线优先，库存完全在 Android 端 `SecurePrefs` 闭环管理）。
2. 在本次 Change 中设计复杂的独立贴纸抽奖 UI 页面（获得贴纸提示通过精致的 Toast 或通用 Dialog 展现）。

## Decisions

### 1. 贴纸库存管理与多账号隔离设计
在 `SecurePrefs` 中不使用全局 key，而是绑定当前用户的 `username` 进行持久化（如 `sticker_inventory_${username}`），确保单机多账号登录时数据隔离。
* **默认拥有**：`T-Rex_proud:3,Triceratops:3,Pterodactyl_happy:3`（得意霸王龙、三角龙、兴奋翼手龙各 3 张，其他新更换后的恐龙默认为 0 张）。

### 2. 三只新恐龙的向后兼容无缝映射机制
由于历史日记的 `content` 已经固化保存了诸如 `[sticker:Parasaurolophus:...]`、`[sticker:Pterodactyl:...]` 等旧的贴纸标记，并且 `logs` 数据库的 `moodDino` 字段也存有旧标识，必须实现无缝映射：
* **命名对应关系**：
  - 伤心档：`Parasaurolophus` ➔ 对应新恐龙 **Spinosaurus**（细雨棘龙）
  - 遗憾档：`Pterodactyl` ➔ 对应新恐龙 **Pachycephalosaurus**（叹气肿头龙）
  - 愤怒档：`T-Rex` ➔ 对应新恐龙 **Dilophosaurus**（怒火双脊龙）
  * *注：得意档 `T-Rex_proud` 和 兴奋档 `Pterodactyl_happy` 仍保留为霸王龙和翼手龙，不冲突。*
* **解析层重定向**：在客户端的 `getDinoResource()`、`getDinoName()` 以及 Web 端前端贴纸解析逻辑中，当遇到这三个旧 ID 时，自动在运行时重定向获取对应新恐龙（Spinosaurus、Pachycephalosaurus、Dilophosaurus）的图片资源和文字显示，保证历史日记在多端完美展现。

### 3. 内存缓存机制应对“编辑事务性”
进入编辑页时，将当前账户的 Prefs 贴纸库存加载进内存 `tempInventoryMap`，UI 操作（添加/删除）仅修改此内存 Map，直到保存成功时才将结果写回 Prefs。若放弃编辑或应用闪退，库存不受影响。

## Risks / Trade-offs

* **[Risk] 本地卸载应用导致贴纸库存丢失**
  * *Mitigation*：在未引入云端库存前作为已知限制处理。由于日记中的贴纸以 `[sticker...]` 标记固化存在服务器上，重新同步后，旧日记里的贴纸挂件依然能正常渲染，只是本地库存重置，在当前版本是可接受的折中。
