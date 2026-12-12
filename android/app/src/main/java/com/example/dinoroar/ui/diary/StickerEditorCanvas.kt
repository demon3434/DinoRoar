package com.example.dinoroar.ui.diary

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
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
    modifier: Modifier = Modifier,
    stickerAspectMap: MutableMap<String, Float> = remember { mutableStateMapOf() }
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

        stickers.forEach { sticker ->
            key(sticker.id) {
                var offsetX by remember(sticker.id) { mutableStateOf(sticker.x) }
                var offsetY by remember(sticker.id) { mutableStateOf(sticker.y) }
                var parentCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

                LaunchedEffect(sticker.x, sticker.y) {
                    offsetX = sticker.x
                    offsetY = sticker.y
                }

                val dinoKey = sticker.dinoId.trim()
                val knownAspect = stickerAspectMap[dinoKey]
                val imgAspect = knownAspect ?: 1f

                // 图片初次解码得出真实宽高比或切换画布比例时，自动执行四壁限位收敛
                LaunchedEffect(canvasAspectRatio, knownAspect) {
                    if (knownAspect != null) {
                        val liveIdx = stickers.indexOfFirst { it.id == sticker.id }
                        if (liveIdx >= 0) {
                            val cur = stickers[liveIdx]
                            val curMetrics = parseCanvasAspectMetrics(canvasAspectRatio)
                            val maxScale = computeMaxStickerScale(curMetrics.logicalHeight, knownAspect, cur.rotation)
                            val clampedScale = cur.scale.coerceIn(STICKER_MIN_SCALE, maxScale)
                            val curBounds = computeStickerBounds(clampedScale, curMetrics.logicalHeight, knownAspect, cur.rotation)
                            val clampedX = cur.x.coerceIn(curBounds.xMin, curBounds.xMax)
                            val clampedY = cur.y.coerceIn(curBounds.yMin, curBounds.yMax)
                            if (clampedScale != cur.scale || clampedX != cur.x || clampedY != cur.y) {
                                offsetX = clampedX
                                offsetY = clampedY
                                val updated = cur.copy(scale = clampedScale, x = clampedX, y = clampedY)
                                stickers[liveIdx] = updated
                                if (selectedSticker?.id == cur.id) {
                                    onSelectedStickerChange(updated)
                                }
                            }
                        }
                    }
                }

                val isSelected = selectedSticker?.id == sticker.id
                val maxCanvasScale = if (knownAspect != null) {
                    computeMaxStickerScale(aspectMetrics.logicalHeight, knownAspect, sticker.rotation)
                } else {
                    computeOuterStickerScaleCeiling(aspectMetrics.logicalHeight)
                }
                val safeScale = sticker.scale.coerceIn(STICKER_MIN_SCALE, maxCanvasScale)
                val bounds = if (knownAspect != null) {
                    computeStickerBounds(safeScale, aspectMetrics.logicalHeight, knownAspect, sticker.rotation)
                } else {
                    StickerBounds(-STICKER_CANVAS_LOGICAL_W, STICKER_CANVAS_LOGICAL_W, -aspectMetrics.logicalHeight, aspectMetrics.logicalHeight)
                }
                val safeX = offsetX.coerceIn(bounds.xMin, bounds.xMax)
                val safeY = offsetY.coerceIn(bounds.yMin, bounds.yMax)
                val (baseW, baseH) = computeFittedStickerBaseSize(imgAspect)
                val fittedW = baseW * safeScale
                val fittedH = baseH * safeScale
                val imageLeft = (safeX + STICKER_SIZE_DP / 2f) - fittedW / 2f
                val imageTop = (safeY + STICKER_SIZE_DP / 2f) - fittedH / 2f

                Box(
                    modifier = Modifier
                        .unboundedStickerBox(
                            offsetXDp = (imageLeft * scaleX - 12f).dp,
                            offsetYDp = (imageTop * scaleY - 12f).dp,
                            widthDp = (fittedW * scaleX + 24f).dp,
                            heightDp = (fittedH * scaleY + 24f).dp
                        )
                        .disallowParentScroll(view) {
                            val latest = stickers.find { it.id == sticker.id } ?: sticker
                            onSelectedStickerChange(latest)
                        }
                        .pointerInput(sticker.id) {
                            detectTransformGestures { _, pan, zoom, rotation ->
                                val liveIdx = stickers.indexOfFirst { it.id == sticker.id }
                                if (liveIdx < 0) return@detectTransformGestures
                                val currentSticker = stickers[liveIdx]
                                val currentMetrics = parseCanvasAspectMetrics(canvasAspectRatio)
                                val actualRotation = if (zoom != 1.0f) {
                                    Math.toDegrees(rotation.toDouble()).toFloat()
                                } else {
                                    0f
                                }
                                val newRotation = currentSticker.rotation + actualRotation
                                val liveAspect = stickerAspectMap[currentSticker.dinoId.trim()] ?: 1f
                                val maxScale = computeMaxStickerScale(currentMetrics.logicalHeight, liveAspect, newRotation)
                                val newScale = (currentSticker.scale * zoom).coerceIn(STICKER_MIN_SCALE, maxScale)
                                val newBounds = computeStickerBounds(newScale, currentMetrics.logicalHeight, liveAspect, newRotation)
                                val newX = (offsetX + pan.x / density / scaleX).coerceIn(newBounds.xMin, newBounds.xMax)
                                val newY = (offsetY + pan.y / density / scaleY).coerceIn(newBounds.yMin, newBounds.yMax)

                                offsetX = newX
                                offsetY = newY
                                val updated = currentSticker.copy(
                                    scale = newScale,
                                    rotation = newRotation,
                                    x = newX,
                                    y = newY
                                )
                                stickers[liveIdx] = updated
                                onSelectedStickerChange(updated)
                            }
                        }
                        .onGloballyPositioned { parentCoordinates = it }
                        // 仅将平面旋转挂载在外层容器；镜像翻转下沉到内部图片层，避免 6 个控制柄跟着镜像倒置
                        .graphicsLayer(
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
                                val latest = stickers.find { it.id == sticker.id } ?: sticker
                                onSelectedStickerChange(latest)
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
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = if (sticker.flipH) -1f else 1f,
                                    scaleY = if (sticker.flipV) -1f else 1f
                                )
                        ) {
                            StickerImageContent(
                                dinoIdRaw = sticker.dinoId,
                                imgUrl = stickerCacheMap[stickerId],
                                serverBaseUrl = serverBaseUrl,
                                fallbackWhenNoUrlResId = fallbackRes,
                                errorResId = fallbackRes,
                                onIntrinsicAspectRatio = { ratio ->
                                    if (stickerAspectMap[dinoKey] != ratio) {
                                        stickerAspectMap[dinoKey] = ratio
                                    }
                                }
                            )
                        }
                    }

                    if (isSelected) {
                        // 控制柄不再随图像镜像翻转，flipH/flipV 固定传 false 以保持四角方位与图标正立
                        val handleLayout = computeStickerHandleLayout(
                            canvasWDp = canvasW,
                            canvasHDp = canvasH,
                            centerXDp = (safeX + STICKER_SIZE_DP / 2f) * scaleX,
                            centerYDp = (safeY + STICKER_SIZE_DP / 2f) * scaleY,
                            imgWDp = fittedW * scaleX,
                            imgHDp = fittedH * scaleY,
                            rotationDeg = sticker.rotation,
                            flipH = false,
                            flipV = false
                        )
                        StickerTransformHandles(
                            sticker = sticker,
                            view = view,
                            canvasAspectRatio = canvasAspectRatio,
                            parentCoordinates = parentCoordinates,
                            handleLayout = handleLayout,
                            onFlipVertical = {
                                val liveIdx = stickers.indexOfFirst { it.id == sticker.id }
                                if (liveIdx >= 0) {
                                    val cur = stickers[liveIdx]
                                    val updated = cur.copy(flipV = !cur.flipV)
                                    stickers[liveIdx] = updated
                                    onSelectedStickerChange(updated)
                                }
                            },
                            onDelete = {
                                val liveIdx = stickers.indexOfFirst { it.id == sticker.id }
                                if (liveIdx >= 0) {
                                    stickers.removeAt(liveIdx)
                                }
                                onSelectedStickerChange(null)
                            },
                            onFlipHorizontal = {
                                val liveIdx = stickers.indexOfFirst { it.id == sticker.id }
                                if (liveIdx >= 0) {
                                    val cur = stickers[liveIdx]
                                    val updated = cur.copy(flipH = !cur.flipH)
                                    stickers[liveIdx] = updated
                                    onSelectedStickerChange(updated)
                                }
                            },
                            onScaleDrag = { scaleRatio, ratioStr ->
                                val liveIdx = stickers.indexOfFirst { it.id == sticker.id }
                                if (liveIdx >= 0) {
                                    val currentSticker = stickers[liveIdx]
                                    val newMetrics = parseCanvasAspectMetrics(ratioStr)
                                    val liveAspect = stickerAspectMap[currentSticker.dinoId.trim()] ?: 1f
                                    val maxScale = computeMaxStickerScale(newMetrics.logicalHeight, liveAspect, currentSticker.rotation)
                                    val newScale = (currentSticker.scale * scaleRatio).coerceIn(STICKER_MIN_SCALE, maxScale)
                                    val newBounds = computeStickerBounds(newScale, newMetrics.logicalHeight, liveAspect, currentSticker.rotation)
                                    val clampedX = offsetX.coerceIn(newBounds.xMin, newBounds.xMax)
                                    val clampedY = offsetY.coerceIn(newBounds.yMin, newBounds.yMax)
                                    offsetX = clampedX
                                    offsetY = clampedY
                                    val updated = currentSticker.copy(scale = newScale, x = clampedX, y = clampedY)
                                    stickers[liveIdx] = updated
                                    onSelectedStickerChange(updated)
                                }
                            },
                            onRotateDrag = { deltaAngle ->
                                val liveIdx = stickers.indexOfFirst { it.id == sticker.id }
                                if (liveIdx >= 0) {
                                    val currentSticker = stickers[liveIdx]
                                    val currentMetrics = parseCanvasAspectMetrics(canvasAspectRatio)
                                    val newRotation = currentSticker.rotation + deltaAngle
                                    val liveAspect = stickerAspectMap[currentSticker.dinoId.trim()] ?: 1f
                                    val maxScale = computeMaxStickerScale(currentMetrics.logicalHeight, liveAspect, newRotation)
                                    val clampedScale = currentSticker.scale.coerceIn(STICKER_MIN_SCALE, maxScale)
                                    val newBounds = computeStickerBounds(clampedScale, currentMetrics.logicalHeight, liveAspect, newRotation)
                                    val clampedX = offsetX.coerceIn(newBounds.xMin, newBounds.xMax)
                                    val clampedY = offsetY.coerceIn(newBounds.yMin, newBounds.yMax)
                                    offsetX = clampedX
                                    offsetY = clampedY
                                    val updated = currentSticker.copy(
                                        scale = clampedScale,
                                        rotation = newRotation,
                                        x = clampedX,
                                        y = clampedY
                                    )
                                    stickers[liveIdx] = updated
                                    onSelectedStickerChange(updated)
                                }
                            },
                            onReset = {
                                val liveAspect = stickerAspectMap[sticker.dinoId.trim()] ?: 1f
                                val updated = resetStickerTransform(
                                    stickers = stickers,
                                    stickerId = sticker.id,
                                    canvasAspectRatio = canvasAspectRatio,
                                    imageAspectRatio = liveAspect
                                )
                                if (updated != null) {
                                    offsetX = updated.x
                                    offsetY = updated.y
                                    onSelectedStickerChange(updated)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
