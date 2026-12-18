package com.example.dinoroar.ui.common.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.AppThemeColors
import kotlin.math.sin

/**
 * 随 18 套主题自动换装且保持高对比焦点感的灵动岛专属调色盘。
 */
@Immutable
internal data class VoiceIslandPalette(
    val islandBg: Color,
    val cancelIslandBg: Color,
    val islandBorder: Color,
    val actionPillBg: Color,
    val onActionPill: Color,
    val onIslandPrimary: Color,
    val onIslandSecondary: Color,
    val accentPrimary: Color,
    val accentSuccess: Color,
    val accentDanger: Color,
    val accentLock: Color,
    val targetBubbleIdleBg: Color
)

private fun ensureBrightOnDarkIsland(color: Color, minLuminance: Float = 0.36f): Color {
    return if (color.luminance() < minLuminance) lerp(color, Color.White, 0.32f) else color
}

internal fun buildVoiceIslandPalette(theme: AppThemeColors): VoiceIslandPalette {
    val deepAnchor = Color(0xFF10131E)
    val islandBg = if (theme.isDark) {
        lerp(theme.cardBg, theme.neonBlue, 0.12f).copy(alpha = 0.96f)
    } else {
        lerp(theme.textPrimary, deepAnchor, 0.26f).copy(alpha = 0.95f)
    }

    val accentPrimary = ensureBrightOnDarkIsland(theme.neonBlue)
    val accentSuccess = ensureBrightOnDarkIsland(theme.neonGreen)
    val accentDanger = ensureBrightOnDarkIsland(
        if (theme.isDark) theme.neonRed else lerp(theme.neonRed, Color(0xFFFF3B5C), 0.35f),
        minLuminance = 0.28f
    )
    val accentLock = ensureBrightOnDarkIsland(theme.neonAmber)
    val actionPillBg = if (theme.neonBlue.luminance() < 0.12f) accentPrimary else theme.neonBlue
    val onActionPill = if (actionPillBg.luminance() > 0.46f) Color(0xFF151824) else Color.White

    return VoiceIslandPalette(
        islandBg = islandBg,
        cancelIslandBg = lerp(islandBg, Color(0xFF7A1020), 0.62f),
        islandBorder = accentPrimary.copy(alpha = if (theme.isDark) 0.85f else 0.72f),
        actionPillBg = actionPillBg,
        onActionPill = onActionPill,
        onIslandPrimary = Color.White,
        onIslandSecondary = Color.White.copy(alpha = 0.78f),
        accentPrimary = accentPrimary,
        accentSuccess = accentSuccess,
        accentDanger = accentDanger,
        accentLock = accentLock,
        targetBubbleIdleBg = lerp(islandBg, Color.Black, 0.15f).copy(alpha = 0.90f)
    )
}

internal fun formatVoiceDuration(seconds: Int): String {
    val mins = (seconds / 60).coerceAtLeast(0)
    val secs = (seconds % 60).coerceAtLeast(0)
    return "%02d:%02d".format(mins, secs)
}

@Composable
internal fun DinoLiveWaveform(
    amplitude: Float,
    tint: Color,
    isPausedOrWarning: Boolean = false,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "dino_wave")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    val ampFactor = amplitude.coerceIn(0.15f, 1f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.height(24.dp)
    ) {
        val barWeights = listOf(0.55f, 0.85f, 1.0f, 0.75f, 0.95f, 0.6f)
        barWeights.forEachIndexed { idx, base ->
            val wave = if (isPausedOrWarning) {
                0.28f
            } else {
                val osc = ((sin(phase + idx * 0.95f) + 1f) * 0.5f)
                (0.25f + (0.35f + osc * 0.65f) * ampFactor * base).coerceIn(0.22f, 1f)
            }
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height((22f * wave).coerceIn(5f, 22f).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(tint)
            )
        }
    }
}

@Composable
internal fun FloatingVoiceTargetBubble(
    visible: Boolean,
    targets: List<VoiceTargetSpec>,
    activeTargetKey: String,
    palette: VoiceIslandPalette,
    onSelectTarget: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.9f),
        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.9f),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = palette.islandBg,
            border = BorderStroke(1.2.dp, palette.islandBorder),
            shadowElevation = 10.dp
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                targets.forEach { target ->
                    val selected = target.key == activeTargetKey
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) palette.accentPrimary.copy(alpha = 0.26f) else Color.Transparent,
                        border = if (selected) BorderStroke(1.dp, palette.accentPrimary) else null,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectTarget(target.key) }
                    ) {
                        Text(
                            text = target.shortLabel,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) palette.accentPrimary else palette.onIslandSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SilentVoiceTargetTrigger(
    activeTarget: VoiceTargetSpec,
    expanded: Boolean,
    palette: VoiceIslandPalette,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp))
            .clickable { onToggleExpand() }
            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)
    ) {
        Text(text = "📝", fontSize = 12.sp)
        Spacer(modifier = Modifier.width(3.dp))
        Text(
            text = "${activeTarget.shortLabel} ${if (expanded) "▴" else "▾"}",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = palette.accentPrimary
        )
    }
}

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
            Surface(shape = RoundedCornerShape(10.dp), color = palette.targetBubbleIdleBg) {
                Text(
                    text = if (hoverTarget == VoiceHoverTarget.LOCK) "松开锁定免提" else "← 左滑免提",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (hoverTarget == VoiceHoverTarget.LOCK) palette.accentLock else palette.onIslandSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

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
                    Text(text = "✕", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Surface(shape = RoundedCornerShape(10.dp), color = palette.targetBubbleIdleBg) {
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

@Composable
internal fun ExpandedVoiceIslandBar(
    mode: VoiceIslandMode,
    activeTargetLabel: String,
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
                            text = "${formatVoiceDuration(elapsedSeconds)} · $activeTargetLabel",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onIslandPrimary
                        )
                    }

                    val finishBtnTextColor = if (palette.accentSuccess.luminance() > 0.46f) Color(0xFF12161F) else Color.White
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
                        text = "🦖 小恐龙正在拼写至「$activeTargetLabel」...",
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
                            VoiceHoverTarget.NONE -> "录至「$activeTargetLabel」· 松开转写"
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

