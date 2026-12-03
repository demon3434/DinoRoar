## Why

贴纸 Canvas 的坐标系统目前存在三重缺陷，导致在 Pad 与手机之间出现严重的位置不一致问题：

1. **Editor 硬编码 280dp 上限**：`StickerEditorCanvas` 的拖拽边界 `coerceIn(0f, 280f)` 是一个绝对 dp 常数。手机屏幕宽约 340dp，280 约占 82%，体验尚可；Pad 屏幕宽约 800dp+，280 仅占约 35%，导致贴纸无论如何拖拽都只能停在画布左侧三分之一处，无法到达右侧。

2. **Viewer 直接使用 dp 坐标**：`StickerViewerCanvas` 把存储的坐标值（如 x=280）直接作为 `.offset(280.dp, ...)` 使用，而这个数值是在不同屏幕尺寸下生成的，在手机上 280dp 可能已超出画布宽度，导致贴纸溢出。

3. **存储时 `.toInt()` 精度损失**：保存贴纸坐标时对浮点坐标做 `toInt()` 截断，虽影响轻微，仍应消除。

以上问题造成的用户体验：在 Pad 上添加贴纸后，贴纸无法移动到右侧；保存后在手机查看，贴纸却出现在画布最右侧甚至溢出，与实际摆放位置完全不符。

## What Changes

采用**方案 B：标准化逻辑画布宽度**。引入一个统一的逻辑坐标参考宽度常量（`STICKER_CANVAS_LOGICAL_W = 360f dp`），使 Editor 和 Viewer 都基于同一逻辑空间进行坐标读写，从而在任意设备上呈现一致的贴纸位置，同时完全兼容历史数据。

### 1. Editor（`StickerEditorCanvas`）改造

- 将外层 `Box` 改为 `BoxWithConstraints`，实时获取画布实际 dp 宽高（`maxWidth`/`maxHeight`）。
- 引入 `STICKER_CANVAS_LOGICAL_W = 360f` 和 `STICKER_CANVAS_LOGICAL_H = 180f` 逻辑参考尺寸常量（与 Canvas 固定高度 `180.dp` 一致）。
- 计算 X/Y 轴缩放比 `scaleX = maxWidth.value / LOGICAL_W`、`scaleY = maxHeight.value / LOGICAL_H`。
- 拖拽位移 `dragAmount` 除以 `density` 后再除以 `scaleX/Y`，换算为逻辑坐标增量。
- 边界约束改为 `coerceIn(0f, LOGICAL_W - stickerSizeDp)` 和 `coerceIn(0f, LOGICAL_H - stickerSizeDp)`，与实际屏幕无关。
- 渲染贴纸时，逻辑坐标乘以缩放比还原为实际 dp：`.offset((sticker.x * scaleX).dp, (sticker.y * scaleY).dp)`。
- 保存时坐标以逻辑坐标（浮点数）序列化，取消 `toInt()` 截断。

### 2. Viewer（`StickerViewerCanvas`）改造

- 同样改为 `BoxWithConstraints`，获取实际画布尺寸。
- 计算缩放比 `scaleX = maxWidth.value / LOGICAL_W`，`scaleY = maxHeight.value / LOGICAL_H`。
- 渲染贴纸时将逻辑坐标还原为实际 dp：`.offset((sticker.x * scaleX).dp, (sticker.y * scaleY).dp)`。

### 3. Web 端适配（`diary_detail.js`）
- 逻辑宽度为 360，贴纸大小为 56px。
- 使用 `left: min((st.x / 360) * 100%, calc(100% - 56px))` 计算贴纸在动态宽度容器下的响应式百分比，并限制最右侧边界。
- 使用 `top: min(st.y px, calc(100% - 56px))` 限制最下方边界，防止由于老数据偏大造成底边界溢出。

### 4. 兼容旧数据
- 历史存储的坐标是以"手机 dp 绝对值"保存的（范围通常 0–280 / 0–120），与新逻辑坐标数值范围高度重叠，因此无需区分旧/新格式，历史数据可直接用于新 Viewer 逻辑展示，并在双端进行边界保护。

## Capabilities

### New Capabilities
- 无

### Modified Capabilities
- `diary-sticker-editor`：贴纸拖拽 Editor 坐标系统升级为逻辑参考宽度缩放模式，双端一致。
- `diary-sticker-viewer`：贴纸 Viewer 坐标渲染升级为逻辑参考宽度缩放模式，双端一致。

## Impact

**受影响文件：**
- `app/src/main/java/com/example/dinoroar/ui/diary/StickerEditorCanvas.kt`
- `app/src/main/java/com/example/dinoroar/ui/diary/StickerViewerCanvas.kt`
- `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt`（坐标序列化精度修正）
- `backend/app/static/js/diary_detail.js`（Web端贴纸自适应比例渲染与边界控制）
