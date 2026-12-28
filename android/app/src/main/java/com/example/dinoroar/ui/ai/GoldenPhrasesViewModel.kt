package com.example.dinoroar.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.dinoroar.data.repository.AiRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GoldenPhrasesUiState(
    val companionName: String = "小恐龙",
    val companionEnabled: Boolean = false,
    val isSearchExpanded: Boolean = false,
    val criteria: PhraseFilterCriteria = PhraseFilterCriteria(),
    val viewMode: PhraseViewMode = PhraseViewMode.CARD,
    val isFilterSheetOpen: Boolean = false,
    val isLuckyOpen: Boolean = false,
    val luckyPool: LuckyPoolMode = LuckyPoolMode.ALL,
    val luckyItem: EnrichedGoldenPhrase? = null,
    val pendingRemoveItem: EnrichedGoldenPhrase? = null,
    val filteredResult: PhraseFilteredResult = PhraseFilteredResult(),
    val isSyncing: Boolean = false,
    val feedbackBanner: String? = null
)

/**
 * 好词好句本 ViewModel：订阅 Room L3 全量缓存并在 Dispatchers.Default 异步完成四维联动筛选、
 * 同义词匹配高亮、归组与灵感盲盒洗牌；写操作在线乐观更新，断网温和拦截。
 */
