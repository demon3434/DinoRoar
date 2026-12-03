package com.example.dinoroar

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.example.dinoroar.theme.DinoRoarTheme
import com.example.dinoroar.network.NsdHelper
import com.example.dinoroar.network.ConnectionManager
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.media.AudioRecorder
import com.example.dinoroar.media.MediaCompressor
import javax.inject.Inject
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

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

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
 
    networkRouteManager.startMonitoring()

    enableEdgeToEdge()
    setContent {
      val currentUserId by securePrefs.currentUserIdFlow.collectAsState(initial = securePrefs.username)
      var themeId by remember { mutableStateOf(securePrefs.currentThemeId) }

      LaunchedEffect(currentUserId) {
          themeId = securePrefs.currentThemeId
          sttModelManager.reloadLocalState()
          if (!securePrefs.token.isNullOrBlank()) {
              sttModelManager.refreshServerStatus(forceRefresh = true)
          }
      }

      DinoRoarTheme(themeId = themeId) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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
            onThemeChanged = { themeId = it }
          )
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    lifecycleScope.launch {
      networkRouteManager.raceAndSwitchRoutes()
    }
  }

  override fun onDestroy() {
    super.onDestroy()
    networkRouteManager.stopMonitoring()
  }
}
