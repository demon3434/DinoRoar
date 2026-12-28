package com.example.dinoroar

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.data.sync.AiNotificationCoordinator
import com.example.dinoroar.data.sync.SessionResetCoordinator
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.media.AudioRecorder
import com.example.dinoroar.media.MediaCompressor
import com.example.dinoroar.network.ConnectionManager
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.DualEndpointProbeDecision
import com.example.dinoroar.network.NetworkRouteManager
import com.example.dinoroar.network.NsdHelper
import com.example.dinoroar.network.SessionManager
import com.example.dinoroar.appupdate.AppUpdateManager
import com.example.dinoroar.stt.SttCoordinator
import com.example.dinoroar.stt.SttModelManager
import com.example.dinoroar.ui.auth.LoginScreen
import com.example.dinoroar.ui.diary.LogCreateScreen
import com.example.dinoroar.ui.diary.LogDetailScreen
import com.example.dinoroar.ui.energy.EnergyLedgerScreen
import com.example.dinoroar.ui.lock.CamouflageGameScreen
import com.example.dinoroar.ui.lock.NineGridLockScreen
import com.example.dinoroar.ui.main.MainScreen
import com.example.dinoroar.ui.person.CategorySelectScreen
import com.example.dinoroar.ui.person.PersonCategoryManageScreen
import com.example.dinoroar.ui.person.PersonEditScreen
import com.example.dinoroar.ui.person.PersonSelectScreen
import com.example.dinoroar.ui.settings.SettingsEditPatternScreen
import com.example.dinoroar.ui.settings.SettingsScreen

/**
 * 主导航图注入依赖聚合对象，用于简化路由注册层函数参数。
 */
data class MainNavDependencies(
    val nsdHelper: NsdHelper,
    val connectionManager: ConnectionManager,
    val networkRouteManager: NetworkRouteManager,
    val securePrefs: SecurePrefs,
    val apiService: DinoApiService,
    val repository: DataRepository,
    val syncManager: SyncManager,
    val audioRecorder: AudioRecorder,
    val sttModelManager: SttModelManager,
    val sttCoordinator: SttCoordinator,
    val mediaCompressor: MediaCompressor,
    val sessionManager: SessionManager,
    val sessionResetCoordinator: SessionResetCoordinator,
    val appUpdateManager: AppUpdateManager,
    val aiRepository: AiRepository,
    val aiNotificationCoordinator: AiNotificationCoordinator
)

/**
 * 按业务域（安全认证与锁屏 / 主页与日记 / 人脉与分类 / 系统设置）集中注册 Navigation3 路由映射。
 */
