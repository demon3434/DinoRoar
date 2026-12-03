package com.example.dinoroar.ui.diary

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.ui.common.rememberUriImage
import com.example.dinoroar.ui.common.rememberVideoThumbnail
import com.example.dinoroar.utils.FileUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * 日记详情页的多媒体附件展示区块（图片网格、视频网格及音频试听列表）。
 */
@Composable
fun LogDetailAttachmentsSection(
    imageAttachments: List<AttachmentEntity>,
    videoAttachments: List<AttachmentEntity>,
    audioAttachments: List<AttachmentEntity>,
    isDownloadingMap: Map<String, Boolean>,
    serverBaseUrl: String,
    token: String?,
    isDark: Boolean,
    cardBg: Color,
    neonBlue: Color,
    neonGreen: Color,
    textPrimary: Color,
    textSecondary: Color,
    onEnsureImageDownloaded: suspend (AttachmentEntity, File) -> Boolean,
    onPreviewImage: (AttachmentEntity) -> Unit,
    onPlayVideo: (AttachmentEntity, File) -> Unit,
    onAudioPlaybackFinished: (AttachmentEntity) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // A. 图片九宫格
    if (imageAttachments.isNotEmpty()) {
        Text(
            text = "📸 现场图片 (${imageAttachments.size}):",
            color = textPrimary,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace
        )

        AttachmentThreeColumnGrid(items = imageAttachments) { att ->
            val file = StorageDirs.resolveUserMediaFile(context, att.localFilePath, "${att.uuid}_image.png")
            val isImgDownloading = isDownloadingMap[att.uuid] ?: false
            val fileExists = remember(att.localFilePath, isImgDownloading) { file.exists() }
            val bitmap = rememberUriImage(
                uri = Uri.fromFile(file),
                context = context,
                fileExists = fileExists
            )

            MediaAttachmentTile(
                bitmap = bitmap,
                contentDescription = "Image preview",
                fileSize = att.fileSize,
                title = att.title,
                containerColor = cardBg.copy(alpha = 0.2f),
                borderColor = Color.Gray.copy(alpha = 0.3f),
                enabled = !isImgDownloading,
                onClick = {
                    coroutineScope.launch {
                        val ready = onEnsureImageDownloaded(att, file)
                        if (ready) onPreviewImage(att)
                    }
                }
            ) {
                if (isImgDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center).size(24.dp),
                        color = neonGreen,
                        strokeWidth = 2.dp
                    )
                }
            }
        }
    }

    // B. 视频九宫格
    if (videoAttachments.isNotEmpty()) {
        Text(
            text = "🎥 现场视频 (${videoAttachments.size}):",
            color = textPrimary,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace
        )

        AttachmentThreeColumnGrid(items = videoAttachments) { att ->
            val file = StorageDirs.resolveUserMediaFile(context, att.localFilePath, "${att.uuid}_video.mp4")
            // 文件后台落盘后（最多 30 秒内）自动刷新缩略图，无需切换页面
            var fileExists by remember(att.localFilePath) { mutableStateOf(file.exists()) }
            LaunchedEffect(att.localFilePath) {
                if (!fileExists) {
                    repeat(30) {
                        delay(1000L)
                        if (file.exists()) {
                            fileExists = true
                            return@LaunchedEffect
                        }
                    }
                }
            }
            val thumbnail = rememberVideoThumbnail(
                uri = Uri.fromFile(file),
                context = context,
                fileExists = fileExists
            )

            MediaAttachmentTile(
                bitmap = thumbnail,
                contentDescription = "Video preview",
                fileSize = att.fileSize,
                title = att.title,
                containerColor = Color.Black,
                borderColor = neonBlue.copy(alpha = 0.5f),
                enabled = true,
                onClick = { onPlayVideo(att, file) }
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(36.dp)
                        .background(Color.Black.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play Video",
                        tint = neonGreen,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }

    // C. 录音列表（分区标题 + 主题自适应音频卡片 + 互斥 ExoPlayer 边下边播）
    LogDetailAudioSection(
        audioAttachments = audioAttachments,
        isDownloadingMap = isDownloadingMap,
        serverBaseUrl = serverBaseUrl,
        token = token,
        isDark = isDark,
        cardBg = cardBg,
        neonBlue = neonBlue,
        neonGreen = neonGreen,
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        onAudioPlaybackFinished = onAudioPlaybackFinished
    )
}

@Composable
private fun AttachmentThreeColumnGrid(
    items: List<AttachmentEntity>,
    itemContent: @Composable (AttachmentEntity) -> Unit
) {
    val chunks = items.chunked(3)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        chunks.forEach { chunk ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                chunk.forEach { att ->
                    Box(modifier = Modifier.weight(1f)) {
                        itemContent(att)
                    }
                }
                repeat(3 - chunk.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MediaAttachmentTile(
    bitmap: ImageBitmap?,
    contentDescription: String,
    fileSize: Long,
    title: String?,
    containerColor: Color,
    borderColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    overlayContent: @Composable BoxScope.() -> Unit = {}
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor)
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }

        overlayContent()

        // 物理大小角标
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(topStart = 8.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = FileUtils.formatFileSize(fileSize),
                color = Color.White,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        // 顶部备注标签
        if (!title.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 9.sp,
                    maxLines = 1,
                    fontFamily = FontFamily.Monospace,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

