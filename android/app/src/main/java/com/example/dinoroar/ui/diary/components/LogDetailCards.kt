package com.example.dinoroar.ui.diary.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.utils.DateUtils

/**
 * 日记详情页基础展示卡片（从 LogDetailScreen 拆出，确保单文件严格 ≤ 500 行）。
 */
@Composable
internal fun LogDetailTimestamps(incidentDate: String, updatedAt: String, version: Int) {
    val incidentDateFormatted = DateUtils.formatLogDateTime(incidentDate)
    val updatedAtFormatted = DateUtils.formatLogDateTime(updatedAt)
    val incidentDateObj = DateUtils.parseLogDate(incidentDate)
    val updatedAtObj = DateUtils.parseLogDate(updatedAt)
    val isEdited = version > 1 &&
        incidentDateObj != null &&
        updatedAtObj != null &&
        (updatedAtObj.time - incidentDateObj.time > 10000L)

    Column {
        Text(
            text = "写于：$incidentDateFormatted",
            color = Color.Gray,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace
        )
        if (isEdited) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "改于：$updatedAtFormatted",
                color = Color.Gray,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
internal fun LogDetailMoodCard(
    dinoResId: Int,
    dinoMood: String,
    dinoName: String,
    moodTip: String?,
    cardBg: Color,
    neonGreen: Color,
    neonAmber: Color,
    textSecondary: Color
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color.Gray.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Image(
                painter = painterResource(id = dinoResId),
                contentDescription = dinoName,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.1f)),
                contentScale = ContentScale.Crop
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = neonGreen, fontWeight = FontWeight.Bold)) {
                            append(dinoMood)
                        }
                        append(" ")
                        withStyle(SpanStyle(color = neonAmber, fontWeight = FontWeight.Bold)) {
                            append(dinoName)
                        }
                    },
                    fontSize = 16.sp,
                    fontFamily = FontFamily.Monospace
                )
                if (!moodTip.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = moodTip,
                        color = textSecondary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun LogDetailOwnThoughtsBox(
    ownThoughts: String,
    neonGreen: Color,
    textPrimary: Color
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
            .border(1.dp, neonGreen.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Column {
            Text(
                text = "💡 我的悄悄话:",
                color = neonGreen,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(6.dp))
            val thoughtsParagraphs = ownThoughts.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                thoughtsParagraphs.forEach { tParagraph ->
                    Text(
                        text = "\u3000\u3000$tParagraph",
                        color = textPrimary,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 20.sp
                    )
                }
            }
        }
    }
}