class GoldenPhrasesViewModel(
    private val aiRepository: AiRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        GoldenPhrasesUiState(
            companionName = aiRepository.statusFlow.value?.companionName?.takeIf { it.isNotBlank() } ?: "小恐龙",
            companionEnabled = aiRepository.statusFlow.value?.enabled == true
        )
    )
    val uiState: StateFlow<GoldenPhrasesUiState> = _uiState.asStateFlow()

    private val criteriaFlow = MutableStateFlow(PhraseFilterCriteria())
    private val luckyDeck = LuckyShuffleDeck()
    private var bannerJob: Job? = null

    init {
        viewModelScope.launch {
            aiRepository.statusFlow.collect { status ->
                if (status != null) {
                    _uiState.update {
                        it.copy(
                            companionName = status.companionName.ifBlank { "小恐龙" },
                            companionEnabled = status.enabled
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            combine(aiRepository.goldenPhrasesFlow, criteriaFlow) { entities, criteria ->
                GoldenPhraseFilterEngine.computeFilteredResult(entities, criteria)
            }
                .flowOn(Dispatchers.Default)
                .collect { result ->
                    _uiState.update { cur ->
                        val refreshedLucky = cur.luckyItem?.let { old ->
                            result.allEnriched.firstOrNull { it.entity.id == old.entity.id }
                        }
                        cur.copy(
                            filteredResult = result,
                            luckyItem = if (cur.isLuckyOpen) (refreshedLucky ?: drawFromPool(cur.luckyPool, result.allEnriched)) else refreshedLucky
                        )
                    }
                }
        }
    }

    private fun updateCriteria(transform: (PhraseFilterCriteria) -> PhraseFilterCriteria) {
        val next = transform(criteriaFlow.value)
        criteriaFlow.value = next
        _uiState.update { it.copy(criteria = next) }
    }

    fun showFeedback(message: String, durationMs: Long = 2200L) {
        bannerJob?.cancel()
        _uiState.update { it.copy(feedbackBanner = message) }
        bannerJob = viewModelScope.launch {
            delay(durationMs)
            _uiState.update { cur -> if (cur.feedbackBanner == message) cur.copy(feedbackBanner = null) else cur }
        }
    }

    fun syncIfOnline(isOnline: Boolean) {
        if (!isOnline) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true) }
            aiRepository.syncGoldenPhrases()
            _uiState.update { it.copy(isSyncing = false) }
        }
    }

    fun toggleSearchExpanded() {
        val next = !_uiState.value.isSearchExpanded
        _uiState.update { it.copy(isSearchExpanded = next) }
        if (!next) updateCriteria { it.copy(query = "") }
    }

    fun updateSearchQuery(query: String) {
        updateCriteria { it.copy(query = query) }
    }

    fun setSourceFilter(source: PhraseSourceFilter) {
        updateCriteria { it.copy(source = source) }
    }

    fun toggleCategoryFilter(category: String) {
        updateCriteria { cur ->
            val next = if (cur.canonicalCategory == category) "" else category
            cur.copy(canonicalCategory = next)
        }
    }

    fun setKindFilter(kind: PhraseKindFilter) {
        updateCriteria { it.copy(kind = kind) }
    }

    fun toggleThemeFilter(theme: String) {
        updateCriteria { cur ->
            cur.copy(theme = if (cur.theme == theme) "" else theme)
        }
    }

    fun toggleEmotionFilter(emotion: String) {
        updateCriteria { cur ->
            cur.copy(emotionArc = if (cur.emotionArc == emotion) "" else emotion)
        }
    }

    fun setSortMode(sort: PhraseSortMode) {
        updateCriteria { it.copy(sort = sort) }
    }

    fun setViewMode(viewMode: PhraseViewMode) {
        _uiState.update { it.copy(viewMode = viewMode) }
    }

    fun resetAllFilters() {
        updateCriteria { PhraseFilterCriteria() }
    }

    fun openFilterSheet() {
        _uiState.update { it.copy(isFilterSheetOpen = true) }
    }

    fun closeFilterSheet() {
        _uiState.update { it.copy(isFilterSheetOpen = false) }
    }

    private fun poolItemsFor(pool: LuckyPoolMode, all: List<EnrichedGoldenPhrase>): List<EnrichedGoldenPhrase> =
        when (pool) {
            LuckyPoolMode.FAVORITE -> all.filter { it.entity.isFavorite }
            LuckyPoolMode.CHILD_ORIGINAL -> all.filter { it.entity.sourceType == "child_original" }
            LuckyPoolMode.ALL -> all
        }

    private fun drawFromPool(pool: LuckyPoolMode, all: List<EnrichedGoldenPhrase>): EnrichedGoldenPhrase? =
        luckyDeck.drawNext(pool.name, poolItemsFor(pool, all))

    fun openLuckyDialog() {
        val all = _uiState.value.filteredResult.allEnriched
        val wanted = when (_uiState.value.criteria.source) {
            PhraseSourceFilter.FAVORITE -> LuckyPoolMode.FAVORITE
            PhraseSourceFilter.CHILD_ORIGINAL -> LuckyPoolMode.CHILD_ORIGINAL
            else -> LuckyPoolMode.ALL
        }
        val effectivePool = if (poolItemsFor(wanted, all).isNotEmpty()) wanted else LuckyPoolMode.ALL
        _uiState.update {
            it.copy(
                isLuckyOpen = true,
                luckyPool = effectivePool,
                luckyItem = drawFromPool(effectivePool, all)
            )
        }
    }

    fun closeLuckyDialog() {
        _uiState.update { it.copy(isLuckyOpen = false) }
    }

    fun selectLuckyPool(pool: LuckyPoolMode) {
        val all = _uiState.value.filteredResult.allEnriched
        _uiState.update {
            it.copy(
                luckyPool = pool,
                luckyItem = drawFromPool(pool, all)
            )
        }
    }

    fun drawNextLucky() {
        val cur = _uiState.value
        val next = drawFromPool(cur.luckyPool, cur.filteredResult.allEnriched)
        _uiState.update { it.copy(luckyItem = next) }
    }

    fun toggleFavorite(item: EnrichedGoldenPhrase, isOnline: Boolean) {
        val targetFav = !item.entity.isFavorite
        viewModelScope.launch {
            val res = aiRepository.toggleGoldenPhraseFavorite(
                phraseId = item.entity.id,
                targetFavorite = targetFav,
                isOnline = isOnline
            )
            res.onSuccess {
                showFeedback(if (targetFav) "⭐ 已加入我的收藏" else "已取消收藏")
            }.onFailure { err ->
                showFeedback(err.message ?: "收藏操作失败，请稍后重试", 2800L)
            }
        }
    }

    fun requestRemove(item: EnrichedGoldenPhrase) {
        _uiState.update { it.copy(pendingRemoveItem = item) }
    }

    fun dismissRemoveDialog() {
        _uiState.update { it.copy(pendingRemoveItem = null) }
    }

    fun confirmRemove(isOnline: Boolean) {
        val target = _uiState.value.pendingRemoveItem ?: return
        _uiState.update { it.copy(pendingRemoveItem = null) }
        viewModelScope.launch {
            val res = aiRepository.removeGoldenPhrase(target.entity.id, isOnline = isOnline)
            res.onSuccess {
                showFeedback("已从好词好句本移出")
            }.onFailure { err ->
                showFeedback(err.message ?: "移出失败，请稍后重试", 2800L)
            }
        }
    }

    class Factory(private val aiRepository: AiRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GoldenPhrasesViewModel(aiRepository) as T
        }
    }
}

