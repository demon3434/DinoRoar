package com.example.dinoroar.ui.diary

import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import com.example.dinoroar.ui.common.LinkedCategorySplitPane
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

    val seriesList by canvasRepository.activeSeriesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val setsList by canvasRepository.activeSetsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val instancesList by canvasRepository.activeInstancesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val unlockedSetIds = remember(userInventory) {
        StickerInventoryCodec.parseCanvasInventory(userInventory, includeDefaultBuiltin = false)
    }

    var showExchangeDialog by remember { mutableStateOf<CanvasSetEntity?>(null) }
    var previewInstance by remember { mutableStateOf<CanvasInstanceEntity?>(null) }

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

    var onlyUnowned by remember { mutableStateOf(false) }

    val visibleSeriesList = remember(seriesList, setsList, instancesList, unlockedSetIds, onlyUnowned) {
        seriesList.filter { it.isActive && !it.isDeleted }.sortedBy { it.sortOrder }.filter { series ->
            val validSets = setsList.filter { set ->
                set.seriesId == series.id && set.isActive && !set.isDeleted &&
                    instancesList.any { it.canvasSetId == set.id && it.isActive && !it.isDeleted }
            }
            if (onlyUnowned) validSets.any { it.id !in unlockedSetIds } else validSets.isNotEmpty()
        }
    }

    val appColors = LocalAppColors.current

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            AssetTopAppBar(
                title = "画布商城 🖼️",
                onBack = onBack,
                eggEnergy = eggEnergy,
                filterText = "未拥有",
                filterSelected = onlyUnowned,
                onFilterToggle = { onlyUnowned = !onlyUnowned },
                showTrailingEnergy = true
            )
        },
        containerColor = appColors.darkBg
    ) { innerPadding ->
        LinkedCategorySplitPane(
            items = visibleSeriesList,
            labelSelector = { it.name },
            emptyMessage = if (onlyUnowned) "全馆背景画布均已拥有，太棒啦！ 🎨" else "暂无可用背景系列",
            isLoading = isSyncing && seriesList.isEmpty(),
            leftPaneWidth = 96.dp,
            leftItemVerticalPadding = 18.dp,
            leftItemHorizontalPadding = 12.dp,
            leftFontSize = 12.sp,
            rightHorizontalPadding = 10.dp,
            rightBottomPadding = 60.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(top = 8.dp)
        ) { series ->
            val rawSetsInSeries = setsList.filter { set ->
                set.seriesId == series.id && set.isActive && !set.isDeleted &&
                    instancesList.any { it.canvasSetId == set.id && it.isActive && !it.isDeleted }
            }
            val setsInSeries = if (onlyUnowned) rawSetsInSeries.filter { it.id !in unlockedSetIds } else rawSetsInSeries
            if (setsInSeries.isEmpty()) {
                Text(
                    text = "暂无背景画布",
                    color = appColors.textSecondary.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            } else {
                setsInSeries.chunked(2).forEach { rowSets ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowSets.forEach { canvasSet ->
                            val setInstances = instancesList.filter {
                                it.canvasSetId == canvasSet.id && it.isActive && !it.isDeleted
                            }
                            CanvasExchangeSetCard(
                                canvasSet = canvasSet,
                                setInstances = setInstances,
                                isUnlocked = unlockedSetIds.contains(canvasSet.id),
                                priceInfo = priceInfoMap[canvasSet.id],
                                eggEnergy = eggEnergy,
                                serverBaseUrl = serverBaseUrl,
                                modifier = Modifier.weight(1f),
                                onPreviewInstance = { previewInstance = it },
                                onRequestExchange = { showExchangeDialog = it }
                            )
                        }
                        if (rowSets.size < 2) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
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
