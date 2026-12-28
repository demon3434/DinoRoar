package com.example.dinoroar.ui.ai.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.EnrichedGoldenPhrase
import com.example.dinoroar.ui.ai.GoldenPhraseDiaryGroup
import com.example.dinoroar.ui.ai.GoldenPhraseFilterEngine

/**
 * 按原日记归组卡片：同一篇日记的多条摘录收敛在一张日记卡内展示（自 GoldenPhraseCardComponents 拆出）。
 */
@Composable
fun GoldenPhraseDiaryGroupCard(
    group: GoldenPhraseDiaryGroup,
    companionName: String,
    selectedCategory: String,
    onOpenDiary: (String) -> Unit,
    onToggleCategory: (String) -> Unit,
    onToggleFavorite: (EnrichedGoldenPhrase) -> Unit,
    onCopy: (String) -> Unit,
    onRequestRemove: (EnrichedGoldenPhrase) -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val highlightBg = appColors.neonAmber.copy(alpha = if (appColors.isDark) 0.34f else 0.28f)
    val amberInk = if (appColors.isDark) appColors.neonAmber else Color(0xFFB45309)

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = appColors.cardBg),
        border = BorderStroke(1.dp, appColors.neonBlue.copy(alpha = 0.24f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onOpenDiary(group.logUuid) }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "📖 《${group.diaryTitle}》",
                        color = appColors.textPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val meta = buildString {
                        append(group.incidentDate)
                        if (group.tags.isNotEmpty()) append(" · ").append(group.tags.joinToString("/"))
                        append(" · 共 ${group.items.size} 条")
                    }
                    Text(text = meta, color = appColors.textSecondary, fontSize = 11.5.sp)
                }
                Text("查看 ›", color = appColors.neonBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            group.items.forEach { item ->
                HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.14f))
                val isMine = item.entity.sourceType == "child_original"
                val accent = if (isMine) appColors.neonGreen else appColors.neonBlue
                val catIcon = GoldenPhraseFilterEngine.categoryIcon(item.canonicalCategory)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (isMine) "✍️ 原句" else "💡 ${companionName}示范",
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "$catIcon ${item.canonicalCategory}",
                                color = if (selectedCategory == item.canonicalCategory) appColors.neonBlue else appColors.textSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onToggleCategory(item.canonicalCategory) }
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onToggleFavorite(item) }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    imageVector = if (item.entity.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                    contentDescription = "收藏",
                                    tint = if (item.entity.isFavorite) amberInk else appColors.textSecondary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            IconButton(onClick = { onCopy(item.entity.phrase) }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "复制",
                                    tint = appColors.neonBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            IconButton(onClick = { onRequestRemove(item) }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "移出",
                                    tint = appColors.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = buildHighlightedPhraseText("“${item.entity.phrase}”", item.matchedTerms, highlightBg),
                        color = appColors.textPrimary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                    if (item.entity.explanation.isNotBlank()) {
                        Text(
                            text = buildHighlightedPhraseText("💡 ${item.entity.explanation}", item.matchedTerms, highlightBg),
                            color = appColors.textSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
        }
    }
}

