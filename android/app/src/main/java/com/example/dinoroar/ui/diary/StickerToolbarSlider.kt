package com.example.dinoroar.ui.diary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * 贴纸双排工具栏专用精致滑块：
 * - 将实时数值居中放置在滑块正上方，避免传统横排中数值占位或与默认滑块重叠；
 * - 下方采用 4dp 细圆角轨道与 12dp 带隔离环圆形滑钮，支持按下即定位与顺滑水平拖拽；
 * - 当 [centerOrigin] 为 true（如旋转 `-180°..+180°`）时，在 0° 中点绘制基准刻度并从中心向两侧填充激活段。
 */
@Composable
internal fun StickerLabeledSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    label: String,
    enabled: Boolean,
    palette: StickerToolbarPalette,
    modifier: Modifier = Modifier,
    centerOrigin: Boolean = false,
    labelHighlighted: Boolean = false,
    onLabelClick: (() -> Unit)? = null,
    onValueChange: (Float) -> Unit
) {
    val view = LocalView.current
    val currentRange by rememberUpdatedState(valueRange)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    val start = valueRange.start
    val end = valueRange.endInclusive
    val span = (end - start).takeIf { it > 0.0001f } ?: 1f
    val fraction = ((value - start) / span).coerceIn(0f, 1f)
    val zeroFraction = if (centerOrigin && 0f in start..end) {
        ((0f - start) / span).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // 滑块正上方居中数值标签（旋转非 0° 时支持点击一键归零）
        val showPill = labelHighlighted && onLabelClick != null
        Box(
            modifier = Modifier
                .height(22.dp)
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (showPill) {
                        Modifier
                            .background(palette.selectedBg)
                            .border(0.8.dp, palette.selectedBorder, RoundedCornerShape(8.dp))
                    } else {
                        Modifier
                    }
                )
                .then(if (onLabelClick != null) Modifier.clickable(onClick = onLabelClick) else Modifier)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = when {
                    !enabled -> palette.contentDisabled
                    showPill -> palette.selectedContent
                    else -> palette.badgeText
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }

        // 精致细轨道与圆形滑钮触控区域
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .disallowParentScroll(view)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!currentEnabled) return@awaitEachGesture

                        val padPx = 7.dp.toPx()
                        val trackW = (size.width - padPx * 2f).coerceAtLeast(1f)
                        fun xToValue(x: Float): Float {
                            val f = ((x - padPx) / trackW).coerceIn(0f, 1f)
                            val r = currentRange
                            return r.start + (r.endInclusive - r.start) * f
                        }

                        down.consume()
                        currentOnValueChange(xToValue(down.position.x))

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) break
                            if (change.positionChanged()) {
                                change.consume()
                                currentOnValueChange(xToValue(change.position.x))
                            }
                        }
                    }
                }
        ) {
            val padPx = 7.dp.toPx()
            val trackStart = padPx
            val trackEnd = (size.width - padPx).coerceAtLeast(trackStart + 1f)
            val trackWidth = trackEnd - trackStart
            val cy = size.height / 2f
            val trackStroke = 4.dp.toPx()

            val thumbX = trackStart + trackWidth * fraction
            val anchorX = if (centerOrigin) trackStart + trackWidth * zeroFraction else trackStart

            // 底层轨道
            drawLine(
                color = if (enabled) palette.sliderInactiveTrack else palette.contentDisabled.copy(alpha = 0.25f),
                start = Offset(trackStart, cy),
                end = Offset(trackEnd, cy),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round
            )

            // 激活高亮段（缩放在左端起算，旋转在 0° 中点向两侧延伸）
            if (abs(thumbX - anchorX) > 1f) {
                drawLine(
                    color = if (enabled) palette.sliderActiveTrack else palette.contentDisabled,
                    start = Offset(minOf(anchorX, thumbX), cy),
                    end = Offset(maxOf(anchorX, thumbX), cy),
                    strokeWidth = trackStroke,
                    cap = StrokeCap.Round
                )
            }

            // 旋转滑块中点 0° 基准刻度线
            if (centerOrigin) {
                val tickHalfH = 4.5.dp.toPx()
                drawLine(
                    color = if (enabled) palette.contentNormal.copy(alpha = 0.55f) else palette.contentDisabled,
                    start = Offset(anchorX, cy - tickHalfH),
                    end = Offset(anchorX, cy + tickHalfH),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 滑钮隔离环 + 实心圆钮 + 轻描边
            val thumbRadius = 6.dp.toPx()
            drawCircle(
                color = palette.panelBg,
                radius = thumbRadius + 1.8.dp.toPx(),
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = if (enabled) palette.sliderThumb else palette.contentDisabled,
                radius = thumbRadius,
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = if (enabled) palette.panelBorder else palette.contentDisabled.copy(alpha = 0.4f),
                radius = thumbRadius,
                center = Offset(thumbX, cy),
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}

