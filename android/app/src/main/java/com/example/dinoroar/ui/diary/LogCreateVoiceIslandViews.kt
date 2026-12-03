package com.example.dinoroar.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.AppThemeColors
import kotlin.math.sin

/**
 * 霓虹恐龙语音岛运行模式状态机
 */
enum class VoiceIslandMode {
    IDLE,               // 右下角悬浮待命胶囊
    PRESSING_WARMUP,    // 按下 0~250ms 热启动分流窗口
    HOLD_TALKING,       // 持续长按对讲模式（展示上方左滑免提 / 上滑取消双靶心）
    LOCKED_HANDS_FREE,  // 轻点或左滑锁定后的免提持续录音模式
    TRANSCRIBING        // 底部非阻塞流光转写加载态
}

/**
 * 长按模式下的空间靶心命中状态
 */
enum class VoiceHoverTarget {
    NONE,
    CANCEL,
    LOCK
}

/**
 * 随 18 套主题自动换装且保持高对比焦点感的灵动岛专属调色盘：
 * - 亮色主题采用同色系深色锚点舱体（杜绝白底叠白条隐身）+ 实心主题色宝石触发键；
 * - 暗色主题采用微发光提亮悬浮舱体 + 高饱和霓虹外框与实心触发键。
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
    return if (color.luminance() < minLuminance) {
        lerp(color, Color.White, 0.32f)
    } else {
        color
    }
}

internal fun buildVoiceIslandPalette(theme: AppThemeColors): VoiceIslandPalette {
    val deepAnchor = Color(0xFF10131E)
    val islandBg = if (theme.isDark) {
        lerp(theme.cardBg, theme.neonBlue, 0.12f).copy(alpha = 0.96f)
    } else {
        // 亮色主题：取该主题专属深色 textPrimary 混入微深底，既有浓郁主题色相又与浅色背景形成鲜明悬浮对比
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

/**
 * 格式化录音秒数为 mm:ss
 */
internal fun formatVoiceDuration(seconds: Int): String {
    val mins = (seconds / 60).coerceAtLeast(0)
    val secs = (seconds % 60).coerceAtLeast(0)
    return "%02d:%02d".format(mins, secs)
}

/**
 * 动态律动音浪条（融合实时麦克风振幅与相位呼吸动画）
 */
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

/**
 * 悬浮于右下角主胶囊正上方的独立目标框选择小舱（上下分离，主胶囊宽度全程恒定 0 跳变）
 */
@Composable
internal fun FloatingTargetPickerBubble(
    visible: Boolean,
    activeTarget: SttTargetField,
    palette: VoiceIslandPalette,
    onSelectTarget: (SttTargetField) -> Unit,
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
                SttTargetField.entries.forEach { field ->
                    val selected = field == activeTarget
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) palette.accentPrimary.copy(alpha = 0.26f) else Color.Transparent,
                        border = if (selected) BorderStroke(1.dp, palette.accentPrimary) else null,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectTarget(field) }
                    ) {
                        Text(
                            text = field.shortLabel,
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

/**
 * 平时待命态左侧的「无键盘目标框静默触发按钮」（固定双字宽度，绝不横向伸缩抽搐）
 */
@Composable
internal fun SilentTargetFieldTrigger(
    activeTarget: SttTargetField,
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
