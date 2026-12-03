## Why

为了增加手账日记功能的可玩性，允许用户在制作日记时，对贴纸进行缩放、旋转、镜像翻转等多维度操作，以满足个性化排版的需求；同时，双端需要保持一致的渲染效果，确保排版不乱。

## What Changes

- **新增贴纸可玩性增强（双端一致渲染）**：
  - 允许在编辑器中调整贴纸的大小（缩放 $1.0 \sim 3.0$）、旋转角度（$0^{\circ} \sim 360^{\circ}$）、水平/垂直镜像翻转。
  - 扩展贴纸数据序列化协议格式，以支持多参数并完美向后兼容旧日记贴纸数据。
  - Web 端和 Android 端的详情展现 Canvas 实现对齐的几何变换渲染（支持旋转、缩放、翻转）。
- **重构正文标签清理为宽匹配**：
  - 重构双端正文文本清理逻辑为更宽泛的正则匹配（`[sticker:*]` 模式），防范因版本不一致或新增参数导致标记外露在日记正文的问题。
- **Android 编辑器交互重构**：
  - 实现贴纸选中状态控制，支持霓虹虚线框及悬浮控制柄（水平垂直镜像、旋转、缩放、删除、重置）。
  - 引入基于缩放比例的安全自适应限位算法。

## Capabilities

### New Capabilities

无

### Modified Capabilities

- `sticker-background-canvas`: 更换画布、调整缩放比例或拖拽时的贴纸防溢出限位算法更新；贴纸在画布上的渲染和排版规格扩展以支持缩放、旋转、镜像变换，并增加属性一键重置功能。

## Impact

- **数据交互协议**：日记的 `content` 字段中所内嵌的贴纸占位标签升级。
- **Web 前端**：[`diary_detail.js`](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary_detail.js) 的正则解析与 CSS transform 渲染更新。
- **Android 端**：`StickerInfo` 实体类、正则解析器、`StickerViewerCanvas` 渲染器、`StickerEditorCanvas` 编辑器组件及 `LogCreateViewModel` 序列化保存逻辑均需配合改造。
