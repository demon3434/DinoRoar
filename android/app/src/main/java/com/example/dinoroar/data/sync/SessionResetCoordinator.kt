package com.example.dinoroar.data.sync

import android.content.Context
import androidx.work.WorkManager
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.example.dinoroar.appupdate.AppUpdateManager
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.network.MediaCacheManager
import com.example.dinoroar.network.StickerConfigCache
import com.example.dinoroar.stt.SttModelManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 会话与服务器切换原子重置作用域。
 */
enum class ResetScope {
    /** 退登、同服换号、401 换号覆盖：保留 L1 与 L2（同服公共素材缓存），全清 L3 会话数据 */
    USER_ONLY,

    /** 切换服务器或主动断开服务器连接：保留 L1（离线 STT 模型与设备级白名单偏好），全清 L2 + L3 */
    FULL_SERVER_RESET
}

/**
 * 重置管线 6 个步骤的原子动作抽象，便于单测在不依赖 Android 运行时的情况下校验执行顺序与分区边界。
 */
internal data class ResetPipelineActions(
    val advanceSyncGeneration: () -> Unit,
    val cancelWorkManager: suspend () -> Unit,
    val beginSyncResetAndAwaitIdle: suspend () -> Unit,
    val endSyncReset: () -> Unit,
    val cancelSttDownload: () -> Unit,
    val clearDatabase: suspend () -> Unit,
    val clearSessionPrefs: () -> Unit,
    val clearStickerMemoryCache: () -> Unit,
    val clearActiveServerUrl: () -> Unit,
    val clearUserScopedMedia: suspend () -> Unit,
    val clearExoMediaCache: suspend () -> Unit,
    val clearServerScopedCache: suspend () -> Unit,
    val clearImageCache: suspend () -> Unit,
    val cancelAppUpdateDownload: () -> Unit = {},
    val clearAiSessionState: () -> Unit = {}
)

/**
 * 会话与服务器隔离统一重置协调器（遵循 ADR-0003）。
 *
 * 将散落在登出、换号、401 覆盖、切换服务器与断开连接等入口的清理操作收口为单一事务流：
 * 1. 推进同步代际并取消 WorkManager 后台同步；
 * 2. 中断等待进行中的 SyncManager 管线彻底收尾；
 * 3. 切服时中断进行中的旧服 STT 模型下载（绝不删除已下载至 L1 的 `filesDir/stt_models/`）；
 * 4. 在挂起事务中整库全清 Room 全表；
 * 5. 整文件清空 `dinoroar_session_prefs` 与内存贴纸映射缓存（断连时同步清除 L1 服务器地址）；
 * 6. 清理 L3 隐私媒体与 ExoPlayer 分片；切服或断连时追加清理 L2 公共素材与 Coil 图片缓存。
 */
