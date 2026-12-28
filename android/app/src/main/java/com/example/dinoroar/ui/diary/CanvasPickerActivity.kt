package com.example.dinoroar.ui.diary

import android.app.Activity
import android.content.Intent
import android.util.Log
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerInventoryCodec
import com.example.dinoroar.data.repository.CanvasRepository
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.AssetTopAppBar
import com.example.dinoroar.ui.common.CollectionIndexSheetOverlay
import com.example.dinoroar.ui.common.DualTopCollectionBar
import com.example.dinoroar.ui.common.ExternalProtectedActivity
import com.example.dinoroar.ui.common.buildLinkedSplitPaneIndex
import com.example.dinoroar.ui.common.resolveVisibleSectionIndex
import com.example.dinoroar.ui.diary.components.CanvasPickerBottomBar
import com.example.dinoroar.ui.diary.components.CanvasSetFoodItemCard
import com.example.dinoroar.ui.diary.components.resolveEffectiveCanvasRatio
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class CanvasPickerActivity : ExternalProtectedActivity() {

    @Inject
    lateinit var canvasRepository: CanvasRepository

    @Inject
    lateinit var securePrefs: SecurePrefs

    override val baseSecurePrefs: SecurePrefs
        get() = securePrefs

    @Composable
    override fun ProtectedContent() {
        val currentInstanceId = intent.getIntExtra("current_canvas_instance_id", -1).let {
            if (it == -1) null else it
        }
        val currentRatio = intent.getStringExtra("current_canvas_aspect_ratio") ?: "2:1"

        CanvasPickerScreen(
            canvasRepository = canvasRepository,
            securePrefs = securePrefs,
            currentSelectedInstanceId = currentInstanceId,
            currentRatio = currentRatio,
            onCancel = { finish() },
            onSelect = { instanceId, ratio, url ->
                val data = Intent().apply {
                    putExtra("selected_canvas_instance_id", instanceId)
                    putExtra("selected_canvas_aspect_ratio", ratio)
                    putExtra("selected_canvas_image_url", url)
                }
                setResult(Activity.RESULT_OK, data)
                finish()
            }
        )
    }
}

