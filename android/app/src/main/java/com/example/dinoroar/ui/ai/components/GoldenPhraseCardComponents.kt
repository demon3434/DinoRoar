package com.example.dinoroar.ui.ai.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.EnrichedGoldenPhrase
import com.example.dinoroar.ui.ai.GoldenPhraseFilterEngine
import com.example.dinoroar.ui.ai.PhraseFacetsSummary
import com.example.dinoroar.ui.ai.PhraseFilterCriteria
import com.example.dinoroar.ui.ai.PhraseKindFilter
import com.example.dinoroar.ui.ai.PhraseSourceFilter

@Composable
internal fun buildHighlightedPhraseText(
    text: String,
    matchedTerms: List<String>,
    highlightBg: Color
): AnnotatedString {
    val ranges = GoldenPhraseFilterEngine.findHighlightRanges(text, matchedTerms)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        ranges.forEach { range ->
            addStyle(
                style = SpanStyle(background = highlightBg, fontWeight = FontWeight.Bold),
                start = range.first,
                end = (range.last + 1).coerceAtMost(text.length)
            )
        }
    }
}

/**
 * 顶部紧凑两行主筛选条（来源/精选 + 7 大受控写法主分类）与已选进阶条件提示条。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoldenPhrasePrimaryFilters(
    facets: PhraseFacetsSummary,
    criteria: PhraseFilterCriteria,
    companionName: String,
    onSelectSource: (PhraseSourceFilter) -> Unit,
    onToggleCategory: (String) -> Unit,
    onClearKind: () -> Unit,
    onClearTheme: () -> Unit,
    onClearEmotion: () -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val sourceDefs = listOf(
        Triple(PhraseSourceFilter.ALL, "全部 ${facets.totalAll}", appColors.neonGreen),
        Triple(PhraseSourceFilter.FAVORITE, "⭐ 收藏 ${facets.favoriteCount}", appColors.neonAmber),
        Triple(PhraseSourceFilter.CHILD_ORIGINAL, "✍️ 原句 ${facets.originalCount}", appColors.neonGreen),
        Triple(PhraseSourceFilter.COMPANION_SUGGESTED, "💡 ${companionName}示范 ${facets.suggestedCount}", appColors.neonBlue)
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            contentPadding = PaddingValues(vertical = 1.dp)
        ) {
            items(sourceDefs, key = { it.first.name }) { (src, label, accent) ->
                val selected = criteria.source == src
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) accent.copy(alpha = 0.16f) else appColors.cardBg,
                    border = BorderStroke(1.dp, if (selected) accent.copy(alpha = 0.65f) else appColors.textSecondary.copy(alpha = 0.22f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelectSource(src) }
                ) {
                    Text(
                        text = label,
                        color = if (selected) appColors.textPrimary else appColors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (facets.categories.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(vertical = 1.dp)
            ) {
                item(key = "cat_all") {
                    val selected = criteria.canonicalCategory.isBlank()
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) appColors.neonBlue.copy(alpha = 0.16f) else appColors.cardBg,
                        border = BorderStroke(
                            1.dp,
                            if (selected) appColors.neonBlue.copy(alpha = 0.55f) else appColors.textSecondary.copy(alpha = 0.22f)
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { if (!selected) onToggleCategory("") }
                    ) {
                        Text(
                            text = "全部写法",
                            color = if (selected) appColors.textPrimary else appColors.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                items(facets.categories, key = { "cat_${it.key}" }) { opt ->
                    val disabled = !opt.selected && opt.matchedCount == 0
                    val countNum = if (criteria.hasAnyFilter) opt.matchedCount else opt.count
                    val icon = GoldenPhraseFilterEngine.categoryIcon(opt.key)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (opt.selected) appColors.neonGreen.copy(alpha = 0.16f) else appColors.cardBg,
                        border = BorderStroke(
                            1.dp,
                            when {
                                opt.selected -> appColors.neonGreen.copy(alpha = 0.6f)
                                disabled -> appColors.textSecondary.copy(alpha = 0.12f)
                                else -> appColors.textSecondary.copy(alpha = 0.22f)
                            }
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = !disabled) { onToggleCategory(opt.key) }
                    ) {
                        Text(
                            text = "$icon ${opt.key} $countNum",
                            color = when {
                                opt.selected -> appColors.textPrimary
                                disabled -> appColors.textSecondary.copy(alpha = 0.4f)
                                else -> appColors.textSecondary
                            },
                            fontSize = 12.sp,
                            fontWeight = if (opt.selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        val hasExtra = criteria.kind != PhraseKindFilter.ALL ||
            criteria.theme.isNotBlank() ||
            criteria.emotionArc.isNotBlank() ||
            criteria.canonicalCategory.isNotBlank()
        if (hasExtra) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (criteria.canonicalCategory.isNotBlank()) {
                    ActiveMiniChip(criteria.canonicalCategory) { onToggleCategory(criteria.canonicalCategory) }
                }
                if (criteria.kind != PhraseKindFilter.ALL) {
                    ActiveMiniChip(criteria.kind.label, onClearKind)
                }
                if (criteria.theme.isNotBlank()) {
                    ActiveMiniChip("题材：${criteria.theme}", onClearTheme)
                }
                if (criteria.emotionArc.isNotBlank()) {
                    ActiveMiniChip("情绪：${criteria.emotionArc}", onClearEmotion)
                }
                Text(
                    text = "清空",
                    color = appColors.neonRed,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onClearAll)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun ActiveMiniChip(text: String, onRemove: () -> Unit) {
    val appColors = LocalAppColors.current
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = appColors.neonGreen.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, appColors.neonGreen.copy(alpha = 0.45f)),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onRemove)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(text, color = appColors.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Icon(Icons.Default.Close, contentDescription = "移除", tint = appColors.neonGreen, modifier = Modifier.size(12.dp))
        }
    }
}

/**
 * 单条好词好句卡片（支持高亮命中词、点分类反选、收藏、复制、移出确认与直达原日记）。
 */