@Singleton
class SessionResetCoordinator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repository: DataRepository,
    private val securePrefs: SecurePrefs,
    private val syncManager: SyncManager,
    private val syncSessionGate: SyncSessionGate,
    private val sttModelManager: SttModelManager,
    private val appUpdateManager: AppUpdateManager,
    private val aiNotificationCoordinator: AiNotificationCoordinator
) {
    private val resetMutex = Mutex()

    companion object {
        private const val SYNC_WORK_NAME = "DinoRoarSyncWork"

        internal suspend fun executeResetPipeline(
            scope: ResetScope,
            clearActiveServerUrl: Boolean,
            actions: ResetPipelineActions
        ) {
            // 1. 立即提升代际版本号，阻断任意滞后 HTTP 响应落库，并取消后台定时同步任务与伙伴提醒轮询
            actions.advanceSyncGeneration()
            actions.cancelWorkManager()
            actions.clearAiSessionState()

            // 2. 建立同步屏蔽屏障并挂起等待当前活跃同步彻底结束
            actions.beginSyncResetAndAwaitIdle()
            try {
                // 3. 切服或断连时中断正在下载的旧服 STT 任务与 APK 自更新下载，但 100% 保留 L1 已落地模型权重
                if (scope == ResetScope.FULL_SERVER_RESET) {
                    actions.cancelSttDownload()
                    actions.cancelAppUpdateDownload()
                }

                // 4. 在事务内整库全清 Room（涵盖未来所有新增公共素材/业务表）
                actions.clearDatabase()

                // 5. 清空 L3 会话首选项与内存配置缓存；断连时额外移除活跃服务器 URL（保留 STT 偏好）
                actions.clearSessionPrefs()
                actions.clearStickerMemoryCache()
                if (clearActiveServerUrl) {
                    actions.clearActiveServerUrl()
                }

                // 6. 按三级分区清理磁盘与媒体缓存
                actions.clearUserScopedMedia()
                actions.clearExoMediaCache()
                if (scope == ResetScope.FULL_SERVER_RESET) {
                    actions.clearServerScopedCache()
                    actions.clearImageCache()
                }
            } finally {
                // 重新置位代际并解除屏蔽，使后续新账号/新服登录后的同步恢复可用
                actions.advanceSyncGeneration()
                actions.endSyncReset()
            }
        }
    }

    /**
     * 按指定作用域执行串口化 6 步原子重置。
     */
    @OptIn(ExperimentalCoilApi::class)
    suspend fun reset(
        scope: ResetScope,
        clearActiveServerUrl: Boolean = false
    ) {
        resetMutex.withLock {
            val resetStartMs = System.currentTimeMillis()
            DiagnosticLogger.trace("SessionReset", "开始会话重置 scope=$scope clearUrl=$clearActiveServerUrl")
            val actions = ResetPipelineActions(
                advanceSyncGeneration = { syncSessionGate.advanceGeneration() },
                cancelWorkManager = {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            WorkManager.getInstance(context)
                                .cancelUniqueWork(SYNC_WORK_NAME)
                                .result
                                .get()
                        }
                    }
                },
                beginSyncResetAndAwaitIdle = {
                    val t0 = System.currentTimeMillis()
                    syncManager.beginResetAndAwaitIdle()
                    DiagnosticLogger.trace("SessionReset", "等待旧同步任务结束耗时 ${System.currentTimeMillis() - t0}ms")
                },
                endSyncReset = { syncManager.endReset() },
                cancelSttDownload = { sttModelManager.cancelCurrentDownload() },
                clearDatabase = {
                    val t0 = System.currentTimeMillis()
                    repository.clearAllData()
                    DiagnosticLogger.trace("SessionReset", "清理 Room 数据库耗时 ${System.currentTimeMillis() - t0}ms")
                },
                clearSessionPrefs = { securePrefs.clearSessionPrefs() },
                clearStickerMemoryCache = { StickerConfigCache.clear() },
                clearActiveServerUrl = { securePrefs.clearActiveServerUrl() },
                clearUserScopedMedia = {
                    withContext(Dispatchers.IO) {
                        StorageDirs.clearUserScopedMedia(context)
                    }
                },
                clearExoMediaCache = {
                    withContext(Dispatchers.IO) {
                        MediaCacheManager.clearCache(context)
                    }
                },
                clearServerScopedCache = {
                    val t0 = System.currentTimeMillis()
                    withContext(Dispatchers.IO) {
                        StorageDirs.clearServerScopedCache(context)
                    }
                    DiagnosticLogger.trace("SessionReset", "清理 L2 公共素材缓存耗时 ${System.currentTimeMillis() - t0}ms")
                },
                clearImageCache = {
                    val t0 = System.currentTimeMillis()
                    withContext(Dispatchers.Main.immediate) {
                        runCatching { context.imageLoader.memoryCache?.clear() }
                    }
                    withContext(Dispatchers.IO) {
                        runCatching { context.imageLoader.diskCache?.clear() }
                    }
                    DiagnosticLogger.trace("SessionReset", "清理 Coil 图片缓存耗时 ${System.currentTimeMillis() - t0}ms")
                },
                cancelAppUpdateDownload = { appUpdateManager.onServerReset() },
                clearAiSessionState = { aiNotificationCoordinator.resetForSessionChange() }
            )
            executeResetPipeline(
                scope = scope,
                clearActiveServerUrl = clearActiveServerUrl,
                actions = actions
            )
            DiagnosticLogger.trace("SessionReset", "会话重置完成，总耗时 ${System.currentTimeMillis() - resetStartMs}ms")
        }
    }
}
