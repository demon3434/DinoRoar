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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.network.AiMaterialFacetItemDto
import com.example.dinoroar.network.AiMaterialFacetsResponseDto
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.SelectedFacetTags
import com.example.dinoroar.ui.ai.TagCategoryFilter

/**
 * 「按标签找」轻盈主面板：
 * - 已选标签条（点 × 取消或一键清空）；
 * - 搜索触发条「在 N 个标签中查找」点击展开全量标签索引抽屉；
 * - 紧凑横滑高频条（情绪 / 题材 / 热门场景与人物词），不让数百标签霸屏。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaterialTagFilterPane(
    facets: AiMaterialFacetsResponseDto?,
    selectedTags: SelectedFacetTags,
    isLoadingFacets: Boolean,
    onToggleTag: (TagCategoryFilter, String) -> Unit,
    onClearAll: () -> Unit,
    onOpenBrowser: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val totalTags = facets?.totalTagCount ?: 0
    val hasSelected = !selectedTags.isEmpty

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (totalTags == 0 && !hasSelected) {
            if (!isLoadingFacets) {
                Text(
                    text = "目前还没有已整理好的标签哦～可以先切到「🔎 搜关键词」直接找日记原文！",
                    color = appColors.textSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            }
            return
        }

        if (hasSelected) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                selectedTags.allEntries().forEach { (cat, tag) ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = appColors.neonGreen.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, appColors.neonGreen.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onToggleTag(cat, tag) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(tag, color = appColors.neonGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Icon(Icons.Default.Close, contentDescription = "移除", tint = appColors.neonGreen, modifier = Modifier.size(13.dp))
                        }
                    }
                }
                Text(
                    text = "清空",
                    color = appColors.neonRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onClearAll)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = appColors.cardBg,
            border = BorderStroke(1.dp, appColors.neonBlue.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenBrowser)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = appColors.neonBlue, modifier = Modifier.size(17.dp))
                    Text(
                        text = "在 $totalTags 个标签中查找（支持拼音/语音）",
                        color = appColors.textSecondary,
                        fontSize = 12.5.sp
                    )
                }
                Surface(shape = RoundedCornerShape(999.dp), color = appColors.neonBlue.copy(alpha = 0.14f)) {
                    Text(
                        text = "全部标签",
                        color = appColors.neonBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }

        val emotions = facets?.emotionArcs.orEmpty().take(8)
        if (emotions.isNotEmpty()) {
            FacetQuickStrip(
                label = "情绪",
                items = emotions.map { TagCategoryFilter.EMOTION to it },
                hasSelected = hasSelected,
                accent = appColors.neonBlue,
                onToggle = onToggleTag
            )
        }
        val themes = facets?.themes.orEmpty().take(8)
        if (themes.isNotEmpty()) {
            FacetQuickStrip(
                label = "题材",
                items = themes.map { TagCategoryFilter.THEME to it },
                hasSelected = hasSelected,
                accent = appColors.neonGreen,
                onToggle = onToggleTag
            )
        }
        val hotMix = buildList {
            facets?.scenes.orEmpty().take(4).forEach { add(TagCategoryFilter.SCENE to it) }
            facets?.characters.orEmpty().take(3).forEach { add(TagCategoryFilter.CHARACTER to it) }
            facets?.keywords.orEmpty().take(6).forEach { add(TagCategoryFilter.KEYWORD to it) }
        }
        if (hotMix.isNotEmpty()) {
            FacetQuickStrip(
                label = "热门",
                items = hotMix,
                hasSelected = hasSelected,
                accent = appColors.neonGreen,
                onToggle = onToggleTag
            )
        }
    }
}

@Composable
private fun FacetQuickStrip(
    label: String,
    items: List<Pair<TagCategoryFilter, AiMaterialFacetItemDto>>,
    hasSelected: Boolean,
    accent: Color,
    onToggle: (TagCategoryFilter, String) -> Unit
) {
    val appColors = LocalAppColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = label, color = appColors.textSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            contentPadding = PaddingValues(vertical = 1.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(items, key = { "${it.first.key}_${it.second.tag}" }) { (cat, dto) ->
                MaterialFacetChip(
                    dto = dto,
                    hasSelected = hasSelected,
                    accent = accent,
                    onClick = { onToggle(cat, dto.tag) }
                )
            }
        }
    }
}

@Composable
internal fun MaterialFacetChip(
    dto: AiMaterialFacetItemDto,
    hasSelected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current
    val shownCount = if (hasSelected) dto.matchedCount else dto.count
    val enabled = dto.selected || shownCount > 0
    val bgColor = when {
        dto.selected -> accent.copy(alpha = 0.16f)
        enabled -> appColors.cardBg
        else -> Color.Gray.copy(alpha = 0.07f)
    }
    val borderColor = when {
        dto.selected -> accent.copy(alpha = 0.6f)
        enabled -> Color.Gray.copy(alpha = 0.25f)
        else -> Color.Gray.copy(alpha = 0.14f)
    }
    val txtColor = when {
        dto.selected -> accent
        enabled -> appColors.textPrimary
        else -> Color.Gray.copy(alpha = 0.45f)
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(dto.tag, color = txtColor, fontSize = 12.sp, fontWeight = if (dto.selected) FontWeight.Bold else FontWeight.Medium)
            Text(shownCount.toString(), color = txtColor.copy(alpha = 0.72f), fontSize = 10.5.sp)
        }
    }
}

