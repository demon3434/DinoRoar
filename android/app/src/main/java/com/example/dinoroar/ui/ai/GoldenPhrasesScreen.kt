package com.example.dinoroar.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.components.GoldenPhraseDiaryGroupCard
import com.example.dinoroar.ui.ai.components.GoldenPhraseFilterSheet
import com.example.dinoroar.ui.ai.components.GoldenPhraseItemCard
import com.example.dinoroar.ui.ai.components.GoldenPhraseLuckyDialog
import com.example.dinoroar.ui.ai.components.GoldenPhrasePrimaryFilters
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController

/**
 * 孩子端「好词好句本」页面（极简沉浸阅读态）：
 * - 顶栏常规配色配 `[🎲] [🎛️] [🔍]`（有进阶条件时 `🎛️` 亮小圆点）；
 * - 常规浏览态、进阶抽屉与灵感盲盒弹窗内均隐藏语音胶囊；
 *   仅点击 `🔍` 展开搜索框且所有弹层关闭时动态浮现 DinoVoiceIslandOverlay(isSearchField = true)；
 * - 同窗 Box + .navigationBarsPadding().imePadding() 与底部 96.dp 留白防遮挡。
 */
@Composable
fun GoldenPhrasesScreen(
    aiRepository: AiRepository,
    isOnline: Boolean,
    onOpenDrawer: () -> Unit,
    onNavigateToDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    isDrawerOpen: Boolean = false,
    viewModel: GoldenPhrasesViewModel = viewModel(factory = remember(aiRepository) { GoldenPhrasesViewModel.Factory(aiRepository) })
) {
    val appColors = LocalAppColors.current
    val clipboard = LocalClipboardManager.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(isOnline) {
        viewModel.syncIfOnline(isOnline)
    }

    val voiceController = rememberSingleFieldVoiceController(
        label = "搜好词好句",
        isSearchField = true
    ) { recognized ->
        viewModel.updateSearchQuery(recognized)
    }

    val copyAction: (String) -> Unit = { text ->
        clipboard.setText(AnnotatedString(text))
        viewModel.showFeedback("已复制好词好句")
    }

    val result = uiState.filteredResult
    val activeAdvCount = uiState.criteria.activeAdvCount
    val showVoiceIsland = uiState.isSearchExpanded &&
        !isDrawerOpen &&
        !uiState.isFilterSheetOpen &&
        !uiState.isLuckyOpen &&
        uiState.pendingRemoveItem == null

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "✨ 好词好句本",
                            color = appColors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onOpenDrawer) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = "打开菜单",
                                tint = appColors.textPrimary
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.openLuckyDialog() }) {
                            Icon(
                                imageVector = Icons.Default.CardGiftcard,
                                contentDescription = "灵感盲盒",
                                tint = if (appColors.isDark) appColors.neonAmber else androidx.compose.ui.graphics.Color(0xFFB45309)
                            )
                        }
                        Box {
                            IconButton(onClick = { viewModel.openFilterSheet() }) {
                                Icon(
                                    imageVector = Icons.Default.FilterAlt,
                                    contentDescription = "进阶筛选",
                                    tint = appColors.neonGreen
                                )
                            }
                            if (activeAdvCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = (-8).dp, y = 8.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(appColors.neonAmber)
                                )
                            }
                        }
                        IconButton(onClick = { viewModel.toggleSearchExpanded() }) {
                            Icon(
                                imageVector = if (uiState.isSearchExpanded) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "搜索",
                                tint = appColors.neonGreen
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = appColors.darkBg)
                )
            },
            containerColor = appColors.darkBg
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (uiState.isSearchExpanded) {
                    OutlinedTextField(
                        value = uiState.criteria.query,
                        onValueChange = { viewModel.updateSearchQuery(it) },
                        placeholder = { Text("搜词句、赏析、日记标题或近义词") },
                        trailingIcon = {
                            if (uiState.criteria.query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                    Icon(Icons.Default.Close, contentDescription = "清空搜索")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                GoldenPhrasePrimaryFilters(
                    facets = result.facets,
                    criteria = uiState.criteria,
                    companionName = uiState.companionName,
                    onSelectSource = { viewModel.setSourceFilter(it) },
                    onToggleCategory = { viewModel.toggleCategoryFilter(it) },
                    onClearKind = { viewModel.setKindFilter(PhraseKindFilter.ALL) },
                    onClearTheme = { viewModel.toggleThemeFilter(uiState.criteria.theme) },
                    onClearEmotion = { viewModel.toggleEmotionFilter(uiState.criteria.emotionArc) },
                    onClearAll = { viewModel.resetAllFilters() }
                )

                // 轻量状态与视图切换行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "共 ${result.visibleItems.size} 条 · ${uiState.criteria.sort.label}",
                        color = appColors.textSecondary,
                        fontSize = 12.sp
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = appColors.cardBg,
                        border = BorderStroke(1.dp, appColors.textSecondary.copy(alpha = 0.2f))
                    ) {
                        Row(modifier = Modifier.padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            PhraseViewMode.entries.forEach { mode ->
                                val selected = uiState.viewMode == mode
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (selected) appColors.neonGreen.copy(alpha = 0.18f) else appColors.cardBg,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { viewModel.setViewMode(mode) }
                                ) {
                                    Text(
                                        text = mode.label,
                                        color = if (selected) appColors.textPrimary else appColors.textSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (result.visibleItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when {
                                uiState.criteria.hasAnyFilter -> "没有找到符合当前条件的好词好句哦，试试放宽筛选或换个近义词吧～"
                                uiState.companionEnabled -> "还没有攒下好词好句，写完日记后${uiState.companionName}会帮你把闪光表达收集到这里～"
                                else -> "目前还没有已收录的好词好句哦～"
                            },
                            color = appColors.textSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(top = 2.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (uiState.viewMode == PhraseViewMode.GROUPED_BY_DIARY) {
                            items(result.groupedItems, key = { "grp_${it.logUuid}" }) { grp ->
                                GoldenPhraseDiaryGroupCard(
                                    group = grp,
                                    companionName = uiState.companionName,
                                    selectedCategory = uiState.criteria.canonicalCategory,
                                    onOpenDiary = onNavigateToDetail,
                                    onToggleCategory = { viewModel.toggleCategoryFilter(it) },
                                    onToggleFavorite = { viewModel.toggleFavorite(it, isOnline) },
                                    onCopy = copyAction,
                                    onRequestRemove = { viewModel.requestRemove(it) }
                                )
                            }
                        } else {
                            items(result.visibleItems, key = { it.entity.id }) { item ->
                                GoldenPhraseItemCard(
                                    item = item,
                                    companionName = uiState.companionName,
                                    isCategorySelected = uiState.criteria.canonicalCategory == item.canonicalCategory,
                                    onOpenDiary = onNavigateToDetail,
                                    onToggleCategory = { viewModel.toggleCategoryFilter(it) },
                                    onToggleFavorite = { viewModel.toggleFavorite(it, isOnline) },
                                    onCopy = copyAction,
                                    onRequestRemove = { viewModel.requestRemove(it) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 轻量反馈条（复制/收藏/移除/离线拦截提示）
        if (!uiState.feedbackBanner.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = appColors.cardBg,
                border = BorderStroke(1.dp, appColors.neonGreen.copy(alpha = 0.55f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = if (showVoiceIsland) 76.dp else 22.dp)
            ) {
                Text(
                    text = uiState.feedbackBanner!!,
                    color = appColors.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }
        }

        GoldenPhraseFilterSheet(
            visible = uiState.isFilterSheetOpen,
            facets = result.facets,
            criteria = uiState.criteria,
            viewMode = uiState.viewMode,
            matchedCount = result.visibleItems.size,
            onSelectKind = { viewModel.setKindFilter(it) },
            onToggleTheme = { viewModel.toggleThemeFilter(it) },
            onToggleEmotion = { viewModel.toggleEmotionFilter(it) },
            onSelectSort = { viewModel.setSortMode(it) },
            onSelectViewMode = { viewModel.setViewMode(it) },
            onResetAll = { viewModel.resetAllFilters() },
            onDismiss = { viewModel.closeFilterSheet() }
        )

        GoldenPhraseLuckyDialog(
            visible = uiState.isLuckyOpen,
            companionName = uiState.companionName,
            activePool = uiState.luckyPool,
            facets = result.facets,
            item = uiState.luckyItem,
            onSelectPool = { viewModel.selectLuckyPool(it) },
            onDrawNext = { viewModel.drawNextLucky() },
            onToggleFavorite = { viewModel.toggleFavorite(it, isOnline) },
            onCopy = copyAction,
            onOpenDiary = onNavigateToDetail,
            onDismiss = { viewModel.closeLuckyDialog() }
        )

        if (uiState.pendingRemoveItem != null) {
            AlertDialog(
                onDismissRequest = { viewModel.dismissRemoveDialog() },
                containerColor = appColors.cardBg,
                title = {
                    Text(
                        text = "移出好词好句本",
                        color = appColors.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = "确定将这条好词好句从本子里移出吗？移出后不会影响原日记正文哦。",
                        color = appColors.textSecondary,
                        lineHeight = 20.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.confirmRemove(isOnline) }) {
                        Text("确认移出", color = appColors.neonRed, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissRemoveDialog() }) {
                        Text("取消", color = appColors.textSecondary)
                    }
                }
            )
        }

        // 仅展开搜索框且所有抽屉/弹窗关闭时动态浮现语音灵动岛，收起立即隐藏并中止录音
        DinoVoiceIslandOverlay(
            controller = voiceController,
            visible = showVoiceIsland
        )
    }
}
