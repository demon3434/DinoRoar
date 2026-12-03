## Context

当前 Android 客户端中，恐龙小游戏在物理参数设计（跳跃高度与间隔频次）及碰撞盒包围精度上均与实际画面呈现和原版体验存在偏离。
具体体现在：
1. 滞空滑行过度，缺乏由于高频跳跃和精确起跳时机带来的挑战感。
2. 重置和复活时的水平缓冲区间距过大，导致障碍物生成稀疏。
3. 恐龙的物理碰撞包围盒比实际绘制的点阵偏大（右侧多出 15%，顶部多出 13%），导致视觉上未触碰到仙人掌却触发了碰撞（Crash）。

## Goals / Non-Goals

**Goals:**
- 将跳跃高度比例从 `2.6f` 降低为 `1.5f`，总滞空时间缩短为约 `400ms`。
- 将出屏重置偏移从 `[250, 850]` 像素缩小为 `[100, 400]` 像素，复活偏移从 `250` 像素降为 `100` 像素，从而提高障碍物出现的频率。
- 精确修正 `dinoRight` 和 `dinoTop`，使其严密契合 `40x43` 站立点阵以及 `59x30` 下蹲点阵的真实 Canvas 像素宽度和高度，优化避障体验。

**Non-Goals:**
- 不改变基本游戏规则（例如生命值、加血道具、头像五连击跳转九宫格等）。
- 不重构整体 UI 配色方案或替换点阵数据。

## Decisions

### 决策一：跳跃高度物理参数的重新定标
* **当前设计**：`maxJumpHeight = dinoSize * 2.6f`
* **微调设计**：`maxJumpHeight = dinoSize * 1.5f`
* **权衡与原因**：
  原版 Chrome 游戏的跳跃比例是 `2.55` 倍。然而，我们客户端小游戏的初始速度 `19f` 比原版快了将近 3 倍。在速度很快的情况下，如果跳跃高度为 `2.6`，则跳跃所经历的时间过长，导致恐龙在空中滑行过长的物理距离（约整个屏幕的 70%），玩家可以在离障碍物很远的时候提前跳起并轻松飞过。
  经过物理计算，当将最高高度降低为 `1.5f` 时，滞空时间压缩到约 400ms，在 19f 的速度下，在空中移动的水平距离降低为约屏幕宽度的 50%，玩家必须在距离障碍物较近的合理范围内极限起跳，极大增加了可玩性与挑战性。

### 决策二：障碍物生成水平间隔的调整
* **当前设计**：
  * 出屏重置：`cactusX = screenWidth - trackMargin + Random.nextFloat() * 600f + 250f` (均值 550f 像素)
  * 复活重置：`cactusX = screenWidth - trackMargin + 250f`
* **微调设计**：
  * 出屏重置：`cactusX = screenWidth - trackMargin + Random.nextFloat() * 300f + 100f` (均值 250f 像素)
  * 复活重置：`cactusX = screenWidth - trackMargin + 100f`
* **权衡与原因**：
  将缓冲区间距缩小到均值 250 像素，能够确保玩家跳过一个障碍物落地后，下一个障碍物能以更紧凑的节奏出现在视野中。

### 决策三：恐龙点阵图形对应的碰撞包围框（Hitbox）精度修正
* **当前设计**：
  ```kotlin
  val dinoLeft = dinoLeftX + dinoSize * 0.20f
  val dinoRight = dinoLeftX + dinoSize * 0.85f
  val dinoBottom = groundY - dinoY - dinoSize * 0.02f
  val dinoTop = if (dinoState == DinoState.DUCKING) {
      groundY - dinoY - dinoSize * 0.45f
  } else {
      groundY - dinoY - dinoSize * 0.88f
  }
  ```
* **问题分析**：
  1. 站立形态的霸王龙点阵尺寸是 `40x43`。它在 Canvas 中的实际渲染区域：
     * 起点 Y 为 `groundY - dinoY - dinoSize * 0.75f`
     * 终点 Y 为 `groundY - dinoY` (即实际高度为 `dinoSize * 0.75f`)
     * 实际宽度为 `40 / 43 * 0.75 * dinoSize` $\approx 0.70 \times dinoSize$
  2. 但碰撞盒计算中，其 `dinoTop` 在站立时被设定为 `dinoSize * 0.88f`。这就意味着包围框在恐龙的头部上方多算出了约 `0.13f * dinoSize` 的隐形判定区（很容易被高空的翼龙意外擦伤）。
  3. 同理，`dinoRight` 被设定为 `dinoLeftX + dinoSize * 0.85f`，而实际渲染宽度仅为 `0.70f * dinoSize`，导致恐龙前方有 `0.15f * dinoSize` 的“隐形受击判定区”。
* **微调设计**：
  修正为基于实际点阵渲染比例的严密判定包围框：
  ```kotlin
  val dinoLeft = dinoLeftX + dinoSize * 0.05f // 去除左侧微小空白边
  val dinoRight = dinoLeftX + dinoSize * 0.70f // 契合实际渲染宽度
  val dinoBottom = groundY - dinoY
  val dinoTop = if (dinoState == DinoState.DUCKING) {
      groundY - dinoY - dinoSize * 0.45f
  } else {
      groundY - dinoY - dinoSize * 0.75f // 契合实际站立高度
  }
  ```

## Risks / Trade-offs

- **[Risk]** 跳跃高度降到 1.5 倍后，配合更短的间距，如果玩家操作不熟练，可能会频繁触发 GameOver。
  - **Mitigation**: 玩家可以通过按下下蹲键（Duck）强制向下砸并快速落地的微操避开障碍物，且游戏本身设计有 5 滴血的高容错生命值及随机加血心心，这使得高频紧凑的关卡在适度挑战下依然具有很强的通过性。
- **[Risk]** 在大屏幕和极高分辨率设备上，自适应 `dinoSize` 碰撞范围比例是否依然对齐？
  - **Mitigation**: 所有的坐标、高度和宽度均以 `dinoSize` 和 `screenWidth` 等比例作为因子计算，因此自适应在任何像素级的高清屏幕上都会是按同等缩放比例完美契合渲染的，完全独立于特定物理分辨率。
