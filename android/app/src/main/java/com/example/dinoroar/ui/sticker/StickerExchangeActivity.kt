package com.example.dinoroar.ui.sticker

import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerInventoryCodec
import com.example.dinoroar.data.repository.StickerRepository
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.StickerSeriesDto
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.AssetTopAppBar
import com.example.dinoroar.ui.common.ExternalProtectedActivity
import com.example.dinoroar.ui.common.LinkedCategorySplitPane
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
    var seriesList by remember { mutableStateOf<List<StickerSeriesDto>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isOffline by remember { mutableStateOf(false) }

    val cart = remember { mutableStateMapOf<Int, Int>() }
    var showCartConfirmDialog by remember { mutableStateOf(false) }
    var showCartDrawer by remember { mutableStateOf(false) }

    val rawServerUrl by securePrefs.serverUrlFlow.collectAsStateWithLifecycle()
    val serverBaseUrl = remember(rawServerUrl) { rawServerUrl?.trim()?.removeSuffix("/").orEmpty() }
    val inventoryMap = remember(userInventory) {
        StickerInventoryCodec.parseStickerInventory(userInventory)
    }

    LaunchedEffect(Unit) {
        isLoading = true
        try {
            val res = stickerRepository.fetchStickersAndInventory()
            eggEnergy = res.eggEnergy
            userInventory = res.stickerInventory
            seriesList = res.activeSeriesList
            isOffline = false
        } catch (e: Exception) {
            isOffline = true
            Log.w("StickerExchange", "Network load failed, falling back to local: ${e.message}")
        } finally {
            isLoading = false
        }
    }

    var onlyUnowned by remember { mutableStateOf(false) }

    val visibleSeriesList = remember(seriesList, inventoryMap, onlyUnowned) {
        if (onlyUnowned) {
            seriesList.filter { series ->
                series.stickers.any { it.is_active && !it.is_deleted && (inventoryMap[it.id] ?: 0) == 0 }
            }
        } else {
            seriesList
        }
    }

    val appColors = LocalAppColors.current

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (showTopAppBar) {
                AssetTopAppBar(
                    title = "贴纸商城 🛒",
                    onBack = onBack,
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
                val totalCost = cart.entries.sumOf { entry ->
                    val st = seriesList.flatMap { it.stickers }.find { it.id == entry.key }
                    (st?.exchange_price ?: 0) * entry.value
                }
                StickerExchangeBottomCartBar(
                    totalCost = totalCost,
                    totalQty = cart.values.sum(),
                    eggEnergy = eggEnergy,
                    onToggleDrawer = { showCartDrawer = !showCartDrawer },
                    onCheckout = { showCartConfirmDialog = true }
                )
            }
        },
        containerColor = appColors.darkBg
    ) { innerPadding ->
        LinkedCategorySplitPane(
            items = visibleSeriesList,
            labelSelector = { it.name },
            emptyMessage = if (onlyUnowned) "全馆贴纸均已拥有，太棒啦！ 🦖" else "暂无可用系列分类",
            isLoading = isLoading,
            leftPaneWidth = 100.dp,
            leftItemVerticalPadding = 20.dp,
            leftItemHorizontalPadding = 12.dp,
            leftFontSize = 13.sp,
            rightBottomPadding = 80.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) { series ->
            val rawStickers = series.stickers.filter { it.is_active && !it.is_deleted }
            val stickers = if (onlyUnowned) {
                rawStickers.filter { (inventoryMap[it.id] ?: 0) == 0 }
            } else {
                rawStickers
            }
            if (stickers.isEmpty()) {
                Text(
                    text = "暂无贴纸",
                    color = appColors.textSecondary.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                stickers.chunked(2).forEach { rowStickers ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowStickers.forEach { sticker ->
                            val currentCartTotalCost = cart.entries.sumOf { entry ->
                                val st = seriesList.flatMap { it.stickers }.find { it.id == entry.key }
                                (st?.exchange_price ?: 0) * entry.value
                            }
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
            }
        }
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
