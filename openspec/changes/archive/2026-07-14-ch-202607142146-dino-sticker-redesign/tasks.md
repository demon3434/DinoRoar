## 1. 恐龙图片重新生成与覆盖 (Android & Web)

- [x] 1.1 使用 `generate_image` 生成大眼睛雷龙 (`Brachiosaurus`) 的单颈心情和卡牌 3D 照，覆盖 Android 端的 `mood_brachiosaurus.webp`/`brachiosaurus.webp` 与 Web 端的 `mood_brachiosaurus.png`/`brachiosaurus.png`。
- [x] 1.2 使用 `generate_image` 生成细雨棘龙 (`Spinosaurus` 😭 伤心) 的心情和卡牌 3D 照，删除旧的 `mood_parasaurolophus` 与 `parasaurolophus` 图片，写入为新名 `mood_spinosaurus.webp`/`spinosaurus.webp` (Android) 及 `mood_spinosaurus.png`/`spinosaurus.png` (Web)。
- [x] 1.3 使用 `generate_image` 生成叹气肿头龙 (`Pachycephalosaurus` 🍃 遗憾) 的心情和卡牌 3D 照，删除旧的 `mood_pterodactyl`（代表遗憾） 与 `pterodactyl`（代表卡牌大图，注：`mood_pterodactyl_happy` 兴奋保留）图片，写入为新名 `mood_pachycephalosaurus.webp`/`pachycephalosaurus.webp` (Android) 及 `mood_pachycephalosaurus.png`/`pachycephalosaurus.png` (Web)。
- [x] 1.4 使用 `generate_image` 生成怒火双脊龙 (`Dilophosaurus` 😡 愤怒) 的心情和卡牌 3D 照，删除旧的 `mood_t_rex` 与 `t_rex`（代表卡牌大图，注：`mood_t_rex_proud` 得意保留）图片，写入为新名 `mood_dilophosaurus.webp`/`dilophosaurus.webp` (Android) 及 `mood_dilophosaurus.png`/`dilophosaurus.png` (Web)。


## 2. 代码中的恐龙替换与向后兼容

- [x] 2.1 修改 Android 端的 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt)，在十一档心情匹配和 `allDinos` 中，将旧恐龙 key 替换为对应的新恐龙 ID 与中文文案：
  - `Parasaurolophus` ➔ `Spinosaurus` (“细雨棘龙 😭 伤心”)
  - `Pterodactyl` ➔ `Pachycephalosaurus` (“叹气肿头龙 🍃 遗憾”)
  - `T-Rex` ➔ `Dilophosaurus` (“怒火双脊龙 😡 愤怒”)
- [x] 2.2 修改 Android 端的所有 `getDinoResource()`、`getDinoName()` 映射（如 `Components.kt`，`MainScreen.kt`，`LogDetailScreen.kt`），支持对 3 个新 ID 的映射，并保留对历史遗留 3 个旧 ID 的映射至新恐龙的向后兼容。
- [x] 2.3 修改 Web 端的 HTML 与前端 JS 脚本（如 `diary_detail.js`，`dashboard.js` 等），在贴纸解析与卡牌渲染中支持 3 个新 ID，并对历史遗留 3 个旧 ID 兼容映射至新恐龙。

## 3. 日记列表筛选 Bug 修复与全量展示

- [x] 3.1 修改 Android 端的 [MainScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/MainScreen.kt) 筛选映射，修正 `Pterodactyl` 对应到“🍃 遗憾”的映射错误（该处改为 `Pachycephalosaurus` 代表遗憾）。
- [x] 3.2 将心情筛选底部列表由动态提取改为静态全量展示 11 种恐龙心情。

## 4. 本地贴纸库存管理与多账号隔离

- [x] 4.1 修改 [LoginScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/auth/LoginScreen.kt) 和 [SecurePrefs.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/local/SecurePrefs.kt)，在登录成功时将当前的 `username` 写入本地，支持以 `${username}` 为后缀的贴纸库存和蛋能量持久化隔离存取。
- [x] 4.2 设置新用户初始库存默认值为 `T-Rex_proud:3,Triceratops:3,Pterodactyl_happy:3`。

## 5. 积分自动兑换贴纸

- [x] 5.1 修改 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt)，在日记保存处计算“蛋能量”的跨越。
- [x] 5.2 实现每满 100 分界线自动从 11 种恐龙随机抽取 1 张贴纸，提示用户并为库存增加 1。

## 6. 编辑页贴纸临时扣减与保存持久化

- [x] 6.1 在编辑日记页载入时复制一份临时的库存 Map 到内存。
- [x] 6.2 实现贴纸 LazyRow 展现剩余库存，若库存 > 0 则允许拖入并临时扣减，等于 0 则置灰；删除画布上的贴纸时临时返还。
- [x] 6.3 保存日记成功时，将最新的内存库存 Map 序列化写回 `SecurePrefs`。
