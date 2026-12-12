package com.example.dinoroar.ui.diary

import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.example.dinoroar.ui.main.StickerInfo

/**
 * 选中贴纸时悬浮渲染的四向角标与旋转/重置控制柄。
 * 缩放与旋转全部采用窗口坐标系测量，避免受父容器自身缩放与旋转矩阵干扰。
 */
@Composable
fun BoxScope.StickerTransformHandles(
    sticker: StickerInfo,
    view: View,
    canvasAspectRatio: String,
    parentCoordinates: LayoutCoordinates?,
    handleLayout: StickerHandleLayout,
    onFlipVertical: () -> Unit,
    onDelete: () -> Unit,
    onFlipHorizontal: () -> Unit,
    onScaleDrag: (scaleRatio: Float, canvasAspectRatio: String) -> Unit,
    onRotateDrag: (deltaAngle: Float) -> Unit,
    onReset: () -> Unit
) {
    val currentParentCoordinates by rememberUpdatedState(parentCoordinates)
    val currentCanvasAspectRatio by rememberUpdatedState(canvasAspectRatio)
    val currentOnScaleDrag by rememberUpdatedState(onScaleDrag)
    val currentOnRotateDrag by rememberUpdatedState(onRotateDrag)
    var scaleHandleCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var rotateHandleCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    // ↖️ 左上角：垂直镜像翻转 (Flip V)
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .offset(handleLayout.topStart.xDp.dp, handleLayout.topStart.yDp.dp)
            .size(24.dp)
            .background(Color.Black.copy(alpha = 0.7f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
            .clickable { onFlipVertical() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(12.dp)) {
            val w = size.width
            val h = size.height
            val midY = h / 2f
            val topPath = Path().apply {
                moveTo(0f, midY)
                lineTo(w, midY)
                lineTo(w, 0f)
                close()
            }
            drawPath(path = topPath, color = Color.White, style = Stroke(width = 1.dp.toPx()))
            val bottomPath = Path().apply {
                moveTo(0f, midY)
                lineTo(w, midY)
                lineTo(w, h)
                close()
            }
            drawPath(path = bottomPath, color = Color.White, style = Fill)
        }
    }

    // ↗️ 右上角：一键删除贴纸 (Delete)
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .offset(handleLayout.topEnd.xDp.dp, handleLayout.topEnd.yDp.dp)
            .size(24.dp)
            .background(Color.Black.copy(alpha = 0.7f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
            .clickable { onDelete() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(10.dp)) {
            val strokeW = 1.5.dp.toPx()
            drawLine(Color.White, Offset(0f, 0f), Offset(size.width, size.height), strokeWidth = strokeW)
            drawLine(Color.White, Offset(size.width, 0f), Offset(0f, size.height), strokeWidth = strokeW)
        }
    }

    // ↙️ 左下角：水平镜像翻转 (Flip H)
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .offset(handleLayout.bottomStart.xDp.dp, handleLayout.bottomStart.yDp.dp)
            .size(24.dp)
            .background(Color.Black.copy(alpha = 0.7f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
            .clickable { onFlipHorizontal() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(12.dp)) {
            val w = size.width
            val h = size.height
            val midX = w / 2f
            val leftPath = Path().apply {
                moveTo(midX, 0f)
                lineTo(midX, h)
                lineTo(0f, h)
                close()
            }
            drawPath(path = leftPath, color = Color.White, style = Fill)
            val rightPath = Path().apply {
                moveTo(midX, 0f)
                lineTo(midX, h)
                lineTo(w, h)
                close()
            }
            drawPath(path = rightPath, color = Color.White, style = Stroke(width = 1.dp.toPx()))
        }
    }

    // ↘️ 右下角：等比缩放控制柄（动态适配画布边界上限）
    var lastScaleWindowPos by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .offset(handleLayout.bottomEnd.xDp.dp, handleLayout.bottomEnd.yDp.dp)
            .size(24.dp)
            .background(Color.Black.copy(alpha = 0.7f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
            .disallowParentScroll(view)
            .onGloballyPositioned { scaleHandleCoordinates = it }
            .pointerInput(sticker.id) {
                detectDragGestures(
                    onDragStart = { startPos ->
                        scaleHandleCoordinates?.let { coords ->
                            lastScaleWindowPos = coords.localToWindow(startPos)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val handleCoords = scaleHandleCoordinates
                        val pCoords = currentParentCoordinates
                        if (handleCoords != null && pCoords != null) {
                            val currentWindowPos = handleCoords.localToWindow(change.position)
                            val pSize = pCoords.size
                            val centerWindowPos = pCoords.localToWindow(
                                Offset(pSize.width / 2f, pSize.height / 2f)
                            )
                            val currentDist = (currentWindowPos - centerWindowPos).getDistance()
                            val previousDist = (lastScaleWindowPos - centerWindowPos).getDistance()
                            if (previousDist > 1f) {
                                currentOnScaleDrag(currentDist / previousDist, currentCanvasAspectRatio)
                            }
                            lastScaleWindowPos = currentWindowPos
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(12.dp)) {
            val w = size.width
            val h = size.height
            val strokeWidth = 1.5.dp.toPx()
            val padding = 2.dp.toPx()
            val arrowLen = 4.dp.toPx()

            drawLine(Color.White, Offset(padding, padding), Offset(w - padding, h - padding), strokeWidth = strokeWidth)
            drawLine(Color.White, Offset(padding, padding), Offset(padding + arrowLen, padding), strokeWidth = strokeWidth)
            drawLine(Color.White, Offset(padding, padding), Offset(padding, padding + arrowLen), strokeWidth = strokeWidth)
            drawLine(Color.White, Offset(w - padding, h - padding), Offset(w - padding - arrowLen, h - padding), strokeWidth = strokeWidth)
            drawLine(Color.White, Offset(w - padding, h - padding), Offset(w - padding, h - padding - arrowLen), strokeWidth = strokeWidth)
        }
    }

    // ⬆️ 正上方：平面旋转控制柄 (Rotate)
    var lastRotateWindowPos by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .offset(handleLayout.rotate.xDp.dp, handleLayout.rotate.yDp.dp)
            .size(24.dp)
            .disallowParentScroll(view)
            .onGloballyPositioned { rotateHandleCoordinates = it }
            .pointerInput(sticker.id) {
                detectDragGestures(
                    onDragStart = { startPos ->
                        rotateHandleCoordinates?.let { coords ->
                            lastRotateWindowPos = coords.localToWindow(startPos)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val handleCoords = rotateHandleCoordinates
                        val pCoords = currentParentCoordinates
                        if (handleCoords != null && pCoords != null) {
                            val currentWindowPos = handleCoords.localToWindow(change.position)
                            val pSize = pCoords.size
                            val centerWindowPos = pCoords.localToWindow(
                                Offset(pSize.width / 2f, pSize.height / 2f)
                            )
                            val currentAngle = Math.toDegrees(
                                Math.atan2(
                                    (currentWindowPos.y - centerWindowPos.y).toDouble(),
                                    (currentWindowPos.x - centerWindowPos.x).toDouble()
                                )
                            ).toFloat()
                            val previousAngle = Math.toDegrees(
                                Math.atan2(
                                    (lastRotateWindowPos.y - centerWindowPos.y).toDouble(),
                                    (lastRotateWindowPos.x - centerWindowPos.x).toDouble()
                                )
                            ).toFloat()
                            var deltaAngle = currentAngle - previousAngle
                            if (deltaAngle > 180f) deltaAngle -= 360f
                            if (deltaAngle < -180f) deltaAngle += 360f
                            currentOnRotateDrag(deltaAngle)
                            lastRotateWindowPos = currentWindowPos
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            drawLine(
                color = Color.White.copy(alpha = 0.6f),
                start = Offset(cx, cy),
                end = Offset(
                    cx + handleLayout.rotateStemEnd.xDp.dp.toPx(),
                    cy + handleLayout.rotateStemEnd.yDp.dp.toPx()
                ),
                strokeWidth = 1.dp.toPx()
            )
            val radius = 12.dp.toPx()
            drawCircle(Color.Black.copy(alpha = 0.7f), radius = radius, center = Offset(cx, cy))
            drawCircle(Color.White.copy(alpha = 0.5f), radius = radius, center = Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
            val arcRadius = 4.5.dp.toPx()
            drawArc(
                color = Color.White,
                startAngle = -180f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(cx - arcRadius, cy - arcRadius),
                size = Size(arcRadius * 2, arcRadius * 2),
                style = Stroke(width = 1.2f.dp.toPx())
            )
            val arrowPath = Path().apply {
                moveTo(cx - 1.dp.toPx(), cy + arcRadius - 2.dp.toPx())
                lineTo(cx - 4.dp.toPx(), cy + arcRadius)
                lineTo(cx - 1.dp.toPx(), cy + arcRadius + 2.dp.toPx())
                close()
            }
            drawPath(arrowPath, Color.White, style = Fill)
        }
    }

    // ⬇️ 正下方：一键重置变换属性 (Reset)
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .offset(handleLayout.reset.xDp.dp, handleLayout.reset.yDp.dp)
            .size(24.dp)
            .disallowParentScroll(view)
            .clickable { onReset() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            drawLine(
                color = Color.White.copy(alpha = 0.6f),
                start = Offset(cx, cy),
                end = Offset(
                    cx + handleLayout.resetStemEnd.xDp.dp.toPx(),
                    cy + handleLayout.resetStemEnd.yDp.dp.toPx()
                ),
                strokeWidth = 1.dp.toPx()
            )
            val radius = 12.dp.toPx()
            drawCircle(Color.Black.copy(alpha = 0.7f), radius = radius, center = Offset(cx, cy))
            drawCircle(Color.White.copy(alpha = 0.5f), radius = radius, center = Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
            val rPath = Path().apply {
                val left = cx - 2.5f.dp.toPx()
                val top = cy - 4f.dp.toPx()
                val right = cx + 2.5f.dp.toPx()
                val bottom = cy + 4f.dp.toPx()
                moveTo(left, top)
                lineTo(left, bottom)
                moveTo(left, top)
                lineTo(right - 1.dp.toPx(), top)
                lineTo(right, top + 1.dp.toPx())
                lineTo(right, cy - 1.dp.toPx())
                lineTo(right - 1.dp.toPx(), cy)
                lineTo(left, cy)
                moveTo(cx - 0.5f.dp.toPx(), cy)
                lineTo(right, bottom)
            }
            withTransform({
                rotate(degrees = -sticker.rotation, pivot = Offset(cx, cy))
            }) {
                drawPath(path = rPath, color = Color.White, style = Stroke(width = 1.2f.dp.toPx()))
            }
        }
    }
}

