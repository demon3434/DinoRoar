package com.example.dinoroar.ui.diary

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.example.dinoroar.ui.main.StickerInfo
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** 手账贴纸最大数量约束（全局上限：12 张） */
const val STICKER_MAX_COUNT = 12

/** 贴纸最小缩放倍数 */
const val STICKER_MIN_SCALE = 1.0f

/** 贴纸画布逻辑参考宽度（dp）—— 与屏幕实际宽度无关，用于统一双端坐标系 */
const val STICKER_CANVAS_LOGICAL_W = 360f

/** 贴纸画布逻辑参考高度（dp）—— 与 Canvas 2:1 默认比例一致 */
const val STICKER_CANVAS_LOGICAL_H = 180f

/** 贴纸图标尺寸（dp），用于计算可拖拽范围上限 */
const val STICKER_SIZE_DP = 56f

/** 画布比例解析结果 */
data class CanvasAspectMetrics(
    val aspectFloat: Float,
    val logicalHeight: Float
)

/** 贴纸缩放后的安全边界限位（逻辑坐标） */
data class StickerBounds(
    val xMin: Float,
    val xMax: Float,
    val yMin: Float,
    val yMax: Float
)

/**
 * 解析 `"w:h"` 比例串并计算逻辑画布高度。
 */
fun parseCanvasAspectMetrics(canvasAspectRatio: String): CanvasAspectMetrics {
    val parts = canvasAspectRatio.split(":")
    val wPart = parts.getOrNull(0)?.toFloatOrNull() ?: 2f
    val hPart = parts.getOrNull(1)?.toFloatOrNull() ?: 1f
    val aspectFloat = wPart / hPart
    val logicalHeight = STICKER_CANVAS_LOGICAL_W / aspectFloat
    return CanvasAspectMetrics(aspectFloat = aspectFloat, logicalHeight = logicalHeight)
}

/**
 * 计算在 `56×56` 逻辑基准框内按 `ContentScale.Fit` 等比适配后的真实可视底图逻辑尺寸 `(baseW, baseH)`。
 */
fun computeFittedStickerBaseSize(imageAspectRatio: Float): Pair<Float, Float> {
    val safeAspect = if (imageAspectRatio.isFinite() && imageAspectRatio > 0.05f) imageAspectRatio else 1f
    return if (safeAspect >= 1f) {
        STICKER_SIZE_DP to (STICKER_SIZE_DP / safeAspect)
    } else {
        (STICKER_SIZE_DP * safeAspect) to STICKER_SIZE_DP
    }
}

/**
 * 计算缩放倍数为 `1.0` 时、绕中心旋转 [rotationDeg] 度后的贴纸可视轴对齐外接半宽高 `(unitHalfW, unitHalfH)`。
 */
fun computeRotatedUnitHalfExtents(
    imageAspectRatio: Float = 1f,
    rotationDeg: Float = 0f
): Pair<Float, Float> {
    val (baseW, baseH) = computeFittedStickerBaseSize(imageAspectRatio)
    val rad = Math.toRadians(rotationDeg.toDouble())
    val c = abs(cos(rad)).toFloat()
    val s = abs(sin(rad)).toFloat()
    return (0.5f * (baseW * c + baseH * s)) to (0.5f * (baseW * s + baseH * c))
}

/**
 * 图片尚未完成解码获知真实宽高比前，用于初始化冷加载兜底截断的外层宽松缩放上限。
 */
fun computeOuterStickerScaleCeiling(logicalHeight: Float): Float {
    val longestSide = maxOf(STICKER_CANVAS_LOGICAL_W, logicalHeight)
    return (longestSide / STICKER_SIZE_DP).coerceAtLeast(STICKER_MIN_SCALE)
}

/**
 * 计算当前画布比例下，基于贴纸真实可视宽高比与旋转角 AABB 的最大允许缩放倍数：
 * 任意方向同时触及画布对向两壁时即封顶停止放大，保证绝不越界。
 */
fun computeMaxStickerScale(
    logicalHeight: Float,
    imageAspectRatio: Float = 1f,
    rotationDeg: Float = 0f
): Float {
    val (unitHalfW, unitHalfH) = computeRotatedUnitHalfExtents(imageAspectRatio, rotationDeg)
    val maxByW = if (unitHalfW > 0f) STICKER_CANVAS_LOGICAL_W / (2f * unitHalfW) else STICKER_MIN_SCALE
    val maxByH = if (unitHalfH > 0f) logicalHeight / (2f * unitHalfH) else STICKER_MIN_SCALE
    return minOf(maxByW, maxByH).coerceAtLeast(STICKER_MIN_SCALE)
}

/**
 * 根据贴纸缩放倍数、画布逻辑高度、贴纸真实宽高比及旋转角计算四壁安全碰撞限位边界。
 * 保证渲染后在任意时刻满足：左沿 >= 0、右沿 <= 360、上沿 >= 0、下沿 <= logicalHeight。
 */
