# 任务列表：单色图片染色换肤与恐龙像素外观优化 (ch-202607160002-dino-color-tinting-skin)

- [x] 在 `CamouflageGameViewModel.kt` 中添加 `selectedDinoColor` 换肤状态及修改颜色的方法
- [x] 彻底移除 `DinoSprites.kt` 文件与所有的 24x24 字符矩阵
- [x] 重构 `CamouflageGameScreen.kt`，利用 `Image` 配合 `ColorFilter.tint` 完成单色恐龙图片的动态染色绘制，删去 Canvas 中累赘的 `drawRect` 循环
- [x] 在 `GameState.START`（主菜单界面）的“开始游戏”按钮上部，绘制水平颜色选择器圆环（支持墨绿色、暗红色、土黄色、棕色选择），点击时动态更新恐龙肤色
- [x] 编写测试验证换肤状态及选色逻辑
