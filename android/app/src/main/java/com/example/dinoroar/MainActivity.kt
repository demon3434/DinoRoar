package com.example.dinoroar

import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.media.AudioRecorder
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.media.MediaCompressor
import com.example.dinoroar.network.ConnectionManager
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.NsdHelper
import com.example.dinoroar.theme.DinoRoarTheme
import com.example.dinoroar.ui.common.AiLocalNotifier
import com.example.dinoroar.ui.common.voice.LocalSttCoordinator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
  @Inject lateinit var nsdHelper: NsdHelper
  @Inject lateinit var connectionManager: ConnectionManager
  @Inject lateinit var securePrefs: SecurePrefs
  @Inject lateinit var apiService: DinoApiService
  @Inject lateinit var repository: DataRepository
  @Inject lateinit var syncManager: SyncManager
  @Inject lateinit var audioRecorder: AudioRecorder
  @Inject lateinit var sttModelManager: com.example.dinoroar.stt.SttModelManager
  @Inject lateinit var sttCoordinator: com.example.dinoroar.stt.SttCoordinator
  @Inject lateinit var mediaCompressor: MediaCompressor
  @Inject lateinit var sessionManager: com.example.dinoroar.network.SessionManager
  @Inject lateinit var networkRouteManager: com.example.dinoroar.network.NetworkRouteManager
  @Inject lateinit var sessionResetCoordinator: com.example.dinoroar.data.sync.SessionResetCoordinator
  @Inject lateinit var appUpdateManager: com.example.dinoroar.appupdate.AppUpdateManager
  @Inject lateinit var aiRepository: com.example.dinoroar.data.repository.AiRepository
  @Inject lateinit var aiNotificationCoordinator: com.example.dinoroar.data.sync.AiNotificationCoordinator

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    aiNotificationCoordinator.onNotificationIntent(
      logUuid = intent?.getStringExtra(AiLocalNotifier.EXTRA_COMPANION_LOG_UUID),
      attachmentUuid = intent?.getStringExtra(AiLocalNotifier.EXTRA_COMPANION_ATTACHMENT_UUID),
      playMode = intent?.getStringExtra(AiLocalNotifier.EXTRA_COMPANION_PLAY_MODE)
    )
    securePrefs.warmUpAsync()
    enableEdgeToEdge()
    setContent {
      val isPrefsReady by securePrefs.isReadyFlow.collectAsState()
      val isSecretDegraded by securePrefs.isSecretDegradedFlow.collectAsState()
      val currentUserId by securePrefs.currentUserIdFlow.collectAsState(initial = securePrefs.username)
      var themeId by remember { mutableStateOf(securePrefs.currentThemeId) }

      LaunchedEffect(isPrefsReady) {
        if (isPrefsReady) {
          DiagnosticLogger.trace("AppStartup", "MainActivity 首选项预热就绪 degraded=$isSecretDegraded")
          networkRouteManager.startMonitoring()
          appUpdateManager.checkOnStartupIfNeeded()
          aiNotificationCoordinator.startWatching()
        }
      }

      LaunchedEffect(isPrefsReady, networkRouteManager) {
        if (!isPrefsReady) return@LaunchedEffect
        networkRouteManager.routeReadyEvents.collect {
          appUpdateManager.checkOnStartupIfNeeded()
          appUpdateManager.resumePausedDownloadIfNeeded()
        }
      }

      LaunchedEffect(isPrefsReady, currentUserId) {
        if (!isPrefsReady) return@LaunchedEffect
        themeId = securePrefs.currentThemeId
        sttModelManager.reloadLocalState()
        if (!securePrefs.token.isNullOrBlank()) {
          sttModelManager.refreshServerStatus(forceRefresh = true)
        }
      }

      DinoRoarTheme(themeId = themeId) {
        CompositionLocalProvider(LocalSttCoordinator provides sttCoordinator) {
          Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (!isPrefsReady) {
              Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
              ) {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.Center
                ) {
                  CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                  Spacer(modifier = Modifier.height(14.dp))
                  Text(
                    text = "正在唤醒恐龙日记...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
                  )
                }
              }
            } else {
              MainNavigation(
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
                aiNotificationCoordinator = aiNotificationCoordinator,
                onThemeChanged = { themeId = it }
              )
            }
          }
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    aiNotificationCoordinator.onNotificationIntent(
      logUuid = intent.getStringExtra(AiLocalNotifier.EXTRA_COMPANION_LOG_UUID),
      attachmentUuid = intent.getStringExtra(AiLocalNotifier.EXTRA_COMPANION_ATTACHMENT_UUID),
      playMode = intent.getStringExtra(AiLocalNotifier.EXTRA_COMPANION_PLAY_MODE)
    )
  }

  override fun onResume() {
    super.onResume()
    appUpdateManager.onAppForegroundChanged(true)
    lifecycleScope.launch {
      securePrefs.awaitReady()
      networkRouteManager.raceAndSwitchRoutesOnResume()
      aiNotificationCoordinator.onAppForeground()
    }
  }

  override fun onStop() {
    super.onStop()
    appUpdateManager.onAppForegroundChanged(false)
  }

  override fun onDestroy() {
    super.onDestroy()
    networkRouteManager.stopMonitoring()
  }
}
