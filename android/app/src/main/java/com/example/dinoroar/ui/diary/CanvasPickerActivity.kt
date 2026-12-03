package com.example.dinoroar.ui.diary

import android.app.Activity
import android.content.Intent
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import com.example.dinoroar.ui.common.ExternalProtectedActivity
import com.example.dinoroar.ui.common.LinkedCategorySplitPane
import com.example.dinoroar.ui.diary.components.CanvasPickerBottomBar
import com.example.dinoroar.ui.diary.components.CanvasSetFoodItemCard
import dagger.hilt.android.AndroidEntryPoint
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

    val seriesList by canvasRepository.activeSeriesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val setsList by canvasRepository.activeSetsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val instancesList by canvasRepository.activeInstancesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    // 默认包含内置画布 3001
    val unlockedSetIds = remember(userInventory) {
        StickerInventoryCodec.parseCanvasInventory(userInventory, includeDefaultBuiltin = true)
    }

    val initialSetId = remember(currentSelectedInstanceId, instancesList) {
        if (currentSelectedInstanceId == null || currentSelectedInstanceId == -1) null
        else instancesList.find { it.id == currentSelectedInstanceId }?.canvasSetId
    }
    var selectedSetId by remember { mutableStateOf<Int?>(null) }
    var selectedRatio by remember { mutableStateOf(currentRatio) }
    var hasSetInitialValue by remember { mutableStateOf(false) }

    LaunchedEffect(initialSetId) {
        if (!hasSetInitialValue && initialSetId != null) {
            selectedSetId = initialSetId
            hasSetInitialValue = true
        }
    }

    var onlyOwned by remember { mutableStateOf(true) }

    val activeSeries = remember(seriesList, setsList, instancesList, unlockedSetIds, onlyOwned) {
        seriesList.filter { it.isActive && !it.isDeleted }.sortedBy { it.sortOrder }.filter { series ->
            val validSets = setsList.filter { set ->
                set.seriesId == series.id && set.isActive && !set.isDeleted &&
                    instancesList.any { it.canvasSetId == set.id && it.isActive && !it.isDeleted }
            }
            if (onlyOwned) validSets.any { it.id in unlockedSetIds } else validSets.isNotEmpty()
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

    Scaffold(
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
            CanvasPickerBottomBar(
                selectedSetName = selectedSetName,
                selectedRatio = selectedRatio,
                onRemove = {
                    selectedSetId = null
                    onSelect(0, "2:1", "")
                },
                onConfirm = {
                    if (selectedSetId != null) {
                        val instance = instancesList.find {
                            it.canvasSetId == selectedSetId && it.aspectRatio == selectedRatio
                        }
                        if (instance != null) {
                            onSelect(instance.id, instance.aspectRatio, instance.imageUrl)
                        } else {
                            onCancel()
                        }
                    } else {
                        onSelect(0, "2:1", "")
                    }
                }
            )
        },
        containerColor = appColors.darkBg
    ) { innerPadding ->
        LinkedCategorySplitPane(
            items = activeSeries,
            labelSelector = { it.name },
            emptyMessage = if (onlyOwned) {
                "暂无已拥有的背景画布，\n快去画布商城解锁喜欢的画布吧！ 🎨"
            } else {
                "暂无可用的画布分类，\n请点击右上角「画布商城」兑换解锁背景套件吧！ ✨"
            },
            sectionHeaderPrefix = "📂",
            leftPaneWidth = 90.dp,
            leftItemVerticalPadding = 20.dp,
            leftItemHorizontalPadding = 8.dp,
            leftFontSize = 12.sp,
            rightBottomPadding = 20.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) { series ->
            val setsInSeries = remember(setsList, instancesList, series.id, unlockedSetIds, onlyOwned) {
                val list = setsList.filter { set ->
                    set.seriesId == series.id && set.isActive && !set.isDeleted &&
                        instancesList.any { it.canvasSetId == set.id && it.isActive && !it.isDeleted }
                }
                (if (onlyOwned) list.filter { it.id in unlockedSetIds } else list).sortedBy { it.sortOrder }
            }

            setsInSeries.forEach { set ->
                val setInstances = instancesList.filter {
                    it.canvasSetId == set.id && it.isActive && !it.isDeleted
                }
                CanvasSetFoodItemCard(
                    set = set,
                    instances = setInstances,
                    isUnlocked = set.id in unlockedSetIds,
                    isSelected = selectedSetId == set.id,
                    selectedRatio = if (selectedSetId == set.id) selectedRatio else "2:1",
                    serverBaseUrl = serverBaseUrl,
                    onSelect = { ratio ->
                        selectedSetId = set.id
                        selectedRatio = ratio
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}
