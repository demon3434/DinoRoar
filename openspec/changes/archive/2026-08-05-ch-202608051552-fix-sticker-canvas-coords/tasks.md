# 实施任务清单

- [x] 1. 在 `StickerEditorCanvas.kt` 顶层新增三个常量：`STICKER_CANVAS_LOGICAL_W = 360f`、`STICKER_CANVAS_LOGICAL_H = 180f`、`STICKER_SIZE_DP = 56f`。
- [x] 2. 将 `StickerEditorCanvas` 外层修改为配合 `onSizeChanged` 监听实际像素尺寸，转换并计算 `scaleX`/`scaleY` 缩放比，解决 `verticalScroll` 内高度 Infinity 的异常。
- [x] 3. 改造 `StickerEditorCanvas` 内贴纸拖拽逻辑：位移量除以 `density * scale`，边界约束改用逻辑坐标常量并动态考虑贴纸宽度的逻辑投影（`STICKER_CANVAS_LOGICAL_W - STICKER_SIZE_DP / scaleX`）。
- [x] 4. 改造 `StickerEditorCanvas` 内贴纸渲染 offset：改为 `(offsetX * scaleX).dp` 和 `(offsetY * scaleY).dp`。
- [x] 5. 将 `StickerViewerCanvas` 修改为同样配合 `onSizeChanged` 获取实际像素尺寸并计算 `scaleX`/`scaleY` 缩放比。
- [x] 6. 改造 `StickerViewerCanvas` 内贴纸渲染 offset：改为 `(sticker.x * scaleX).dp` 和 `(sticker.y * scaleY).dp`，并使用 `coerceAtMost` 兜底，防止历史老数据溢出。
- [x] 7. 在 `LogCreateScreen.kt` 将贴纸序列化的 `toInt()` 改为 `%.1f` 格式，保留一位小数精度，与反序列化端完全匹配。
- [x] 8. 改造 Web 端详情页 `diary_detail.js` 中的贴纸渲染位置：使用 `left: min((st.x / 360) * 100%, calc(100% - 56px))` 和 `top: min(st.y px, calc(100% - 56px))` 限制最大边界，实现响应式宽度占比渲染。
- [x] 9. 编译并部署，进行手机模拟器、平板模拟器以及网页端的三端联调，添加贴纸拖至右边缘 → 保存 → 三端查看确认贴纸贴边对齐一致。