fun computeStickerBounds(
    scale: Float,
    logicalHeight: Float,
    imageAspectRatio: Float = 1f,
    rotationDeg: Float = 0f
): StickerBounds {
    val maxScale = computeMaxStickerScale(logicalHeight, imageAspectRatio, rotationDeg)
    val safeScale = scale.coerceIn(STICKER_MIN_SCALE, maxScale)
    val (unitHalfW, unitHalfH) = computeRotatedUnitHalfExtents(imageAspectRatio, rotationDeg)
    val halfSize = STICKER_SIZE_DP / 2f
    val halfExtX = safeScale * unitHalfW
    val halfExtY = safeScale * unitHalfH
    val xMin = halfExtX - halfSize
    val xMax = maxOf(xMin, STICKER_CANVAS_LOGICAL_W - halfExtX - halfSize)
    val yMin = halfExtY - halfSize
    val yMax = maxOf(yMin, logicalHeight - halfExtY - halfSize)
    return StickerBounds(xMin = xMin, xMax = xMax, yMin = yMin, yMax = yMax)
}

/**
 * 按指定画布比例对当前贴纸集合执行缩放与越界截断限位。
 * 当 [aspectMap] 尚未包含贴纸真实宽高比时仅执行宽松外层缩放截断，避免在冷加载阶段误缩宽屏贴纸。
 */
fun clampStickersToAspectRatio(
    stickers: MutableList<StickerInfo>,
    canvasAspectRatio: String,
    aspectMap: Map<String, Float> = emptyMap()
) {
    val metrics = parseCanvasAspectMetrics(canvasAspectRatio)
    val outerCeiling = computeOuterStickerScaleCeiling(metrics.logicalHeight)
    for (i in stickers.indices) {
        val st = stickers[i]
        val knownAspect = aspectMap[st.dinoId.trim()]
        if (knownAspect != null) {
            val maxScale = computeMaxStickerScale(metrics.logicalHeight, knownAspect, st.rotation)
            val clampedScale = st.scale.coerceIn(STICKER_MIN_SCALE, maxScale)
            val bounds = computeStickerBounds(clampedScale, metrics.logicalHeight, knownAspect, st.rotation)
            val clampedX = st.x.coerceIn(bounds.xMin, bounds.xMax)
            val clampedY = st.y.coerceIn(bounds.yMin, bounds.yMax)
            if (clampedScale != st.scale || clampedX != st.x || clampedY != st.y) {
                stickers[i] = st.copy(scale = clampedScale, x = clampedX, y = clampedY)
            }
        } else {
            val clampedScale = st.scale.coerceIn(STICKER_MIN_SCALE, outerCeiling)
            if (clampedScale != st.scale) {
                stickers[i] = st.copy(scale = clampedScale)
            }
        }
    }
}

/**
 * 无父级尺寸约束截断的贴纸定位修饰符：
 * 以真实所需的固定像素尺寸 [widthDp] × [heightDp] 测量子组件并精确放置于 ([offsetXDp], [offsetYDp])，
 * 避免带 24dp 控柄边距的外层选框接近或超过画布高度时被 Compose 父 `Box` 强制截断。
 */
fun Modifier.unboundedStickerBox(
    offsetXDp: Dp,
    offsetYDp: Dp,
    widthDp: Dp,
    heightDp: Dp
): Modifier = this.layout { measurable, constraints ->
    val wPx = widthDp.roundToPx().coerceAtLeast(0)
    val hPx = heightDp.roundToPx().coerceAtLeast(0)
    val xPx = offsetXDp.roundToPx()
    val yPx = offsetYDp.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(wPx, hPx))
    val reportedW = wPx.coerceIn(constraints.minWidth, constraints.maxWidth)
    val reportedH = hPx.coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(reportedW, reportedH) {
        placeable.place(xPx, yPx)
    }
}

/**
 * 自定义手势防滚动拦截器：
 * 只要用户在贴纸或控制柄上按下手指，即请求父 View 不要拦截当前触摸事件流。
 */
fun Modifier.disallowParentScroll(view: android.view.View, onDown: () -> Unit = {}): Modifier =
    this.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitFirstDown(requireUnconsumed = false)
                view.parent?.requestDisallowInterceptTouchEvent(true)
                onDown()
            }
        }
    }

/**
 * 处理从 StickerPickerActivity 返回的贴纸选择结果，更新 [stickers] 列表。
 * 强制保证最终贴纸数不超过 [STICKER_MAX_COUNT] 张上限。
 */
