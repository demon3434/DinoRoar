package com.example.dinoroar.ui.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 计算当前音频播放进度比例（0f..1f）。
 */
fun computeProgressFraction(positionMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 0f
    return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

/**
 * 将拖动百分比换算为目标播放毫秒位置（0L..durationMs）。
 */
fun computeSeekTargetMs(fraction: Float, durationMs: Long): Long {
    if (durationMs <= 0L) return 0L
    val clamped = fraction.coerceIn(0f, 1f)
    return (clamped * durationMs.toDouble()).toLong().coerceIn(0L, durationMs)
}

/**
 * 可拖动音频进度条组件（供日记预览页与编辑页共用）。
 * 拖动过程中实时更新左侧预览时间而不打断底部播放器，松手时触发 [onSeekTo]。
 */
@Composable
fun AudioSeekBar(
    currentPositionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    activeColor: Color,
    trackColor: Color,
    timeTextColor: Color,
    resetKey: Any,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var isDragging by remember(resetKey) { mutableStateOf(false) }
    var dragFraction by remember(resetKey) { mutableFloatStateOf(0f) }

    val displayFraction = if (isDragging) {
        dragFraction
    } else {
        computeProgressFraction(currentPositionMs, durationMs)
    }
    val displayPositionMs = if (isDragging) {
        computeSeekTargetMs(dragFraction, durationMs)
    } else {
        currentPositionMs
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = formatAudioDuration(displayPositionMs),
            color = timeTextColor,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            softWrap = false
        )
        Slider(
            value = displayFraction,
            onValueChange = { fraction ->
                isDragging = true
                dragFraction = fraction.coerceIn(0f, 1f)
            },
            onValueChangeFinished = {
                val targetMs = computeSeekTargetMs(dragFraction, durationMs)
                isDragging = false
                onSeekTo(targetMs)
            },
            valueRange = 0f..1f,
            enabled = enabled && durationMs > 0L,
            colors = SliderDefaults.colors(
                thumbColor = activeColor,
                activeTrackColor = activeColor,
                inactiveTrackColor = trackColor
            ),
            modifier = Modifier
                .weight(1f)
                .height(28.dp)
        )
        Text(
            text = formatAudioDuration(durationMs),
            color = timeTextColor,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * 日记详情页单条录音试听卡片，支持播放/暂停/缓冲展示、主题自适应配色及底部可拖动进度条。
 */
@Composable
internal fun AudioAttachmentCard(
    audioKey: String,
    displayTitle: String,
    sizeStr: String,
    isDownloading: Boolean,
    isActive: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    currentPositionMs: Long,
    durationMs: Long,
    isDark: Boolean,
    cardBg: Color,
    neonBlue: Color,
    neonGreen: Color,
    textPrimary: Color,
    textSecondary: Color,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit
) {
    val activeTint = if (isDark) neonGreen else textPrimary
    val idleIconTint = if (isDark) neonBlue else textPrimary
    val borderColor = if (isActive) {
        (if (isDark) neonGreen else neonBlue).copy(alpha = 0.8f)
    } else {
        Color.Gray.copy(alpha = 0.25f)
    }
    val statusText = when {
        isDownloading -> "正在拉取音频..."
        isBuffering -> "正在缓冲音频..."
        isPlaying -> "正在播放"
        isActive -> "已暂停 · 可拖动进度条"
        else -> "点击试听"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg)
            .border(
                width = if (isActive) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        // 仅顶部信息行响应播放/暂停切换，防止拖动底部进度条时误触暂停
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = !isDownloading) { onTogglePlayPause() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background((if (isActive && isDark) neonGreen else neonBlue).copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isDownloading || isBuffering -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = activeTint,
                            strokeWidth = 2.dp
                        )
                    }
                    isPlaying -> {
                        Icon(
                            imageVector = Icons.Default.Pause,
                            contentDescription = "暂停音频",
                            tint = activeTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "播放音频",
                            tint = if (isActive) activeTint else idleIconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = displayTitle,
                    color = textPrimary,
                    fontSize = 13.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = statusText,
                    color = if (isActive || isDownloading) activeTint else textSecondary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .background(
                        color = textSecondary.copy(alpha = if (isDark) 0.16f else 0.10f),
                        shape = RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = sizeStr,
                    color = textSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (isActive) {
            if (durationMs > 0L) {
                Spacer(modifier = Modifier.height(6.dp))
                AudioSeekBar(
                    currentPositionMs = currentPositionMs,
                    durationMs = durationMs,
                    enabled = !isDownloading,
                    activeColor = activeTint,
                    trackColor = textSecondary.copy(alpha = 0.18f),
                    timeTextColor = textSecondary,
                    resetKey = audioKey,
                    onSeekTo = onSeekTo
                )
            } else if (isBuffering) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = activeTint,
                    trackColor = textSecondary.copy(alpha = 0.15f)
                )
            }
        }
    }
}

