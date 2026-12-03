## Why

为了提升心情日记的玩法趣味性，并解决多处不合理的体验痛点：
1. Android 端日记列表筛选的心情恐龙少于编辑页，且叹气翼手龙存在映射 Bug；且原筛选仅显示有记录的心情，不够直观。
2. 现有大眼睛雷龙图片有 AI 生成的双颈瑕疵；现有心情恐龙中存在较多品种重复（如霸王龙、翼手龙、副栉龙占用了多档心情），且造型不够鲜明。拟对雷龙进行修复，并将三档心情的恐龙替换为全新、形象独特的恐龙品种：
   - 细雨副栉龙 😭 伤心 ➔ 替换为：**细雨棘龙 😭 伤心**（背鳍似雨伞，辨识度高）
   - 叹气翼手龙 🍃 遗憾 ➔ 替换为：**叹气肿头龙 🍃 遗憾**（光头低头摸脑，十分逗趣）
   - 喷火霸王龙 😡 愤怒 ➔ 替换为：**怒火双脊龙 😡 愤怒**（发怒时脖子褶伞张开，十分威武）
3. 看板“手账贴纸”在本地无数量限制，允许无限使用，这使得写日记赢能量兑换贴纸的玩法失去了成长和消耗的价值。

## What Changes

1. **心情筛选修复与升级**：
   - 修正 `MainScreen.kt` 中原翼手龙的映射 Bug，使得“🍃 遗憾”心情被正确渲染。
   - 将日记心情筛选由原来的“动态提取”升级为“静态全量展示 11 种恐龙”，提供置灰或统一展示的空状态反馈。
2. **恐龙 3D 图片覆盖与重绘**：
   - 重新生成并覆盖大眼睛雷龙（`Brachiosaurus`）的 3D 心情与卡牌图片，修复双颈瑕疵。
   - **BREAKING**: 替换三只心情恐龙，在 Android 和 Web 端重新生成并覆盖它们的 3D 照（心情图和卡牌图），并删除旧文件：
     - `Parasaurolophus` ➔ 替换为 `Spinosaurus`（细雨棘龙 😭 伤心）。
     - `Pterodactyl` (仅限遗憾档) ➔ 替换为 `Pachycephalosaurus`（叹气肿头龙 🍃 遗憾）。
     - `T-Rex` (仅限愤怒档) ➔ 替换为 `Dilophosaurus`（怒火双脊龙 😡 愤怒）。
   - 实现对历史记录中旧恐龙标识（`Parasaurolophus`、原 `Pterodactyl` 遗憾、`T-Rex` 愤怒）的兼容渲染，自动转译为对应的新恐龙图片。
3. **贴纸消耗品库存机制**：
   - 在本地 `SecurePrefs` 引入带账号隔离的前缀字段存储贴纸库存（`sticker_inventory_${username}`）与蛋能量（`egg_energy_${username}`）。
   - 实现每积满 100 蛋能量自动随机抽取获得 1 张贴纸的逻辑。
   - 在 `LogCreateScreen.kt` 实现“编辑时内存临时扣减与退还”+“保存时存盘持久化”的闭环消耗玩法，库存为 0 时贴纸置灰不可点。

## Capabilities

### New Capabilities
<!-- 无新增 specs -->

### Modified Capabilities
- `dino-android`: 增加贴纸本地库存控制与兑换逻辑，修复恐龙心情筛选的 Bug 并对齐多只恐龙重构。
- `dino-backend`: 覆盖并更新后端的心情恐龙静态 3D 卡牌及心情图片资源。

## Impact

- Android 端的 `LogCreateScreen.kt`、`LogDetailScreen.kt`、`MainScreen.kt`、`SecurePrefs.kt` 等模块。
- Android 及 Web 端的静态 3D 恐龙 webp/png 图标。
