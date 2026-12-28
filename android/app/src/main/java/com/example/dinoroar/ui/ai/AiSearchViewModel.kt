package com.example.dinoroar.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.network.AiChildStatusDto
import com.example.dinoroar.network.AiMaterialFacetsResponseDto
import com.example.dinoroar.network.AiMaterialSearchResponseDto
import com.example.dinoroar.ui.common.voice.mergeFormVoiceText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

enum class MaterialSearchTab(val kind: String, val label: String) {
    TAGS("tags", "🏷️ 按标签找"),
    KEYWORD("keyword", "🔎 搜关键词"),
    PROMPT("prompt", "🦕 描述需求")
}

enum class TagCategoryFilter(val key: String, val label: String) {
    ALL("all", "全部"),
    EMOTION("emotion_arcs", "情绪"),
    THEME("themes", "题材"),
    SCENE("scenes", "场景"),
    CHARACTER("characters", "人物"),
    KEYWORD("keywords", "关键词")
}

enum class TagSortMode { HOT, ALPHA }

enum class SearchBubbleTone {
    LOADING_LOCAL,
    LOADING_DEEP,
    SUCCESS_LOCAL,
    SUCCESS_DEEP,
    INFO,
    ERROR
}

data class MaterialSearchBubbleState(
    val id: Long,
    val tone: SearchBubbleTone,
    val message: String,
    val isLoading: Boolean = false
)

data class SelectedFacetTags(
    val emotionArcs: List<String> = emptyList(),
    val themes: List<String> = emptyList(),
    val scenes: List<String> = emptyList(),
    val characters: List<String> = emptyList(),
    val keywords: List<String> = emptyList()
) {
    val isEmpty: Boolean
        get() = emotionArcs.isEmpty() && themes.isEmpty() && scenes.isEmpty() && characters.isEmpty() && keywords.isEmpty()

    fun allEntries(): List<Pair<TagCategoryFilter, String>> = buildList {
        emotionArcs.forEach { add(TagCategoryFilter.EMOTION to it) }
        themes.forEach { add(TagCategoryFilter.THEME to it) }
        scenes.forEach { add(TagCategoryFilter.SCENE to it) }
        characters.forEach { add(TagCategoryFilter.CHARACTER to it) }
        keywords.forEach { add(TagCategoryFilter.KEYWORD to it) }
    }

    fun toggled(category: TagCategoryFilter, tag: String): SelectedFacetTags {
        fun flip(list: List<String>): List<String> {
            val idx = list.indexOfFirst { it.equals(tag, ignoreCase = true) }
            return if (idx >= 0) list.filterIndexed { i, _ -> i != idx } else list + tag
        }
        return when (category) {
            TagCategoryFilter.EMOTION -> copy(emotionArcs = flip(emotionArcs))
            TagCategoryFilter.THEME -> copy(themes = flip(themes))
            TagCategoryFilter.SCENE -> copy(scenes = flip(scenes))
            TagCategoryFilter.CHARACTER -> copy(characters = flip(characters))
            TagCategoryFilter.KEYWORD -> copy(keywords = flip(keywords))
            TagCategoryFilter.ALL -> this
        }
    }
}

data class EssaySearchUiState(
    val activeTab: MaterialSearchTab = MaterialSearchTab.TAGS,
    val facets: AiMaterialFacetsResponseDto? = null,
    val isLoadingFacets: Boolean = false,
    val selectedTags: SelectedFacetTags = SelectedFacetTags(),
    val isTagBrowserOpen: Boolean = false,
    val tagFilterQuery: String = "",
    val tagCategoryFilter: TagCategoryFilter = TagCategoryFilter.ALL,
    val tagSortMode: TagSortMode = TagSortMode.HOT,
    val keywordQuery: String = "",
    val promptQuery: String = "",
    val activeSearchKind: String? = null,
    val tagsResult: AiMaterialSearchResponseDto? = null,
    val keywordResult: AiMaterialSearchResponseDto? = null,
    val promptResult: AiMaterialSearchResponseDto? = null,
    val errorMessage: String? = null,
    val bubble: MaterialSearchBubbleState? = null,
    val companionName: String = "小恐龙",
    val companionEnabled: Boolean = false,
    val aiSearchAvailable: Boolean = false,
    val hostOnline: Boolean = false,
    val hostLoaded: Boolean = false,
    val aiUnavailableHint: String? = null,
    val hasCheckedHost: Boolean = false,
    val isRefreshingHost: Boolean = false
) {
    val isSearching: Boolean get() = activeSearchKind != null
    val currentResult: AiMaterialSearchResponseDto?
        get() = when (activeTab) {
            MaterialSearchTab.TAGS -> tagsResult
            MaterialSearchTab.KEYWORD -> keywordResult
            MaterialSearchTab.PROMPT -> promptResult
        }
}