fun applyStickerPickerResult(
    selectedIds: List<String>,
    stickers: MutableList<StickerInfo>,
    onLimitExceeded: (() -> Unit)? = null
) {
    val newStickers = mutableListOf<StickerInfo>()
    val currentMap = stickers.groupBy { it.dinoId }.mapValues { it.value.toMutableList() }

    selectedIds.forEach { stickerId ->
        val existingList = currentMap[stickerId]
        if (existingList != null && existingList.isNotEmpty()) {
            newStickers.add(existingList.removeAt(0))
        } else if (newStickers.size < STICKER_MAX_COUNT) {
            val idx = newStickers.size
            val col = idx % 4
            val row = idx / 4
            val newX = 12f + col * 82f
            val newY = 8f + row * 56f
            newStickers.add(StickerInfo(stickerId, newX, newY))
        } else {
            onLimitExceeded?.invoke()
        }
    }

    stickers.clear()
    stickers.addAll(newStickers)
}

/** 画布贴纸图层前后遮挡操作枚举（列表索引 0 为最底层，lastIndex 为最顶层） */
enum class StickerLayerAction {
    BRING_TO_FRONT,
    MOVE_FORWARD,
    MOVE_BACKWARD,
    SEND_TO_BACK
}

/**
 * 调整指定贴纸在列表中的 Z-Order 层叠顺序。
 * 若贴纸不存在或已处于边界无法移动，则返回 false。
 */
fun reorderStickerLayer(
    stickers: MutableList<StickerInfo>,
    stickerId: String,
    action: StickerLayerAction
): Boolean {
    val idx = stickers.indexOfFirst { it.id == stickerId }
    if (idx < 0 || stickers.size <= 1) return false

    return when (action) {
        StickerLayerAction.BRING_TO_FRONT -> {
            if (idx >= stickers.lastIndex) {
                false
            } else {
                val item = stickers.removeAt(idx)
                stickers.add(item)
                true
            }
        }
        StickerLayerAction.MOVE_FORWARD -> {
            if (idx >= stickers.lastIndex) {
                false
            } else {
                val item = stickers.removeAt(idx)
                stickers.add(idx + 1, item)
                true
            }
        }
        StickerLayerAction.MOVE_BACKWARD -> {
            if (idx <= 0) {
                false
            } else {
                val item = stickers.removeAt(idx)
                stickers.add(idx - 1, item)
                true
            }
        }
        StickerLayerAction.SEND_TO_BACK -> {
            if (idx <= 0) {
                false
            } else {
                val item = stickers.removeAt(idx)
                stickers.add(0, item)
                true
            }
        }
    }
}

/**
 * 将指定贴纸重置为初始变换状态（1.0x、0°、无镜像翻转），并收敛坐标至安全四壁内。
 */
fun resetStickerTransform(
    stickers: MutableList<StickerInfo>,
    stickerId: String,
    canvasAspectRatio: String,
    imageAspectRatio: Float = 1f
): StickerInfo? {
    val liveIdx = stickers.indexOfFirst { it.id == stickerId }
    if (liveIdx < 0) return null
    val cur = stickers[liveIdx]
    val metrics = parseCanvasAspectMetrics(canvasAspectRatio)
    val resetBounds = computeStickerBounds(1.0f, metrics.logicalHeight, imageAspectRatio, 0f)
    val clampedX = cur.x.coerceIn(resetBounds.xMin, resetBounds.xMax)
    val clampedY = cur.y.coerceIn(resetBounds.yMin, resetBounds.yMax)
    val updated = cur.copy(
        scale = 1.0f,
        rotation = 0.0f,
        flipH = false,
        flipV = false,
        x = clampedX,
        y = clampedY
    )
    stickers[liveIdx] = updated
    return updated
}

/** 判断贴纸是否发生过缩放、旋转或镜像变换（控制「↺还原」按钮启用态） */
fun hasStickerTransformChanged(sticker: StickerInfo): Boolean {
    return abs(sticker.scale - 1.0f) > 0.001f ||
        abs(sticker.rotation) > 0.01f ||
        sticker.flipH ||
        sticker.flipV
}

/** 单个控制柄相对于贴纸外框中心的局部偏移（dp） */
data class HandleOffsetDp(
    val xDp: Float,
    val yDp: Float
)

/** 选中贴纸 6 个控制柄及旋转/还原连接线终点的自适应内收布局结果 */
data class StickerHandleLayout(
    val topStart: HandleOffsetDp,
    val topEnd: HandleOffsetDp,
    val bottomStart: HandleOffsetDp,
    val bottomEnd: HandleOffsetDp,
    val rotate: HandleOffsetDp,
    val rotateStemEnd: HandleOffsetDp,
    val reset: HandleOffsetDp,
    val resetStemEnd: HandleOffsetDp
)

