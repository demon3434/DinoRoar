package com.example.dinoroar.ui.sticker

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerInventoryCodec
import com.example.dinoroar.data.repository.StickerRepository
import com.example.dinoroar.network.AssetCollectionDto
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerSeriesDto
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.AssetTopAppBar
import com.example.dinoroar.ui.common.CollectionCoverGrid
import com.example.dinoroar.ui.common.CollectionSwitchHeader
import com.example.dinoroar.ui.common.CollectionSwitcherDropdownOverlay
import com.example.dinoroar.ui.common.ExternalProtectedActivity
import com.example.dinoroar.ui.common.LinkedCategorySplitPane
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController
import com.example.dinoroar.ui.diary.AssetRetentionFilter
import com.example.dinoroar.ui.diary.CollectionRetentionFilter
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class StickerExchangeActivity : ExternalProtectedActivity() {

    @Inject
    lateinit var apiService: DinoApiService

    @Inject
    lateinit var stickerRepository: StickerRepository

    @Inject
    lateinit var securePrefs: SecurePrefs

    override val baseSecurePrefs: SecurePrefs
        get() = securePrefs

    @Composable
    override fun ProtectedContent() {
        StickerExchangeScreen(
            apiService = apiService,
            stickerRepository = stickerRepository,
            securePrefs = securePrefs,
            onBack = { finish() }
        )
    }
}

