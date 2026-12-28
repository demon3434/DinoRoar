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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.dinoroar.ui.ai.TagCategoryFilter
import com.example.dinoroar.ui.ai.TagSortMode
import com.example.dinoroar.ui.common.voice.VoiceEnabledBottomSheetOverlay
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController
import com.example.dinoroar.utils.PinyinUtils
import kotlinx.coroutines.launch

private data class TagBucketEntry(
    val category: TagCategoryFilter,
    val dto: AiMaterialFacetItemDto,
    val pinyinAbbr: String,
    val letter: String
)

private fun resolveTagLetter(abbr: String): String {
    val first = abbr.firstOrNull()?.uppercaseChar() ?: return "#"
    return if (first in 'A'..'Z') first.toString() else "#"
}

/**
 * 数百个海量标签全量索引抽屉：
 * - 直接复用同窗 VoiceEnabledBottomSheetOverlay（自带避让 IME 的语音灵动岛，打开即支持语音说标签名秒定位）；
 * - 复用 PinyinUtils.getAbbreviation 支持中文子串与拼音首字母缩写过滤；
 * - 提供 5 维分类切换、「🔥 热门 / A~Z」双排序及 A~Z 快捷字母跳转条，底部预留 88.dp 避让语音胶囊。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaterialTagBrowserSheet(
    visible: Boolean,
    facets: AiMaterialFacetsResponseDto?,
    hasSelected: Boolean,
    tagFilterQuery: String,
    categoryFilter: TagCategoryFilter,
    sortMode: TagSortMode,
    onFilterQueryChange: (String) -> Unit,
    onCategoryChange: (TagCategoryFilter) -> Unit,
    onSortModeChange: (TagSortMode) -> Unit,
    onToggleTag: (TagCategoryFilter, String) -> Unit,
    onDismiss: () -> Unit
) {
    val appColors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val voiceController = rememberSingleFieldVoiceController(
        label = "说标签名",
        isSearchField = true
    ) { spoken ->
        onFilterQueryChange(spoken)
    }

    val allEntries = remember(facets) {
        buildList {
            fun addGroup(cat: TagCategoryFilter, items: List<AiMaterialFacetItemDto>) {
                items.forEach { dto ->
                    val abbr = PinyinUtils.getAbbreviation(dto.tag)
                    add(TagBucketEntry(cat, dto, abbr, resolveTagLetter(abbr)))
                }
            }
            facets?.let {
                addGroup(TagCategoryFilter.EMOTION, it.emotionArcs)
                addGroup(TagCategoryFilter.THEME, it.themes)
                addGroup(TagCategoryFilter.SCENE, it.scenes)
                addGroup(TagCategoryFilter.CHARACTER, it.characters)
                addGroup(TagCategoryFilter.KEYWORD, it.keywords)
            }
        }
    }

    val filteredEntries = remember(allEntries, categoryFilter, tagFilterQuery) {
        val q = tagFilterQuery.trim().lowercase()
        val qUpper = tagFilterQuery.trim().uppercase()
        allEntries.filter { entry ->
            (categoryFilter == TagCategoryFilter.ALL || entry.category == categoryFilter) &&
                (q.isEmpty() || entry.dto.tag.lowercase().contains(q) || entry.pinyinAbbr.contains(qUpper))
        }
    }

    val alphaSections = remember(filteredEntries) {
        filteredEntries
            .groupBy { it.letter }
            .toSortedMap(compareBy { if (it == "#") "{" else it })
            .map { (letter, list) -> letter to list.sortedBy { it.pinyinAbbr + it.dto.tag } }
    }

    val hotSections = remember(filteredEntries) {
        val order = listOf(
            TagCategoryFilter.EMOTION to "情绪弧线",
            TagCategoryFilter.THEME to "题材方向",
            TagCategoryFilter.SCENE to "场景地点",
            TagCategoryFilter.CHARACTER to "人物角色",
            TagCategoryFilter.KEYWORD to "主题关键词"
        )
        order.mapNotNull { (cat, title) ->
            val list = filteredEntries
                .filter { it.category == cat }
                .sortedWith(compareByDescending<TagBucketEntry> { it.dto.selected }.thenByDescending { it.dto.matchedCount }.thenByDescending { it.dto.count })
            if (list.isEmpty()) null else title to list
        }
    }

    val sectionIndexMap = remember(sortMode, alphaSections) {
        if (sortMode != TagSortMode.ALPHA) emptyMap()
        else alphaSections.mapIndexed { idx, pair -> pair.first to idx }.toMap()
    }

    VoiceEnabledBottomSheetOverlay(
        visible = visible,
        onDismiss = onDismiss,
        voiceController = voiceController,
        maxTopGap = 56.dp,
        containerColor = appColors.darkBg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "🏷️ 全部标签（${facets?.totalTagCount ?: 0}）",
                    color = appColors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.5.sp
                )
                Button(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = appColors.neonGreen,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "查看 ${facets?.filteredCount ?: 0} 篇",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            OutlinedTextField(
                value = tagFilterQuery,
                onValueChange = onFilterQueryChange,
                placeholder = { Text("输入中文、拼音首字母或点右下角说话", fontSize = 12.5.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (tagFilterQuery.isNotEmpty()) {
                        IconButton(onClick = { onFilterQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "清空", modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(TagCategoryFilter.entries) { cat ->
                        val active = categoryFilter == cat
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) appColors.neonBlue.copy(alpha = 0.16f) else Color.Transparent,
                            border = BorderStroke(1.dp, if (active) appColors.neonBlue.copy(alpha = 0.5f) else Color.Gray.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onCategoryChange(cat) }
                        ) {
                            Text(
                                text = cat.label,
                                color = if (active) appColors.neonBlue else appColors.textSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = appColors.cardBg,
                    border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            onSortModeChange(if (sortMode == TagSortMode.HOT) TagSortMode.ALPHA else TagSortMode.HOT)
                        }
                ) {
                    Text(
                        text = if (sortMode == TagSortMode.HOT) "🔥 热门" else "A~Z",
                        color = appColors.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            if (sortMode == TagSortMode.ALPHA && alphaSections.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(alphaSections.map { it.first }) { letter ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = appColors.cardBg,
                            border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.22f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    sectionIndexMap[letter]?.let { idx ->
                                        scope.launch { listState.animateScrollToItem(idx) }
                                    }
                                }
                        ) {
                            Text(
                                text = letter,
                                color = appColors.neonBlue,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            val sections = if (sortMode == TagSortMode.ALPHA) alphaSections else hotSections
            if (sections.isEmpty()) {
                Text(
                    text = "没有找到匹配的标签，换个词或清空筛选试试吧！",
                    color = appColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 24.dp, horizontal = 8.dp)
                )
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(sections, key = { it.first }) { (title, itemsList) ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "$title（${itemsList.size}）",
                                color = appColors.textSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                itemsList.forEach { entry ->
                                    val accent = when (entry.category) {
                                        TagCategoryFilter.EMOTION -> appColors.neonBlue
                                        TagCategoryFilter.THEME -> appColors.neonGreen
                                        else -> appColors.neonGreen
                                    }
                                    MaterialFacetChip(
                                        dto = entry.dto,
                                        hasSelected = hasSelected,
                                        accent = accent,
                                        onClick = { onToggleTag(entry.category, entry.dto.tag) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

