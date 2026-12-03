# 技术设计：双手触控按键、下蹲机制与翼龙躲避复刻 (ch-202607161127-crouching-dino-crouch-jump)

## 🏗️ 架构与详细设计

为了在 Jetpack Compose 中实现更加极致的 Chrome 恐龙游戏体验，我们将重新设计物理引擎和交互布局。

---

### 1. 人体工程学双手触控布局 (Ergonomic Dual-Button Layout)
在横屏持握手机时，用户大拇指的自然活动轨迹为弧线，最舒适的盲按触控点并非屏幕的最边缘或正中心，而是偏离边缘、稍作悬空的区域。

*   **布局与尺寸**：
    *   **左手按钮 (下蹲 - DUCK)**：位于屏幕左下角，对齐 `Alignment.BottomStart`。
        *   大小：`size(80.dp)`
        *   位置偏置：`offset(x = 54.dp, y = (-36).dp)`
    *   **右手按钮 (跳跃 - JUMP)**：位于屏幕右下角，对齐 `Alignment.BottomEnd`。
        *   大小：`size(80.dp)`
        *   位置偏置：`offset(x = (-54).dp, y = (-36).dp)`
    *   **样式与微动画**：
        *   半透明质感：使用 `Color.Black.copy(alpha = 0.15f)` 背景，搭配磨砂玻璃般的浅灰色圆环边框。
        *   内部文案：使用复古像素风文字 `DOWN` 与 `UP`，配合小指示箭头。
        *   按下反馈：通过 `MutableInteractionSource` 监听按压状态，按压时按钮背景加深至 `0.3f`，且整体大小做 `0.92` 倍的缩放，提供清脆的点按反馈。

```
+-------------------------------------------------------------+
|                                                             |
|                      [游戏 Canvas 主画布]                    |
|                                                             |
|   +---------------+                             +-------+   |
|   |  左按键(DUCK)  |                             | 右按键 |   |
|   |  x = 54.dp    |                             | (JUMP) |   |
|   |  y = -36.dp   |                             |       |   |
|   +---------------+                             +-------+   |
+-------------------------------------------------------------+
```

---

### 2. 轨道两端内收设计 (Track Margin & Canvas Clipping)
大拇指覆盖按键时会遮挡左右两侧屏幕。为了避免障碍物从盲区突然出现给玩家带来猝死挫败感，我们必须收缩可视跑道。

*   **安全距离设定**：
    *   定义左右侧安全保护边距 `trackMargin = 110.dp`（在像素计算中通过 `density` 转换为物理像素）。
*   **绘制边界控制**：
    *   在 [CamouflageGameScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameScreen.kt) 的游戏 Canvas 中，使用 `clipRect` 将裁剪区域局限在 `[trackMargin, width - trackMargin]` 之间。
    *   地平线的绘制起点和终点限制在此安全带之内，并在边缘使用极短的渐变虚化（淡出效果），使得地平线和障碍物的出入显得非常平滑自然。
*   **恐龙奔跑定位**：
    *   小恐龙在水平方向的绘制坐标 `dinoX` 从原来的 `120f` 往右移动到 `trackMarginPx + 40f`。这保证恐龙位于可见轨道的左端边缘，拥有充足的右侧视野以躲避障碍物。

---

### 3. 物理引擎状态机与下蹲扩展 (State & Physics Engine)

我们将扩展小恐龙的状态管理，在 [CamouflageGameViewModel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameViewModel.kt) 中引入更加细致的物理状态。

#### A. 恐龙状态机 (DinoState)
```kotlin
enum class DinoState {
    RUNNING,
    JUMPING,
    DUCKING,
    CRASHED
}
```

*   **下蹲碰撞体积重算**：
    *   在常规奔跑/跳跃状态下，恐龙的包围框高度为 `dinoSize * 0.88f`。
    *   当状态切换为 `DUCKING` 时，包围框高度重算为 `dinoSize * 0.45f`，宽度略微加宽（还原下蹲时向前探身的姿态）。
*   **空中加速坠地 (Diving)**：
    *   在 `JUMPING` 状态时，若玩家按下 `DUCK` 键，将赋予恐龙一个额外的重力加速度 $g_{dive} = gravity * 3.5$，使其以极快的速度砸向地面，落地后直接无缝过渡到 `DUCKING` 状态。

#### B. 翼龙实体 (Pterodactyl Enemy)
*   **生成参数**：
    *   高度配置：低空（高度约 `dinoSize * 0.3f`）、中空（高度约 `dinoSize * 0.85f`）、高空（高度约 `dinoSize * 1.4f`）。
    *   飞行速度：比地面仙人掌的滚动速度稍快 `1.15` 倍，带来更刺激的闪避判定。
*   **振翅动效**：
    *   2 帧动画数据交替切换，在 `tick` 物理帧中通过计数器（如 `frameCount % 12`）交替渲染翅膀向上和向下。

---

### 4. 纯代码点阵设计扩展 (Pixel Dot-Matrix Extensions)
为保留现有的“Canvas 纯点阵自绘且自由着色”的特色功能，我们将在 [DinoCanvasSprites.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/DinoCanvasSprites.kt) 中扩展下蹲和翼龙的像素矩阵。

```
【Dino DUCKING 像素图设计概要】 (尺寸 59x30)
.......................xxxxxxxxxxxxxxxxxxxxxxxxxxxx.........
...................xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx.......
xx.............xxxxxxxxxxxxx................................
xxxxxxxxxxxxxxxxxxxxxxxxxxxx................................
  xxxxxxxxxxxxxxxxxxxxxxxxxx................................
    xxxxxxxxxxxxxxxxxxxxxx..................................
      xxxxxxxxxxxxxxxxxx....................................
        xxxxxxxxxxxxxx......................................
          xxxxxx..xxxx......................................
```

*   **下蹲点阵数据**：增加 `DinoCanvasSprites.FRAME_DUCK1` 与 `FRAME_DUCK2`。
*   **翼龙点阵数据**：增加 `DinoCanvasSprites.FRAME_PTERO1` 与 `FRAME_PTERO2`。

---

### 5. 接口与事件流设计
在 ViewModel 中暴露以下方法以提供响应式状态支持：

*   `fun onDuckPressed()`：下蹲按钮被按下。若处于空中，开启空中快速坠地模式。
*   `fun onDuckReleased()`：下蹲按钮被释放。
*   `fun onJumpPressed(dinoSize: Float)`：跳跃按钮被按下。若在地面，执行起跳操作。
*   `fun onJumpReleased()`：起跳按钮释放（如原版按住跳得更高，松开则停止施加向上力）。
