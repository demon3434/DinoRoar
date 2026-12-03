# 技术设计：单色图片染色换肤与恐龙像素外观优化 (ch-202607160002-dino-color-tinting-skin)

## 🏗️ 架构设计

在 Jetpack Compose 环境下，我们丢弃之前低效的手工像素绘制，引入 `Image` 标签动态加载白色透明背景的 PNG 图片，并配合 `ColorFilter` 实现染色。

### 1. 资源图片准备
在 `drawable` 文件夹中放置三张纯白色、透明背景的像素小恐龙动作帧资源：
*   `dino_white_idle.png` (静止与空中跳跃)
*   `dino_white_run_1.png` (跑步帧 1)
*   `dino_white_run_2.png` (跑步帧 2)

---

### 2. 状态管理与选色 (ViewModel)
在 [CamouflageGameViewModel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameViewModel.kt) 中：
- 新增 `selectedDinoColor` 属性，默认值为棕色：
  ```kotlin
  var selectedDinoColor by mutableStateOf(Color(0xFF795548))
      private set
  ```
- 提供选色事件回调方法：
  ```kotlin
  fun changeDinoColor(color: Color) {
      selectedDinoColor = color
  }
  ```

---

### 3. UI 渲染与选肤界面 (Screen)
在 [CamouflageGameScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameScreen.kt) 中：
- **移除旧逻辑**：彻底删除对 `DinoSprites` 字符像素网格的双重循环遍历逻辑。
- **绘制恐龙**：在 Canvas 的上方使用 `Box` 重叠放置一个 `Image`，根据位置和帧数动态渲染对应的图片并应用 `ColorFilter`：
  ```kotlin
  val dinoResId = when {
      dinoY > 0f -> com.example.dinoroar.R.drawable.dino_white_idle
      dinoLegFrame == 0 && gameState == GameState.PLAYING -> com.example.dinoroar.R.drawable.dino_white_run_1
      dinoLegFrame == 1 && gameState == GameState.PLAYING -> com.example.dinoroar.R.drawable.dino_white_run_2
      else -> com.example.dinoroar.R.drawable.dino_white_idle
  }

  Image(
      painter = painterResource(id = dinoResId),
      contentDescription = null,
      colorFilter = ColorFilter.tint(viewModel.selectedDinoColor),
      modifier = Modifier
          .size(dinoSize.dp)
          .offset(
              x = 120.dp,
              y = (groundY / LocalDensity.current.density - dinoY / LocalDensity.current.density - dinoSize).dp
          )
          .graphicsLayer(alpha = alpha)
  )
  ```
- **换肤面板**：在 `GameState.START` 状态界面下，“开始游戏”按钮上方新增一个水平排列（`Row`）的色彩圈。点击后更新 ViewModel 中的颜色状态，同时更新头部的恐龙预览图颜色。
  - 墨绿色: `Color(0xFF2E5B37)`
  - 暗红色: `Color(0xFF8B0000)`
  - 土黄色: `Color(0xFFD2B48C)`
  - 棕色: `Color(0xFF795548)`
