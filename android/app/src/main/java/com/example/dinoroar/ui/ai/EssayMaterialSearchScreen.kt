package com.example.dinoroar.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.components.MaterialHostStatusAction
import com.example.dinoroar.ui.ai.components.MaterialKeywordSearchPane
import com.example.dinoroar.ui.ai.components.MaterialMatchCard
import com.example.dinoroar.ui.ai.components.MaterialPromptSearchPane
import com.example.dinoroar.ui.ai.components.MaterialRelatedPhrasesCard
import com.example.dinoroar.ui.ai.components.MaterialSearchFloatingBubble
import com.example.dinoroar.ui.ai.components.MaterialSearchModeBadge
import com.example.dinoroar.ui.ai.components.MaterialTagBrowserSheet
import com.example.dinoroar.ui.ai.components.MaterialTagFilterPane
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController

/**
 * 孩子端三模式「素材淘金」检索页面：
 * - 🏷️ 按标签找：主界面隐藏语音胶囊，展开全量标签索引抽屉时经 VoiceEnabledBottomSheetOverlay 动态浮现语音搜索；
 * - 🔎 搜关键词：常驻紧凑语音胶囊（去尾部句号），纯关键词检索并兜底未分析日记原文；
 * - 🦕 作文要求：常驻语音胶囊（保留标点断句），支持 600 字长段命题描述交由伙伴深度精选；
 * - 同窗根 Box 挂载悬浮气泡与灵动岛，配合 .navigationBarsPadding().imePadding() 与底部 96.dp 留白防遮挡。
 */
