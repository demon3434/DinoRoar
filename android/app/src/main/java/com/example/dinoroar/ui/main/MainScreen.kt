package com.example.dinoroar.ui.main

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.data.sync.AiNotificationCoordinator
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.data.sync.SyncState
import com.example.dinoroar.network.ConnectionManager
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController
import com.example.dinoroar.ui.main.components.*
import kotlinx.coroutines.launch

enum class MainTab {
    DASHBOARD,       // 首页看板
    DIARY_LIST,      // 我的日记
    PERSONS,         // 关系人管理
    HANDCRAFT_SHOP,  // 手账商城
    MATERIAL_SEARCH, // 素材淘金
    GOLDEN_PHRASES   // 好词好句本
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    repository: DataRepository,
    syncManager: SyncManager,
    securePrefs: SecurePrefs,
    apiService: DinoApiService,
    connectionManager: ConnectionManager,
    networkRouteManager: com.example.dinoroar.network.NetworkRouteManager,
    aiRepository: AiRepository? = null,
    aiNotificationCoordinator: AiNotificationCoordinator? = null,
    onNavigateToCreate: (String?) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToPersonCategoryManage: () -> Unit,
    onNavigateToEnergyLedger: () -> Unit = {},
    onNavigateToNotifications: () -> Unit = {},
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainScreenViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
        MainScreenViewModel(repository, securePrefs)
    }
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val appColors = LocalAppColors.current

    val isProbing by networkRouteManager.isProbing.collectAsStateWithLifecycle()
    val probeMessage by networkRouteManager.probeMessage.collectAsStateWithLifecycle()
    val isRouteReachable by networkRouteManager.isRouteReachable.collectAsStateWithLifecycle()

    // 从 ViewModel 中订阅数据流
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val allAttachments by viewModel.allAttachments.collectAsStateWithLifecycle()
    val allCrossRefs by viewModel.allCrossRefs.collectAsStateWithLifecycle()
    val allPersons by viewModel.allPersons.collectAsStateWithLifecycle()
    val allCategories by viewModel.allCategories.collectAsStateWithLifecycle()
    val logPersonMap by viewModel.logPersonMap.collectAsStateWithLifecycle()
    val logAttachmentsMap by viewModel.logAttachmentsMap.collectAsStateWithLifecycle()
    val stickerConfigMap by viewModel.stickerConfigMap.collectAsStateWithLifecycle()
    val serverBaseUrl by viewModel.serverBaseUrl.collectAsStateWithLifecycle()
    val filteredLogs by viewModel.filteredLogs.collectAsStateWithLifecycle()
    val availableMonths by viewModel.availableMonths.collectAsStateWithLifecycle()
    val sortedPersonsForFilter by viewModel.sortedPersonsForFilter.collectAsStateWithLifecycle()
    val energyDelta by viewModel.energyDeltaSummary.collectAsStateWithLifecycle()
    val reviewSummary by viewModel.dashboardReviewSummary.collectAsStateWithLifecycle()
    val categorySummaries by viewModel.categoryPersonsSummary.collectAsStateWithLifecycle()

    val selectedFilterPersonUuids by viewModel.selectedFilterPersonUuids.collectAsStateWithLifecycle()
    val selectedFilterMonths by viewModel.selectedFilterMonths.collectAsStateWithLifecycle()
    val selectedFilterMoods by viewModel.selectedFilterMoods.collectAsStateWithLifecycle()

    val checkInStatus by viewModel.checkInStatus.collectAsStateWithLifecycle()
    val isCheckingIn by viewModel.isCheckingIn.collectAsStateWithLifecycle()

    var bubbleState by remember { mutableStateOf(CheckInBubbleState()) }

    fun showBubble(icon: String, title: String, message: String, isCrit: Boolean = false, isSuccess: Boolean = true) {
        bubbleState = CheckInBubbleState(
            isVisible = true,
            icon = icon,
            title = title,
            message = message,
            isCrit = isCrit,
            isSuccess = isSuccess
        )
    }

    fun handleCheckInAction() {
        if (checkInStatus?.has_checked_in_today == true) {
            showBubble("ℹ️", "今日已签到", "您今天已经敲过蛋啦，明天继续加油哦！", isCrit = false, isSuccess = true)
            return
        }
        if (isCheckingIn) return

        viewModel.performCheckIn(
            apiService = apiService,
            securePrefs = securePrefs,
            onSuccess = { res ->
                if (res.already_checked_in) {
                    showBubble("ℹ️", "今日已签到", res.message.ifBlank { "今日已经完成敲蛋签到啦，明天继续加油哦！" }, isCrit = false, isSuccess = true)
                } else {
                    val (title, message) = when {
                        res.is_crit -> {
                            val titleText = "敲蛋签到成功！ 💥 触发破壳暴击！"
                            val msgText = if (res.streak_bonus > 0) {
                                "已连续打卡 ${res.streak_days} 天 · 破壳暴击 (+${res.base_reward}) + 连签奖励 (+${res.streak_bonus})，共获得 +${res.total_reward} 蛋能量！"
                            } else {
                                "破壳大惊喜！触发暴击获得超额奖励 +${res.total_reward} 蛋能量！"
                            }
                            titleText to msgText
                        }
                        res.streak_bonus > 0 -> {
                            val titleText = "敲蛋签到成功！"
                            val msgText = "已连续打卡 ${res.streak_days} 天（含连签奖励 +${res.streak_bonus}）· 共获得 +${res.total_reward} 蛋能量！"
                            titleText to msgText
                        }
                        else -> {
                            val titleText = "敲蛋签到成功！"
                            val msgText = "今日打卡完成 · 获得 +${res.total_reward} 蛋能量！"
                            titleText to msgText
                        }
                    }
                    showBubble(
                        icon = if (res.is_crit) "🦖" else "🎉",
                        title = title,
                        message = message,
                        isCrit = res.is_crit,
                        isSuccess = true
                    )
                }
            },
            onError = { err ->
                showBubble("❌", "签到失败", err, isCrit = false, isSuccess = false)
            }
        )
    }

    val syncState by syncManager.syncState.collectAsStateWithLifecycle()
    val allDinoConfigs by repository.getAllActiveDinoConfigsFlow().collectAsStateWithLifecycle(initialValue = emptyList())

    // 触发启动同步与签到状态刷新（先由 SyncManager 确认线路连通，不可达时不无谓发请求）
    LaunchedEffect(Unit) {
        val syncRes = syncManager.sync()
        if (syncRes !is SyncState.Error || networkRouteManager.isRouteReachable.value != false) {
            viewModel.fetchCheckInStatus(apiService)
            viewModel.refreshEnergyDeltaSummary(apiService)
        }
    }

    // 每次后台/手动同步完成后，同步刷新首页真实账本增量（含加倍活动奖励）
    LaunchedEffect(syncState) {
        if (syncState is SyncState.Success) {
            viewModel.refreshEnergyDeltaSummary(apiService)
        }
    }

    val observedEggEnergy by securePrefs.eggEnergyFlow.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(MainTab.DASHBOARD) }
    var diarySearchQuery by rememberSaveable { mutableStateOf("") }
    var showDiaryFilterSheet by rememberSaveable { mutableStateOf(false) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val listState = rememberLazyListState()

    val companionStatus by (aiRepository?.statusFlow ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsStateWithLifecycle()
    val companionNotifications by (aiRepository?.notificationsFlow ?: remember { kotlinx.coroutines.flow.flowOf(emptyList()) }).collectAsStateWithLifecycle(initialValue = emptyList())
    val unreadCompanionCount by (aiRepository?.unreadNotificationCountFlow ?: remember { kotlinx.coroutines.flow.flowOf(0) }).collectAsStateWithLifecycle(initialValue = 0)
    val showCompanion = companionStatus?.enabled == true
    val effectiveUnreadCount = if (companionNotifications.isEmpty()) {
        companionStatus?.unreadNotificationCount ?: 0
    } else {
        unreadCompanionCount
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 授权与否均不阻塞正常使用 */ }

    fun ensureNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val diarySearchVoiceController = rememberSingleFieldVoiceController(
        label = "搜索日记",
        isSearchField = true
    ) { recognized ->
        diarySearchQuery = recognized
    }

    val selectedFilterPersonsForBack by viewModel.selectedFilterPersonUuids.collectAsStateWithLifecycle()

    BackHandler(enabled = drawerState.isOpen || currentTab != MainTab.DASHBOARD) {
        if (drawerState.isOpen) {
            coroutineScope.launch { drawerState.close() }
        } else {
            if (currentTab == MainTab.DIARY_LIST && selectedFilterPersonsForBack.isNotEmpty()) {
                viewModel.clearFilter()
            }
            currentTab = MainTab.DASHBOARD
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = appColors.darkBg,
                modifier = Modifier.width(280.dp).fillMaxHeight()
            ) {
                MainDrawerContent(
                    nickName = securePrefs.nickname.ifBlank { "勇敢小润" },
                    observedEggEnergy = observedEggEnergy,
                    checkInStatus = checkInStatus,
                    isCheckingIn = isCheckingIn,
                    onCheckInClick = { handleCheckInAction() },
                    onNavigateToEnergyLedger = {
                        coroutineScope.launch { drawerState.close() }
                        onNavigateToEnergyLedger()
                    },
                    currentTab = currentTab,
                    onTabSelected = { tab ->
                        currentTab = tab
                        coroutineScope.launch { drawerState.close() }
                    },
                    onNavigateToSettings = {
                        coroutineScope.launch {
                            drawerState.close()
                            onNavigateToSettings()
                        }
                    },
                    onLogout = {
                        coroutineScope.launch {
                            drawerState.close()
                            onLogout()
                        }
                    }
                )
            }
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (currentTab == MainTab.MATERIAL_SEARCH && aiRepository != null) {
                com.example.dinoroar.ui.ai.EssayMaterialSearchScreen(
                    aiRepository = aiRepository,
                    isOnline = syncManager.isOnline(),
                    isDrawerOpen = drawerState.isOpen,
                    onOpenDrawer = { coroutineScope.launch { drawerState.open() } },
                    onNavigateToDetail = onNavigateToDetail,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (currentTab == MainTab.GOLDEN_PHRASES && aiRepository != null) {
                com.example.dinoroar.ui.ai.GoldenPhrasesScreen(
                    aiRepository = aiRepository,
                    isOnline = syncManager.isOnline(),
                    isDrawerOpen = drawerState.isOpen,
                    onOpenDrawer = { coroutineScope.launch { drawerState.open() } },
                    onNavigateToDetail = onNavigateToDetail,
                    modifier = Modifier.fillMaxSize()
                )
            } else Scaffold(
                topBar = {
                    MainTopBar(
                        currentTab = currentTab,
                        hasFilterPersons = selectedFilterPersonsForBack.isNotEmpty(),
                        onMenuClick = { coroutineScope.launch { drawerState.open() } },
                        onBackClick = {
                            if (currentTab == MainTab.HANDCRAFT_SHOP) {
                                currentTab = MainTab.DASHBOARD
                            } else if (currentTab == MainTab.DIARY_LIST && selectedFilterPersonsForBack.isNotEmpty()) {
                                viewModel.clearFilter()
                                currentTab = MainTab.DASHBOARD
                            }
                        },
                        observedEggEnergy = observedEggEnergy,
                        checkInStatus = checkInStatus,
                        isCheckingIn = isCheckingIn,
                        onCheckInClick = { handleCheckInAction() },
                        onNavigateToEnergyLedger = onNavigateToEnergyLedger,
                        currentServerUrl = serverBaseUrl,
                        intranetUrl = securePrefs.intranetUrl ?: "",
                        extranetUrl = securePrefs.extranetUrl ?: "",
                        syncState = syncState,
                        isProbing = isProbing,
                        probeMessage = probeMessage,
                        isRouteReachable = isRouteReachable,
                        onProbeClick = {
                            coroutineScope.launch {
                                networkRouteManager.raceAndSwitchRoutes(isManualTrigger = true)
                            }
                        },
                        showCompanionBell = showCompanion || effectiveUnreadCount > 0,
                        unreadCompanionCount = effectiveUnreadCount,
                        onCompanionBellClick = {
                            ensureNotificationPermissionIfNeeded()
                            onNavigateToNotifications()
                        },
                        onSyncClick = {
                            coroutineScope.launch {
                                val result = syncManager.sync(isManual = true)
                                if (result is SyncState.Success) {
                                    Toast.makeText(context, "同步成功！", Toast.LENGTH_SHORT).show()
                                } else if (result is SyncState.Error) {
                                    Toast.makeText(context, "同步失败: ${result.error}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                },
                floatingActionButton = {
                    if (currentTab != MainTab.HANDCRAFT_SHOP) {
                        FloatingActionButton(
                            onClick = { onNavigateToCreate(null) },
                            containerColor = appColors.neonAmber,
                            contentColor = Color.Black
                        ) {
                            Icon(imageVector = Icons.Default.Add, contentDescription = "Add Diary")
                        }
                    }
                },
                containerColor = appColors.darkBg
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize()) {
                    when (currentTab) {
                        MainTab.DASHBOARD -> {
                            DashboardTab(
                                logs = logs,
                                allAttachments = allAttachments,
                                allPersons = allPersons,
                                allCrossRefs = allCrossRefs,
                                allCategories = allCategories,
                                securePrefs = securePrefs,
                                eggEnergy = observedEggEnergy,
                                energyDelta = energyDelta,
                                reviewSummary = reviewSummary,
                                categorySummaries = categorySummaries,
                                apiService = apiService,
                                onNavigateToDetail = onNavigateToDetail,
                                onNavigateToCreate = onNavigateToCreate,
                                onFilterPerson = { personUuid ->
                                    viewModel.applyFilter(setOf(personUuid), emptySet(), emptySet())
                                    currentTab = MainTab.DIARY_LIST
                                },
                                onNavigateToPersonManage = onNavigateToPersonCategoryManage,
                                onNavigateToHandcraftShop = { currentTab = MainTab.HANDCRAFT_SHOP },
                                checkInStatus = checkInStatus,
                                onOpenCheckInDialog = { handleCheckInAction() },
                                onOpenEnergyHistory = onNavigateToEnergyLedger,
                                innerPadding = innerPadding
                            )
                        }
                        MainTab.DIARY_LIST -> {
                            DiaryListTab(
                                filteredLogs = filteredLogs,
                                logPersonMap = logPersonMap,
                                logAttachmentsMap = logAttachmentsMap,
                                stickerConfigMap = stickerConfigMap,
                                serverBaseUrl = serverBaseUrl,
                                allPersons = allPersons,
                                selectedFilterPersonUuids = selectedFilterPersonUuids,
                                selectedFilterMonths = selectedFilterMonths,
                                selectedFilterMoods = selectedFilterMoods,
                                searchQuery = diarySearchQuery,
                                onSearchQueryInput = { diarySearchQuery = it },
                                onOpenFilterSheet = { showDiaryFilterSheet = true },
                                onSearchQueryChange = { q -> viewModel.searchQuery.value = q },
                                onClearFilter = {
                                    viewModel.clearFilter()
                                },
                                onRemovePersonFilter = { personUuid ->
                                    viewModel.applyFilter(selectedFilterPersonUuids - personUuid, selectedFilterMonths, selectedFilterMoods)
                                },
                                onRemoveMonthFilter = { month ->
                                    viewModel.applyFilter(selectedFilterPersonUuids, selectedFilterMonths - month, selectedFilterMoods)
                                },
                                onRemoveMoodFilter = { moodId ->
                                    viewModel.applyFilter(selectedFilterPersonUuids, selectedFilterMonths, selectedFilterMoods - moodId)
                                },
                                onDeleteLog = { logUuid ->
                                    coroutineScope.launch {
                                        repository.softDeleteLog(logUuid)
                                        Toast.makeText(context, "日记已删除，将在下次同步时上报", Toast.LENGTH_SHORT).show()
                                        syncManager.sync()
                                    }
                                },
                                onNavigateToCreate = onNavigateToCreate,
                                onNavigateToDetail = onNavigateToDetail,
                                repository = repository,
                                syncManager = syncManager,
                                listState = listState,
                                innerPadding = innerPadding
                            )
                        }
                        MainTab.PERSONS -> {
                            PersonsTab(
                                allPersons = allPersons,
                                allCategories = allCategories,
                                repository = repository,
                                onNavigateToPersonCategoryManage = onNavigateToPersonCategoryManage,
                                innerPadding = innerPadding
                            )
                        }
                        MainTab.HANDCRAFT_SHOP -> {
                            HandcraftShopMenuScreen(
                                apiService = apiService,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                        MainTab.MATERIAL_SEARCH, MainTab.GOLDEN_PHRASES -> Unit
                    }
                }
            }

            // 每日签到敲蛋结果顶层提示弹窗（跨全 Tab 置顶展示）
            CheckInBubble(
                state = bubbleState,
                onDismiss = { bubbleState = bubbleState.copy(isVisible = false) }
            )

            // 「我的日记」搜索语音灵动岛：常规态避让右下角 `+` FAB，弹出键盘时自动贴键盘右上方浮现
            DinoVoiceIslandOverlay(
                controller = diarySearchVoiceController,
                visible = currentTab == MainTab.DIARY_LIST &&
                    !showDiaryFilterSheet &&
                    drawerState.isClosed &&
                    !bubbleState.isVisible,
                idleBottomPadding = 22.dp,
                idleEndPadding = 86.dp
            )

            // 同窗筛选抽屉（完整覆盖顶栏与 FAB，内置按人名搜索的动态语音灵动岛）
            if (showDiaryFilterSheet) {
                FilterBottomSheet(
                    onDismissRequest = { showDiaryFilterSheet = false },
                    availableMonths = availableMonths,
                    sortedPersonsForFilter = sortedPersonsForFilter,
                    allCategories = allCategories,
                    allDinoConfigs = allDinoConfigs,
                    initialSelectedPersonUuids = selectedFilterPersonUuids,
                    initialSelectedMonths = selectedFilterMonths,
                    initialSelectedMoods = selectedFilterMoods,
                    onConfirmFilter = { personUuids, months, moods ->
                        viewModel.applyFilter(personUuids, months, moods)
                        showDiaryFilterSheet = false
                    }
                )
            }
        }
    }
}
