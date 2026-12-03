# media-preview Specification

## Purpose
TBD - created by archiving change ch-202608131257-fix-canvas-preview-fullscreen. Update Purpose after archive.
## Requirements
### Requirement: Fullscreen Media Preview edge-to-edge layout
全屏媒体与图片预览 Dialog 窗口 MUST 支持边到边绘制（edge-to-edge），其暗色背景遮罩 MUST 完整覆盖状态栏和底部导航栏（下巴）区域。

#### Scenario: Canvas Mall Thumbnail Preview
- **WHEN** 用户在画布商城页面中点击任一画布背景缩略图
- **THEN** 系统显示全屏大图预览 Dialog，其黑色背景遮罩完全覆盖手机状态栏和底部导航栏（下巴）区域，且底层画布商城的卡片和内容在下巴区域被黑色遮罩完全遮盖
- **THEN** 顶部的关闭按钮避开状态栏高度（应用 statusBarsPadding 偏移），底部的比例选择面板避开底部导航栏（应用 navigationBarsPadding 偏移），且系统栏的图标显示为反白亮色，清晰可见

