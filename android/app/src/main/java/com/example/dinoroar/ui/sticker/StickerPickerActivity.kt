package com.example.dinoroar.ui.sticker

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerInventoryCodec
import com.example.dinoroar.data.repository.StickerRepository
import com.example.dinoroar.network.AssetCollectionDto
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerSeriesDto
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.AssetTopAppBar
import com.example.dinoroar.ui.common.CollectionIndexSheetOverlay
import com.example.dinoroar.ui.common.DualTopCollectionBar
import com.example.dinoroar.ui.common.ExternalProtectedActivity
import com.example.dinoroar.ui.common.buildLinkedSplitPaneIndex
import com.example.dinoroar.ui.common.resolveVisibleSectionIndex
import com.example.dinoroar.ui.diary.AssetRetentionFilter
import com.example.dinoroar.ui.diary.CollectionRetentionFilter
import com.example.dinoroar.ui.diary.STICKER_MAX_COUNT
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class StickerPickerActivity : ExternalProtectedActivity() {

    @Inject
    lateinit var stickerRepository: StickerRepository

    @Inject
    lateinit var securePrefs: SecurePrefs

    override val baseSecurePrefs: SecurePrefs
        get() = securePrefs

    @Composable
    override fun ProtectedContent() {
        val currentCanvasCollectionId = intent.getIntExtra("current_canvas_collection_id", -1).takeIf { it > 0 }

        StickerPickerScreen(
            stickerRepository = stickerRepository,
            securePrefs = securePrefs,
            initialCanvasCollectionId = currentCanvasCollectionId,
            onCancel = { finish() },
            onDone = { selectedIds ->
                val resultIntent = Intent().apply {
                    putStringArrayListExtra("selected_sticker_ids", ArrayList(selectedIds))
                }
                setResult(Activity.RESULT_OK, resultIntent)
                finish()
            }
        )
    }
}

