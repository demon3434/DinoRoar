package com.example.dinoroar.ui.main.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.dinoroar.data.local.EnergyBoostCacheStore
import com.example.dinoroar.network.ActiveEnergyBoostItemDto
import com.example.dinoroar.network.ActiveEnergyBoostSummaryResponse
import com.example.dinoroar.network.PromotionSummaryDto
import com.example.dinoroar.theme.LocalAppColors

/** 将服务端 ISO 时间裁剪为人类可读的 `YYYY-MM-DD HH:mm` 格式。 */
fun formatActivityDateTime(raw: String): String {
    val cleaned = raw.trim().replace("T", " ")
    return if (cleaned.length >= 16) cleaned.substring(0, 16) else cleaned
}

/** 格式化活动起止时间段为 `YYYY-MM-DD HH:mm ~ YYYY-MM-DD HH:mm`。 */
fun formatActivityTimeRange(startTime: String, endTime: String): String =
    "${formatActivityDateTime(startTime)} ~ ${formatActivityDateTime(endTime)}"

/**
 * 首页看板统一活动中心只读弹窗（合并「⚡ 蛋能量限时加倍」与「🏷️ 手账商城限时特惠」两类进行中/即将开始活动）。
 * 纯只读展示，无文本输入框，按规范豁免语音灵动岛。
 */
