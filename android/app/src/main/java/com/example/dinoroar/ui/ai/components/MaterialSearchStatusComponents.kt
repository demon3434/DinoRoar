package com.example.dinoroar.ui.ai.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.MaterialSearchBubbleState
import com.example.dinoroar.ui.ai.SearchBubbleTone

/**
 * 顶栏右侧深度主机连通状态胶囊：
 * - 使用「机器人 + 云端状态图标 + 刷新符号」清晰表达在线就绪 / 开机加载中 / 离线打盹；
 * - 点击可强制重新探测主机连通性。
 */
@Composable
fun MaterialHostStatusAction(
    companionName: String,
    companionEnabled: Boolean = true,
    hasCheckedHost: Boolean = true,
    isOnline: Boolean,
    aiSearchAvailable: Boolean,
    hostOnline: Boolean,
    hostLoaded: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val isDisabledByPolicy = hasCheckedHost && !companionEnabled
    val isReady = !isDisabledByPolicy && isOnline && aiSearchAvailable
    val isLoadingModel = !isDisabledByPolicy && isOnline && hostOnline && !hostLoaded

    val accent = when {
        isReady -> appColors.neonGreen
        isLoadingModel -> appColors.neonAmber
        else -> Color.Gray
    }
    val statusIcon = when {
        isDisabledByPolicy -> Icons.Default.PauseCircleOutline
        isReady -> Icons.Default.CloudDone
        isLoadingModel -> Icons.Default.CloudSync
        else -> Icons.Default.CloudOff
    }
    val statusDesc = when {
        isRefreshing -> "正在检测${companionName}深度主机状态"
        isDisabledByPolicy -> "当前未开启深度分析，点击刷新状态"
        isReady -> "${companionName}深度主机在线，点击刷新状态"
        isLoadingModel -> "${companionName}深度主机加载中，点击刷新状态"
        !isOnline -> "当前手机离线，点击刷新状态"
        else -> "${companionName}深度主机离线，点击刷新状态"
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = if (isReady || isLoadingModel) 0.48f else 0.34f)),
        modifier = modifier
            .padding(end = 8.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = !isRefreshing, onClick = onRefresh)
            .semantics { contentDescription = statusDesc }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 9.dp)
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = accent
                )
                Icon(
                    imageVector = Icons.Default.SmartToy,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.SmartToy,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Icon(
                    imageVector = statusIcon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

/**
 * 屏幕下方悬浮查询气泡：
 * - 查询中实时显示通道加载状态与提示语；
 * - 查询完毕切换显示耗时与返回篇数，避让右下角语音灵动岛并随软键盘上浮。
 */
@Composable
fun BoxScope.MaterialSearchFloatingBubble(
    bubble: MaterialSearchBubbleState?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    var cachedBubble by remember { mutableStateOf(bubble) }
    if (bubble != null) {
        cachedBubble = bubble
    }
    val display = bubble ?: cachedBubble

    AnimatedVisibility(
        visible = bubble != null,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
        modifier = modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = 72.dp, start = 16.dp, end = 16.dp)
    ) {
        if (display != null) {
            val accent = when (display.tone) {
                SearchBubbleTone.LOADING_LOCAL,
                SearchBubbleTone.SUCCESS_LOCAL -> appColors.neonBlue
                SearchBubbleTone.LOADING_DEEP,
                SearchBubbleTone.SUCCESS_DEEP -> appColors.neonGreen
                SearchBubbleTone.INFO -> appColors.neonAmber
                SearchBubbleTone.ERROR -> appColors.neonRed
            }
            val channelIcon = when (display.tone) {
                SearchBubbleTone.LOADING_LOCAL,
                SearchBubbleTone.SUCCESS_LOCAL -> Icons.AutoMirrored.Filled.MenuBook
                SearchBubbleTone.LOADING_DEEP,
                SearchBubbleTone.SUCCESS_DEEP,
                SearchBubbleTone.INFO -> Icons.Default.SmartToy
                SearchBubbleTone.ERROR -> Icons.Default.ErrorOutline
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = appColors.cardBg.copy(alpha = 0.96f),
                border = BorderStroke(1.2.dp, accent.copy(alpha = 0.5f)),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = !display.isLoading, onClick = onDismiss)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    when {
                        display.isLoading -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = accent
                            )
                            Icon(
                                imageVector = channelIcon,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        display.tone == SearchBubbleTone.SUCCESS_LOCAL ||
                            display.tone == SearchBubbleTone.SUCCESS_DEEP -> {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Icon(
                                imageVector = channelIcon,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        display.tone == SearchBubbleTone.INFO -> {
                            Icon(
                                imageVector = Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Text(
                        text = display.message,
                        color = appColors.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

