package com.example.dinoroar.ui.diary

import androidx.compose.runtime.Composable
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.repository.CanvasRepository
import com.example.dinoroar.ui.common.ExternalProtectedActivity
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class CanvasExchangeActivity : ExternalProtectedActivity() {

    @Inject
    lateinit var canvasRepository: CanvasRepository

    @Inject
    lateinit var securePrefs: SecurePrefs

    override val baseSecurePrefs: SecurePrefs
        get() = securePrefs

    @Composable
    override fun ProtectedContent() {
        CanvasExchangeScreen(
            canvasRepository = canvasRepository,
            securePrefs = securePrefs,
            onBack = { finish() }
        )
    }
}