/**
 * 三模式素材淘金 ViewModel（按标签找 / 搜关键词 / 作文要求）：
 * 独立保管各模式输入草稿与结果，支持 5 维动态真实标签交集联动、原文兜底与差异化悬浮气泡。
 */
class AiSearchViewModel(
    private val aiRepository: AiRepository
) : ViewModel() {

    companion object {
        const val MODE_LOCAL = "local"
        const val MODE_DEEP = "ai"
        const val MAX_PROMPT_LENGTH = 600

        val KEYWORD_QUICK_CHIPS = listOf("坚持", "疲劳", "小猫", "朋友")
        val PROMPT_QUICK_EXAMPLES = listOf(
            "写一件心情跌宕起伏、让我印象深刻的故事",
            "写一次我克服困难、坚持到底的经历",
            "写一段温暖的亲情或友情小故事，需要细节描写"
        )

        internal fun formatDurationLabel(durationMs: Long): String {
            val safeMs = durationMs.coerceAtLeast(1L)
            return if (safeMs < 1000L) "${safeMs}ms" else "${String.format(Locale.US, "%.1f", safeMs / 1000.0)}秒"
        }

        internal fun buildSearchStartMessage(kind: String, companionName: String): String = when (kind) {
            MaterialSearchTab.PROMPT.kind -> "正在请${companionName}深度分析查询..."
            MaterialSearchTab.TAGS.kind -> "正在按所选标签快速筛选..."
            else -> "正在通过关键词快速查询..."
        }

        internal fun buildSearchDoneMessage(
            kind: String,
            effectiveMode: String,
            durationMs: Long,
            resultCount: Int,
            rawMatchCount: Int = 0
        ): String {
            val prefix = when (kind) {
                MaterialSearchTab.PROMPT.kind -> if (effectiveMode == MODE_DEEP) "深度精选完成" else "词库回退完成"
                MaterialSearchTab.TAGS.kind -> "标签筛选完成"
                else -> "关键词速查完成"
            }
            val rawSuffix = if (rawMatchCount > 0) "（含 $rawMatchCount 篇原文命中）" else ""
            return "$prefix · 耗时 ${formatDurationLabel(durationMs)} · 找到 ${resultCount} 篇$rawSuffix"
        }
    }

    private var searchJob: Job? = null
    private var hostRefreshJob: Job? = null
    private var bubbleDismissJob: Job? = null
    private var bubbleSeq: Long = 0L

    private val _uiState = MutableStateFlow(initialStateFromStatus(aiRepository.statusFlow.value))
    val uiState: StateFlow<EssaySearchUiState> = _uiState.asStateFlow()

    init {
        refreshHostStatus(forceRefresh = false, showFeedbackBubble = false)
        loadFacets()
    }

    private fun initialStateFromStatus(status: AiChildStatusDto?): EssaySearchUiState = EssaySearchUiState(
        companionName = status?.companionName?.takeIf { it.isNotBlank() } ?: "小恐龙",
        companionEnabled = status?.enabled == true,
        aiSearchAvailable = status?.aiSearchAvailable == true,
        hostOnline = status?.hostOnline == true,
        hostLoaded = status?.hostLoaded == true,
        aiUnavailableHint = status?.aiUnavailableHint,
        hasCheckedHost = status != null
    )

    private fun showBubble(
        tone: SearchBubbleTone,
        message: String,
        isLoading: Boolean = false,
        autoHideMs: Long? = 3500L
    ) {
        bubbleDismissJob?.cancel()
        val id = ++bubbleSeq
        _uiState.update { it.copy(bubble = MaterialSearchBubbleState(id, tone, message, isLoading)) }
        if (autoHideMs != null && autoHideMs > 0L) {
            bubbleDismissJob = viewModelScope.launch {
                delay(autoHideMs)
                _uiState.update { cur -> if (cur.bubble?.id == id) cur.copy(bubble = null) else cur }
            }
        }
    }

    fun dismissBubble() {
        bubbleDismissJob?.cancel()
        _uiState.update { it.copy(bubble = null) }
    }

    fun notifyCopied(message: String = "已复制好词好句") {
        showBubble(SearchBubbleTone.SUCCESS_LOCAL, message, autoHideMs = 2000L)
    }

    fun selectTab(tab: MaterialSearchTab) {
        _uiState.update { it.copy(activeTab = tab, errorMessage = null, isTagBrowserOpen = false) }
    }

    fun openTagBrowser() {
        _uiState.update { it.copy(isTagBrowserOpen = true) }
    }

    fun closeTagBrowser() {
        _uiState.update { it.copy(isTagBrowserOpen = false) }
    }

    fun updateTagFilterQuery(query: String) {
        _uiState.update { it.copy(tagFilterQuery = query) }
    }

    fun setTagCategoryFilter(filter: TagCategoryFilter) {
        _uiState.update { it.copy(tagCategoryFilter = filter) }
    }

    fun setTagSortMode(mode: TagSortMode) {
        _uiState.update { it.copy(tagSortMode = mode) }
    }

    fun updateKeywordQuery(next: String) {
        _uiState.update { it.copy(keywordQuery = next, errorMessage = null) }
    }

    fun updatePromptQuery(next: String) {
        _uiState.update { it.copy(promptQuery = next.take(MAX_PROMPT_LENGTH), errorMessage = null) }
    }

    fun appendPromptVoiceText(spoken: String) {
        _uiState.update {
            it.copy(
                promptQuery = mergeFormVoiceText(it.promptQuery, spoken, stripTrailingPeriod = false).take(MAX_PROMPT_LENGTH),
                errorMessage = null
            )
        }
    }

    fun refreshHostStatus(forceRefresh: Boolean = true, showFeedbackBubble: Boolean = false) {
        if (hostRefreshJob?.isActive == true) return
        _uiState.update { it.copy(isRefreshingHost = true) }
        hostRefreshJob = viewModelScope.launch {
            val status = aiRepository.refreshStatus(refreshHost = forceRefresh)
            _uiState.update { cur ->
                if (status != null) {
                    cur.copy(
                        companionName = status.companionName.ifBlank { cur.companionName },
                        companionEnabled = status.enabled,
                        aiSearchAvailable = status.aiSearchAvailable,
                        hostOnline = status.hostOnline,
                        hostLoaded = status.hostLoaded,
                        aiUnavailableHint = status.aiUnavailableHint,
                        hasCheckedHost = true,
                        isRefreshingHost = false
                    )
                } else {
                    cur.copy(
                        aiSearchAvailable = false, hostOnline = false, hostLoaded = false,
                        aiUnavailableHint = "${cur.companionName}暂时联系不上，可先用「按标签找」或「搜关键词」",
                        hasCheckedHost = true, isRefreshingHost = false
                    )
                }
            }
            if (showFeedbackBubble && _uiState.value.activeSearchKind == null) {
                val latest = _uiState.value
                when {
                    !latest.companionEnabled -> showBubble(SearchBubbleTone.INFO, latest.aiUnavailableHint ?: "当前账号暂未开启深度分析", autoHideMs = 2500L)
                    latest.aiSearchAvailable -> showBubble(SearchBubbleTone.SUCCESS_DEEP, "${latest.companionName}深度主机已在线", autoHideMs = 2500L)
                    else -> showBubble(SearchBubbleTone.INFO, latest.aiUnavailableHint ?: "${latest.companionName}当前离线打盹", autoHideMs = 2500L)
                }
            }
        }
    }

    fun loadFacets() {
        _uiState.update { it.copy(isLoadingFacets = true) }
        viewModelScope.launch {
            val sel = _uiState.value.selectedTags
            aiRepository.fetchMaterialFacets(
                selectedEmotionArcs = sel.emotionArcs,
                selectedThemes = sel.themes,
                selectedScenes = sel.scenes,
                selectedCharacters = sel.characters,
                selectedKeywords = sel.keywords,
                maxKeywords = 500
            ).onSuccess { f ->
                _uiState.update { it.copy(facets = f, isLoadingFacets = false) }
                if (f.totalMaterials > 0 && _uiState.value.tagsResult == null) {
                    runTagsSearch(isOnline = true, showBubbleOnStart = false)
                }
            }.onFailure {
                _uiState.update { it.copy(isLoadingFacets = false) }
            }
        }
    }

    fun toggleFacetTag(category: TagCategoryFilter, tag: String, isOnline: Boolean = true) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "当前处于离线状态，联网后才能筛选素材哦") }
            return
        }
        val nextSel = _uiState.value.selectedTags.toggled(category, tag)
        _uiState.update { it.copy(selectedTags = nextSel, errorMessage = null) }
        runTagsSearch(isOnline = true, showBubbleOnStart = true)
    }

    fun clearAllTags(isOnline: Boolean = true) {
        _uiState.update { it.copy(selectedTags = SelectedFacetTags(), errorMessage = null) }
        if (isOnline) runTagsSearch(isOnline = true, showBubbleOnStart = true)
    }

    fun runTagsSearch(isOnline: Boolean = true, showBubbleOnStart: Boolean = true) {
        if (!isOnline || searchJob?.isActive == true) return
        val cur = _uiState.value
        val sel = cur.selectedTags
        val startNs = System.nanoTime()
        if (showBubbleOnStart) {
            _uiState.update { it.copy(activeSearchKind = MaterialSearchTab.TAGS.kind, errorMessage = null) }
            showBubble(SearchBubbleTone.LOADING_LOCAL, buildSearchStartMessage(MaterialSearchTab.TAGS.kind, cur.companionName), isLoading = true, autoHideMs = null)
        }
        searchJob = viewModelScope.launch {
            aiRepository.searchMaterials(
                searchKind = MaterialSearchTab.TAGS.kind,
                emotionArcs = sel.emotionArcs,
                themes = sel.themes,
                scenes = sel.scenes,
                characters = sel.characters,
                keywords = sel.keywords,
                includeFacets = true,
                limit = 24
            ).onSuccess { resp ->
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                _uiState.update {
                    it.copy(
                        activeSearchKind = null,
                        tagsResult = resp,
                        facets = resp.facets ?: it.facets,
                        errorMessage = null
                    )
                }
                if (showBubbleOnStart) {
                    showBubble(
                        SearchBubbleTone.SUCCESS_LOCAL,
                        buildSearchDoneMessage(MaterialSearchTab.TAGS.kind, resp.searchMode, elapsedMs, resp.matches.size),
                        autoHideMs = 4000L
                    )
                }
            }.onFailure { err ->
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                _uiState.update { it.copy(activeSearchKind = null, errorMessage = "标签筛选失败：${err.message ?: "请稍后重试"}") }
                if (showBubbleOnStart) {
                    showBubble(SearchBubbleTone.ERROR, "查询未成功（耗时 ${formatDurationLabel(elapsedMs)}）", autoHideMs = 3500L)
                }
            }
        }
    }

    fun submitKeywordSearch(isOnline: Boolean = true, overrideQuery: String? = null) {
        if (searchJob?.isActive == true) return
        val q = (overrideQuery ?: _uiState.value.keywordQuery).trim()
        if (overrideQuery != null) _uiState.update { it.copy(keywordQuery = overrideQuery) }
        if (q.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "先输入关键词再搜索吧～") }
            return
        }
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "当前处于离线状态，联网后就能搜索啦") }
            return
        }
        val startNs = System.nanoTime()
        val companion = _uiState.value.companionName
        _uiState.update { it.copy(activeSearchKind = MaterialSearchTab.KEYWORD.kind, errorMessage = null) }
        showBubble(SearchBubbleTone.LOADING_LOCAL, buildSearchStartMessage(MaterialSearchTab.KEYWORD.kind, companion), isLoading = true, autoHideMs = null)
        searchJob = viewModelScope.launch {
            aiRepository.searchMaterials(
                query = q,
                searchKind = MaterialSearchTab.KEYWORD.kind,
                includeRawLogs = true,
                limit = 24
            ).onSuccess { resp ->
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                _uiState.update { it.copy(activeSearchKind = null, keywordResult = resp, errorMessage = null) }
                showBubble(
                    SearchBubbleTone.SUCCESS_LOCAL,
                    buildSearchDoneMessage(MaterialSearchTab.KEYWORD.kind, resp.searchMode, elapsedMs, resp.matches.size, resp.rawMatchCount),
                    autoHideMs = 4000L
                )
            }.onFailure { err ->
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                _uiState.update { it.copy(activeSearchKind = null, errorMessage = "搜索失败：${err.message ?: "请稍后重试"}") }
                showBubble(SearchBubbleTone.ERROR, "查询未成功（耗时 ${formatDurationLabel(elapsedMs)}）", autoHideMs = 3500L)
            }
        }
    }

    fun submitPromptSearch(isOnline: Boolean = true) {
        if (searchJob?.isActive == true) return
        val cur = _uiState.value
        val q = cur.promptQuery.trim()
        if (q.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "先描述一下你的需求吧～") }
            return
        }
        if (!isOnline || !cur.aiSearchAvailable) {
            _uiState.update {
                it.copy(errorMessage = cur.aiUnavailableHint ?: "当前暂不可用深度精选，可切到「按标签找」或「搜关键词」")
            }
            return
        }
        val startNs = System.nanoTime()
        _uiState.update { it.copy(activeSearchKind = MaterialSearchTab.PROMPT.kind, errorMessage = null) }
        showBubble(SearchBubbleTone.LOADING_DEEP, buildSearchStartMessage(MaterialSearchTab.PROMPT.kind, cur.companionName), isLoading = true, autoHideMs = null)
        searchJob = viewModelScope.launch {
            aiRepository.searchMaterials(query = q, searchKind = MaterialSearchTab.PROMPT.kind, limit = 8)
                .onSuccess { resp ->
                    val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    _uiState.update {
                        it.copy(
                            activeSearchKind = null,
                            promptResult = resp,
                            aiSearchAvailable = if (resp.hostOnline != null) resp.aiSearchAvailable else it.aiSearchAvailable,
                            hostOnline = resp.hostOnline ?: it.hostOnline,
                            hostLoaded = resp.hostLoaded ?: it.hostLoaded,
                            errorMessage = null
                        )
                    }
                    showBubble(
                        if (resp.searchMode == MODE_DEEP) SearchBubbleTone.SUCCESS_DEEP else SearchBubbleTone.SUCCESS_LOCAL,
                        buildSearchDoneMessage(MaterialSearchTab.PROMPT.kind, resp.searchMode, elapsedMs, resp.matches.size),
                        autoHideMs = 4000L
                    )
                }.onFailure { err ->
                    val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    _uiState.update { it.copy(activeSearchKind = null, errorMessage = "深度查询失败：${err.message ?: "请稍后重试"}") }
                    showBubble(SearchBubbleTone.ERROR, "查询未成功（耗时 ${formatDurationLabel(elapsedMs)}）", autoHideMs = 3500L)
                }
        }
    }

    class Factory(private val aiRepository: AiRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AiSearchViewModel(aiRepository) as T
    }
}
