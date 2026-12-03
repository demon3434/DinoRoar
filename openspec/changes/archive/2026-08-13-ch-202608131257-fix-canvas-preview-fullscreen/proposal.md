## Why

在点击画布商城的缩略图进行全屏预览时，由于 Activity 启用了 edge-to-edge（边到边）模式，系统状态栏和导航栏区域被设为透明。然而，预览 Dialog 默认未配置为边到边绘制，导致其窗口大小未覆盖底部的导航栏（下巴）区域。这使得底部的导航栏区域暴露出底下 Activity 的画布商城卡片内容，产生了视觉错位。

## What Changes

- 修改全屏大图预览 Dialog (`CanvasPreviewDialog`)，使其支持边到边绘制（edge-to-edge），将 Dialog 窗口的布局参数设为 `MATCH_PARENT` 并将系统栏（状态栏与导航栏）背景色设为透明。
- 同步排查并修改项目中其他类似的全屏大图/视频预览弹窗（如 `VideoPlayerDialog`、`LogDetailScreen` 中的图片放大预览弹窗、`LogCreateImagePreviewDialog`），防止其在下巴位置出现同样的露出和错位问题。
- 确保所有的系统状态栏和导航栏图标在深色背景下能够清晰显示。

## Capabilities

### New Capabilities

- `media-preview`: 媒体与画布全屏大图预览能力，支持边到边绘制，遮罩完全覆盖包括下巴在内的全屏区域。

### Modified Capabilities

无

## Impact

影响以下 UI 预览组件：
- `com.example.dinoroar.ui.diary.components.CanvasPreviewDialog`
- `com.example.dinoroar.ui.diary.VideoPlayerDialog`
- `com.example.dinoroar.ui.diary.LogDetailScreen` 内置的图片预览 Dialog
- `com.example.dinoroar.ui.diary.LogCreateDialogs` 内置 of `LogCreateImagePreviewDialog`
