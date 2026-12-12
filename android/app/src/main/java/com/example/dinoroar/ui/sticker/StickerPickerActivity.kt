package com.example.dinoroar.ui.sticker

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerInventoryCodec
import com.example.dinoroar.data.repository.StickerRepository
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerSeriesDto
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.AssetTopAppBar
import com.example.dinoroar.ui.common.ExternalProtectedActivity
import com.example.dinoroar.ui.common.LinkedCategorySplitPane
import com.example.dinoroar.ui.diary.STICKER_MAX_COUNT
import dagger.hilt.android.AndroidEntryPoint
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
        StickerPickerScreen(
            stickerRepository = stickerRepository,
            securePrefs = securePrefs,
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
    onCancel: () -> Unit,
    onDone: (List<String>) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var eggEnergy by remember { mutableIntStateOf(securePrefs.eggEnergy) }
    var userInventory by remember { mutableStateOf(securePrefs.stickerInventory) }
    var seriesList by remember { mutableStateOf<List<StickerSeriesDto>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    // 选中的贴纸临时队列，受 STICKER_MAX_COUNT (12 张) 上限约束
    val selectedStickers = remember { mutableStateListOf<StickerConfigDto>() }
    val rawServerUrl by securePrefs.serverUrlFlow.collectAsStateWithLifecycle()
    val serverBaseUrl = remember(rawServerUrl) { rawServerUrl?.trim()?.removeSuffix("/").orEmpty() }

    val remainingInventory = remember(userInventory, selectedStickers.size) {
        StickerInventoryCodec.computeRemainingInventory(userInventory, selectedStickers.map { it.id })
    }

    val loadConfig: () -> Unit = {
        coroutineScope.launch {
            isLoading = true
            try {
                val res = stickerRepository.fetchStickersAndInventory()
                eggEnergy = res.eggEnergy
                userInventory = res.stickerInventory
                seriesList = res.activeSeriesList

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
            } catch (e: Exception) {
                Toast.makeText(context, "加载数据失败: ${e.message}", Toast.LENGTH_SHORT).show()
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
        if (onlyOwned) {
            seriesList.filter { series ->
                series.stickers.any { it.is_active && !it.is_deleted && (remainingInventory[it.id] ?: 0) > 0 }
            }
        } else {
            seriesList
        }
    }

    Scaffold(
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
        LinkedCategorySplitPane(
            items = visibleSeriesList,
            labelSelector = { it.name },
            emptyMessage = if (onlyOwned) "暂无已拥有的贴纸，\n快去贴纸商城挑选喜欢的恐龙吧！ 🦖" else "暂无可用贴纸系列",
            isLoading = isLoading,
            leftPaneWidth = 100.dp,
            leftItemVerticalPadding = 20.dp,
            leftItemHorizontalPadding = 12.dp,
            leftFontSize = 13.sp,
            rightBottomPadding = 120.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) { series ->
            val rawStickers = series.stickers.filter { it.is_active && !it.is_deleted }
            val stickers = if (onlyOwned) {
                rawStickers.filter { (remainingInventory[it.id] ?: 0) > 0 }
            } else {
                rawStickers
            }
            if (stickers.isEmpty()) {
                androidx.compose.material3.Text(
                    text = "暂无贴纸",
                    color = appColors.textSecondary.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                stickers.chunked(3).forEach { rowStickers ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowStickers.forEach { sticker ->
                            StickerPickerGridCard(
                                sticker = sticker,
                                currentCount = remainingInventory[sticker.id] ?: 0,
                                selectedCount = selectedStickers.size,
                                serverBaseUrl = serverBaseUrl,
                                cardBg = appColors.cardBg,
                                neonGreen = appColors.neonGreen,
                                textPrimary = appColors.textPrimary,
                                textSecondary = appColors.textSecondary,
                                modifier = Modifier.weight(1f),
                                onAddSticker = { selectedStickers.add(it) }
                            )
                        }
                        repeat(3 - rowStickers.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
