package com.example.dinoroar.ui.ai.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.network.AiGoldenPhraseItemDto
import com.example.dinoroar.network.AiMaterialMatchItemDto
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.AiSearchViewModel
import com.example.dinoroar.ui.ai.MaterialSearchTab

/**
 * 查询结果来源通道徽标：清晰区分标签筛选、关键词速查（含原文命中数）与伙伴深度精选。
 */
@Composable
fun MaterialSearchModeBadge(
    searchKind: String,
    searchMode: String,
    companionName: String,
    matchCount: Int,
    rawMatchCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val isDeep = searchMode == AiSearchViewModel.MODE_DEEP
    val isTags = searchKind == MaterialSearchTab.TAGS.kind
    val accent = if (isDeep) appColors.neonGreen else appColors.neonBlue
    val icon = when {
        isDeep -> Icons.Default.SmartToy
        isTags -> Icons.Default.LocalOffer
        else -> Icons.AutoMirrored.Filled.MenuBook
    }
    val label = buildString {
        append(
            when {
                isDeep -> "${companionName}深度精选 · $matchCount 篇"
                isTags -> "标签筛选 · $matchCount 篇"
                else -> "关键词速查 · $matchCount 篇"
            }
        )
        if (rawMatchCount > 0) {
            append("（含 $rawMatchCount 篇原文）")
        }
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * 命中素材日记卡片：
 * - 已分析素材（analyzed）展示宝藏徽标、总结、推荐理由与标签；
 * - 未分析日记原文兜底命中（raw_diary）展示「📝 原文命中」琥珀徽标与上下文摘录，不展示虚假评级。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaterialMatchCard(
    item: AiMaterialMatchItemDto,
    companionName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val isRawDiary = item.sourceType == "raw_diary"
    val amberInk = if (appColors.isDark) appColors.neonAmber else Color(0xFFB45309)
    val borderAccent = if (isRawDiary) appColors.neonAmber else appColors.neonBlue

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = appColors.cardBg),
        border = BorderStroke(1.dp, borderAccent.copy(alpha = if (isRawDiary) 0.34f else 0.22f)),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.title.ifBlank { item.incidentDate },
                    color = appColors.textPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (isRawDiary) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = appColors.neonAmber.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, appColors.neonAmber.copy(alpha = 0.38f))
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = amberInk,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "📝 原文命中",
                                color = amberInk,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else if (item.richnessGrade == "TREASURE") {
                    Surface(shape = RoundedCornerShape(999.dp), color = appColors.neonAmber.copy(alpha = 0.14f)) {
                        Text(
                            text = "💎 宝藏素材",
                            color = amberInk,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(text = item.incidentDate, color = Color.Gray, fontSize = 11.sp)

            if (item.matchedTerms.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "命中：",
                        color = appColors.textSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        item.matchedTerms.forEach { term ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = appColors.neonGreen.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = term,
                                    color = appColors.neonGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (isRawDiary) {
                val snippet = item.excerpt.ifBlank { item.eventSummary }
                if (snippet.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = appColors.neonAmber.copy(alpha = 0.08f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = snippet,
                            color = appColors.textPrimary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
                Text(
                    text = "这篇日记尚未完成深度整理，点击可查看全文",
                    color = appColors.textSecondary,
                    fontSize = 11.5.sp
                )
            } else {
                if (item.eventSummary.isNotBlank()) {
                    Text(text = item.eventSummary, color = appColors.textPrimary, fontSize = 13.sp, lineHeight = 19.sp)
                }
                if (item.reason.isNotBlank()) {
                    Text(text = "🎯 ${companionName}推荐理由：${item.reason}", color = appColors.neonGreen, fontSize = 12.5.sp, lineHeight = 18.sp)
                }
                if (item.suggestedSection.isNotBlank()) {
                    Text(text = "📌 建议放在：${item.suggestedSection}", color = appColors.neonBlue, fontSize = 12.sp)
                }
                if (item.skipFluff.isNotBlank()) {
                    Text(text = "✂️ 可跳过流水账：${item.skipFluff}", color = appColors.textSecondary, fontSize = 12.sp)
                }
                if (item.emotionArcs.isNotEmpty() || item.themes.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        (item.emotionArcs + item.themes).take(5).forEach { tag ->
                            Surface(shape = RoundedCornerShape(999.dp), color = Color.Gray.copy(alpha = 0.16f)) {
                                Text(
                                    text = tag,
                                    color = appColors.textSecondary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 命中日记关联的好词好句汇总卡片：
 * 明确标注归属原日记、区分「我的原句」与「伙伴示范」，展示用法说明并支持复制与点击直达原日记。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaterialRelatedPhrasesCard(
    phrases: List<AiGoldenPhraseItemDto>,
    matchTitleByUuid: Map<String, String>,
    companionName: String,
    onOpenDiary: (String) -> Unit,
    onCopyPhrase: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val clipboard = LocalClipboardManager.current

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = appColors.cardBg),
        border = BorderStroke(1.dp, appColors.neonBlue.copy(alpha = 0.3f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "✨ 以上日记里的好词好句",
                    color = appColors.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "来自上方命中日记的摘录与润色示范，点卡片可打开原日记",
                    color = appColors.textSecondary,
                    fontSize = 11.5.sp
                )
            }

            phrases.forEach { gp ->
                val isOriginal = gp.sourceType == "child_original"
                val roleAccent = if (isOriginal) appColors.neonBlue else appColors.neonGreen
                val roleLabel = if (isOriginal) "✍️ 我的原句" else "💡 ${companionName}示范"
                val sourceTitle = matchTitleByUuid[gp.logUuid]?.takeIf { it.isNotBlank() } ?: "对应日记"

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = appColors.darkBg.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, roleAccent.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpenDiary(gp.logUuid) }
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = roleAccent.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = roleLabel,
                                        color = roleAccent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                                if (gp.category.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = Color.Gray.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = gp.category,
                                            color = appColors.textSecondary,
                                            fontSize = 10.5.sp,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = appColors.neonBlue.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        clipboard.setText(AnnotatedString(gp.phrase))
                                        onCopyPhrase("已复制好词好句")
                                    }
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "复制",
                                        tint = appColors.neonBlue,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "复制",
                                        color = appColors.neonBlue,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Text(
                            text = "“${gp.phrase}”",
                            color = appColors.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 19.sp
                        )

                        if (gp.explanation.isNotBlank()) {
                            Text(
                                text = gp.explanation,
                                color = appColors.textSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }

                        Text(
                            text = "📖 出自《$sourceTitle》 · 点击看原日记 ›",
                            color = appColors.neonBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
