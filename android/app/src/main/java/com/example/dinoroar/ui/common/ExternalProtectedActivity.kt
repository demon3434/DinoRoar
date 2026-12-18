package com.example.dinoroar.ui.common

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.example.dinoroar.data.local.ActivityStateTracker
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.stt.SttCoordinator
import com.example.dinoroar.theme.DinoRoarTheme
import com.example.dinoroar.ui.common.voice.LocalSttCoordinator
import com.example.dinoroar.ui.lock.DinoLockWrapper
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SttCoordinatorEntryPoint {
    fun sttCoordinator(): SttCoordinator
}

/**
 * 独立子 Activity 安全托管基类。
 * 统一封装 ActivityStateTracker 成对生命周期计数、EdgeToEdge 适配、主题应用、全局语音注入与 DinoLockWrapper 防护。
 */
abstract class ExternalProtectedActivity : ComponentActivity() {

    protected abstract val baseSecurePrefs: SecurePrefs
    protected open val baseSyncManager: SyncManager? = null

    private var hostActivityDepth: Int = 1

    @Composable
    protected abstract fun ProtectedContent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hostActivityDepth = ActivityStateTracker.onExternalActivityStarted()
        enableEdgeToEdge()

        val sttCoordinator = rememberOrFetchSttCoordinator()

        setContent {
            val themeId = remember { baseSecurePrefs.currentThemeId }
            DinoRoarTheme(themeId = themeId) {
                CompositionLocalProvider(LocalSttCoordinator provides sttCoordinator) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        DinoLockWrapper(
                            securePrefs = baseSecurePrefs,
                            syncManager = baseSyncManager,
                            hostActivityDepth = hostActivityDepth
                        ) {
                            ProtectedContent()
                        }
                    }
                }
            }
        }
    }

    private fun rememberOrFetchSttCoordinator(): SttCoordinator? {
        return try {
            EntryPointAccessors.fromApplication(
                applicationContext,
                SttCoordinatorEntryPoint::class.java
            ).sttCoordinator()
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ActivityStateTracker.onExternalActivityDestroyed()
    }
}

