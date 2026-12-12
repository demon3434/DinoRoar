package com.example.dinoroar.ui.diary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 贴纸双排纯图标编辑工具栏内置的 16 枚统一风格 24×24 矢量图标枚举。
 * - `ROTATE_CW` / `ROTATE_CCW` 精确复用 SproutMemo 图片编辑器的「方形方框 + 箭头」旋转图标；
 * - `MANAGE` 采用三行横滑钮管理图标（无弧线箭头），与「旋转」和「还原」彻底消歧义。
 */
enum class StickerToolbarIcon {
    SCALE,
    MINUS,
    PLUS,
    ROTATE_CW,
    ROTATE_CCW,
    FLIP_HORIZONTAL,
    FLIP_VERTICAL,
    LAYERS,
    LAYER_TOP,
    LAYER_UP,
    LAYER_DOWN,
    LAYER_BOTTOM,
    CHEVRON_LEFT,
    CHEVRON_RIGHT,
    MANAGE,
    CENTER_CANVAS,
    RESET,
    TRASH
}

private sealed class ToolbarVectorShape {
    data class StrokePath(val d: String) : ToolbarVectorShape()
    data class FillPath(val d: String) : ToolbarVectorShape()
    data class Circle(val cx: Float, val cy: Float, val r: Float, val filled: Boolean = false) : ToolbarVectorShape()
}

private val ToolbarIconDefinitions: Map<StickerToolbarIcon, List<ToolbarVectorShape>> = mapOf(
    // 缩放（对角双向箭）
    StickerToolbarIcon.SCALE to listOf(
        ToolbarVectorShape.StrokePath("M15 3h6v6"),
        ToolbarVectorShape.StrokePath("M9 21H3v-6"),
        ToolbarVectorShape.StrokePath("M21 3l-7 7"),
        ToolbarVectorShape.StrokePath("M3 21l7-7")
    ),
    // 缩小 / 放大
    StickerToolbarIcon.MINUS to listOf(
        ToolbarVectorShape.StrokePath("M5 12h14")
    ),
    StickerToolbarIcon.PLUS to listOf(
        ToolbarVectorShape.StrokePath("M12 5v14"),
        ToolbarVectorShape.StrokePath("M5 12h14")
    ),
    // SproutMemo 同款方形旋转箭头（顺时针 +10° / 旋转主菜单）
    StickerToolbarIcon.ROTATE_CW to listOf(
        ToolbarVectorShape.StrokePath("M4 9V7a2 2 0 0 1 2-2h6"),
        ToolbarVectorShape.StrokePath("m9 2 3 3-3 3"),
        ToolbarVectorShape.StrokePath("M4 13v5a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2")
    ),
    // SproutMemo 同款方形旋转箭头（逆时针 -10°）
    StickerToolbarIcon.ROTATE_CCW to listOf(
        ToolbarVectorShape.StrokePath("M20 9V7a2 2 0 0 0-2-2h-6"),
        ToolbarVectorShape.StrokePath("m15 2-3 3 3 3"),
        ToolbarVectorShape.StrokePath("M20 13v5a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h2")
    ),
    // 水平 / 垂直镜像翻转（精确复刻画布左下/左上角控制柄一实一空直角三角造型）
    StickerToolbarIcon.FLIP_HORIZONTAL to listOf(
        ToolbarVectorShape.FillPath("M12 4 L12 20 L4 20 Z"),
        ToolbarVectorShape.StrokePath("M12 4 L12 20 L4 20 Z"),
        ToolbarVectorShape.StrokePath("M12 4 L12 20 L20 20 Z")
    ),
    StickerToolbarIcon.FLIP_VERTICAL to listOf(
        ToolbarVectorShape.StrokePath("M4 12 L20 12 L20 4 Z"),
        ToolbarVectorShape.FillPath("M4 12 L20 12 L20 20 Z"),
        ToolbarVectorShape.StrokePath("M4 12 L20 12 L20 20 Z")
    ),
    // 左右切层箭头
    StickerToolbarIcon.CHEVRON_LEFT to listOf(
        ToolbarVectorShape.StrokePath("M15 18l-6-6 6-6")
    ),
    StickerToolbarIcon.CHEVRON_RIGHT to listOf(
        ToolbarVectorShape.StrokePath("M9 18l6-6-6-6")
    ),
    // 图层（三层叠放菱形）
    StickerToolbarIcon.LAYERS to listOf(
        ToolbarVectorShape.StrokePath("M12 2 2 7l10 5 10-5-10-5Z"),
        ToolbarVectorShape.StrokePath("M2 12l10 5 10-5"),
        ToolbarVectorShape.StrokePath("M2 17l10 5 10-5")
    ),
    // Z 顺序子菜单：置顶 / 上移 / 下移 / 置底
    StickerToolbarIcon.LAYER_TOP to listOf(
        ToolbarVectorShape.StrokePath("M5 4h14"),
        ToolbarVectorShape.StrokePath("M12 20V8"),
        ToolbarVectorShape.StrokePath("M7 13l5-5 5 5")
    ),
    StickerToolbarIcon.LAYER_UP to listOf(
        ToolbarVectorShape.StrokePath("M12 19V5"),
        ToolbarVectorShape.StrokePath("M6 11l6-6 6 6")
    ),
    StickerToolbarIcon.LAYER_DOWN to listOf(
        ToolbarVectorShape.StrokePath("M12 5v14"),
        ToolbarVectorShape.StrokePath("M6 13l6 6 6-6")
    ),
    StickerToolbarIcon.LAYER_BOTTOM to listOf(
        ToolbarVectorShape.StrokePath("M5 20h14"),
        ToolbarVectorShape.StrokePath("M12 4v12"),
        ToolbarVectorShape.StrokePath("M7 11l5 5 5-5")
    ),
    // 管理/重置（三行横滑钮管理图标，零弧线箭头防混淆）
    StickerToolbarIcon.MANAGE to listOf(
        ToolbarVectorShape.StrokePath("M3 5h8.8"),
        ToolbarVectorShape.StrokePath("M16.2 5H21"),
        ToolbarVectorShape.Circle(14f, 5f, 2.2f, filled = false),
        ToolbarVectorShape.StrokePath("M3 12h3.8"),
        ToolbarVectorShape.StrokePath("M11.2 12H21"),
        ToolbarVectorShape.Circle(9f, 12f, 2.2f, filled = false),
        ToolbarVectorShape.StrokePath("M3 19h9.8"),
        ToolbarVectorShape.StrokePath("M17.2 19H21"),
        ToolbarVectorShape.Circle(15f, 19f, 2.2f, filled = false)
    ),
    // 画布居中（十字定位准星）
    StickerToolbarIcon.CENTER_CANVAS to listOf(
        ToolbarVectorShape.Circle(12f, 12f, 6.5f, filled = false),
        ToolbarVectorShape.Circle(12f, 12f, 1.8f, filled = true),
        ToolbarVectorShape.StrokePath("M12 2v3.5"),
        ToolbarVectorShape.StrokePath("M12 18.5V22"),
        ToolbarVectorShape.StrokePath("M2 12h3.5"),
        ToolbarVectorShape.StrokePath("M18.5 12H22")
    ),
    // 一键还原（圆形大弧线逆时针还原箭）
    StickerToolbarIcon.RESET to listOf(
        ToolbarVectorShape.StrokePath("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8"),
        ToolbarVectorShape.StrokePath("M3 3v5h5")
    ),
    // 删除（垃圾桶）
    StickerToolbarIcon.TRASH to listOf(
        ToolbarVectorShape.StrokePath("M3 6h18"),
        ToolbarVectorShape.StrokePath("M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"),
        ToolbarVectorShape.StrokePath("M19 6v13a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6"),
        ToolbarVectorShape.StrokePath("M10 11v6"),
        ToolbarVectorShape.StrokePath("M14 11v6")
    )
)

