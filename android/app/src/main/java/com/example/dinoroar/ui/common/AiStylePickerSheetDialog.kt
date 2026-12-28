package com.example.dinoroar.ui.common

import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.example.dinoroar.network.AiChildStatusDto
import com.example.dinoroar.network.AiChildTemplateOptionDto
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.LocalSttCoordinator
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController
import com.example.dinoroar.utils.PinyinUtils
import kotlinx.coroutines.launch

private data class StyleCategoryTab(
    val name: String,
    val icon: String,
    val count: Int
)

/**
 * 孩子端「🎨 挑选写作风格」独立底部半屏抽屉（适配任意数量模板与服务端动态分类）：
 * - 置顶「🎲 随机盲盒」独立横条；仅在孩子此前自选过风格时在顶栏显示「恢复默认」；
 * - 按服务端返回顺序与 `categoryIcon` 动态构建分类横向 Tab + 2 列作家书签卡片；
 * - 模板总数 `> 15` 时才渲染搜索框并同窗挂载语音灵动岛；`≤ 15` 套保持零输入框纯点选。
 */
@Composable
fun AiStylePickerSheetDialog(
    status: AiChildStatusDto,
    selected: StyleSelectionChoice,
    onSelect: (StyleSelectionChoice) -> Unit,
    onDismiss: () -> Unit,
    hideFollowDefault: Boolean = false
) {
    val appColors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val sttCoordinator = LocalSttCoordinator.current
    val templates = status.availableTemplates
    val showSearch = templates.size > 15

    var selectedCategory by remember { mutableStateOf("全部") }
    var searchQuery by remember { mutableStateOf("") }
    var previewSampleTpl by remember { mutableStateOf<AiChildTemplateOptionDto?>(null) }

    val voiceController = rememberSingleFieldVoiceController(
        label = "说作家名",
        isSearchField = true
    ) { spoken ->
        searchQuery = spoken
    }

    DisposableEffect(showSearch) {
        onDispose {
            if (showSearch) {
                scope.launch { sttCoordinator?.cancelSession() }
            }
        }
    }

    val categoryTabs = remember(templates) {
        val ordered = LinkedHashMap<String, Pair<String, Int>>()
        templates.forEach { tpl ->
            val cat = tpl.category.trim().ifBlank { "未分类" }
            val icon = tpl.categoryIcon.trim().ifBlank { DEFAULT_CATEGORY_ICON }
            val prev = ordered[cat]
            if (prev != null) {
                val mergedIcon = if (prev.first == DEFAULT_CATEGORY_ICON && icon != DEFAULT_CATEGORY_ICON) icon else prev.first
                ordered[cat] = mergedIcon to (prev.second + 1)
            } else {
                ordered[cat] = icon to 1
            }
        }
        buildList {
            add(StyleCategoryTab(name = "全部", icon = "", count = templates.size))
            ordered.forEach { (name, pair) ->
                add(StyleCategoryTab(name = name, icon = pair.first, count = pair.second))
            }
        }
    }

    val filteredTemplates = remember(templates, selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val qUpper = searchQuery.trim().uppercase()
        templates.filter { tpl ->
            val cat = tpl.category.trim().ifBlank { "未分类" }
            val matchCat = selectedCategory == "全部" || cat == selectedCategory
            if (!matchCat) return@filter false
            if (q.isEmpty()) return@filter true
            val hay = "${tpl.name} ${tpl.badgeLabel} $cat ${tpl.authorIntro}".lowercase()
            hay.contains(q) || PinyinUtils.getAbbreviation(tpl.name).contains(qUpper) ||
                PinyinUtils.getAbbreviation(tpl.badgeLabel).contains(qUpper)
        }
    }

    val hasChildOverride = !hideFollowDefault &&
        (selected.mode != "follow_default" || status.stylePreferenceSource == "child_memory")
    val isRandomActive = selected.mode == "random" ||
        (selected.mode == "follow_default" && status.activeTemplateMode == "random")

    val sheetBg = if (appColors.isDark) Color(0xFF111827) else appColors.darkBg
    val cardBg = if (appColors.isDark) Color(0xFF1F2937) else appColors.cardBg
    val accent = if (appColors.isDark) Color(0xFFFDE68A) else Color(0xFFB45309)
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.72f).dp

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { win ->
                WindowCompat.setDecorFitsSystemWindows(win, false)
                @Suppress("DEPRECATION")
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = 56.dp)
                    .navigationBarsPadding()
                    .imePadding(),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = sheetBg,
                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.30f)),
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxSheetHeight)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // 顶部拖拽条
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(38.dp)
                                    .height(4.dp)
                                    .background(appColors.textSecondary.copy(alpha = 0.35f), RoundedCornerShape(2.dp))
                            )
                        }

                        // 顶栏
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "🎨 挑选写作风格",
                                color = appColors.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (hasChildOverride) {
                                    TextButton(onClick = { onSelect(StyleSelectionChoice("follow_default", null)) }) {
                                        Text("恢复默认", color = appColors.textSecondary, fontSize = 12.5.sp)
                                    }
                                }
                                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "关闭", tint = appColors.textSecondary)
                                }
                            }
                        }

                        // 置顶随机盲盒横条
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isRandomActive) Color(0xFFF59E0B).copy(alpha = 0.22f)
                                    else Color(0xFFF59E0B).copy(alpha = 0.10f)
                                )
                                .border(
                                    width = if (isRandomActive) 1.5.dp else 1.dp,
                                    color = if (isRandomActive) Color(0xFFFBBF24) else Color(0xFFF59E0B).copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onSelect(StyleSelectionChoice("random", null)) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "🎲 随机盲盒",
                                    color = accent,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "每次换一位新作家，猜猜这次是谁？",
                                    color = appColors.textSecondary,
                                    fontSize = 11.5.sp
                                )
                            }
                            if (isRandomActive) {
                                Text(
                                    text = "✓ 使用中",
                                    color = accent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // 模板超过 15 套时自动展开搜索框（并接入同窗语音灵动岛）
                        if (showSearch) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("搜作家名、风格特色或拼音首字母…", fontSize = 12.5.sp) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                trailingIcon = if (searchQuery.isNotBlank()) {
                                    {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Default.Close, contentDescription = "清空", modifier = Modifier.size(17.dp))
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // 横向动态分类 Tab（顺序与图标完全由服务端 DTO 驱动）
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(categoryTabs, key = { it.name }) { tab ->
                                val active = selectedCategory == tab.name
                                val label = if (tab.name == "全部") "全部 (${tab.count})" else "${tab.icon} ${tab.name} (${tab.count})"
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (active) Color(0xFFF59E0B).copy(alpha = 0.24f) else cardBg,
                                    border = BorderStroke(
                                        1.dp,
                                        if (active) Color(0xFFFBBF24) else appColors.textSecondary.copy(alpha = 0.22f)
                                    ),
                                    modifier = Modifier.clickable { selectedCategory = tab.name }
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) accent else appColors.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }

                        // 2 列可滚动书签卡片网格
                        if (filteredTemplates.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("没找到匹配的作家，换个关键词或分类试试吧", color = appColors.textSecondary, fontSize = 13.sp)
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = if (showSearch) 88.dp else 16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false)
                            ) {
                                items(filteredTemplates, key = { it.id }) { tpl ->
                                    val isSelected = selected.mode == "fixed" && selected.templateId == tpl.id
                                    StyleBookmarkCard(
                                        tpl = tpl,
                                        isSelected = isSelected,
                                        cardBg = cardBg,
                                        accent = accent,
                                        textPrimary = appColors.textPrimary,
                                        textSecondary = appColors.textSecondary,
                                        onPick = { onSelect(StyleSelectionChoice("fixed", tpl.id)) },
                                        onPreview = { previewSampleTpl = tpl }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 模板例句轻预览浮层（置于选风格前查看，绝不打断正文）
            previewSampleTpl?.let { tpl ->
                SamplePreviewOverlay(
                    tpl = tpl,
                    cardBg = cardBg,
                    accent = accent,
                    textPrimary = appColors.textPrimary,
                    textSecondary = appColors.textSecondary,
                    onPick = {
                        previewSampleTpl = null
                        onSelect(StyleSelectionChoice("fixed", tpl.id))
                    },
                    onDismiss = { previewSampleTpl = null }
                )
            }

            if (showSearch) {
                DinoVoiceIslandOverlay(
                    controller = voiceController,
                    visible = true,
                    idleBottomPadding = 14.dp,
                    idleEndPadding = 16.dp
                )
            }
        }
    }
}
