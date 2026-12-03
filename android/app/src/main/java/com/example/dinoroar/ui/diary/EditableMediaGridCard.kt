package com.example.dinoroar.ui.diary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.utils.FileUtils

/**
 * 统一的日记创建页多媒体（图片/视频）可编辑缩略图卡片，包含压缩遮罩、文件大小角标、删除按钮及底部重命名框。
 */
@Composable
fun EditableMediaGridCard(
    thumbnail: ImageBitmap?,
    contentDescription: String,
    isVideo: Boolean,
    isCompressing: Boolean,
    fileSizeBytes: Long,
    title: String?,
    cardBg: Color,
    neonBlue: Color,
    neonGreen: Color,
    textPrimary: Color,
    textSecondary: Color,
    deleteContentDescription: String,
    modifier: Modifier = Modifier,
    onCardClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onTitleChange: (String) -> Unit
) {
    val borderColor = if (isVideo) neonBlue.copy(alpha = 0.5f) else Color.Gray.copy(alpha = 0.3f)
    val containerBg = if (isVideo) Color.Black else cardBg

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(containerBg)
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .clickable { onCardClick() }
        ) {
            if (thumbnail != null) {
                Image(
                    bitmap = thumbnail,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            if (isVideo) {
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

            if (isCompressing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = neonBlue
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("整理中...", color = Color.White, fontSize = 9.sp)
                    }
                }
            }

            if (fileSizeBytes > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(topStart = 8.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = FileUtils.formatFileSize(fileSizeBytes),
                        color = Color.White,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(20.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                    .clickable { onDeleteClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = deleteContentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        var titleText by remember(title) { mutableStateOf(title ?: "") }
        BasicTextField(
            value = titleText,
            onValueChange = { newTitle ->
                titleText = newTitle
                onTitleChange(newTitle)
            },
            textStyle = TextStyle(
                color = textPrimary,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            ),
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(4.dp))
                .border(1.dp, textSecondary.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                .padding(vertical = 4.dp),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                    if (titleText.isEmpty()) {
                        Text("给留念起名...", color = textSecondary.copy(alpha = 0.5f), fontSize = 10.sp)
                    }
                    innerTextField()
                }
            }
        )
    }
}

/**
 * 日记创建页的单条录音附件行组件，支持试听播放/暂停、进度拖动、重命名、大小展示与删除。
 */
@Composable
fun AudioAttachmentRow(
    index: Int,
    initialTitle: String?,
    audioSizeBytes: Long,
    isActive: Boolean,
    isPlaying: Boolean,
    currentPositionMs: Long,
    durationMs: Long,
    isDark: Boolean,
    cardBg: Color,
    neonBlue: Color,
    neonRed: Color,
    textPrimary: Color,
    textSecondary: Color,
    audioKey: Any,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onTitleChange: (String) -> Unit,
    onDeleteClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(cardBg, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = if (isActive) neonRed else neonBlue
                    )
                }
                var titleText by remember(initialTitle) { mutableStateOf(initialTitle ?: "") }
                Column {
                    Text(
                        text = "语音留念段 #${index + 1}",
                        color = textSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    BasicTextField(
                        value = titleText,
                        onValueChange = { newTitle ->
                            titleText = newTitle
                            onTitleChange(newTitle)
                        },
                        textStyle = TextStyle(
                            color = textPrimary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        ),
                        modifier = Modifier
                            .width(120.dp)
                            .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        decorationBox = { inner ->
                            Box {
                                if (titleText.isEmpty()) {
                                    Text("给声音起名...", color = textSecondary.copy(alpha = 0.5f), fontSize = 11.sp)
                                }
                                inner()
                            }
                        }
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (audioSizeBytes > 0L) {
                    Text(
                        text = FileUtils.formatFileSize(audioSizeBytes),
                        color = textSecondary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = neonRed
                    )
                }
            }
        }

        if (isActive && durationMs > 0L) {
            Spacer(modifier = Modifier.height(4.dp))
            AudioSeekBar(
                currentPositionMs = currentPositionMs,
                durationMs = durationMs,
                enabled = true,
                activeColor = if (isDark) neonBlue else textPrimary,
                trackColor = textSecondary.copy(alpha = 0.2f),
                timeTextColor = textSecondary,
                resetKey = audioKey,
                onSeekTo = onSeekTo
            )
        }
    }
}

