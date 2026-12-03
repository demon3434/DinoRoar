## Why

在当前版本的恐龙避障跑酷小游戏中，由于跳跃高度与滞空时间过长，障碍物移动速度与其对应的物理判定不匹配，导致玩家无需精确掌控时机即可轻松越过障碍。同时，障碍物的生成频次偏低、间距过大，使小游戏缺乏挑战性。为了提升游戏性，并完美拟合手机屏幕尺寸与图形分辨率等实际运行参数，需要对相关物理与间距数值进行重构和微调。

## What Changes

- 调整恐龙跳跃高度比例，缩短跳跃的滞空时间，使起跳与降落的过程更为紧凑、真实。
- 减少障碍物重置与新生成时的水平间距（Offset 缓冲区），从而在整体上提高障碍物出现的频率。
- 优化并精准适配恐龙（包括站立及下蹲点阵）和松树树冠等图形在手机屏幕自适应缩放下的物理碰撞盒边界，保证判定高精度的合理性。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `dino-android`: 调整“恐龙避障跑酷”伪装小游戏的跳跃物理滞空机制，缩短障碍物生成间距（提高频率），并优化判定盒在自适应手机屏幕分辨率下的边界适配。

## Impact

- [CamouflageGameViewModel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameViewModel.kt)：修改重力、最高跳跃高度、复活及出屏重置时的间距计算逻辑。
- [CamouflageGameScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameScreen.kt)：修改 Canvas 渲染区域中的碰撞判定盒子计算，使其更完美地包裹实际渲染的像素，并适配不同屏幕高度。