/**
 * 渲染统一 24×24 视口缩放的贴纸工具栏纯矢量图标。
 * 使用 `remember(icon)` 缓存 PathParser 解析结果，保证滑动调节期间 60fps 零分配绘制。
 */
@Composable
fun StickerToolbarVectorIcon(
    icon: StickerToolbarIcon,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    strokeWidth: Float = 2f
) {
    val shapes = ToolbarIconDefinitions[icon].orEmpty()
    val parsedPaths: Map<String, Path> = remember(icon) {
        shapes.mapNotNull { shape ->
            when (shape) {
                is ToolbarVectorShape.StrokePath -> shape.d to PathParser().parsePathString(shape.d).toPath()
                is ToolbarVectorShape.FillPath -> shape.d to PathParser().parsePathString(shape.d).toPath()
                is ToolbarVectorShape.Circle -> null
            }
        }.toMap()
    }

    Canvas(modifier = modifier.size(size)) {
        val scaleX = this.size.width / 24f
        val scaleY = this.size.height / 24f
        val strokeStyle = Stroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
        withTransform({
            scale(scaleX = scaleX, scaleY = scaleY, pivot = Offset.Zero)
        }) {
            shapes.forEach { shape ->
                when (shape) {
                    is ToolbarVectorShape.StrokePath -> {
                        val path = parsedPaths[shape.d] ?: return@forEach
                        drawPath(path = path, color = tint, style = strokeStyle)
                    }
                    is ToolbarVectorShape.FillPath -> {
                        val path = parsedPaths[shape.d] ?: return@forEach
                        drawPath(path = path, color = tint)
                    }
                    is ToolbarVectorShape.Circle -> {
                        if (shape.filled) {
                            drawCircle(
                                color = tint,
                                radius = shape.r,
                                center = Offset(shape.cx, shape.cy)
                            )
                        } else {
                            drawCircle(
                                color = tint,
                                radius = shape.r,
                                center = Offset(shape.cx, shape.cy),
                                style = strokeStyle
                            )
                        }
                    }
                }
            }
        }
    }
}

