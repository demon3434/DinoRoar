package com.example.dinoroar.ui.diary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dinoroar.R
import com.example.dinoroar.ui.main.getDinoResource
import com.example.dinoroar.ui.main.getStickerLocalResource

/**
 * 手账背景画布公共渲染层，供 [StickerEditorCanvas] 与 [StickerViewerCanvas] 共用。
 */
@Composable
fun CanvasBackgroundLayer(
    canvasInstanceId: Int?,
    canvasAspectRatio: String,
    canvasImageUrl: String?,
    serverBaseUrl: String,
    cardBg: Color
) {
    if (canvasInstanceId != null && canvasInstanceId != -1) {
        if (!canvasImageUrl.isNullOrBlank()) {
            val fullUrl = if (canvasImageUrl.startsWith("/static/")) serverBaseUrl + canvasImageUrl else canvasImageUrl
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(fullUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = "背景画布",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val fallbackResId = when (canvasAspectRatio) {
                "16:9" -> R.drawable.canvas_fallback_16_9
                "4:3" -> R.drawable.canvas_fallback_4_3
                "1:1" -> R.drawable.canvas_fallback_1_1
                else -> R.drawable.canvas_fallback_2_1
            }
            Image(
                painter = painterResource(id = fallbackResId),
                contentDescription = "默认画布兜底",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .background(cardBg.copy(alpha = 0.4f))
            )
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(cardBg.copy(alpha = 0.4f))
        )
    }
}

/**
 * 贴纸图片通用加载组件（优先匹配内置本地资源，否则加载网络图片并带兜底图）。
 * 可选通过 [onIntrinsicAspectRatio] 回传素材真实可视宽高比（`w / h`），供画布边界精确碰撞使用。
 */
@Composable
fun StickerImageContent(
    dinoIdRaw: String,
    imgUrl: String?,
    serverBaseUrl: String,
    fallbackWhenNoUrlResId: Int? = null,
    errorResId: Int = fallbackStickerResId,
    onIntrinsicAspectRatio: ((Float) -> Unit)? = null
) {
    val stickerId = dinoIdRaw.toIntOrNull() ?: 1
    if (imgUrl != null) {
        val localRes = getStickerLocalResource(imgUrl)
        val modelData: Any = when {
            localRes != null -> localRes
            imgUrl.startsWith("/static/") -> serverBaseUrl + imgUrl
            imgUrl.startsWith("http") -> imgUrl
            else -> "$serverBaseUrl/static/images/dinosaurs/$imgUrl"
        }
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(modelData)
                .crossfade(true)
                .error(errorResId)
                .build(),
            contentDescription = dinoIdRaw,
            contentScale = ContentScale.Fit,
            onSuccess = { state ->
                val sz = state.painter.intrinsicSize
                if (sz.width.isFinite() && sz.height.isFinite() && sz.width > 0f && sz.height > 0f) {
                    onIntrinsicAspectRatio?.invoke(sz.width / sz.height)
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    } else {
        val renderRes = fallbackWhenNoUrlResId
            ?: getDinoResource(if (stickerId >= 1000) stickerId - 1000 else stickerId)
        val painter = painterResource(id = renderRes)
        LaunchedEffect(renderRes) {
            val sz = painter.intrinsicSize
            if (sz.width.isFinite() && sz.height.isFinite() && sz.width > 0f && sz.height > 0f) {
                onIntrinsicAspectRatio?.invoke(sz.width / sz.height)
            }
        }
        Image(
            painter = painter,
            contentDescription = dinoIdRaw,
            modifier = Modifier.fillMaxSize()
        )
    }
}

