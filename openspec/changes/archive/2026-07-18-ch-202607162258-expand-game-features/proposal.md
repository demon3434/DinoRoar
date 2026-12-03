## Why

为了改善玩家的触控体验、丰富游戏视觉效果并贴近原版恐龙游戏体验，需要解决以下问题：
1. **控制按钮尺寸偏小**：目前的左右两个按钮容易点歪而无法响应，需要加大触控响应面积。
2. **皮肤与敌人颜色单调**：恐龙只有 4 种颜色可选，翼龙只能显示单一棕色。
3. **障碍物类型单一**：目前陆地障碍物只有松树树冠，需要增加经典的仙人掌障碍物。

## What Changes

1. **增大控制按钮**：将“蹲”与“跳”两个大拇指控制键的尺寸从 `80.dp` 增大至 `110.dp`（圆角 `55.dp`），并微调按钮边缘偏移量为 `40.dp`，降低误触率。
2. **扩充恐龙可选皮肤**：在开始面板将恐龙的毛色选择扩充至 8 种（新增：深蓝 `0xFF1565C0`、橙红 `0xFFD84315`、紫色 `0xFF6A1B9A`、碳黑 `0xFF37474F`）。
3. **翼龙颜色随机化**：在生成翼龙时，其皮肤颜色将从包含棕色、碳黑、暗红、深蓝、紫色、墨绿的深色系组合中随机抽取，避免单调。
4. **新增自绘制仙人掌障碍物**：
   * 将 `cactusType = 0` 和 `cactusType = 1` 分别指定为 Canvas 路径绘制的经典“小仙人掌”和“大仙人掌”图形。
   * 将 `cactusType = 2` 保留为“松树树冠”图形。
   * 仙人掌将使用纯 `DrawScope` 圆角矩形拼合绘制，展现出饱满卡通、符合原版复古画风的视觉特征。
5. **提供仙人掌 base64URL 预览**：
   * 小仙人掌像素图片预览 URL：`data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAA0AAAAYCAAAAAAEmyiIAAAALElEQVR4nGP4DwIMDAwQGsqBcEniMUB5UCaMB2HAeQwk8FBNQbOBbHfSmAcArgSdY32OrP4AAAAASUVORK5CYII=`

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `dino-android`：增大控制按键大小，扩充恐龙皮肤颜色选项，支持翼龙颜色随机抽取，且新增 Canvas 路径/折角自绘制的大小仙人掌陆地障碍物。

## Impact

- [GameControls.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/components/GameControls.kt)：修改控制按钮 `size` 与 `RoundedCornerShape` 圆角尺寸。
- [GameStartPanel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/components/GameStartPanel.kt)：在换色列表中新增 4 种颜色球和配色映射。
- [CamouflageGameViewModel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameViewModel.kt)：定义 `selectedPteroColor`，并在翼龙生成时随机选择颜色。
- [CamouflageGameScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameScreen.kt)：重构障碍物绘制段，新增类型 0 和 1 的仙人掌 Canvas `drawRoundRect` 自绘制逻辑。
