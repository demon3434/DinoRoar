package com.example.dinoroar.ui.diary

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.local.CanvasInstanceEntity
import com.example.dinoroar.data.local.CanvasSetEntity
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerInventoryCodec
import com.example.dinoroar.data.repository.CanvasRepository
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.AssetTopAppBar
import com.example.dinoroar.ui.common.CollectionCoverGrid
import com.example.dinoroar.ui.common.CollectionSwitchHeader
import com.example.dinoroar.ui.common.CollectionSwitcherDropdownOverlay
import com.example.dinoroar.ui.common.LinkedCategorySplitPane
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController
import com.example.dinoroar.ui.diary.components.CanvasExchangeConfirmDialog
import com.example.dinoroar.ui.diary.components.CanvasExchangeSetCard
import com.example.dinoroar.ui.diary.components.CanvasPreviewDialog

@Composable
fun CanvasExchangeScreen(
    canvasRepository: CanvasRepository,
    securePrefs: SecurePrefs,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val rawServerUrl by securePrefs.serverUrlFlow.collectAsStateWithLifecycle()
    val serverBaseUrl = remember(rawServerUrl) { rawServerUrl?.trim()?.removeSuffix("/").orEmpty() }

    var isSyncing by remember { mutableStateOf(false) }
    var userInventory by remember { mutableStateOf(securePrefs.canvasInventory) }
    var eggEnergy by remember { mutableIntStateOf(securePrefs.eggEnergy) }
    val priceInfoMap = remember { mutableStateMapOf<Int, Pair<Int?, Boolean>>() }

    val collectionsList by canvasRepository.activeCollectionsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val seriesList by canvasRepository.activeSeriesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val setsList by canvasRepository.activeSetsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val instancesList by canvasRepository.activeInstancesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val unlockedSetIds = remember(userInventory) {
        StickerInventoryCodec.parseCanvasInventory(userInventory, includeDefaultBuiltin = false)
    }

    var selectedCollectionId by remember { mutableStateOf<Int?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var onlyUnowned by remember { mutableStateOf(false) }
    var switcherExpanded by remember { mutableStateOf(false) }
    var showExchangeDialog by remember { mutableStateOf<CanvasSetEntity?>(null) }
    var previewInstance by remember { mutableStateOf<CanvasInstanceEntity?>(null) }

    val coverSearchVoiceController = rememberSingleFieldVoiceController(
        label = "搜索合集",
        isSearchField = true
    ) { recognized ->
        searchQuery = recognized
    }

    LaunchedEffect(selectedCollectionId) {
        if (selectedCollectionId == null) switcherExpanded = false
    }

    LaunchedEffect(Unit) {
        isSyncing = true
        try {
            val result = canvasRepository.syncCanvasesAndInventory()
            priceInfoMap.clear()
            priceInfoMap.putAll(result.priceInfoMap)
            userInventory = result.canvasInventory
            eggEnergy = result.eggEnergy
        } catch (e: Exception) {
            Log.e("CanvasExchangeScreen", "Failed to sync configs and inventory from network", e)
            Toast.makeText(context, "加载画布商城失败: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        } finally {
            isSyncing = false
        }
    }

    BackHandler(enabled = selectedCollectionId != null) {
        selectedCollectionId = null
    }

    val collectionCards = remember(
        collectionsList, seriesList, setsList, instancesList, unlockedSetIds, priceInfoMap.size, onlyUnowned
    ) {
        CollectionRetentionFilter.buildCanvasMallCollections(
            collections = collectionsList,
            seriesList = seriesList,
            setsList = setsList,
            instancesList = instancesList,
            unlockedSetIds = unlockedSetIds,
            priceInfoMap = priceInfoMap,
            onlyUnowned = onlyUnowned
        )
    }

    val activeCollectionIds = remember(collectionsList) {
        collectionsList.filter { it.isActive && !it.isDeleted }.map { it.id }.toSet()
    }

    val visibleSeriesList = remember(seriesList, setsList, instancesList, unlockedSetIds, activeCollectionIds, onlyUnowned) {
        AssetRetentionFilter.filterMallCanvasSeries(
            seriesList = seriesList.filter { s ->
                s.collectionId == null || activeCollectionIds.isEmpty() || s.collectionId in activeCollectionIds
            },
            setsList = setsList,
            instancesList = instancesList,
            unlockedSetIds = unlockedSetIds,
            onlyUnowned = onlyUnowned
        )
    }

    val seriesInSelectedCollection = remember(visibleSeriesList, selectedCollectionId) {
        if (selectedCollectionId == null) emptyList()
        else visibleSeriesList.filter { it.series.collectionId == selectedCollectionId }
    }

    val activeCollectionCard = remember(collectionCards, selectedCollectionId) {
        collectionCards.find { it.collectionId == selectedCollectionId }
    }

    val appColors = LocalAppColors.current

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                AssetTopAppBar(
                    title = if (selectedCollectionId == null) "画布商城 🖼️" else (activeCollectionCard?.name ?: "画布专场"),
                    onBack = {
                        if (selectedCollectionId != null) selectedCollectionId = null else onBack()
                    },
                    eggEnergy = eggEnergy,
                    filterText = "未拥有",
                    filterSelected = onlyUnowned,
                    onFilterToggle = { onlyUnowned = !onlyUnowned },
                    showTrailingEnergy = true
                )
            },
            containerColor = appColors.darkBg
        ) { innerPadding ->
            if (selectedCollectionId == null) {
                CollectionCoverGrid(
                    collections = collectionCards,
                    serverBaseUrl = serverBaseUrl,
                    isLoading = isSyncing && seriesList.isEmpty(),
                    emptyMessage = if (onlyUnowned) "全馆背景画布均已拥有，太棒啦！ 🎨" else "暂无可用背景画布主题合集",
                    accentColor = appColors.neonBlue,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    onSelectCollection = { cid -> selectedCollectionId = cid },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding()
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding()
                ) {
                    CollectionSwitchHeader(
                        activeCollection = activeCollectionCard,
                        accentColor = appColors.neonBlue,
                        onBackToWall = { selectedCollectionId = null },
                        onOpenSwitcher = { switcherExpanded = true }
                    )

                    if (seriesInSelectedCollection.size <= 1) {
                        val singleSeries = seriesInSelectedCollection.firstOrNull()
                        val sets = singleSeries?.sets.orEmpty()
                        if (sets.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (onlyUnowned) "该主题下的背景画布已全部拥有咯 🎨" else "暂无可用背景画布",
                                    color = appColors.textSecondary,
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            val singleRows = remember(sets) { sets.chunked(2) }
                            LazyColumn(
                                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 60.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (singleSeries != null) {
                                    item(key = "single_canvas_header_${singleSeries.series.id}") {
                                        Text(
                                            text = singleSeries.series.name,
                                            color = appColors.neonBlue,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(bottom = 4.dp)
                                        )
                                    }
                                }
                                items(
                                    count = singleRows.size,
                                    key = { rowIdx -> "single_canvas_row_${singleRows[rowIdx].first().set.id}" }
                                ) { rowIdx ->
                                    CanvasExchangePairRow(
                                        rowEntries = singleRows[rowIdx],
                                        unlockedSetIds = unlockedSetIds,
                                        priceInfoMap = priceInfoMap,
                                        eggEnergy = eggEnergy,
                                        serverBaseUrl = serverBaseUrl,
                                        onPreviewInstance = { previewInstance = it },
                                        onRequestExchange = { showExchangeDialog = it }
                                    )
                                }
                            }
                        }
                    } else {
                        LinkedCategorySplitPane(
                            sections = seriesInSelectedCollection,
                            sectionKey = { it.series.id },
                            labelSelector = { it.series.name },
                            rowsSelector = { it.sets.chunked(2) },
                            rowKey = { _, _, rowEntries -> rowEntries.first().set.id },
                            emptyMessage = if (onlyUnowned) "该主题下的画布均已拥有！" else "暂无可用背景系列",
                            isLoading = isSyncing && seriesList.isEmpty(),
                            resetKey = selectedCollectionId,
                            leftPaneWidth = 94.dp,
                            leftItemVerticalPadding = 18.dp,
                            leftItemHorizontalPadding = 10.dp,
                            leftFontSize = 12.sp,
                            rightHorizontalPadding = 10.dp,
                            rightBottomPadding = 60.dp,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 4.dp)
                        ) { _, rowEntries ->
                            CanvasExchangePairRow(
                                rowEntries = rowEntries,
                                unlockedSetIds = unlockedSetIds,
                                priceInfoMap = priceInfoMap,
                                eggEnergy = eggEnergy,
                                serverBaseUrl = serverBaseUrl,
                                onPreviewInstance = { previewInstance = it },
                                onRequestExchange = { showExchangeDialog = it }
                            )
                        }
                    }
                }
            }
        }

        // 封面墙态展示搜索语音灵动岛；下钻专场未展下拉时不展示
        DinoVoiceIslandOverlay(
            controller = coverSearchVoiceController,
            visible = selectedCollectionId == null && showExchangeDialog == null && previewInstance == null,
            idleBottomPadding = 16.dp,
            idleEndPadding = 16.dp
        )

        // 专场切换下拉浮层：展开瞬间同窗浮现搜索文本框与语音灵动岛
        CollectionSwitcherDropdownOverlay(
            expanded = selectedCollectionId != null && switcherExpanded,
            collections = collectionCards,
            activeCollectionId = selectedCollectionId,
            accentColor = appColors.neonBlue,
            onDismiss = { switcherExpanded = false },
            onSelectCollection = { cid ->
                switcherExpanded = false
                selectedCollectionId = cid
            }
        )
    }

    showExchangeDialog?.let { targetSet ->
        CanvasExchangeConfirmDialog(
            targetSet = targetSet,
            priceInfo = priceInfoMap[targetSet.id],
            serverBaseUrl = serverBaseUrl,
            canvasRepository = canvasRepository,
            onDismiss = { showExchangeDialog = null },
            onExchanged = { updatedInventory, updatedEnergy ->
                userInventory = updatedInventory
                eggEnergy = updatedEnergy
            }
        )
    }

    previewInstance?.let { instance ->
        val currentSetInstances = instancesList.filter { it.canvasSetId == instance.canvasSetId }
        CanvasPreviewDialog(
            instance = instance,
            allInstancesInSet = currentSetInstances,
            serverBaseUrl = serverBaseUrl,
            onDismiss = { previewInstance = null }
        )
    }
}

@Composable
private fun CanvasExchangePairRow(
    rowEntries: List<PickerCanvasSetEntry>,
    unlockedSetIds: Set<Int>,
    priceInfoMap: Map<Int, Pair<Int?, Boolean>>,
    eggEnergy: Int,
    serverBaseUrl: String,
    onPreviewInstance: (CanvasInstanceEntity) -> Unit,
    onRequestExchange: (CanvasSetEntity) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        rowEntries.forEach { entry ->
            CanvasExchangeSetCard(
                canvasSet = entry.set,
                setInstances = entry.instances,
                isUnlocked = unlockedSetIds.contains(entry.set.id),
                priceInfo = priceInfoMap[entry.set.id],
                eggEnergy = eggEnergy,
                serverBaseUrl = serverBaseUrl,
                modifier = Modifier.weight(1f),
                onPreviewInstance = onPreviewInstance,
                onRequestExchange = onRequestExchange
            )
        }
        if (rowEntries.size < 2) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}
