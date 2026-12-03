package com.example.dinoroar.ui.diary

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 长按对讲期间悬浮于语音岛上方的空间双靶心：
 * - 偏左内侧：「🔒 ← 左滑免提」（向屏幕中央宽敞区域滑动，彻底杜绝滑出右屏幕边缘）
 * - 靠右正上：「✕ ↑ 上滑取消」（正对右下角拇指起点上方，直推即取消）
 */
@Composable
internal fun VoiceSpatialTargetsRow(
    hoverTarget: VoiceHoverTarget,
    palette: VoiceIslandPalette,
    modifier: Modifier = Modifier
) {
    val lockScale by animateFloatAsState(
        targetValue = if (hoverTarget == VoiceHoverTarget.LOCK) 1.3f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "lock_scale"
    )
    val cancelScale by animateFloatAsState(
        targetValue = if (hoverTarget == VoiceHoverTarget.CANCEL) 1.3f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "cancel_scale"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 52.dp, end = 24.dp, top = 8.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 左侧（屏幕中央方向）：左滑锁定免提靶心
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                shape = CircleShape,
                color = if (hoverTarget == VoiceHoverTarget.LOCK) palette.accentLock else palette.targetBubbleIdleBg,
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (hoverTarget == VoiceHoverTarget.LOCK) Color.White else palette.accentLock.copy(alpha = 0.75f)
                ),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .size(50.dp)
                    .scale(lockScale)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(text = "🔒", fontSize = 17.sp)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.targetBubbleIdleBg
            ) {
                Text(
                    text = if (hoverTarget == VoiceHoverTarget.LOCK) "松开锁定免提" else "← 左滑免提",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (hoverTarget == VoiceHoverTarget.LOCK) palette.accentLock else palette.onIslandSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        // 右侧（右下角拇指正上方）：上滑取消靶心
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                shape = CircleShape,
                color = if (hoverTarget == VoiceHoverTarget.CANCEL) palette.accentDanger else palette.targetBubbleIdleBg,
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (hoverTarget == VoiceHoverTarget.CANCEL) Color.White else palette.accentDanger.copy(alpha = 0.75f)
                ),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .size(50.dp)
                    .scale(cancelScale)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "✕",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.targetBubbleIdleBg
            ) {
                Text(
                    text = if (hoverTarget == VoiceHoverTarget.CANCEL) "松开立即取消" else "↑ 上滑取消",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (hoverTarget == VoiceHoverTarget.CANCEL) palette.accentDanger else palette.onIslandSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

/**
 * 底部展开态「霓虹恐龙语音岛」主体内容（对讲态 / 免提锁定态 / 非阻塞转写态）
 */
@Composable
internal fun ExpandedVoiceIslandBar(
    mode: VoiceIslandMode,
    activeTarget: SttTargetField,
    hoverTarget: VoiceHoverTarget,
    palette: VoiceIslandPalette,
    amplitude: Float,
    elapsedSeconds: Int,
    onCancelLocked: () -> Unit,
    onFinishLocked: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isCancelWarning = (mode == VoiceIslandMode.HOLD_TALKING && hoverTarget == VoiceHoverTarget.CANCEL)
    val borderColor = when {
        isCancelWarning -> palette.accentDanger
        hoverTarget == VoiceHoverTarget.LOCK -> palette.accentLock
        mode == VoiceIslandMode.LOCKED_HANDS_FREE -> palette.accentSuccess
        else -> palette.islandBorder
    }

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = if (isCancelWarning) palette.cancelIslandBg else palette.islandBg,
        border = BorderStroke(1.6.dp, borderColor),
        shadowElevation = 12.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        when (mode) {
            VoiceIslandMode.LOCKED_HANDS_FREE -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = palette.accentDanger.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, palette.accentDanger.copy(alpha = 0.8f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onCancelLocked() }
                    ) {
                        Text(
                            text = "✕ 取消",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.accentDanger,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(text = "🦖", fontSize = 15.sp)
                        DinoLiveWaveform(amplitude = amplitude, tint = palette.accentSuccess)
                        Text(
                            text = "${formatVoiceDuration(elapsedSeconds)} · ${activeTarget.shortLabel}",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onIslandPrimary
                        )
                    }

                    val finishBtnTextColor = if (palette.accentSuccess.luminance() > 0.46f) {
                        Color(0xFF12161F)
                    } else {
                        Color.White
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = palette.accentSuccess,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onFinishLocked() }
                    ) {
                        Text(
                            text = "✓ 完成",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = finishBtnTextColor,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            VoiceIslandMode.TRANSCRIBING -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        color = palette.accentPrimary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "🦖 小恐龙正在拼写至「${activeTarget.shortLabel}」...",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.onIslandPrimary
                    )
                }
            }

            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(text = if (isCancelWarning) "⚠️" else "🦖", fontSize = 15.sp)
                        DinoLiveWaveform(
                            amplitude = amplitude,
                            tint = if (isCancelWarning) palette.accentDanger else palette.accentPrimary,
                            isPausedOrWarning = isCancelWarning
                        )
                        Text(
                            text = formatVoiceDuration(elapsedSeconds),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.onIslandPrimary.copy(alpha = 0.92f)
                        )
                    }

                    Text(
                        text = when (hoverTarget) {
                            VoiceHoverTarget.CANCEL -> "松开手指，取消本次录音"
                            VoiceHoverTarget.LOCK -> "松开手指，锁定免提录音"
                            VoiceHoverTarget.NONE -> "录至「${activeTarget.shortLabel}」· 松开转写"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = when (hoverTarget) {
                            VoiceHoverTarget.CANCEL -> palette.accentDanger
                            VoiceHoverTarget.LOCK -> palette.accentLock
                            VoiceHoverTarget.NONE -> palette.accentPrimary
                        }
                    )
                }
            }
        }
    }
}

