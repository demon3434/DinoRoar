## 1. 改造 Android 贴纸编辑画布 (StickerEditorCanvas)

- [x] 1.1 重构贴纸的物理大小计算逻辑。在 [StickerEditorCanvas.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/StickerEditorCanvas.kt) 中，定义贴纸逻辑宽度为恒定值 `STICKER_SIZE_LOGICAL = 56f`。在 Compose 树渲染时，将贴纸的 `Modifier.size` 设置为物理等比缩放大小 `(56f * scaleX).dp`。
- [x] 1.2 规范化逻辑拖拽边界。修改 `maxLogicX` 和 `maxLogicY` 的数学公式为恒定的 `360f - 56f` 以及 `logicalHeight - 56f`。解除移动边界与物理分辨率 `scaleX` 的动态耦合，确保不同设备上的移动逻辑空间完全一致。
- [x] 1.3 隔离图片加载生命周期实现首帧预占位。确保贴纸的偏移量和大小计算均基于首帧即完全确定的容器 Box 宽度 $W_{box\_dp}$，不依赖 AsyncImage 的加载状态回调，实现离线/弱网下的无跳变零延迟占位。

## 2. 改造 Android 贴纸只读画布 (StickerViewerCanvas)

- [x] 2.1 重构展示画布贴纸的显示大小和偏移计算。在 [StickerViewerCanvas.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/StickerViewerCanvas.kt) 中应用相同的方案 A+ 镜像公式。将渲染尺寸从硬编码的 `56.dp` 修改为 `(56f * scaleX).dp`。
- [x] 2.2 实现针对存量越界坐标的防错截断。对存量日记贴纸的物理渲染坐标加载进行 `.coerceIn(0f, maxLogicX)` 校验，以平滑向前兼容，防止历史遗留坐标被裁剪到画布区域外部。

## 3. 对齐 Web 端的镜像渲染指南

- [x] 3.1 制定 Web 端的方案 A+ 渲染规范。Web 端（HTML/JS）手账展示组件同样提取逻辑基准宽度为 $360px$。使用容器物理宽度计算缩放因子 $scaleX = W_{web\_container} / 360f$。
- [x] 3.2 确认 Web 端渲染贴纸的 CSS 布局定义：贴纸物理大小 `width = height = 56 * scaleX` px，偏移量 `left = x * scaleX` px，`top = y * scaleY` px，达到与 Android 端的精确像素级视觉比例一致。

## 4. 部署与联调验证

- [x] 4.1 本地测试 Android 客户端在大屏模拟器（如平板、宽屏折叠屏）以及小屏手机下的贴纸渲染外观，验证尺寸比例是否协调一致。
- [x] 4.2 验证在弱网/离线状态下图片尚未加载成功时，贴纸的位置是否能完美提前预占位并渲染在正确位置，无闪烁和跳变。
