## 1. 跳跃高度与速度微调

- [x] 1.1 修改 `CamouflageGameViewModel.kt` 中的 `jump` 方法，将 `maxJumpHeight` 调高为 `dinoSize * 1.8f`

## 2. 验证与单元测试

- [x] 2.1 运行本地单元测试 `CamouflageGameViewModelTest` 确保物理属性调整不影响状态机的正确流转
- [x] 2.2 手动编译运行并试玩，验证跳跃最高高度是否能合理越过松树，且空中速度表现自然、无明显的漂浮或沉重感
