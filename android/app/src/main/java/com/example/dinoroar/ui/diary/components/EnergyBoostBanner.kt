package com.example.dinoroar.ui.diary.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.EnergyBoostCacheStore
import com.example.dinoroar.network.ActiveEnergyBoostSummaryResponse
import com.example.dinoroar.theme.LocalAppColors

/**
 * 新建日记页顶部限时加倍激励横幅（纯只读组件，位于表单滚动区顶部，不干扰底部语音灵动岛与 IME 避让）。
 * 依据当前实时正文（剥离 `[sticker:...]`）与多媒体附件状态，动态反馈门槛达标情况与预计收益。
 */
@Composable
fun EnergyBoostBanner(
    summary: ActiveEnergyBoostSummaryResponse,
    rawContent: String,
    hasMedia: Boolean,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val estimate = remember(summary, rawContent, hasMedia) {
        EnergyBoostCacheStore.estimateDiaryReward(
            rawContent = rawContent,
            hasMedia = hasMedia,
            summary = summary
        )
    }
    val campaign = estimate.appliedCampaign ?: estimate.candidateCampaign ?: summary.primary_campaign ?: return
    val mulText = EnergyBoostCacheStore.formatMultiplier(campaign.multiplier)
    val isQualified = estimate.appliedCampaign != null
    val isExhausted = estimate.hintReason == EnergyBoostCacheStore.REASON_DAILY_LIMIT_REACHED

    val borderColor = when {
        isQualified -> appColors.neonGreen.copy(alpha = 0.55f)
        isExhausted -> appColors.textSecondary.copy(alpha = 0.28f)
        else -> Color(0xFFF59E0B).copy(alpha = 0.55f)
    }
    val gradientColors = when {
        isQualified -> listOf(
            appColors.neonGreen.copy(alpha = 0.14f),
            Color(0xFFF59E0B).copy(alpha = 0.10f)
        )
        isExhausted -> listOf(
            appColors.cardBg.copy(alpha = 0.6f),
            appColors.cardBg.copy(alpha = 0.4f)
        )
        else -> listOf(
            Color(0xFFF59E0B).copy(alpha = 0.16f),
            Color(0xFFEA580C).copy(alpha = 0.10f)
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(gradientColors))
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(text = "⚡", fontSize = 14.sp)
                Text(
                    text = campaign.name,
                    color = appColors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xFFF59E0B).copy(alpha = 0.20f),
                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f))
            ) {
                Text(
                    text = "🔥 ${mulText}× 能量",
                    color = Color(0xFFD97706),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }

        val statusText = when {
            isQualified ->
                "✨ 已达标！本篇预计获得 +${estimate.finalAmount} 🥚（基础 +${estimate.baseAmount} + 加赠 +${estimate.bonusAmount}）"
            estimate.hintReason == EnergyBoostCacheStore.REASON_NEED_MEDIA -> {
                val targetMedia = EnergyBoostCacheStore.ceilMultiply(30, campaign.multiplier)
                "📷 当前为纯文字（+${estimate.baseAmount} 🥚），添加图片/视频/录音即享 ${mulText}×（+${targetMedia} 🥚）"
            }
            estimate.hintReason == EnergyBoostCacheStore.REASON_NEED_MORE_CHARS ->
                "✍️ 有效正文 ${estimate.charCount}/${campaign.min_content_length} 字（贴纸不计字数），写够字数即触发 ${mulText}×！"
            isExhausted ->
                "🌙 今日该活动 ${campaign.daily_limit_per_user} 次加倍已用完，本篇按基础 +${estimate.baseAmount} 🥚 结算"
            else ->
                "⚡ 写新日记可享 ${mulText}× 能量（文字 +${campaign.text_preview_energy} / 图音视频 +${campaign.media_preview_energy}）"
        }

        Text(
            text = statusText,
            color = when {
                isQualified -> appColors.neonGreen
                isExhausted -> appColors.textSecondary
                else -> Color(0xFFD97706)
            },
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 16.sp,
            fontFamily = FontFamily.Monospace
        )

        val quotaText = if (campaign.daily_limit_per_user > 0) {
            val rem = EnergyBoostCacheStore.remainingCountOf(campaign) ?: 0
            "今日剩余 $rem/${campaign.daily_limit_per_user} 次"
        } else {
            "今日不限次数"
        }
        val scopeText = if (campaign.reward_scope == "DIARY_MEDIA_ONLY") "仅图文/音视频生效" else "全部新日记生效"
        Text(
            text = "$scopeText · $quotaText · 截止 ${campaign.end_time.replace('T', ' ').take(16)}",
            color = appColors.textSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

