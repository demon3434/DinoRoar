## 1. 血包生成位置微调

- [x] 1.1 修改 `CamouflageGameViewModel.kt` 中的血包生成位置逻辑，将 `heartItemX` 生成偏移从 `cactusX + 350f + Random.nextFloat() * 300f` 增大为 `cactusX + 750f + Random.nextFloat() * 400f`

## 2. 验证与单元测试

- [x] 2.1 运行本地单元测试 `CamouflageGameViewModelTest` 确保没有任何状态机或基础逻辑被破坏
- [x] 2.2 手动编译运行并进行试玩，验证跳过障碍物后恐龙能够完全落稳地面，并有舒适的时延和距离去二次跳跃吃取血包，且不会与后置仙人掌产生时序冲突
