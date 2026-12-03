## 1. 核心大图预览全屏修复

- [x] 1.1 修改 `CanvasPreviewDialog.kt` 中的 `DialogProperties`，设置 `decorFitsSystemWindows = false`
- [x] 1.2 在 `CanvasPreviewDialog.kt` 中获取 `Dialog` 的 `Window` 并将布局长宽设置为 `MATCH_PARENT`
- [x] 1.3 在 `CanvasPreviewDialog.kt` 中将 `Dialog` 的状态栏和导航栏背景色设为透明，并设置状态栏和导航栏图标颜色为高对比度反白亮色

## 2. 关联全屏大图预览及视频弹窗修复

- [x] 2.1 修改 `VideoPlayerDialog.kt` 中的 `DialogProperties` 设置 `decorFitsSystemWindows = false` 并设置其 `Window` 属性（`MATCH_PARENT`、系统栏颜色透明、图标反白亮色）
- [x] 2.2 修改 `LogDetailScreen.kt` 中内置图片大图预览 Dialog 的 `DialogProperties` 设置 `decorFitsSystemWindows = false` 并设置其 `Window` 属性（`MATCH_PARENT`、系统栏颜色透明、图标反白亮色）
- [x] 2.3 修改 `LogCreateDialogs.kt` 内置 `LogCreateImagePreviewDialog` 的 `DialogProperties` 设置 `decorFitsSystemWindows = false` 并设置其 `Window` 属性（`MATCH_PARENT`、系统栏颜色透明、图标反白亮色）
