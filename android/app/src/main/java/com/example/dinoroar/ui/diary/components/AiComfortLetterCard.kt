package com.example.dinoroar.ui.diary.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.AppThemeColors

/**
 * 情绪熔断态「暖心回信」内容卡：
 * - 柔和暖色调视觉，纯共情接住情绪，不展示搞笑吐槽或写作评级；
 * - 仅在最底部保留极不起眼的低对比度折叠入口「▸ 顺便看看文字小建议」，未展开前不触发领奖提示。
 */
@Composable
internal fun AiComfortLetterContent(
    comfortLetter: String,
    suggestionCount: Int,
    hasAnyWritingAdvice: Boolean,
    isExpanded: Boolean,
    appColors: AppThemeColors,
    onToggleExpand: () -> Unit,
    expandedAdviceContent: @Composable () -> Unit
) {
    val isDark = appColors.isDark
    val letterBg = if (isDark) Color(0xFF3A2D1B).copy(alpha = 0.65f) else Color(0xFFFFFBEB)
    val letterBorder = if (isDark) Color(0xFFF59E0B).copy(alpha = 0.32f) else Color(0xFFFDE68A)
    val bodyInk = if (isDark) Color(0xFFFEF3C7) else Color(0xFF451A03)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(letterBg, RoundedCornerShape(12.dp))
            .border(1.dp, letterBorder, RoundedCornerShape(12.dp))
            .padding(14.dp)
    ) {
        Text(
            text = comfortLetter,
            color = bodyInk,
            fontSize = 14.5.sp,
            lineHeight = 23.sp
        )
    }

    if (hasAnyWritingAdvice) {
        HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.12f))
        val countHint = if (suggestionCount > 0) "（$suggestionCount 条）" else ""
        val arrow = if (isExpanded) "▾" else "▸"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggleExpand)
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Text(
                text = "$arrow 顺便看看文字小建议$countHint",
                color = appColors.textSecondary.copy(alpha = 0.72f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal
            )
        }
        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                expandedAdviceContent()
            }
        }
    }
}

