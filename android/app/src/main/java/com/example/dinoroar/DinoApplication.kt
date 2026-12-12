package com.example.dinoroar

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.media.DiagnosticLogger
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class DinoApplication : Application(), ImageLoaderFactory {
    @Inject
    lateinit var securePrefs: SecurePrefs

    override fun onCreate() {
        super.onCreate()
        DiagnosticLogger.initDiskPersistence(this)
        DiagnosticLogger.installCrashHandler()
        val t0 = System.currentTimeMillis()
        securePrefs.warmUpAsync()
        DiagnosticLogger.trace(
            "AppStartup",
            "Application.onCreate 完成 耗时 ${System.currentTimeMillis() - t0}ms"
        )
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                // Android 9+ 使用 ImageDecoderDecoder 硬解 Animated WebP 与 GIF 含完整 8-bit 透明通道
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .crossfade(true)
            .build()
    }
}
