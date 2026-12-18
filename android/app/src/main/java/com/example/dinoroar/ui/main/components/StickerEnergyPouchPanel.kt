package com.example.dinoroar.ui.main.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.network.ActiveEnergyBoostSummaryResponse
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.main.EnergyDeltaSummary

@Composable
fun StickerEnergyPouchPanel(
    eggEnergy: Int,
    energyDelta: EnergyDeltaSummary,
    securePrefs: SecurePrefs,
    activePromotions: List<com.example.dinoroar.network.PromotionSummaryDto> = emptyList(),
    activeBoostSummary: ActiveEnergyBoostSummaryResponse? = null,
    onActivitiesClick: () -> Unit = {},
    checkInStatus: com.example.dinoroar.network.CheckInStatusResponse? = null,
    onOpenCheckInDialog: () -> Unit = {},
    onOpenEnergyHistory: () -> Unit = {},
    onNavigateToHandcraftShop: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val glassBg = appColors.cardBg.copy(alpha = 0.5f)
    val glassBorder = appColors.textSecondary.copy(alpha = 0.2f)

    var showHelpDialog by remember { mutableStateOf(false) }

    val activeBoostList = if (activeBoostSummary?.has_active == true) {
        activeBoostSummary.active_campaigns.ifEmpty { listOfNotNull(activeBoostSummary.primary_campaign) }
    } else {
        emptyList()
    }
    val totalActive = activeBoostList.size + activePromotions.size
    val upcomingBoostCount = activeBoostSummary?.upcoming_campaigns?.size ?: 0
    val hasActivitiesEntry = totalActive > 0 || upcomingBoostCount > 0

    Box(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .clip(RoundedCornerShape(24.dp))
            .background(glassBg)
            .border(1.dp, glassBorder, RoundedCornerShape(24.dp))
            .padding(16.dp)
    ) {
        Column {
            // 第一行：左侧标题与说明按钮，右侧纯图标圆形操作按钮组（淡紫活动图标 + 手账商城图标）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "🥚 蛋能量",
                        color = appColors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false
                    )
                    IconButton(
                        onClick = { showHelpDialog = true },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = "帮助",
                            tint = appColors.textSecondary.copy(alpha = 0.65f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hasActivitiesEntry) {
                        FestiveActivitiesIconButton(
                            totalActive = totalActive,
                            cardBg = appColors.cardBg,
                            neonBlue = appColors.neonBlue,
                            onClick = onActivitiesClick
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = appColors.neonGreen.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, appColors.neonGreen.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .size(32.dp)
                            .clickable { onNavigateToHandcraftShop() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(text = "🛍️", fontSize = 15.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 第二行：独立余额展示 + 右侧纯图标账本明细按钮（与上方购物袋右对齐）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenEnergyHistory() },
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "当前余额",
                        color = appColors.textSecondary,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                    Text(
                        text = "$eggEnergy",
                        color = appColors.neonGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "🥚",
                        fontSize = 14.sp,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = CircleShape,
                    color = appColors.neonBlue.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, appColors.neonBlue.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .size(32.dp)
                        .clickable { onOpenEnergyHistory() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(text = "📜", fontSize = 15.sp)
                    }
                }
            }

            if (showHelpDialog) {
                AlertDialog(
                    onDismissRequest = { showHelpDialog = false },
                    confirmButton = {
                        Button(
                            onClick = { showHelpDialog = false },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = appColors.neonBlue),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "我知道啦",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp
                            )
                        }
                    },
                    title = {
                        Text(
                            text = "🥚 蛋能量说明书",
                            color = appColors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "⭐ 什么是蛋能量？\n蛋能量是小朋友记录日记赚取的神奇积分奖励哦！",
                                color = appColors.textPrimary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "⭐ 怎么获得蛋能量？\n• ✍️ 记一篇纯文字悄悄话，基础获得 10 蛋能量\n• 🖼️ 记一篇包含图片/视频/录音的悄悄话，基础获得 30 蛋能量！\n• ⚡ 限时蛋能量加倍活动：在开放期间写新日记且满足条件，还可按最高倍率翻倍奖励（每日签到不参与翻倍）",
                                color = appColors.textPrimary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "⭐ 怎么使用蛋能量？\n• 🛍️ 点击右上角的购物袋图标，可以去贴纸商店挑选并兑换精美的贴纸\n• 🎨 兑换后的贴纸可直接用于日记排版哦！",
                                color = appColors.textPrimary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    },
                    containerColor = appColors.cardBg,
                    shape = RoundedCornerShape(20.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color.Gray.copy(alpha = 0.15f))
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "📈 蛋能量增量记录：",
                color = appColors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(8.dp))

            // 2x2 周期增量卡片
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    DeltaItem(label = "今日新增", value = energyDelta.today, color = appColors.neonBlue)
                    Spacer(modifier = Modifier.height(6.dp))
                    DeltaItem(label = "上周新增", value = energyDelta.lastWeek, color = appColors.textSecondary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    DeltaItem(label = "本周新增", value = energyDelta.thisWeek, color = appColors.neonAmber)
                    Spacer(modifier = Modifier.height(6.dp))
                    DeltaItem(label = "本月新增", value = energyDelta.thisMonth, color = appColors.neonGreen)
                }
            }
        }
    }
}

/**
 * 无文字纯图标活动入口按钮：沿用通透淡紫色圆形底衬托节日图标 `🎉`，
 * 右上角以 `includeFontPadding = false` 精准居中渲染红底数量角标（或预告圆点）。
 */
@Composable
private fun FestiveActivitiesIconButton(
    totalActive: Int,
    cardBg: Color,
    neonBlue: Color,
    onClick: () -> Unit
) {
    val pulseScale = if (totalActive > 0) {
        val transition = rememberInfiniteTransition(label = "festive_pulse")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 950),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scale"
        ).value
    } else {
        1f
    }

    val bgColor = if (totalActive > 0) Color(0xFF8B5CF6).copy(alpha = 0.15f) else neonBlue.copy(alpha = 0.14f)
    val borderColor = if (totalActive > 0) Color(0xFF8B5CF6).copy(alpha = 0.45f) else neonBlue.copy(alpha = 0.45f)

    Box(
        modifier = Modifier
            .size(36.dp)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .scale(pulseScale)
                .clip(CircleShape)
                .background(bgColor)
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "🎉", fontSize = 15.sp)
        }

        if (totalActive > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFEF4444))
                    .border(1.dp, cardBg, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (totalActive > 9) "9+" else "$totalActive",
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 9.5.sp,
                        lineHeight = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFF59E0B))
                    .border(1.dp, cardBg, CircleShape)
            )
        }
    }
}

@Composable
private fun DeltaItem(
    label: String,
    value: Int,
    color: Color
) {
    val appColors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.03f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = appColors.textSecondary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = "+$value ⚡",
            color = color,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}