/**
 * 计算选中贴纸的 6 个控制柄在局部坐标系下的中心偏移：
 * 默认四角位于可视框四角、旋转与 R 还原柄悬于顶/底框外 24dp；
 * 当贴纸靠近或贴紧画布任意边缘（含旋转与水平/垂直镜像后）时，将越出画布安全区（默认 [edgePadDp]=15dp）
 * 的控制柄平滑投影回画布可视区内部，并在极窄贴纸下自动错开防按钮重叠。
 */
fun computeStickerHandleLayout(
    canvasWDp: Float,
    canvasHDp: Float,
    centerXDp: Float,
    centerYDp: Float,
    imgWDp: Float,
    imgHDp: Float,
    rotationDeg: Float = 0f,
    flipH: Boolean = false,
    flipV: Boolean = false,
    edgePadDp: Float = 15f
): StickerHandleLayout {
    val sx = if (flipH) -1f else 1f
    val sy = if (flipV) -1f else 1f
    val rad = Math.toRadians(rotationDeg.toDouble())
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()
    val minX = minOf(edgePadDp, canvasWDp / 2f)
    val maxX = maxOf(minX, canvasWDp - edgePadDp)
    val minY = minOf(edgePadDp, canvasHDp / 2f)
    val maxY = maxOf(minY, canvasHDp - edgePadDp)

    fun clampPoint(lx: Float, ly: Float): HandleOffsetDp {
        val fx = lx * sx
        val fy = ly * sy
        val wx = centerXDp + (fx * cosA - fy * sinA)
        val wy = centerYDp + (fx * sinA + fy * cosA)
        val cwx = wx.coerceIn(minX, maxX)
        val cwy = wy.coerceIn(minY, maxY)
        val dx = cwx - centerXDp
        val dy = cwy - centerYDp
        val ux = dx * cosA + dy * sinA
        val uy = -dx * sinA + dy * cosA
        return HandleOffsetDp(ux * sx, uy * sy)
    }

    val halfW = imgWDp / 2f
    val halfH = imgHDp / 2f
    val minSep = 26f

    var ts = clampPoint(-halfW, -halfH)
    var te = clampPoint(halfW, -halfH)
    if (te.xDp - ts.xDp < minSep) {
        if (ts.xDp - (-halfW) >= halfW - te.xDp) {
            te = clampPoint(ts.xDp + minSep, ts.yDp)
        } else {
            ts = clampPoint(te.xDp - minSep, te.yDp)
        }
    }

    var bs = clampPoint(-halfW, halfH)
    var be = clampPoint(halfW, halfH)
    if (be.xDp - bs.xDp < minSep) {
        if (bs.xDp - (-halfW) >= halfW - be.xDp) {
            be = clampPoint(bs.xDp + minSep, bs.yDp)
        } else {
            bs = clampPoint(be.xDp - minSep, be.yDp)
        }
    }

    if (bs.yDp - ts.yDp < minSep) {
        if (ts.yDp - (-halfH) >= halfH - bs.yDp) {
            bs = clampPoint(bs.xDp, ts.yDp + minSep)
        } else {
            ts = clampPoint(ts.xDp, bs.yDp - minSep)
        }
    }
    if (be.yDp - te.yDp < minSep) {
        if (te.yDp - (-halfH) >= halfH - be.yDp) {
            be = clampPoint(be.xDp, te.yDp + minSep)
        } else {
            te = clampPoint(te.xDp, be.yDp - minSep)
        }
    }

    var rot = clampPoint(0f, -halfH - 24f)
    var rotReqY = rot.yDp
    for (c in listOf(ts, te)) {
        if (hypot(rot.xDp - c.xDp, rot.yDp - c.yDp) < minSep) {
            val dx = abs(rot.xDp - c.xDp)
            if (dx < minSep) {
                val dyNeed = sqrt(minSep * minSep - dx * dx)
                rotReqY = maxOf(rotReqY, c.yDp + dyNeed)
            }
        }
    }
    if (rotReqY != rot.yDp) {
        rot = clampPoint(rot.xDp, rotReqY)
    }

    var rst = clampPoint(0f, halfH + 24f)
    var rstReqY = rst.yDp
    for (c in listOf(bs, be)) {
        if (hypot(rst.xDp - c.xDp, rst.yDp - c.yDp) < minSep) {
            val dx = abs(rst.xDp - c.xDp)
            if (dx < minSep) {
                val dyNeed = sqrt(minSep * minSep - dx * dx)
                rstReqY = minOf(rstReqY, c.yDp - dyNeed)
            }
        }
    }
    if (rstReqY != rst.yDp) {
        rst = clampPoint(rst.xDp, rstReqY)
    }

    return StickerHandleLayout(
        topStart = ts,
        topEnd = te,
        bottomStart = bs,
        bottomEnd = be,
        rotate = rot,
        rotateStemEnd = HandleOffsetDp(-rot.xDp, -halfH - rot.yDp),
        reset = rst,
        resetStemEnd = HandleOffsetDp(-rst.xDp, halfH - rst.yDp)
    )
}