@Composable
fun CanvasPickerScreen(
    canvasRepository: CanvasRepository,
    securePrefs: SecurePrefs,
    currentSelectedInstanceId: Int?,
    currentRatio: String,
    onCancel: () -> Unit,
    onSelect: (Int, String, String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val rawServerUrl by securePrefs.serverUrlFlow.collectAsStateWithLifecycle()
    val serverBaseUrl = remember(rawServerUrl) { rawServerUrl?.trim()?.removeSuffix("/").orEmpty() }

    var isSyncing by remember { mutableStateOf(false) }
    var userInventory by remember { mutableStateOf(securePrefs.canvasInventory) }
    var eggEnergy by remember { mutableIntStateOf(securePrefs.eggEnergy) }

    val collectionsList by canvasRepository.allCollectionsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val seriesList by canvasRepository.allSeriesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val setsList by canvasRepository.allSetsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val instancesList by canvasRepository.allInstancesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val unlockedSetIds = remember(userInventory) {
        StickerInventoryCodec.parseCanvasInventory(userInventory, includeDefaultBuiltin = false)
    }

    val initialSetId = remember(currentSelectedInstanceId, instancesList) {
        if (currentSelectedInstanceId == null || currentSelectedInstanceId <= 0) null
        else instancesList.find { it.id == currentSelectedInstanceId }?.canvasSetId
    }
    var selectedSetId by remember { mutableStateOf<Int?>(null) }
    var selectedRatio by remember { mutableStateOf(currentRatio) }
    var hasSetInitialValue by remember { mutableStateOf(false) }
    var userExplicitlyRemoved by remember { mutableStateOf(false) }

    LaunchedEffect(initialSetId) {
        if (!hasSetInitialValue && initialSetId != null) {
            selectedSetId = initialSetId
            hasSetInitialValue = true
        }
    }

    var onlyOwned by remember { mutableStateOf(true) }

    val collectionActiveMap = remember(collectionsList) {
        collectionsList.associate { it.id to it.isActive }
    }

    val visibleSeries = remember(seriesList, setsList, instancesList, unlockedSetIds, collectionActiveMap, onlyOwned) {
        AssetRetentionFilter.filterPickerCanvasSeries(
            seriesList = seriesList,
            setsList = setsList,
            instancesList = instancesList,
            unlockedSetIds = unlockedSetIds,
            onlyOwned = onlyOwned,
            collectionActiveMap = collectionActiveMap
        )
    }

    val collectionGroups = remember(collectionsList, visibleSeries) {
        CollectionRetentionFilter.buildCanvasPickerCollections(collectionsList, visibleSeries)
    }

    var selectedCollectionId by remember { mutableStateOf<Int?>(null) }
    var selectedSeriesId by remember { mutableStateOf<Int?>(null) }
    var hasAppliedInitialColFocus by remember { mutableStateOf(false) }

    LaunchedEffect(collectionGroups, initialSetId) {
        if (collectionGroups.isEmpty()) return@LaunchedEffect
        if (!hasAppliedInitialColFocus) {
            val matchedGroup = initialSetId?.let { targetSetId ->
                collectionGroups.find { grp ->
                    grp.seriesList.any { ps -> ps.sets.any { it.set.id == targetSetId } }
                }
            }
            val targetGroup = matchedGroup ?: collectionGroups.first()
            selectedCollectionId = targetGroup.collectionId
            selectedSeriesId = initialSetId?.let { targetSetId ->
                targetGroup.seriesList.find { ps -> ps.sets.any { it.set.id == targetSetId } }?.series?.id
            } ?: targetGroup.seriesList.firstOrNull()?.series?.id
            hasAppliedInitialColFocus = true
        } else if (collectionGroups.none { it.collectionId == selectedCollectionId }) {
            val fallback = collectionGroups.first()
            selectedCollectionId = fallback.collectionId
            selectedSeriesId = fallback.seriesList.firstOrNull()?.series?.id
        }
    }

    val activeCollection = remember(collectionGroups, selectedCollectionId) {
        collectionGroups.find { it.collectionId == selectedCollectionId } ?: collectionGroups.firstOrNull()
    }
    val seriesInCollection = activeCollection?.seriesList.orEmpty()

    val listState = rememberLazyListState()
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    var isLockedByClick by remember(selectedCollectionId) { mutableStateOf(false) }

    val splitIndex = remember(seriesInCollection) {
        buildLinkedSplitPaneIndex(seriesInCollection.map { it.sets.size })
    }
    val seriesStartIndices = remember(seriesInCollection, splitIndex) {
        seriesInCollection.mapIndexed { idx, ps ->
            ps.series.id to (splitIndex.sectionStartIndices.getOrNull(idx) ?: 0)
        }.toMap()
    }

    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                isLockedByClick = false
            }
        }
    }

    val visibleSeriesSectionIdx by remember(splitIndex, seriesInCollection) {
        derivedStateOf {
            val lastIdx = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val curSection = seriesInCollection.indexOfFirst { it.series.id == selectedSeriesId }.coerceAtLeast(0)
            resolveVisibleSectionIndex(
                index = splitIndex,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                lastVisibleItemIndex = lastIdx,
                canScrollForward = listState.canScrollForward,
                currentSelectedIndex = curSection
            )
        }
    }

    LaunchedEffect(visibleSeriesSectionIdx, isLockedByClick, seriesInCollection) {
        if (!isLockedByClick && visibleSeriesSectionIdx in seriesInCollection.indices) {
            selectedSeriesId = seriesInCollection[visibleSeriesSectionIdx].series.id
        }
    }

    val syncFromNetwork = {
        if (!isSyncing) {
            isSyncing = true
            coroutineScope.launch {
                try {
                    val result = canvasRepository.syncCanvasesAndInventory()
                    userInventory = result.canvasInventory
                    eggEnergy = result.eggEnergy
                } catch (e: Exception) {
                    Log.e("CanvasPickerActivity", "Sync from network failed", e)
                } finally {
                    isSyncing = false
                }
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                userInventory = securePrefs.canvasInventory
                eggEnergy = securePrefs.eggEnergy
                syncFromNetwork()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val appColors = LocalAppColors.current
    var showCollectionDrawer by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                AssetTopAppBar(
                    title = "🖼️ 我的画布",
                    onBack = onCancel,
                    eggEnergy = eggEnergy,
                    isLoading = isSyncing,
                    filterText = "已拥有",
                    filterSelected = onlyOwned,
                    onFilterToggle = { onlyOwned = !onlyOwned },
                    showInlineEnergyPill = true,
                    actionButtonText = "🛒 画布商城",
                    onActionClick = {
                        context.startActivity(Intent(context, CanvasExchangeActivity::class.java))
                    }
                )
            },
            bottomBar = {
                val selectedSetName = setsList.find { it.id == selectedSetId }?.name
                val selectedSetInstances = instancesList.filter {
                    it.canvasSetId == selectedSetId && it.isActive && !it.isDeleted
                }
                val effectiveRatio = resolveEffectiveCanvasRatio(selectedSetInstances, selectedRatio)
                CanvasPickerBottomBar(
                    selectedSetName = selectedSetName,
                    selectedRatio = effectiveRatio,
                    onRemove = {
                        selectedSetId = null
                        userExplicitlyRemoved = true
                        onSelect(-1, "2:1", "")
                    },
                    onConfirm = {
                        if (selectedSetId != null) {
                            val instance = selectedSetInstances.find { it.aspectRatio == effectiveRatio }
                                ?: selectedSetInstances.firstOrNull()
                            if (instance != null) {
                                onSelect(instance.id, instance.aspectRatio, instance.imageUrl)
                            } else {
                                onCancel()
                            }
                        } else if (userExplicitlyRemoved) {
                            onSelect(-1, "2:1", "")
                        } else {
                            onCancel()
                        }
                    }
                )
            },
            containerColor = appColors.darkBg
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (collectionGroups.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (onlyOwned) {
                                "暂无已拥有的背景画布，\n快去画布商城解锁喜欢的画布吧！ 🎨"
                            } else {
                                "暂无可用的画布分类，\n请点击右上角「画布商城」兑换解锁背景套件吧！ ✨"
                            },
                            color = appColors.textSecondary,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    DualTopCollectionBar(
                        collections = collectionGroups,
                        selectedCollectionId = activeCollection?.collectionId,
                        selectedSeriesId = selectedSeriesId ?: seriesInCollection.firstOrNull()?.series?.id,
                        seriesIdSelector = { it.series.id },
                        seriesNameSelector = { it.series.name },
                        accentColor = appColors.neonBlue,
                        onSelectCollection = { cid ->
                            scrollJob?.cancel()
                            isLockedByClick = false
                            selectedCollectionId = cid
                            val targetCol = collectionGroups.find { it.collectionId == cid }
                            selectedSeriesId = targetCol?.seriesList?.firstOrNull()?.series?.id
                            scrollJob = coroutineScope.launch { listState.scrollToItem(0) }
                        },
                        onSelectSeries = { sid ->
                            val targetIdx = seriesStartIndices[sid]
                            selectedSeriesId = sid
                            if (targetIdx != null) {
                                scrollJob?.cancel()
                                isLockedByClick = true
                                scrollJob = coroutineScope.launch { listState.scrollToItem(targetIdx) }
                            }
                        },
                        onOpenDrawer = { showCollectionDrawer = true }
                    )

                    // D 方案：取消左侧栏，100% 全宽展示画布套卡片
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        seriesInCollection.forEach { pickerSeries ->
                            item(key = "header_${pickerSeries.series.id}") {
                                Text(
                                    text = "📂 ${pickerSeries.series.name}",
                                    color = appColors.neonBlue,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)
                                )
                            }

                            items(
                                count = pickerSeries.sets.size,
                                key = { idx -> "set_${pickerSeries.sets[idx].set.id}" }
                            ) { idx ->
                                val entry = pickerSeries.sets[idx]
                                CanvasSetFoodItemCard(
                                    set = entry.set,
                                    instances = entry.instances,
                                    isUnlocked = entry.set.id in unlockedSetIds,
                                    isSelected = selectedSetId == entry.set.id,
                                    selectedRatio = if (selectedSetId == entry.set.id) selectedRatio else "2:1",
                                    serverBaseUrl = serverBaseUrl,
                                    isDiscontinued = entry.isDiscontinued,
                                    onSelect = { ratio ->
                                        userExplicitlyRemoved = false
                                        selectedSetId = entry.set.id
                                        selectedRatio = resolveEffectiveCanvasRatio(entry.instances, ratio)
                                    }
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                        }
                    }
                }
            }
        }

        // 点击 `☰` 展开抽屉时同窗动态浮现搜索与语音灵动岛，常规浏览态隐藏
        CollectionIndexSheetOverlay(
            visible = showCollectionDrawer && collectionGroups.isNotEmpty(),
            collections = collectionGroups,
            selectedCollectionId = activeCollection?.collectionId ?: collectionGroups.firstOrNull()?.collectionId ?: -1,
            serverBaseUrl = serverBaseUrl,
            accentColor = appColors.neonBlue,
            onDismiss = { showCollectionDrawer = false },
            onSelectCollection = { cid ->
                showCollectionDrawer = false
                scrollJob?.cancel()
                isLockedByClick = false
                selectedCollectionId = cid
                val targetCol = collectionGroups.find { it.collectionId == cid }
                selectedSeriesId = targetCol?.seriesList?.firstOrNull()?.series?.id
                scrollJob = coroutineScope.launch { listState.scrollToItem(0) }
            }
        )
    }
}
