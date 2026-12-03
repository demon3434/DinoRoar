## 1. 物理参数与生成频率微调

- [x] 1.1 修改 `CamouflageGameViewModel.kt` 中的 `jump` 方法，将跳跃最大高度比例 `maxJumpHeight` 调低至 `dinoSize * 1.5f`
- [x] 1.2 修改 `CamouflageGameViewModel.kt` 中的 `tickGameFrame` 逻辑，在障碍物出屏重置时，将 X 坐标的随机生成偏移量范围缩小为 `Random.nextFloat() * 300f + 100f`
- [x] 1.3 修改 `CamouflageGameViewModel.kt` 中的复活重置逻辑，将障碍物 X 坐标重置的固定偏移量缩减为 `100f`

## 2. 碰撞包围盒（Hitbox）边界精度修正

- [x] 2.1 修改 `CamouflageGameViewModel.kt` 中的碰撞盒检测逻辑，修正站立和下蹲状态下霸王龙的 `dinoLeft`、`dinoRight` 和 `dinoTop`，使其严密契合真实点阵渲染像素（站立点阵尺寸为 `40x43`，下蹲点阵尺寸为 `59x30`）

## 3. 验证与单元测试

- [x] 3.1 运行本地单元测试 `CamouflageGameViewModelTest`，验证微调后的物理属性未破坏已有的状态机流转逻辑
- [x] 3.2 手动运行编译小游戏并验证实际体验，确认跳跃高度无漂浮感，障碍物间隔更紧凑，物理碰撞符合直觉且判定合理