@Composable
fun StickerPickerScreen(
    stickerRepository: StickerRepository,
    securePrefs: SecurePrefs,
    initialCanvasCollectionId: Int? = null,
    onCancel: () -> Unit,
    onDone: (List<String>) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var eggEnergy by remember { mutableIntStateOf(securePrefs.eggEnergy) }
    var userInventory by remember { mutableStateOf(securePrefs.stickerInventory) }
    var collectionsList by remember { mutableStateOf<List<AssetCollectionDto>>(emptyList()) }
    var seriesList by remember { mutableStateOf<List<StickerSeriesDto>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    val selectedStickers = remember { mutableStateListOf<StickerConfigDto>() }
    val rawServerUrl by securePrefs.serverUrlFlow.collectAsStateWithLifecycle()
    val serverBaseUrl = remember(rawServerUrl) { rawServerUrl?.trim()?.removeSuffix("/").orEmpty() }

    val remainingInventory = remember(userInventory, selectedStickers.size) {
        StickerInventoryCodec.computeRemainingInventory(userInventory, selectedStickers.map { it.id })
    }

    val applyLoadedResult: (com.example.dinoroar.data.repository.StickerSyncResult) -> Unit = { res ->
        eggEnergy = res.eggEnergy
        userInventory = res.stickerInventory
        collectionsList = res.collections
        seriesList = res.seriesList

        val activity = context as? Activity
        val alreadyUsedIds = activity?.intent?.getStringArrayListExtra("already_used_sticker_ids") ?: emptyList()
        if (selectedStickers.isEmpty() && alreadyUsedIds.isNotEmpty()) {
            alreadyUsedIds.forEach { usedIdStr ->
                val st = res.allStickers.find {
                    it.id.toString() == usedIdStr || it.image_url == usedIdStr
                }
                if (st != null && selectedStickers.size < STICKER_MAX_COUNT) {
                    selectedStickers.add(st)
                }
            }
        }
    }

    val loadConfig: () -> Unit = {
        coroutineScope.launch {
            val cached = if (seriesList.isEmpty()) {
                runCatching { stickerRepository.loadCachedSnapshot(includeOwnedInactive = true) }.getOrNull()
            } else null
            if (cached != null) {
                applyLoadedResult(cached)
                isLoading = false
            } else {
                isLoading = true
            }
            try {
                val res = stickerRepository.fetchStickersAndInventory(includeOwnedInactive = true)
                applyLoadedResult(res)
            } catch (e: Exception) {
                if (seriesList.isEmpty()) {
                    Toast.makeText(context, "加载数据失败: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                isLoading = false
            }
        }
    }

    val shopLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        loadConfig()
    }

    LaunchedEffect(Unit) {
        loadConfig()
    }

    val appColors = LocalAppColors.current
    var onlyOwned by remember { mutableStateOf(true) }

    val visibleSeriesList = remember(seriesList, remainingInventory, onlyOwned) {
        AssetRetentionFilter.filterPickerStickerSeries(
            seriesList = seriesList,
            remainingInventory = remainingInventory,
            onlyOwned = onlyOwned
        )
    }

    val collectionGroups = remember(collectionsList, visibleSeriesList) {
        CollectionRetentionFilter.buildStickerPickerCollections(collectionsList, visibleSeriesList)
    }

    var selectedCollectionId by remember { mutableStateOf<Int?>(null) }
    var selectedSeriesId by remember { mutableStateOf<Int?>(null) }
    var hasAppliedInitialFocus by remember { mutableStateOf(false) }
    var showCollectionDrawer by remember { mutableStateOf(false) }

    LaunchedEffect(collectionGroups, initialCanvasCollectionId) {
        if (collectionGroups.isEmpty()) return@LaunchedEffect
        if (!hasAppliedInitialFocus) {
            val preferred = initialCanvasCollectionId?.let { cid ->
                collectionGroups.find { it.collectionId == cid }
            }
            val targetCol = preferred ?: collectionGroups.first()
            selectedCollectionId = targetCol.collectionId
            selectedSeriesId = targetCol.seriesList.firstOrNull()?.series?.id
            hasAppliedInitialFocus = true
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
        buildLinkedSplitPaneIndex(seriesInCollection.map { it.stickers.chunked(4).size })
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

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                AssetTopAppBar(
                    title = "🎨 我的贴纸",
                    onBack = onCancel,
                    eggEnergy = eggEnergy,
                    isLoading = isLoading,
                    filterText = "已拥有",
                    filterSelected = onlyOwned,
                    onFilterToggle = { onlyOwned = !onlyOwned },
                    showInlineEnergyPill = true,
                    actionButtonText = "🛒 贴纸商城",
                    onActionClick = {
                        shopLauncher.launch(Intent(context, StickerExchangeActivity::class.java))
                    }
                )
            },
            bottomBar = {
                StickerPickerBottomTray(
                    selectedStickers = selectedStickers,
                    serverBaseUrl = serverBaseUrl,
                    cardBg = appColors.cardBg,
                    darkBg = appColors.darkBg,
                    neonAmber = appColors.neonAmber,
                    neonRed = appColors.neonRed,
                    neonGreen = appColors.neonGreen,
                    textPrimary = appColors.textPrimary,
                    onDone = onDone
                )
            },
            containerColor = appColors.darkBg
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isLoading && seriesList.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = appColors.neonAmber)
                    }
                } else if (collectionGroups.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (onlyOwned) "暂无已拥有的贴纸，\n快去贴纸商城挑选喜欢的恐龙吧！ 🦖" else "暂无可用贴纸系列",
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
                        accentColor = appColors.neonAmber,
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

                    // D 方案：取消左侧栏，100% 全宽 4 列网格
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 120.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        seriesInCollection.forEach { pickerSeries ->
                            item(key = "header_${pickerSeries.series.id}") {
                                Text(
                                    text = "📂 ${pickerSeries.series.name}",
                                    color = appColors.neonAmber,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 4.dp)
                                )
                            }

                            val rows = pickerSeries.stickers.chunked(4)
                            items(
                                count = rows.size,
                                key = { rowIdx -> "row_${pickerSeries.series.id}_$rowIdx" }
                            ) { rowIdx ->
                                val rowEntries = rows[rowIdx]
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    rowEntries.forEach { entry ->
                                        StickerPickerGridCard(
                                            sticker = entry.sticker,
                                            currentCount = remainingInventory[entry.sticker.id] ?: 0,
                                            selectedCount = selectedStickers.size,
                                            serverBaseUrl = serverBaseUrl,
                                            cardBg = appColors.cardBg,
                                            neonGreen = appColors.neonGreen,
                                            textPrimary = appColors.textPrimary,
                                            textSecondary = appColors.textSecondary,
                                            isDiscontinued = entry.isDiscontinued,
                                            modifier = Modifier.weight(1f),
                                            onAddSticker = { selectedStickers.add(it) }
                                        )
                                    }
                                    repeat(4 - rowEntries.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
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
            accentColor = appColors.neonAmber,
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