@Composable
fun StickerExchangeScreen(
    apiService: DinoApiService,
    stickerRepository: StickerRepository,
    securePrefs: SecurePrefs,
    onBack: () -> Unit,
    showTopAppBar: Boolean = true,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()

    var eggEnergy by remember { mutableIntStateOf(securePrefs.eggEnergy) }
    var userInventory by remember { mutableStateOf(securePrefs.stickerInventory) }
    var collectionsList by remember { mutableStateOf<List<AssetCollectionDto>>(emptyList()) }
    var seriesList by remember { mutableStateOf<List<StickerSeriesDto>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isOffline by remember { mutableStateOf(false) }

    var selectedCollectionId by remember { mutableStateOf<Int?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var onlyUnowned by remember { mutableStateOf(false) }
    var switcherExpanded by remember { mutableStateOf(false) }

    val coverSearchVoiceController = rememberSingleFieldVoiceController(
        label = "搜索合集",
        isSearchField = true
    ) { recognized ->
        searchQuery = recognized
    }

    LaunchedEffect(selectedCollectionId) {
        if (selectedCollectionId == null) switcherExpanded = false
    }

    // 购物车状态跨越合集切换与返回封面墙持久保留
    val cart = remember { mutableStateMapOf<Int, Int>() }
    var showCartConfirmDialog by remember { mutableStateOf(false) }
    var showCartDrawer by remember { mutableStateOf(false) }

    val rawServerUrl by securePrefs.serverUrlFlow.collectAsStateWithLifecycle()
    val serverBaseUrl = remember(rawServerUrl) { rawServerUrl?.trim()?.removeSuffix("/").orEmpty() }
    val inventoryMap = remember(userInventory) {
        StickerInventoryCodec.parseStickerInventory(userInventory)
    }

    // 构建 O(1) 贴纸索引映射与派生总价，消除每行卡片重算时重复 flatMap 全量遍历
    val stickerById = remember(seriesList) {
        seriesList.asSequence()
            .flatMap { it.stickers.asSequence() }
            .associateBy { it.id }
    }
    val cartTotalCost by remember(stickerById) {
        derivedStateOf {
            cart.entries.sumOf { (id, qty) -> (stickerById[id]?.exchange_price ?: 0) * qty }
        }
    }
    val cartTotalQty by remember {
        derivedStateOf { cart.values.sum() }
    }

    LaunchedEffect(Unit) {
        // 先读取本地 Room 快照秒开首屏，再在后台静默拉取最新库存、促销与配置
        val cached = runCatching { stickerRepository.loadCachedSnapshot(includeOwnedInactive = false) }.getOrNull()
        if (cached != null) {
            eggEnergy = cached.eggEnergy
            userInventory = cached.stickerInventory
            collectionsList = cached.collections
            seriesList = cached.seriesList
            isLoading = false
        } else {
            isLoading = true
        }
        try {
            val res = stickerRepository.fetchStickersAndInventory(includeOwnedInactive = false)
            eggEnergy = res.eggEnergy
            userInventory = res.stickerInventory
            collectionsList = res.collections
            seriesList = res.seriesList
            isOffline = false
        } catch (e: Exception) {
            isOffline = true
            Log.w("StickerExchange", "Network load failed: ${e.message}")
        } finally {
            isLoading = false
        }
    }

    // 下钻专场按系统返回键优先回到封面墙
    BackHandler(enabled = selectedCollectionId != null) {
        selectedCollectionId = null
    }

    val collectionCards = remember(collectionsList, seriesList, inventoryMap, onlyUnowned) {
        CollectionRetentionFilter.buildStickerMallCollections(
            collections = collectionsList,
            seriesList = seriesList,
            inventoryMap = inventoryMap,
            onlyUnowned = onlyUnowned
        )
    }

    val visibleSeriesList = remember(seriesList, inventoryMap, onlyUnowned) {
        AssetRetentionFilter.filterMallStickerSeries(
            seriesList = seriesList,
            inventoryMap = inventoryMap,
            onlyUnowned = onlyUnowned
        )
    }

    val seriesInSelectedCollection = remember(visibleSeriesList, selectedCollectionId) {
        if (selectedCollectionId == null) emptyList()
        else visibleSeriesList.filter { it.collection_id == selectedCollectionId }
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
                if (showTopAppBar) {
                    AssetTopAppBar(
                        title = if (selectedCollectionId == null) "贴纸商城 🛒" else (activeCollectionCard?.name ?: "贴纸专场"),
                        onBack = {
                            if (selectedCollectionId != null) selectedCollectionId = null else onBack()
                        },
                        eggEnergy = eggEnergy,
                        filterText = "未拥有",
                        filterSelected = onlyUnowned,
                        onFilterToggle = { onlyUnowned = !onlyUnowned },
                        showTrailingEnergy = true
                    )
                }
            },
            bottomBar = {
                if (cart.isNotEmpty()) {
                    StickerExchangeBottomCartBar(
                        totalCost = cartTotalCost,
                        totalQty = cartTotalQty,
                        eggEnergy = eggEnergy,
                        onToggleDrawer = { showCartDrawer = !showCartDrawer },
                        onCheckout = { showCartConfirmDialog = true }
                    )
                }
            },
            containerColor = appColors.darkBg
        ) { innerPadding ->
            if (selectedCollectionId == null) {
                CollectionCoverGrid(
                    collections = collectionCards,
                    serverBaseUrl = serverBaseUrl,
                    isLoading = isLoading,
                    emptyMessage = if (onlyUnowned) "全馆贴纸均已拥有，太棒啦！ 🦖" else "暂无可用贴纸主题合集",
                    accentColor = appColors.neonAmber,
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
                        accentColor = appColors.neonAmber,
                        onBackToWall = { selectedCollectionId = null },
                        onOpenSwitcher = { switcherExpanded = true }
                    )

                    if (seriesInSelectedCollection.size <= 1) {
                        // 单系列合集自动隐藏左侧系列栏，100% 全宽 2 列展示
                        val singleSeries = seriesInSelectedCollection.firstOrNull()
                        val stickers = singleSeries?.stickers.orEmpty()
                        if (stickers.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = androidx.compose.ui.Alignment.Center
                            ) {
                                Text(
                                    text = if (onlyUnowned) "该主题下的贴纸已全部拥有咯 🎨" else "暂无在售贴纸",
                                    color = appColors.textSecondary,
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            val singleRows = remember(stickers) { stickers.chunked(2) }
                            LazyColumn(
                                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 90.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (singleSeries != null) {
                                    item(key = "single_header_${singleSeries.id}") {
                                        Text(
                                            text = singleSeries.name,
                                            color = appColors.neonAmber,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(bottom = 4.dp)
                                        )
                                    }
                                }
                                items(
                                    count = singleRows.size,
                                    key = { rowIdx -> "single_row_${singleRows[rowIdx].first().id}" }
                                ) { rowIdx ->
                                    StickerExchangePairRow(
                                        rowStickers = singleRows[rowIdx],
                                        inventoryMap = inventoryMap,
                                        cart = cart,
                                        currentCartTotalCost = cartTotalCost,
                                        eggEnergy = eggEnergy,
                                        isOffline = isOffline,
                                        serverBaseUrl = serverBaseUrl
                                    )
                                }
                            }
                        }
                    } else {
                        LinkedCategorySplitPane(
                            sections = seriesInSelectedCollection,
                            sectionKey = { it.id },
                            labelSelector = { it.name },
                            rowsSelector = { it.stickers.chunked(2) },
                            rowKey = { _, _, rowStickers -> rowStickers.first().id },
                            emptyMessage = if (onlyUnowned) "该主题下的贴纸均已拥有！" else "暂无可用系列",
                            isLoading = isLoading,
                            resetKey = selectedCollectionId,
                            leftPaneWidth = 96.dp,
                            leftItemVerticalPadding = 18.dp,
                            leftItemHorizontalPadding = 10.dp,
                            leftFontSize = 12.5.sp,
                            rightBottomPadding = 86.dp,
                            modifier = Modifier.fillMaxSize()
                        ) { _, rowStickers ->
                            StickerExchangePairRow(
                                rowStickers = rowStickers,
                                inventoryMap = inventoryMap,
                                cart = cart,
                                currentCartTotalCost = cartTotalCost,
                                eggEnergy = eggEnergy,
                                isOffline = isOffline,
                                serverBaseUrl = serverBaseUrl
                            )
                        }
                    }
                }
            }
        }

        // 封面墙态展示搜索语音灵动岛（避让购物车底栏与 IME）；下钻专场未展下拉时不展示
        DinoVoiceIslandOverlay(
            controller = coverSearchVoiceController,
            visible = selectedCollectionId == null && !showCartDrawer && !showCartConfirmDialog,
            idleBottomPadding = if (cart.isNotEmpty()) 78.dp else 16.dp,
            idleEndPadding = 16.dp
        )

        // 专场切换下拉浮层：展开瞬间同窗浮现搜索文本框与语音灵动岛
        CollectionSwitcherDropdownOverlay(
            expanded = selectedCollectionId != null && switcherExpanded,
            collections = collectionCards,
            activeCollectionId = selectedCollectionId,
            accentColor = appColors.neonAmber,
            onDismiss = { switcherExpanded = false },
            onSelectCollection = { cid ->
                switcherExpanded = false
                selectedCollectionId = cid
            }
        )
    }

    StickerExchangeCartDrawer(
        showCartDrawer = showCartDrawer && cart.isNotEmpty(),
        onDismiss = { showCartDrawer = false },
        cart = cart,
        seriesList = seriesList,
        serverBaseUrl = serverBaseUrl,
        eggEnergy = eggEnergy,
        cardBg = appColors.cardBg,
        neonBlue = appColors.neonBlue,
        neonRed = appColors.neonRed,
        neonAmber = appColors.neonAmber,
        textPrimary = appColors.textPrimary
    )

    if (showCartConfirmDialog) {
        StickerExchangeConfirmDialog(
            cart = cart,
            seriesList = seriesList,
            eggEnergy = eggEnergy,
            apiService = apiService,
            securePrefs = securePrefs,
            coroutineScope = coroutineScope,
            onExchangeFinished = { updatedEggEnergy, updatedInventory ->
                eggEnergy = updatedEggEnergy
                userInventory = updatedInventory
                cart.clear()
            },
            onDismiss = { showCartConfirmDialog = false },
            cardBg = appColors.cardBg,
            neonAmber = appColors.neonAmber,
            neonRed = appColors.neonRed,
            neonBlue = appColors.neonBlue,
            neonGreen = appColors.neonGreen,
            textPrimary = appColors.textPrimary,
            textSecondary = appColors.textSecondary
        )
    }
}

@Composable
private fun StickerExchangePairRow(
    rowStickers: List<StickerConfigDto>,
    inventoryMap: Map<Int, Int>,
    cart: MutableMap<Int, Int>,
    currentCartTotalCost: Int,
    eggEnergy: Int,
    isOffline: Boolean,
    serverBaseUrl: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        rowStickers.forEach { sticker ->
            val cartQty = cart[sticker.id] ?: 0
            StickerExchangeGridCard(
                sticker = sticker,
                ownedCount = inventoryMap[sticker.id] ?: 0,
                cartQty = cartQty,
                currentCartTotalCost = currentCartTotalCost,
                eggEnergy = eggEnergy,
                isOffline = isOffline,
                serverBaseUrl = serverBaseUrl,
                modifier = Modifier.weight(1f),
                onAddOne = { cart[sticker.id] = cartQty + 1 },
                onRemoveOne = {
                    if (cartQty > 1) cart[sticker.id] = cartQty - 1 else cart.remove(sticker.id)
                }
            )
        }
        repeat(2 - rowStickers.size) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}