@Composable
fun GoldenPhraseItemCard(
    item: EnrichedGoldenPhrase,
    companionName: String,
    isCategorySelected: Boolean,
    onOpenDiary: (String) -> Unit,
    onToggleCategory: (String) -> Unit,
    onToggleFavorite: (EnrichedGoldenPhrase) -> Unit,
    onCopy: (String) -> Unit,
    onRequestRemove: (EnrichedGoldenPhrase) -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val isMine = item.entity.sourceType == "child_original"
    val accent = if (isMine) appColors.neonGreen else appColors.neonBlue
    val catIcon = GoldenPhraseFilterEngine.categoryIcon(item.canonicalCategory)
    val highlightBg = appColors.neonAmber.copy(alpha = if (appColors.isDark) 0.34f else 0.28f)
    val amberInk = if (appColors.isDark) appColors.neonAmber else Color(0xFFB45309)

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = appColors.cardBg),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.24f)),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onOpenDiary(item.entity.logUuid) }
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(shape = RoundedCornerShape(999.dp), color = accent.copy(alpha = 0.14f)) {
                        Text(
                            text = if (isMine) "✍️ 我的原句" else "💡 ${companionName}示范",
                            color = accent,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isCategorySelected) appColors.neonBlue.copy(alpha = 0.2f) else Color.Gray.copy(alpha = 0.15f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onToggleCategory(item.canonicalCategory) }
                    ) {
                        Text(
                            text = "$catIcon ${item.canonicalCategory}",
                            color = if (isCategorySelected) appColors.neonBlue else appColors.textSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onToggleFavorite(item) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = if (item.entity.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = if (item.entity.isFavorite) "取消收藏" else "收藏",
                            tint = if (item.entity.isFavorite) amberInk else appColors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(onClick = { onRequestRemove(item) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "移出",
                            tint = appColors.textSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            Text(
                text = buildHighlightedPhraseText("“${item.entity.phrase}”", item.matchedTerms, highlightBg),
                color = appColors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 22.sp
            )

            if (item.entity.explanation.isNotBlank()) {
                Text(
                    text = buildHighlightedPhraseText("💡 ${item.entity.explanation}", item.matchedTerms, highlightBg),
                    color = appColors.textSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            }

            HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.14f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "📖 《${item.diaryTitle}》 · ${item.incidentDate}",
                    color = appColors.neonBlue,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = appColors.neonBlue.copy(alpha = 0.12f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onCopy(item.entity.phrase) }
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "复制", tint = appColors.neonBlue, modifier = Modifier.size(12.dp))
                        Text("复制", color = appColors.neonBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
