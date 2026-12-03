## Context

在启用 edge-to-edge 的 Android Activity 中，Compose 的 `Dialog` 默认情况下会在其自身的 Window 中运行。由于该 Window 的高度未被配置为全屏，故在底部的导航栏（下巴）和顶部的状态栏处无法渲染 Dialog 的黑色背景，导致底层的 Activity 内容（如画布商城的卡片）从这些区域显露出来，产生错位。

## Goals / Non-Goals

**Goals:**
- 将 `CanvasPreviewDialog`、`VideoPlayerDialog`、`LogDetailScreen` 的图片大图预览、以及 `LogCreateImagePreviewDialog` 的窗口高度与宽度均设置为 `MATCH_PARENT`。
- 设置 Dialog 属性 `decorFitsSystemWindows = false`，从而允许子 Composable 在 Dialog 窗口的系统栏（状态栏与导航栏）下方绘制。
- 配置 Dialog 窗口的状态栏和导航栏背景色为透明，以确保预览黑幕完全覆盖状态栏和底部下巴。
- 确保系统状态栏和导航栏图标颜色在黑色背景下是白色/亮色（`isAppearanceLightStatusBars = false`，`isAppearanceLightNavigationBars = false`），保证对比度和可读性。

**Non-Goals:**
- 修改除全屏媒体/图片预览 Dialog 以外的其他非全屏交互确认弹窗（如 `StickerExchangeConfirmDialog`、背景兑换二次确认弹窗等），那些弹窗应该保持标准弹窗的外观和边距。

## Decisions

### 决策 1：如何使 Dialog 窗口支持真正的全屏与边到边绘制
- **可选方案 A**：仅在 `DialogProperties` 中设置 `usePlatformDefaultWidth = false`。
  - *缺点*：在许多设备上，Dialog 依然无法绘制到系统状态栏和导航栏下方，下巴仍会露出底层 Activity。
- **可选方案 B（采用）**：在 `DialogProperties` 中设置 `decorFitsSystemWindows = false`，同时利用 `LocalView.current.parent` 获取其底层 Android `Window`，并将其布局宽度和高度设置为 `MATCH_PARENT`，并使系统状态栏和导航栏颜色全透明，且通过 `WindowInsetsController` 将图标设为亮色。
  - *优点*：彻底解决透明系统栏区域内底层 Activity 露出的问题，并在全屏预览中提供完美的黑色遮罩体验。同时，保留了 Compose 的 `statusBarsPadding()` 和 `navigationBarsPadding()` 的响应能力，使得关闭按钮和切换选择器能够被优雅地放置在安全区。

## Risks / Trade-offs

- **[Risk]** 在非常旧的 Android 版本上（如 API 24-25）某些 WindowCompat 行为可能略有不同。
  - **Mitigation**: 使用 `LocalView.current.parent` 时进行安全转换并做 null 校验。如果某些 API 不可用，则回退到安全默认表现，并且由于 `minSdk = 24`，基本能够兼容绝大多数的系统特性。
