## 1. 扩充换色列表与控制按钮尺寸

- [x] 1.1 修改 `GameControls.kt` 中的按钮尺寸，由 `80.dp` 增大至 `110.dp`，圆角半径增加到 `55.dp`，修改水平偏置为 `40.dp`
- [x] 1.2 修改 `GameStartPanel.kt` 中的选色列表，将恐龙可选肤色扩充至 8 种，增加深蓝、橙红、紫色、碳黑

## 2. 翼龙颜色随机化

- [x] 2.1 修改 `CamouflageGameViewModel.kt`，新增 `selectedPteroColor` 状态，并在生成翼龙（cactusType = 3）时随机分配 6 种预设深色之一
- [x] 2.2 修改 `CamouflageGameScreen.kt` 翼龙绘制模块，使用 `viewModel.selectedPteroColor` 代替常量的 `dinoColor` 绘制翼龙像素点阵

## 3. Canvas 路径绘制经典仙人掌障碍物

- [x] 3.1 修改 `CamouflageGameScreen.kt` 中的障碍物绘制逻辑：当 `cactusType` 为 0 或 1 时，使用 Canvas `drawRoundRect` 组合方法自绘制圆角小仙人掌和大仙人掌；当 `cactusType` 为 2 时，使用现有的 `pinePath` 绘制层叠松树

## 4. 验证与编译

- [x] 4.1 运行本地单元测试 `CamouflageGameViewModelTest` 确保没有任何逻辑错误
- [x] 4.2 手动编译 release 并完成试玩，确保操作大按钮舒适不易点偏，恐龙和翼龙色彩缤纷有趣，仙人掌障碍物绘制完美无瑕
