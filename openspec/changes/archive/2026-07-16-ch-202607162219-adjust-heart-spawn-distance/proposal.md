## Why

在当前恐龙避障跑酷游戏中，道具血包（心心）生成时距离前方的障碍物过近。当玩家跳跃越过障碍物时，由于此时恐龙尚未落地，容易在空中直接错过血包，或者因血包与障碍物距离过近导致玩家为了吃血包在起跳落地时撞上障碍物。需要拉大血包与前方障碍物的安全距离以优化操作手感。

## What Changes

- 增大血包（心心）生成时距离前方障碍物的水平间距（从 `350f` 到 `650f` 的随机距离，增大到 `750f` 到 `1150f` 的随机距离），确保玩家在跳过障碍物并安全落地后，有足够的距离和反应时间再次跳起吃血包。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `dino-android`: 调整血包道具生成的位置间距，确保其距离前方障碍物有足够安全的水平距离，以防落地时碰撞或滞空无法获取。

## Impact

- [CamouflageGameViewModel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameViewModel.kt)：修改 `heartItemX` 生成时的偏移距离计算逻辑。
