package com.example.dinoroar

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.network.LanBypassProxySelector
import com.example.dinoroar.ui.common.AssetCacheKeyInterceptor
import com.example.dinoroar.ui.common.AssetImageRequests
import dagger.hilt.android.HiltAndroidApp
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class DinoApplication : Application(), ImageLoaderFactory {
    @Inject
    lateinit var securePrefs: SecurePrefs

    companion object {
        private const val MIN_IMAGE_DISK_CACHE_BYTES = 64L * 1024L * 1024L
        private const val MAX_IMAGE_DISK_CACHE_BYTES = 512L * 1024L * 1024L

        /**
         * 按设备可用空间 5% 动态计算 L2 公共图片磁盘缓存上限，安全钳制在 [64 MB, 512 MB]。
         */
        fun computeImageDiskCacheMaxBytes(usableSpaceBytes: Long): Long {
            val fivePercent = (usableSpaceBytes.coerceAtLeast(0L) * 0.05).toLong()
            return fivePercent.coerceIn(MIN_IMAGE_DISK_CACHE_BYTES, MAX_IMAGE_DISK_CACHE_BYTES)
        }
    }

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
        // 独立图片专属 OkHttpClient：不挂 AuthInterceptor（避免静态图携无效 Token/触发 JSON 扫描），
        // 复用 LanBypassProxySelector 确保代理环境下局域网图片直连，并发调优至总 64 / 单域 12。
        val imageOkHttpClient = OkHttpClient.Builder()
            .proxySelector(LanBypassProxySelector)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .dispatcher(
                Dispatcher().apply {
                    maxRequests = 64
                    maxRequestsPerHost = 12
                }
            )
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                if (response.code == 200 && response.header("Cache-Control").isNullOrBlank()) {
                    val fallback = AssetImageRequests.resolveFallbackCacheControl(
                        chain.request().url.encodedPath
                    )
                    if (fallback != null) {
                        return@addNetworkInterceptor response.newBuilder()
                            .header("Cache-Control", fallback)
                            .build()
                    }
                }
                response
            }
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient { imageOkHttpClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                val cacheDir = StorageDirs.imageCacheDir(this)
                DiskCache.Builder()
                    .directory(cacheDir)
                    .maxSizeBytes(computeImageDiskCacheMaxBytes(cacheDir.usableSpace))
                    .build()
            }
            .respectCacheHeaders(true)
            .components {
                add(
                    AssetCacheKeyInterceptor {
                        securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }
                            ?: securePrefs.cachedAnchorServerId?.trim()?.takeIf { it.isNotEmpty() }
                    }
                )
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
