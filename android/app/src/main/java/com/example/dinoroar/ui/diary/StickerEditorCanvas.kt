package com.example.dinoroar.ui.diary

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.ui.main.StickerInfo
import com.example.dinoroar.ui.main.getDinoResource

/**
 * 手账贴纸拖拽编辑 Canvas 组件。
 * 负责渲染底图、多指拖拽/缩放/旋转变换以及选中控制柄；严格强制最大 [STICKER_MAX_COUNT] 张上限。
 */
@Composable
fun StickerEditorCanvas(
    stickers: MutableList<StickerInfo>,
    stickerCacheMap: Map<Int, String>,
    serverBaseUrl: String,
    cardBg: Color,
    neonBlue: Color,
    textSecondary: Color,
    canvasInstanceId: Int?,
    canvasAspectRatio: String,
    canvasImageUrl: String?,
    selectedSticker: StickerInfo?,
    onSelectedStickerChange: (StickerInfo?) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val density = LocalDensity.current.density
    val aspectMetrics = parseCanvasAspectMetrics(canvasAspectRatio)

    // 拦截父级 verticalScroll 在拖拽贴纸时抢夺触控焦点
    val stickerDragNestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                return if (source == NestedScrollSource.UserInput) available else Offset.Zero
            }
        }
    }

    var canvasSizePx by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectMetrics.aspectFloat)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, neonBlue.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .nestedScroll(stickerDragNestedScrollConnection)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) {
                onSelectedStickerChange(null)
            }
            .onSizeChanged { canvasSizePx = it }
    ) {
        CanvasBackgroundLayer(
            canvasInstanceId = canvasInstanceId,
            canvasAspectRatio = canvasAspectRatio,
            canvasImageUrl = canvasImageUrl,
            serverBaseUrl = serverBaseUrl,
            cardBg = cardBg
        )

        val canvasW = if (canvasSizePx.width > 0) canvasSizePx.width / density else STICKER_CANVAS_LOGICAL_W
        val canvasH = if (canvasSizePx.height > 0) canvasSizePx.height / density else aspectMetrics.logicalHeight
        val scaleX = canvasW / STICKER_CANVAS_LOGICAL_W
        val scaleY = canvasH / aspectMetrics.logicalHeight
        val stickerPhysicalSizeDp = STICKER_SIZE_DP * scaleX

        if (stickers.isEmpty() && (canvasInstanceId == null || canvasInstanceId == -1)) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "请在此铺设画布、装饰贴纸",
                    color = textSecondary.copy(alpha = 0.5f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        stickers.forEachIndexed { index, sticker ->
            var offsetX by remember(sticker.id) { mutableStateOf(sticker.x) }
            var offsetY by remember(sticker.id) { mutableStateOf(sticker.y) }
            var parentCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

            val isSelected = selectedSticker?.id == sticker.id
            val bounds = computeStickerBounds(sticker.scale, aspectMetrics.logicalHeight)
            val safeX = offsetX.coerceIn(bounds.xMin, bounds.xMax)
            val safeY = offsetY.coerceIn(bounds.yMin, bounds.yMax)
            val finalLeftX = safeX - 28f * (sticker.scale - 1f)
            val finalTopY = safeY - 28f * (sticker.scale - 1f)
            val parentBoxSizeDp = stickerPhysicalSizeDp * sticker.scale + 24f

            Box(
                modifier = Modifier
                    .offset((finalLeftX * scaleX - 12).dp, (finalTopY * scaleY - 12).dp)
                    .size(parentBoxSizeDp.dp)
                    .disallowParentScroll(view) {
                        onSelectedStickerChange(sticker)
                    }
                    .pointerInput(sticker.id) {
                        detectTransformGestures { _, pan, zoom, rotation ->
                            val currentSticker = stickers[index]
                            val newScale = (currentSticker.scale * zoom).coerceIn(1.0f, 2.5f)
                            val actualRotation = if (zoom != 1.0f) {
                                Math.toDegrees(rotation.toDouble()).toFloat()
                            } else {
                                0f
                            }
                            val newRotation = currentSticker.rotation + actualRotation
                            val currentMetrics = parseCanvasAspectMetrics(canvasAspectRatio)
                            val newBounds = computeStickerBounds(newScale, currentMetrics.logicalHeight)
                            val newX = (offsetX + pan.x / density / scaleX).coerceIn(newBounds.xMin, newBounds.xMax)
                            val newY = (offsetY + pan.y / density / scaleY).coerceIn(newBounds.yMin, newBounds.yMax)

                            offsetX = newX
                            offsetY = newY
                            stickers[index] = currentSticker.copy(
                                scale = newScale,
                                rotation = newRotation,
                                x = newX,
                                y = newY
                            )
                            onSelectedStickerChange(stickers[index])
                        }
                    }
                    .onGloballyPositioned { parentCoordinates = it }
                    .graphicsLayer(
                        scaleX = if (sticker.flipH) -1f else 1f,
                        scaleY = if (sticker.flipV) -1f else 1f,
                        rotationZ = sticker.rotation
                    )
            ) {
                Box(
                    modifier = Modifier
                        .padding(12.dp)
                        .fillMaxSize()
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) {
                            onSelectedStickerChange(sticker)
                        }
                        .then(
                            if (isSelected) {
                                Modifier.border(1.dp, neonBlue.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
                            } else Modifier
                        )
                ) {
                    val stickerId = sticker.dinoId.toIntOrNull() ?: 1
                    val renderId = if (stickerId >= 1000) stickerId - 1000 else stickerId
                    val fallbackRes = getDinoResource(renderId)
                    StickerImageContent(
                        dinoIdRaw = sticker.dinoId,
                        imgUrl = stickerCacheMap[stickerId],
                        serverBaseUrl = serverBaseUrl,
                        fallbackWhenNoUrlResId = fallbackRes,
                        errorResId = fallbackRes
                    )
                }

                if (isSelected) {
                    StickerTransformHandles(
                        sticker = sticker,
                        view = view,
                        canvasAspectRatio = canvasAspectRatio,
                        parentCoordinates = parentCoordinates,
                        onFlipVertical = {
                            val updated = sticker.copy(flipV = !sticker.flipV)
                            stickers[index] = updated
                            onSelectedStickerChange(updated)
                        },
                        onDelete = {
                            stickers.remove(sticker)
                            onSelectedStickerChange(null)
                        },
                        onFlipHorizontal = {
                            val updated = sticker.copy(flipH = !sticker.flipH)
                            stickers[index] = updated
                            onSelectedStickerChange(updated)
                        },
                        onScaleDrag = { scaleRatio, ratioStr ->
                            val currentSticker = stickers[index]
                            val newScale = (currentSticker.scale * scaleRatio).coerceIn(1.0f, 2.5f)
                            val newMetrics = parseCanvasAspectMetrics(ratioStr)
                            val newBounds = computeStickerBounds(newScale, newMetrics.logicalHeight)
                            val clampedX = offsetX.coerceIn(newBounds.xMin, newBounds.xMax)
                            val clampedY = offsetY.coerceIn(newBounds.yMin, newBounds.yMax)
                            offsetX = clampedX
                            offsetY = clampedY
                            stickers[index] = currentSticker.copy(scale = newScale, x = clampedX, y = clampedY)
                            onSelectedStickerChange(stickers[index])
                        },
                        onRotateDrag = { deltaAngle ->
                            val currentSticker = stickers[index]
                            stickers[index] = currentSticker.copy(rotation = currentSticker.rotation + deltaAngle)
                            onSelectedStickerChange(stickers[index])
                        },
                        onReset = {
                            val updated = sticker.copy(scale = 1.0f, rotation = 0.0f, flipH = false, flipV = false)
                            stickers[index] = updated
                            onSelectedStickerChange(updated)
                        }
                    )
                }
            }
        }
    }
}
