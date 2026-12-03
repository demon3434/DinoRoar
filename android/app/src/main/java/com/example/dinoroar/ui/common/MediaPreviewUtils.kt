package com.example.dinoroar.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.example.dinoroar.network.DinoApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 异步解码并按需等比缩放图片 URI 为 [ImageBitmap]，供日记创建预览、详情缩略图与全屏放大预览共用。
 */
@Composable
fun rememberUriImage(
    uri: Uri,
    context: Context = LocalContext.current,
    maxW: Int? = 300,
    fileExists: Boolean = true
): ImageBitmap? {
    var bitmap by remember(uri, fileExists, maxW) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri, fileExists, maxW) {
        if (!fileExists) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val raw = BitmapFactory.decodeStream(stream)
                    if (raw != null) {
                        val scaled = if (maxW != null) {
                            val scale = raw.width.toFloat() / maxW
                            if (scale > 1f) {
                                Bitmap.createScaledBitmap(raw, maxW, (raw.height / scale).toInt(), true)
                            } else raw
                        } else raw
                        bitmap = scaled.asImageBitmap()
                    }
                }
            } catch (e: Exception) {
                Log.e("MediaPreviewUtils", "解码图片失败: $uri", e)
            }
        }
    }
    return bitmap
}

/**
 * 异步提取视频 URI 的首帧缩略图并按需等比缩放为 [ImageBitmap]。
 * 优先使用文件描述符，失败时回退到 Context + Uri 数据源，以兼容相册 `content://` 与本地 `file://`。
 */
@Composable
fun rememberVideoThumbnail(
    uri: Uri,
    context: Context = LocalContext.current,
    fileExists: Boolean = true,
    maxW: Int = 300
): ImageBitmap? {
    var bitmap by remember(uri, fileExists) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri, fileExists) {
        if (!fileExists) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            var retriever: MediaMetadataRetriever? = null
            try {
                retriever = MediaMetadataRetriever()
                val fdOpened = try {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        retriever.setDataSource(pfd.fileDescriptor)
                        true
                    } ?: false
                } catch (_: Exception) {
                    false
                }
                if (!fdOpened) {
                    retriever.setDataSource(context, uri)
                }
                val raw = retriever.getFrameAtTime(-1)
                if (raw != null) {
                    val scale = raw.width.toFloat() / maxW
                    val scaled = if (scale > 1f) {
                        Bitmap.createScaledBitmap(raw, maxW, (raw.height / scale).toInt(), true)
                    } else raw
                    bitmap = scaled.asImageBitmap()
                }
            } catch (e: Exception) {
                Log.e("MediaPreviewUtils", "提取视频缩略图失败: $uri", e)
            } finally {
                try {
                    retriever?.release()
                } catch (_: Exception) {
                }
            }
        }
    }
    return bitmap
}

/**
 * 通过 API 下载指定 UUID 的多媒体附件并落盘到 [destFile]。
 */
suspend fun downloadAttachmentFile(
    apiService: DinoApiService,
    uuid: String,
    destFile: File
): Boolean = withContext(Dispatchers.IO) {
    try {
        val responseBody = apiService.downloadAttachment(uuid)
        destFile.parentFile?.mkdirs()
        responseBody.byteStream().use { inputStream ->
            destFile.outputStream().use { outputStream ->
                inputStream.copyTo(outputStream)
            }
        }
        true
    } catch (e: Exception) {
        Log.e("MediaPreviewUtils", "下载附件失败: $uuid", e)
        false
    }
}