@Composable
fun EssayMaterialSearchScreen(
    aiRepository: AiRepository,
    isOnline: Boolean,
    onOpenDrawer: () -> Unit,
    onNavigateToDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    isDrawerOpen: Boolean = false,
    viewModel: AiSearchViewModel = viewModel(factory = remember(aiRepository) { AiSearchViewModel.Factory(aiRepository) })
) {
    val appColors = LocalAppColors.current
    val focusManager = LocalFocusManager.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val keywordVoiceController = rememberSingleFieldVoiceController(
        label = "搜关键词",
        isSearchField = true
    ) { spokenText ->
        viewModel.updateKeywordQuery(spokenText)
    }

    val promptVoiceController = rememberSingleFieldVoiceController(
        label = "说出你的需求",
        isSearchField = false
    ) { spokenText ->
        viewModel.appendPromptVoiceText(spokenText)
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "🔍 ${uiState.companionName}素材淘金",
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
                        MaterialHostStatusAction(
                            companionName = uiState.companionName,
                            companionEnabled = uiState.companionEnabled,
                            hasCheckedHost = uiState.hasCheckedHost,
                            isOnline = isOnline,
                            aiSearchAvailable = uiState.aiSearchAvailable,
                            hostOnline = uiState.hostOnline,
                            hostLoaded = uiState.hostLoaded,
                            isRefreshing = uiState.isRefreshingHost,
                            onRefresh = { viewModel.refreshHostStatus(forceRefresh = true, showFeedbackBubble = true) }
                        )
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MaterialSearchModeTabs(
                    activeTab = uiState.activeTab,
                    onSelectTab = { tab ->
                        focusManager.clearFocus()
                        viewModel.selectTab(tab)
                    }
                )

                when (uiState.activeTab) {
                    MaterialSearchTab.TAGS -> MaterialTagFilterPane(
                        facets = uiState.facets,
                        selectedTags = uiState.selectedTags,
                        isLoadingFacets = uiState.isLoadingFacets,
                        onToggleTag = { cat, tag -> viewModel.toggleFacetTag(cat, tag, isOnline = isOnline) },
                        onClearAll = { viewModel.clearAllTags(isOnline = isOnline) },
                        onOpenBrowser = { viewModel.openTagBrowser() }
                    )

                    MaterialSearchTab.KEYWORD -> MaterialKeywordSearchPane(
                        query = uiState.keywordQuery,
                        isSearching = uiState.isSearching,
                        onQueryChange = { viewModel.updateKeywordQuery(it) },
                        onSubmit = {
                            focusManager.clearFocus()
                            viewModel.submitKeywordSearch(isOnline = isOnline)
                        },
                        onQuickChip = { chip ->
                            focusManager.clearFocus()
                            viewModel.submitKeywordSearch(isOnline = isOnline, overrideQuery = chip)
                        }
                    )

                    MaterialSearchTab.PROMPT -> MaterialPromptSearchPane(
                        companionName = uiState.companionName,
                        companionEnabled = uiState.companionEnabled,
                        promptQuery = uiState.promptQuery,
                        isOnline = isOnline,
                        deepAvailable = uiState.aiSearchAvailable,
                        unavailableHint = uiState.aiUnavailableHint,
                        isSearching = uiState.isSearching,
                        onPromptChange = { viewModel.updatePromptQuery(it) },
                        onSubmit = {
                            focusManager.clearFocus()
                            viewModel.submitPromptSearch(isOnline = isOnline)
                        },
                        onJumpTab = { target ->
                            focusManager.clearFocus()
                            viewModel.selectTab(target)
                        }
                    )
                }

                if (!uiState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = uiState.errorMessage!!,
                        color = appColors.neonRed,
                        fontSize = 12.5.sp
                    )
                }

                LazyColumn(
                    contentPadding = PaddingValues(top = 2.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val result = uiState.currentResult
                    if (result == null) {
                        item {
                            val guideText = when (uiState.activeTab) {
                                MaterialSearchTab.TAGS ->
                                    if (uiState.isLoadingFacets) "正在翻看你的素材标签…"
                                    else "点选上面的标签，或者点「全部标签」按分类/拼音秒定位哦～"
                                MaterialSearchTab.KEYWORD ->
                                    "输入关键词就能快速查找，没来得及整理的最新日记原文也能直接搜到！"
                                MaterialSearchTab.PROMPT ->
                                    "把你想找的素材需求告诉${uiState.companionName}，它会帮你挑出最贴题的素材并理好提纲～"
                            }
                            Text(
                                text = guideText,
                                color = appColors.textSecondary,
                                fontSize = 12.5.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                            )
                        }
                    } else {
                        item {
                            MaterialSearchModeBadge(
                                searchKind = result.searchKind,
                                searchMode = result.searchMode,
                                companionName = uiState.companionName,
                                matchCount = result.matches.size,
                                rawMatchCount = result.rawMatchCount
                            )
                        }

                        if (result.degraded && !result.degradedMessage.isNullOrBlank()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(appColors.cardBg, RoundedCornerShape(10.dp))
                                        .border(1.dp, appColors.neonAmber.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                        .padding(11.dp)
                                ) {
                                    Text(
                                        text = "💤 ${result.degradedMessage}",
                                        color = appColors.textPrimary,
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp
                                    )
                                }
                            }
                        }

                        if (result.outline.isNotEmpty() || result.writingTips.isNotBlank()) {
                            item {
                                Card(
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = appColors.cardBg),
                                    border = BorderStroke(1.dp, appColors.neonGreen.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(13.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "📝 ${uiState.companionName}理出的写作提纲",
                                            color = appColors.neonGreen,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        result.outline.forEachIndexed { idx, step ->
                                            Text(
                                                text = "${idx + 1}. $step",
                                                color = appColors.textPrimary,
                                                fontSize = 13.sp,
                                                lineHeight = 19.sp
                                            )
                                        }
                                        if (result.writingTips.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "💡 小窍门：${result.writingTips}",
                                                color = appColors.textSecondary,
                                                fontSize = 12.5.sp,
                                                lineHeight = 18.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (result.matches.isEmpty()) {
                            item {
                                Text(
                                    text = result.degradedMessage ?: "暂时没翻到匹配素材，试试换个关键词或少选几个标签吧～",
                                    color = appColors.textSecondary,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    modifier = Modifier.padding(vertical = 18.dp)
                                )
                            }
                        } else {
                            items(result.matches, key = { "${it.sourceType}:${it.logUuid}" }) { match ->
                                MaterialMatchCard(
                                    item = match,
                                    companionName = uiState.companionName,
                                    onClick = { onNavigateToDetail(match.logUuid) }
                                )
                            }
                        }

                        if (result.relatedPhrases.isNotEmpty()) {
                            item {
                                val matchTitleByUuid = remember(result.matches) {
                                    result.matches.associate { it.logUuid to it.title.ifBlank { it.incidentDate } }
                                }
                                MaterialRelatedPhrasesCard(
                                    phrases = result.relatedPhrases,
                                    matchTitleByUuid = matchTitleByUuid,
                                    companionName = uiState.companionName,
                                    onOpenDiary = onNavigateToDetail,
                                    onCopyPhrase = { viewModel.notifyCopied(it) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 海量标签全量索引抽屉（内部自带同窗 VoiceEnabledBottomSheetOverlay 动态语音胶囊）
        MaterialTagBrowserSheet(
            visible = uiState.isTagBrowserOpen && uiState.activeTab == MaterialSearchTab.TAGS,
            facets = uiState.facets,
            hasSelected = !uiState.selectedTags.isEmpty,
            tagFilterQuery = uiState.tagFilterQuery,
            categoryFilter = uiState.tagCategoryFilter,
            sortMode = uiState.tagSortMode,
            onFilterQueryChange = { viewModel.updateTagFilterQuery(it) },
            onCategoryChange = { viewModel.setTagCategoryFilter(it) },
            onSortModeChange = { viewModel.setTagSortMode(it) },
            onToggleTag = { cat, tag -> viewModel.toggleFacetTag(cat, tag, isOnline = isOnline) },
            onDismiss = { viewModel.closeTagBrowser() }
        )

        // 屏幕下方悬浮查询气泡（查询中进度 & 完成后耗时与篇数，避让右下角语音灵动岛）
        MaterialSearchFloatingBubble(
            bubble = uiState.bubble,
            onDismiss = { viewModel.dismissBubble() }
        )

        // 差异化常驻语音灵动岛：TAGS 主界面隐藏；KEYWORD 去句号；PROMPT 保留标点断句
        DinoVoiceIslandOverlay(
            controller = keywordVoiceController,
            visible = !isDrawerOpen && uiState.activeTab == MaterialSearchTab.KEYWORD
        )
        DinoVoiceIslandOverlay(
            controller = promptVoiceController,
            visible = !isDrawerOpen && uiState.activeTab == MaterialSearchTab.PROMPT
        )
    }
}

@Composable
private fun MaterialSearchModeTabs(
    activeTab: MaterialSearchTab,
    onSelectTab: (MaterialSearchTab) -> Unit
) {
    val appColors = LocalAppColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = appColors.cardBg,
        border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.22f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MaterialSearchTab.entries.forEach { tab ->
                val selected = activeTab == tab
                val accent = appColors.neonGreen
                val textColor = when {
                    selected && appColors.isDark -> accent
                    selected -> appColors.textPrimary
                    else -> appColors.textSecondary
                }
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = if (selected) accent.copy(alpha = 0.14f) else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.45f)) else null,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable { onSelectTab(tab) }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                    ) {
                        Text(
                            text = tab.label,
                            color = textColor,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