@Composable
fun ActiveActivitiesDialog(
    activePromotions: List<PromotionSummaryDto>,
    activeBoostSummary: ActiveEnergyBoostSummaryResponse?,
    onDismiss: () -> Unit,
    onWriteDiaryClick: () -> Unit,
    onGoToShopClick: () -> Unit
) {
    val appColors = LocalAppColors.current
    val activeBoosts = if (activeBoostSummary?.has_active == true) {
        activeBoostSummary.active_campaigns.ifEmpty { listOfNotNull(activeBoostSummary.primary_campaign) }
    } else {
        emptyList()
    }
    val upcomingBoosts = activeBoostSummary?.upcoming_campaigns.orEmpty()
    val totalActive = activeBoosts.size + activePromotions.size
    val scrollState = rememberScrollState()

    val headerGradient = Brush.horizontalGradient(
        if (activeBoosts.isNotEmpty() && activePromotions.isEmpty()) {
            listOf(Color(0xFFF59E0B), Color(0xFFEA580C))
        } else {
            listOf(Color(0xFF8B5CF6), Color(0xFFEA580C))
        }
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight()
                .clip(RoundedCornerShape(24.dp))
                .background(appColors.cardBg)
                .border(1.5.dp, Color(0xFFF59E0B).copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                .padding(18.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(headerGradient)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (totalActive > 0) "🎉 进行中的活动 ($totalActive)" else "⏳ 活动预告 (${upcomingBoosts.size})",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = appColors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (activeBoosts.isNotEmpty()) {
                        Text(
                            text = "⚡ 蛋能量限时加倍（${activeBoosts.size}）",
                            color = Color(0xFFD97706),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                        activeBoosts.forEach { item ->
                            BoostActivityCard(item = item, isUpcoming = false)
                        }
                        Button(
                            onClick = {
                                onDismiss()
                                onWriteDiaryClick()
                            },
                            modifier = Modifier.fillMaxWidth().height(40.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFF59E0B),
                                contentColor = Color.Black
                            )
                        ) {
                            Text(
                                text = "✍️ 去写日记赚加倍能量",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    if (activePromotions.isNotEmpty()) {
                        Text(
                            text = "🏷️ 手账商城限时特惠（${activePromotions.size}）",
                            color = Color(0xFFC084FC),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                        activePromotions.forEach { promo ->
                            ShopPromoActivityCard(promo = promo)
                        }
                        Button(
                            onClick = {
                                onDismiss()
                                onGoToShopClick()
                            },
                            modifier = Modifier.fillMaxWidth().height(40.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                            contentPadding = PaddingValues()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Brush.horizontalGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)))),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "🛍️ 前往手账商城逛逛",
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    if (upcomingBoosts.isNotEmpty()) {
                        Text(
                            text = "🕒 即将开启的蛋能量活动（${upcomingBoosts.size}）",
                            color = appColors.neonBlue,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        upcomingBoosts.forEach { item ->
                            BoostActivityCard(item = item, isUpcoming = true)
                        }
                    }

                    if (totalActive == 0 && upcomingBoosts.isEmpty()) {
                        Text(
                            text = "当前暂无进行中的活动，每天坚持写日记和打卡也有丰厚蛋能量哦～",
                            color = appColors.textSecondary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Text(
                        text = "💡 提示：蛋能量加倍仅对写新日记生效（签到不翻倍）；商城优惠可在手账商城兑换时自动减免。",
                        color = appColors.textSecondary,
                        fontSize = 10.5.sp,
                        lineHeight = 15.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun BoostActivityCard(
    item: ActiveEnergyBoostItemDto,
    isUpcoming: Boolean
) {
    val appColors = LocalAppColors.current
    val accent = if (isUpcoming) appColors.neonBlue else Color(0xFFF59E0B)
    val mulText = EnergyBoostCacheStore.formatMultiplier(item.multiplier)
    val scopeLabel = if (item.reward_scope == "DIARY_MEDIA_ONLY") "仅图文/音视频日记" else "全部新日记"
    val weekdayLabel = EnergyBoostCacheStore.formatWeekdaysMask(item.weekdays_mask)
    val remQuota = EnergyBoostCacheStore.remainingCountOf(item)
    val quotaText = if (item.daily_limit_per_user > 0) "今日剩余 ${remQuota ?: 0}/${item.daily_limit_per_user} 次" else "今日不限次数"
    val minLenText = if (item.min_content_length > 0) " · 至少 ${item.min_content_length} 字" else ""

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.09f))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.name,
                color = appColors.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = accent.copy(alpha = 0.2f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
            ) {
                Text(
                    text = if (isUpcoming) "⏳ ${mulText}×" else "🔥 ${mulText}×",
                    color = accent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }

        if (!item.description.isNullOrBlank()) {
            Text(text = item.description, color = appColors.textSecondary, fontSize = 11.5.sp, lineHeight = 15.sp)
        }

        Text(
            text = "✍️ 纯文字 +${item.text_preview_energy} 🥚  ·  🖼️ 配图/音视频 +${item.media_preview_energy} 🥚",
            color = appColors.neonGreen,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )

        Text(
            text = "📌 $scopeLabel · $weekdayLabel$minLenText · $quotaText",
            color = appColors.textSecondary,
            fontSize = 10.5.sp,
            fontFamily = FontFamily.Monospace
        )

        Text(
            text = "⏰ 活动时间：${formatActivityTimeRange(item.start_time, item.end_time)}",
            color = appColors.textSecondary.copy(alpha = 0.9f),
            fontSize = 10.5.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun ShopPromoActivityCard(promo: PromotionSummaryDto) {
    val appColors = LocalAppColors.current
    val accent = Color(0xFF8B5CF6)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.11f))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = promo.name,
                color = appColors.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = accent.copy(alpha = 0.22f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
            ) {
                Text(
                    text = promo.highlight_text?.takeIf { it.isNotBlank() } ?: "🎉 限时特惠",
                    color = Color(0xFFD8B4FE),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }

        if (!promo.description.isNullOrBlank()) {
            Text(text = promo.description, color = appColors.textSecondary, fontSize = 11.5.sp, lineHeight = 15.sp)
        }

        if (promo.rules_summary.isNotEmpty()) {
            promo.rules_summary.forEach { rule ->
                Text(
                    text = "• $rule",
                    color = appColors.textPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace
                )
            }
        } else {
            Text(
                text = "• 商城商品享受专属限时折扣特惠！",
                color = appColors.textSecondary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Text(
            text = "🎯 适用范围：手账贴纸、背景画布商城",
            color = appColors.textSecondary,
            fontSize = 10.5.sp,
            fontFamily = FontFamily.Monospace
        )

        Text(
            text = "⏰ 活动时间：${formatActivityTimeRange(promo.start_time, promo.end_time)}",
            color = appColors.textSecondary.copy(alpha = 0.9f),
            fontSize = 10.5.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

