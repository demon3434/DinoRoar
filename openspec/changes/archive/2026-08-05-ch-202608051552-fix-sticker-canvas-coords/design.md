# 设计与实现方案

## 核心原则

引入「逻辑画布坐标系」：所有贴纸的 x/y 坐标均在一个固定的逻辑参考空间（360×180 dp）内进行存储和计算，Editor 和 Viewer 在渲染时各自将逻辑坐标按实际画布尺寸缩放为真实 dp offset，从而保证任意设备上贴纸的相对位置完全一致。

`
逻辑坐标系 (360×180 dp)
┌──────────────────────────────────────┐
│  所有设备共用同一个坐标参考空间          │
│  x ∈ [0, 304]  (360 - 56 贴纸尺寸)   │
│  y ∈ [0, 124]  (180 - 56 贴纸尺寸)   │
└──────────────────────────────────────┘
         ↓ Editor 保存时直接写逻辑坐标
         ↓ Viewer 读取时乘以缩放比还原

手机 Viewer (实际画布宽≈340dp)       Pad Viewer (实际画布宽≈800dp)
scaleX = 340 / 360 ≈ 0.944         scaleX = 800 / 360 ≈ 2.222
offset = (x * scaleX).dp           offset = (x * scaleX).dp
`

## 新增常量

在 `StickerEditorCanvas.kt` 顶层新增：

`kotlin
/** 贴纸画布逻辑参考宽度（dp）—— 与屏幕实际宽度无关，用于统一坐标系 */
const val STICKER_CANVAS_LOGICAL_W = 360f

/** 贴纸画布逻辑参考高度（dp）—— 与 Canvas height(180.dp) 保持一致 */
const val STICKER_CANVAS_LOGICAL_H = 180f

/** 贴纸图标尺寸（dp），用于计算可拖拽范围上限 */
const val STICKER_SIZE_DP = 56f
`

## StickerEditorCanvas 改造方案

### 改动一：外层 Box → BoxWithConstraints

`kotlin
// Before
Box(
    modifier = modifier
        .fillMaxWidth()
        .height(180.dp)
        ...
) { ... }

// After
BoxWithConstraints(
    modifier = modifier
        .fillMaxWidth()
        .height(180.dp)
        ...
) {
    // 获取实际画布尺寸（dp）
    val canvasW = maxWidth.value   // 例：手机≈340f，Pad≈800f
    val canvasH = maxHeight.value  // 固定≈180f
    val scaleX = canvasW / STICKER_CANVAS_LOGICAL_W
    val scaleY = canvasH / STICKER_CANVAS_LOGICAL_H
    ...
}
`

### 改动二：拖拽逻辑换算

`kotlin
// Before（硬编码边界，不响应屏幕尺寸）
val newX = (offsetX + dragAmount.x / density).coerceIn(0f, 280f)
val newY = (offsetY + dragAmount.y / density).coerceIn(0f, 120f)

// After（逻辑坐标，边界与屏幕无关）
val maxLogicX = STICKER_CANVAS_LOGICAL_W - STICKER_SIZE_DP  // 360 - 56 = 304f
val maxLogicY = STICKER_CANVAS_LOGICAL_H - STICKER_SIZE_DP  // 180 - 56 = 124f
val newX = (offsetX + dragAmount.x / density / scaleX).coerceIn(0f, maxLogicX)
val newY = (offsetY + dragAmount.y / density / scaleY).coerceIn(0f, maxLogicY)
`

### 改动三：贴纸渲染时将逻辑坐标还原为实际 dp

`kotlin
// Before
modifier = Modifier.offset(offsetX.dp, offsetY.dp)

// After（逻辑坐标 × 缩放比 → 实际 dp）
modifier = Modifier.offset((offsetX * scaleX).dp, (offsetY * scaleY).dp)
`

## StickerViewerCanvas 改造方案

### 改动一：外层 Box → BoxWithConstraints

`kotlin
BoxWithConstraints(
    modifier = modifier
        .fillMaxWidth()
        .height(180.dp)
        ...
) {
    val canvasW = maxWidth.value
    val canvasH = maxHeight.value
    val scaleX = canvasW / STICKER_CANVAS_LOGICAL_W
    val scaleY = canvasH / STICKER_CANVAS_LOGICAL_H

    stickers.forEach { sticker ->
        Box(
            modifier = Modifier
                .offset((sticker.x * scaleX).dp, (sticker.y * scaleY).dp)
                .size(STICKER_SIZE_DP.dp)
        ) { ... }
    }
}
`

## LogCreateScreen 序列化精度修正

`kotlin
// Before（toInt() 损失小数精度）
val stickersStr = stickers.joinToString("") { "[sticker::,]" }

// After（保留一位小数，与 parseStickerList 的 toFloatOrNull() 完全兼容）
val stickersStr = stickers.joinToString("") {
    "[sticker::,]"
}
`

## Web 端适配设计

Web 详情页（`diary_detail.js`）的贴纸外层容器宽度为 `100%`（自适应），高度固定为 `180px`。
渲染贴纸时：
- 横向偏移：`left: min((st.x / 360) * 100%, calc(100% - 56px))`。利用 CSS 的百分比自适应和 `min`/`calc` 边界保护，自动实现在不同网页宽度下的比例匹配与最右边缘对齐。
- 纵向偏移：`top: min(st.y px, calc(100% - 56px))`。限制纵向最大位移不超过容器高度减去贴纸高度（`180px - 56px = 124px`），防止溢出底边界。

## 兼容性说明

| 数据来源 | 坐标范围 | 在新 Viewer 效果 |
|---------|---------|----------------|
| 旧手机数据（x ≤ 280）| 与新逻辑坐标范围 0–304 高度重叠 | 显示位置接近原始，无明显偏差 |
| 旧 Pad 数据（x ≤ 280，但 Pad 上只在 35% 处）| 在新 Viewer 中同样显示在适当的位置 | 有轻微差异但优于现状 |
| 新数据（逻辑坐标 0–304）| 双端及Web三端完全一致 | ✅ 完美 |

历史数据**无需迁移**，直接复用，新数据从此完全准确。

## 文件变更清单

| 文件 | 改动类型 | 说明 |
|------|---------|------|
| `StickerEditorCanvas.kt` | MODIFY | Box+onSizeChanged，逻辑坐标拖拽，缩放渲染，解决 verticalScroll 中 BoxWithConstraints 的 Infinity 异常 |
| `StickerViewerCanvas.kt` | MODIFY | Box+onSizeChanged，逻辑坐标缩放渲染，解决 verticalScroll 中 BoxWithConstraints 的 Infinity 异常 |
| `LogCreateScreen.kt` | MODIFY | 序列化精度修正，toInt() → %.1f |
| `diary_detail.js` | MODIFY | Web端贴纸自适应百分比比例渲染与边界限制 |

