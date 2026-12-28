package com.example.dinoroar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.UnsyncedDataSummary
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.data.sync.AiNotificationCoordinator
import com.example.dinoroar.data.sync.ResetScope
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
import com.example.dinoroar.network.normalizeServerUrl
import com.example.dinoroar.appupdate.AppUpdateManager
import com.example.dinoroar.stt.SttCoordinator
import com.example.dinoroar.stt.SttModelManager
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.AppUpdateHost
import kotlinx.coroutines.launch

object CategorySelectorState {
    var onCategorySelected: ((String?, String) -> Unit)? = null
}

object PersonSelectorState {
    var onPersonsSelected: ((List<String>) -> Unit)? = null
}

@Composable
fun MainNavigation(
    nsdHelper: NsdHelper,
    connectionManager: ConnectionManager,
    networkRouteManager: NetworkRouteManager,
    securePrefs: SecurePrefs,
    apiService: DinoApiService,
    repository: DataRepository,
    syncManager: SyncManager,
    audioRecorder: AudioRecorder,
    sttModelManager: SttModelManager,
    sttCoordinator: SttCoordinator,
    mediaCompressor: MediaCompressor,
    sessionManager: SessionManager,
    sessionResetCoordinator: SessionResetCoordinator,
    appUpdateManager: AppUpdateManager,
    aiRepository: AiRepository,
    aiNotificationCoordinator: AiNotificationCoordinator,
    onThemeChanged: (Int) -> Unit
) {
    val startDestination = when {
        securePrefs.token == null -> Login
        securePrefs.isCamouflageEnabled -> CamouflageGame
        else -> NineGridLock
    }

    val backStack = rememberNavBackStack(startDestination)
    val coroutineScope = rememberCoroutineScope()
    val appColors = LocalAppColors.current

    var showSessionExpiredDialog by remember { mutableStateOf(false) }
    var unsyncedSummaryToWarn by remember { mutableStateOf<UnsyncedDataSummary?>(null) }
    var pendingIsDisconnect by remember { mutableStateOf(false) }
    var isResettingSession by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        sessionManager.sessionExpiredEvent.collect {
            showSessionExpiredDialog = true
        }
    }

    // 仅在已完成安全锁屏并处于 Main 栈顶时，消费系统通知携带的日记跳转意图（严禁绕过锁屏）
    val currentTopKey = backStack.lastOrNull()
    val pendingTarget by aiNotificationCoordinator.pendingNotificationTarget.collectAsState()
    LaunchedEffect(currentTopKey, pendingTarget) {
        if (currentTopKey == Main && pendingTarget != null) {
            val target = aiNotificationCoordinator.consumePendingNotificationTarget()
            if (target != null && target.logUuid.isNotBlank()) {
                backStack.add(
                    LogDetail(
                        logUuid = target.logUuid,
                        initialPhotoUuid = target.attachmentUuid,
                        initialPlayMode = target.playMode
                    )
                )
            }
        }
    }

    val clearUiCallbacks = {
        CategorySelectorState.onCategorySelected = null
        PersonSelectorState.onPersonsSelected = null
    }

    val executeLogout: (isDisconnect: Boolean) -> Unit = { isDisconnect ->
        if (!isResettingSession) {
            isResettingSession = true
            coroutineScope.launch {
                try {
                    sessionResetCoordinator.reset(
                        scope = if (isDisconnect) ResetScope.FULL_SERVER_RESET else ResetScope.USER_ONLY,
                        clearActiveServerUrl = isDisconnect
                    )
                    if (isDisconnect) {
                        connectionManager.clearVerifiedEndpoints()
                        connectionManager.disconnect()
                        networkRouteManager.resetRouteCache()
                    }
                    clearUiCallbacks()
                    sessionManager.resetExpiredFlag()
                    backStack.clear()
                    backStack.add(Login)
                } finally {
                    isResettingSession = false
                }
            }
        }
    }

    val executeServerSwitchReset: suspend (
        intranetUrl: String,
        extranetUrl: String,
        preferredUrl: String,
        probeDecision: DualEndpointProbeDecision?
    ) -> Unit = { intranetUrl, extranetUrl, preferredUrl, probeDecision ->
        if (!isResettingSession) {
            isResettingSession = true
            try {
                sessionResetCoordinator.reset(
                    scope = ResetScope.FULL_SERVER_RESET,
                    clearActiveServerUrl = false
                )
                connectionManager.clearVerifiedEndpoints()
                networkRouteManager.resetRouteCache()
                securePrefs.intranetUrl = normalizeServerUrl(intranetUrl)
                securePrefs.extranetUrl = normalizeServerUrl(extranetUrl)
                val cleanPreferred = normalizeServerUrl(preferredUrl)
                if (cleanPreferred.isNotBlank()) {
                    securePrefs.serverUrl = cleanPreferred
                }
                if (probeDecision is DualEndpointProbeDecision.ResolvedServer) {
                    connectionManager.registerVerifiedDecision(probeDecision)
                }
                clearUiCallbacks()
                sessionManager.resetExpiredFlag()
                backStack.clear()
                backStack.add(Login)
            } finally {
                isResettingSession = false
            }
        }
    }

    val requestSafeLogout: (isDisconnect: Boolean) -> Unit = { isDisconnect ->
        if (!isResettingSession) {
            coroutineScope.launch {
                val summary = repository.getUnsyncedDataSummary()
                if (summary.hasAnyUnsyncedData) {
                    pendingIsDisconnect = isDisconnect
                    unsyncedSummaryToWarn = summary
                } else {
                    executeLogout(isDisconnect)
                }
            }
        }
    }

    NavigationLifecycleGuard(
        backStack = backStack,
        securePrefs = securePrefs
    )

    val navDeps = remember(
        nsdHelper, connectionManager, networkRouteManager, securePrefs, System.identityHashCode(apiService),
        repository, syncManager, audioRecorder, sttModelManager, sttCoordinator,
        mediaCompressor, sessionManager, sessionResetCoordinator, appUpdateManager,
        aiRepository, aiNotificationCoordinator
    ) {
        MainNavDependencies(
            nsdHelper = nsdHelper,
            connectionManager = connectionManager,
            networkRouteManager = networkRouteManager,
            securePrefs = securePrefs,
            apiService = apiService,
            repository = repository,
            syncManager = syncManager,
            audioRecorder = audioRecorder,
            sttModelManager = sttModelManager,
            sttCoordinator = sttCoordinator,
            mediaCompressor = mediaCompressor,
            sessionManager = sessionManager,
            sessionResetCoordinator = sessionResetCoordinator,
            appUpdateManager = appUpdateManager,
            aiRepository = aiRepository,
            aiNotificationCoordinator = aiNotificationCoordinator
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavDisplay(
            backStack = backStack,
            onBack = { backStack.removeLastOrNull() },
            // 绑定 Saveable 与 ViewModelStore 装饰器，清栈退登/换号/切服时自动销毁所有业务页面 ViewModel
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                rememberViewModelStoreNavEntryDecorator<NavKey>()
            ),
            transitionSpec = {
                val isPop = computeIsPopNavigation(
                    initialKey = initialState.key,
                    targetKey = targetState.key,
                    stackList = backStack.toList()
                )
                buildSlideContentTransform(isPop)
            },
            entryProvider = buildMainEntryProvider(
                deps = navDeps,
                backStack = backStack,
                requestSafeLogout = requestSafeLogout,
                onConfirmServerSwitchReset = executeServerSwitchReset,
                onThemeChanged = onThemeChanged
            )
        )

        if (isResettingSession) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = appColors.neonAmber)
            }
        }
    }

    AppUpdateHost(
        appUpdateManager = appUpdateManager,
        currentTopKey = backStack.lastOrNull(),
        appColors = appColors
    )

    if (showSessionExpiredDialog) {
        SessionExpiredDialog(
            appColors = appColors,
            onConfirmReLogin = {
                showSessionExpiredDialog = false
                securePrefs.clearAuthTokenOnly()
                clearUiCallbacks()
                sessionManager.resetExpiredFlag()
                backStack.clear()
                backStack.add(Login)
            }
        )
    }

    unsyncedSummaryToWarn?.let { summary ->
        UnsyncedLogoutWarningDialog(
            unsyncedSummary = summary,
            isDisconnect = pendingIsDisconnect,
            appColors = appColors,
            onDismiss = {
                unsyncedSummaryToWarn = null
            },
            onConfirmForceLogout = {
                val isDisconnect = pendingIsDisconnect
                unsyncedSummaryToWarn = null
                executeLogout(isDisconnect)
            }
        )
    }
}