fun buildMainEntryProvider(
    deps: MainNavDependencies,
    backStack: MutableList<NavKey>,
    requestSafeLogout: (Boolean) -> Unit,
    onConfirmServerSwitchReset: suspend (
        intranetUrl: String,
        extranetUrl: String,
        preferredUrl: String,
        probeDecision: DualEndpointProbeDecision?
    ) -> Unit,
    onThemeChanged: (Int) -> Unit
): (NavKey) -> NavEntry<NavKey> = entryProvider {

    // ── 1. 安全锁屏与身份认证 ──
    entry<CamouflageGame> {
        CamouflageGameScreen(
            onTriggerUnlock = { backStack.add(NineGridLock) },
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<NineGridLock> {
        NineGridLockScreen(
            correctPattern = deps.securePrefs.lockPattern,
            securePrefs = deps.securePrefs,
            syncManager = deps.syncManager,
            onUnlockSuccess = {
                backStack.removeLastOrNull()
                if (backStack.isNotEmpty() && backStack.last() == CamouflageGame) {
                    backStack.removeLastOrNull()
                }
                if (backStack.isEmpty()) {
                    backStack.add(Main)
                }
            },
            onBackToGame = {
                if (deps.securePrefs.isCamouflageEnabled) {
                    backStack.removeLastOrNull()
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<Login> {
        LoginScreen(
            nsdHelper = deps.nsdHelper,
            connectionManager = deps.connectionManager,
            networkRouteManager = deps.networkRouteManager,
            apiService = deps.apiService,
            securePrefs = deps.securePrefs,
            repository = deps.repository,
            sessionResetCoordinator = deps.sessionResetCoordinator,
            onLoginSuccess = {
                deps.sessionManager.resetExpiredFlag()
                backStack.clear()
                if (deps.securePrefs.isCamouflageEnabled) {
                    backStack.add(CamouflageGame)
                } else {
                    backStack.add(Main)
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }

    // ── 2. 主页、日记与能量流水 ──
    entry<Main> {
        MainScreen(
            repository = deps.repository,
            syncManager = deps.syncManager,
            securePrefs = deps.securePrefs,
            apiService = deps.apiService,
            connectionManager = deps.connectionManager,
            networkRouteManager = deps.networkRouteManager,
            aiRepository = deps.aiRepository,
            aiNotificationCoordinator = deps.aiNotificationCoordinator,
            onNavigateToCreate = { editUuid -> backStack.add(LogCreate(editingLogUuid = editUuid)) },
            onNavigateToSettings = { backStack.add(Settings) },
            onNavigateToDetail = { detailUuid -> backStack.add(LogDetail(logUuid = detailUuid)) },
            onNavigateToPersonCategoryManage = { backStack.add(PersonCategoryManage) },
            onNavigateToEnergyLedger = { backStack.add(EnergyLedger) },
            onNavigateToNotifications = { backStack.add(AiNotifications) },
            onLogout = { requestSafeLogout(false) },
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<LogDetail> { key ->
        LogDetailScreen(
            repository = deps.repository,
            syncManager = deps.syncManager,
            apiService = deps.apiService,
            securePrefs = deps.securePrefs,
            aiRepository = deps.aiRepository,
            aiNotificationCoordinator = deps.aiNotificationCoordinator,
            logUuid = key.logUuid,
            initialPhotoUuid = key.initialPhotoUuid,
            initialPlayMode = key.initialPlayMode,
            onNavigateBack = { backStack.removeLastOrNull() },
            onNavigateToEdit = { editUuid -> backStack.add(LogCreate(editingLogUuid = editUuid)) },
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<AiNotifications> {
        com.example.dinoroar.ui.ai.AiNotificationsScreen(
            aiRepository = deps.aiRepository,
            aiNotificationCoordinator = deps.aiNotificationCoordinator,
            onNavigateBack = { backStack.removeLastOrNull() },
            onNavigateToDetail = { diaryUuid, photoUuid, playMode ->
                backStack.add(
                    LogDetail(
                        logUuid = diaryUuid,
                        initialPhotoUuid = photoUuid,
                        initialPlayMode = playMode
                    )
                )
            },
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<LogCreate> { key ->
        LogCreateScreen(
            repository = deps.repository,
            syncManager = deps.syncManager,
            audioRecorder = deps.audioRecorder,
            sttCoordinator = deps.sttCoordinator,
            mediaCompressor = deps.mediaCompressor,
            apiService = deps.apiService,
            securePrefs = deps.securePrefs,
            editingLogUuid = key.editingLogUuid,
            onNavigateBack = { backStack.removeLastOrNull() },
            onNavigateToPersonSelect = { currentSelected -> backStack.add(PersonSelect(selectedUuids = currentSelected)) },
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<EnergyLedger> {
        EnergyLedgerScreen(
            apiService = deps.apiService,
            securePrefs = deps.securePrefs,
            onBack = { backStack.removeLastOrNull() },
            onNavigateToDiary = { diaryUuid -> backStack.add(LogDetail(logUuid = diaryUuid)) },
            modifier = Modifier.fillMaxSize()
        )
    }

    // ── 3. 人脉与分类管理 ──
    entry<PersonSelect> { key ->
        PersonSelectScreen(
            repository = deps.repository,
            syncManager = deps.syncManager,
            selectedUuids = key.selectedUuids,
            onNavigateBack = { backStack.removeLastOrNull() },
            onNavigateToPersonEdit = { uuid, isTemp, defaultCat ->
                backStack.add(PersonEdit(uuid, isTemp, defaultCat))
            },
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<PersonCategoryManage> {
        PersonCategoryManageScreen(
            repository = deps.repository,
            syncManager = deps.syncManager,
            onNavigateBack = { backStack.removeLastOrNull() },
            onNavigateToPersonEdit = { uuid, isTemp, defaultCat ->
                backStack.add(PersonEdit(uuid, isTemp, defaultCat))
            },
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<PersonEdit> { key ->
        PersonEditScreen(
            personUuid = key.personUuid,
            isTemp = key.isTemp,
            defaultCategoryUuid = key.defaultCategoryUuid,
            repository = deps.repository,
            syncManager = deps.syncManager,
            onNavigateBack = { backStack.removeLastOrNull() },
            onNavigateToCategorySelect = { currentCatUuid -> backStack.add(CategorySelect(currentCatUuid)) },
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<CategorySelect> { key ->
        CategorySelectScreen(
            currentCategoryUuid = key.currentCategoryUuid,
            repository = deps.repository,
            syncManager = deps.syncManager,
            onNavigateBack = { backStack.removeLastOrNull() },
            modifier = Modifier.fillMaxSize()
        )
    }

    // ── 4. 设置与解锁手势 ──
    entry<Settings> {
        SettingsScreen(
            nsdHelper = deps.nsdHelper,
            connectionManager = deps.connectionManager,
            networkRouteManager = deps.networkRouteManager,
            securePrefs = deps.securePrefs,
            repository = deps.repository,
            apiService = deps.apiService,
            sttModelManager = deps.sttModelManager,
            appUpdateManager = deps.appUpdateManager,
            onThemeChanged = onThemeChanged,
            onNavigateBack = { backStack.removeLastOrNull() },
            onNavigateToEditPattern = { backStack.add(SettingsEditPattern) },
            onLogout = { requestSafeLogout(false) },
            onDisconnect = { requestSafeLogout(true) },
            onConfirmServerSwitchReset = onConfirmServerSwitchReset,
            modifier = Modifier.fillMaxSize()
        )
    }

    entry<SettingsEditPattern> {
        SettingsEditPatternScreen(
            securePrefs = deps.securePrefs,
            apiService = deps.apiService,
            onNavigateBack = { backStack.removeLastOrNull() },
            modifier = Modifier.fillMaxSize()
        )
    }
}
