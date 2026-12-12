package com.example.dinoroar.ui.diary

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.dinoroar.R
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.ui.main.StickerInfo
import java.util.regex.Pattern

/** 旧版贴纸 ID 兜底 Logo 资源 */
val fallbackStickerResId = R.drawable.sticker_fallback_logo

/** 从日记内容字符串解析贴纸列表（`[sticker:id:x,y,...]` 格式） */
fun parseStickerList(rawContent: String): List<StickerInfo> {
    val pattern = Pattern.compile("\\[sticker:([^:]+):([0-9.-]+),([0-9.-]+)(?:,([0-9.-]+),([0-9.-]+),([0-1]),([0-1]))?\\]")
    val matcher = pattern.matcher(rawContent)
    val list = mutableListOf<StickerInfo>()
    while (matcher.find()) {
        val dinoId = matcher.group(1) ?: ""
        val x = matcher.group(2)?.toFloatOrNull() ?: 50f
        val y = matcher.group(3)?.toFloatOrNull() ?: 50f
        val scale = matcher.group(4)?.toFloatOrNull() ?: 1.0f
        val rotation = matcher.group(5)?.toFloatOrNull() ?: 0.0f
        val flipH = matcher.group(6)?.toIntOrNull() == 1
        val flipV = matcher.group(7)?.toIntOrNull() == 1
        list.add(StickerInfo(dinoId, x, y, scale, rotation, flipH, flipV))
    }
    return list
}

/** 移除内容字符串中所有贴纸标签，返回纯正文 */
fun stripStickerTags(rawContent: String): String =
    rawContent.replace(Regex("\\[sticker:[^\\]]+\\]"), "").trim()

/**
 * 手账贴纸只读展示 Canvas——用于日记详情页，贴纸不可拖动/删除，仅按保存位置展示。
 */
@Composable
fun StickerViewerCanvas(
    stickers: List<StickerInfo>,
    stickersConfig: List<StickerConfigDto>,
    serverBaseUrl: String,
    cardBg: Color,
    neonBlue: Color,
    canvasInstanceId: Int?,
    canvasAspectRatio: String,
    canvasImageUrl: String?,
    modifier: Modifier = Modifier
) {
    if (stickers.isEmpty() && (canvasInstanceId == null || canvasInstanceId == -1)) return

    val density = LocalDensity.current.density
    var canvasSizePx by remember { mutableStateOf(IntSize.Zero) }
    val aspectMetrics = parseCanvasAspectMetrics(canvasAspectRatio)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectMetrics.aspectFloat)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, neonBlue.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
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
        // 记录贴纸解码后的真实宽高比，与编辑态共享完全一致的四壁碰撞截断策略
        val stickerAspectMap = remember { mutableStateMapOf<String, Float>() }

        stickers.forEach { sticker ->
            val finalStickerId = sticker.dinoId.trim()
            val knownAspect = stickerAspectMap[finalStickerId]
            val safeScale: Float
            val safeX: Float
            val safeY: Float
            if (knownAspect != null) {
                val maxCanvasScale = computeMaxStickerScale(aspectMetrics.logicalHeight, knownAspect, sticker.rotation)
                safeScale = sticker.scale.coerceIn(STICKER_MIN_SCALE, maxCanvasScale)
                val bounds = computeStickerBounds(safeScale, aspectMetrics.logicalHeight, knownAspect, sticker.rotation)
                safeX = sticker.x.coerceIn(bounds.xMin, bounds.xMax)
                safeY = sticker.y.coerceIn(bounds.yMin, bounds.yMax)
            } else {
                safeScale = sticker.scale.coerceIn(STICKER_MIN_SCALE, computeOuterStickerScaleCeiling(aspectMetrics.logicalHeight))
                safeX = sticker.x
                safeY = sticker.y
            }
            Box(
                modifier = Modifier
                    .offset(
                        x = (safeX * scaleX).dp,
                        y = (safeY * scaleY).dp
                    )
                    .size(stickerPhysicalSizeDp.dp)
                    .graphicsLayer(
                        scaleX = safeScale * (if (sticker.flipH) -1f else 1f),
                        scaleY = safeScale * (if (sticker.flipV) -1f else 1f),
                        rotationZ = sticker.rotation
                    )
            ) {
                val imgUrl = stickersConfig.find { it.id.toString() == finalStickerId }?.image_url
                StickerImageContent(
                    dinoIdRaw = finalStickerId,
                    imgUrl = imgUrl,
                    serverBaseUrl = serverBaseUrl,
                    fallbackWhenNoUrlResId = fallbackStickerResId,
                    errorResId = fallbackStickerResId,
                    onIntrinsicAspectRatio = { ratio ->
                        if (stickerAspectMap[finalStickerId] != ratio) {
                            stickerAspectMap[finalStickerId] = ratio
                        }
                    }
                )
            }
        }
    }
}
