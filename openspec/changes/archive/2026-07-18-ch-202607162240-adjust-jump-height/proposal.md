## Why

在将恐龙避障跑酷小游戏的跳跃最高高度比例调低至 `1.5` 倍后，玩家反馈高度偏低，导致较难躲开大型松树等障碍物。需要适当将跳跃最大高度及垂直方向初速度调高一些，以平衡游戏的可玩性与挑战性。

## What Changes

- 将恐龙跳跃的最大高度比例由 `dinoSize * 1.5f` 调高至 `dinoSize * 1.8f`。
- 跳跃垂直速度 `dinoVelocityY` 会随最大高度的上升自动成比例增大（以 130px dinoSize 为例，初速度由 31.2 px/帧 增大至 34.2 px/帧），并略微延长滞空时间（由 400ms 延长至 438ms），使跨越大型障碍物更加顺畅合理。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `dino-android`: 适当调高恐龙避障跑酷的跳跃最高高度与起跳初速度。

## Impact

- [CamouflageGameViewModel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameViewModel.kt)：修改 `jump` 方法中 `maxJumpHeight` 的计算比例。
