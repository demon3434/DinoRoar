package com.example.dinoroar.ui.diary

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import com.example.dinoroar.ui.main.StickerInfo

/** 手账贴纸最大数量约束（全局硬性上限：不得超过 6 张） */
const val STICKER_MAX_COUNT = 6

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
 * 根据贴纸缩放倍数与画布逻辑高度计算四边安全拖拽边界。
 */
fun computeStickerBounds(scale: Float, logicalHeight: Float): StickerBounds {
    val halfSize = STICKER_SIZE_DP / 2f
    val xMin = maxOf(0f, halfSize * (scale - 1f))
    val xMax = STICKER_CANVAS_LOGICAL_W - halfSize * (scale + 1f)
    val yMin = maxOf(0f, halfSize * (scale - 1f))
    val yMax = logicalHeight - halfSize * (scale + 1f)
    return StickerBounds(xMin = xMin, xMax = xMax, yMin = yMin, yMax = yMax)
}

/**
 * 按指定画布比例对当前贴纸集合执行一次越界截断限位，确保四边不超出画布。
 */
fun clampStickersToAspectRatio(
    stickers: MutableList<StickerInfo>,
    canvasAspectRatio: String
) {
    val metrics = parseCanvasAspectMetrics(canvasAspectRatio)
    val maxLogicX = STICKER_CANVAS_LOGICAL_W - STICKER_SIZE_DP
    val maxLogicY = metrics.logicalHeight - STICKER_SIZE_DP
    for (i in stickers.indices) {
        val st = stickers[i]
        val clampedX = st.x.coerceIn(0f, maxLogicX)
        val clampedY = st.y.coerceIn(0f, maxLogicY)
        if (clampedX != st.x || clampedY != st.y) {
            stickers[i] = st.copy(x = clampedX, y = clampedY)
        }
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
            val col = idx % 3
            val row = idx / 3
            val newX = 10f + col * 90f
            val newY = 10f + row * 65f
            newStickers.add(StickerInfo(stickerId, newX, newY))
        } else {
            onLimitExceeded?.invoke()
        }
    }

    stickers.clear()
    stickers.addAll(newStickers)
}

