package com.example.dinoroar.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.room.withTransaction
import com.example.dinoroar.data.local.DinoConfigDao
import com.example.dinoroar.data.local.DinoConfigEntity
import com.example.dinoroar.data.local.DinoDatabase
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.repository.CanvasRepository
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.network.DinoApiService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.ExistingWorkPolicy
import androidx.work.BackoffPolicy
import androidx.work.WorkRequest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import kotlin.coroutines.coroutineContext

sealed interface SyncState {
    object Idle : SyncState
    object Syncing : SyncState
    object Success : SyncState
    data class Error(val error: String) : SyncState
}

@Singleton
class SyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: DinoDatabase,
    private val apiService: DinoApiService,
    private val securePrefs: SecurePrefs,
    private val dinoConfigDao: DinoConfigDao,
    private val relationshipSyncer: RelationshipSyncer,
    private val diaryLogSyncer: DiaryLogSyncer,
    private val attachmentFileSyncer: AttachmentFileSyncer,
    private val stickerAssetSyncer: StickerAssetSyncer,
    private val canvasRepository: CanvasRepository,
    private val syncSessionGate: SyncSessionGate,
    private val okHttpClient: okhttp3.OkHttpClient
) {
    private val TAG = "SyncManager"
    private val coroutineScope = CoroutineScope(Dispatchers.IO)

    private data class SyncRequest(
        val isManual: Boolean,
        val deferred: CompletableDeferred<SyncState>
    )

    private val triggerChannel = Channel<Unit>(Channel.CONFLATED)
    private val pendingRequests = mutableListOf<SyncRequest>()
    private val requestLock = Any()
    private val pipelineMutex = Mutex()
    @Volatile
    private var isResetting: Boolean = false
    @Volatile
    private var activePipelineJob: Job? = null
    private var idleResetJob: Job? = null

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    init {
        registerNetworkCallback()
        startSyncConsumer()
    }

    private fun startSyncConsumer() {
        coroutineScope.launch {
            for (signal in triggerChannel) {
                while (true) {
                    val batch = synchronized(requestLock) {
                        if (pendingRequests.isEmpty()) {
                            null
                        } else {
                            val list = ArrayList(pendingRequests)
                            pendingRequests.clear()
                            list
                        }
                    } ?: break

                    if (isResetting) {
                        batch.forEach { req ->
                            runCatching { req.deferred.complete(SyncState.Idle) }
                        }
                        continue
                    }

                    val isManual = batch.any { it.isManual }
                    var result: SyncState = SyncState.Idle
                    pipelineMutex.withLock {
                        if (isResetting) {
                            result = SyncState.Idle
                        } else {
                            val job = coroutineScope.launch(start = CoroutineStart.LAZY) {
                                result = try {
                                    doSyncPipeline(isManual)
                                } catch (ce: CancellationException) {
                                    Log.i(TAG, "同步流水线已因会话重置被取消: ${ce.message}")
                                    _syncState.value = SyncState.Idle
                                    SyncState.Idle
                                } catch (t: Throwable) {
                                    Log.e(TAG, "Fatal error in sync consumer pipeline: ${t.message}", t)
                                    val err = SyncState.Error("同步遇到未预期异常: ${t.message ?: "未知错误"}")
                                    _syncState.value = err
                                    err
                                }
                            }
                            activePipelineJob = job
                            if (isResetting) {
                                job.cancel()
                            } else {
                                job.start()
                                job.join()
                            }
                            activePipelineJob = null
                        }
                    }
                    for (req in batch) {
                        try {
                            req.deferred.complete(result)
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to notify caller deferred: ${e.message}")
                        }
                    }
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val request = android.net.NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    Log.i(TAG, "Network restored (onAvailable). Triggering auto-sync for lock pattern and user data...")
                    coroutineScope.launch {
                        try {
                            sync()
                        } catch (e: Exception) {
                            Log.w(TAG, "Auto-sync on network restored failed: ${e.message}")
                        }
                    }
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register network callback: ${e.message}")
        }
    }

    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun syncDinoConfig() = withContext(Dispatchers.IO) {
        val sessionToken = syncSessionGate.captureToken()
        try {
            val serverConfigs = apiService.getDinoConfig()
            syncSessionGate.ensureValid(sessionToken)
            val entities = serverConfigs.map { dto ->
                DinoConfigEntity(
                    id = dto.id,
                    legacyKey = dto.legacy_key,
                    name = dto.name,
                    moodLabel = dto.mood_label,
                    moodTip = dto.mood_tip,
                    imageUrl = dto.image_url,
                    moodScore = dto.mood_score,
                    sortOrder = dto.sort_order,
                    isActive = dto.is_active
                )
            }
            database.withTransaction {
                dinoConfigDao.deleteAll()
                dinoConfigDao.insertOrUpdateAll(entities)
            }
            Log.i(TAG, "Dinosaur configs synced successfully.")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Dinosaur config synchronization failed: ${e.message}", e)
        }
    }

    suspend fun syncUserProfile(): Boolean = withContext(Dispatchers.IO) {
        val sessionToken = syncSessionGate.captureToken()
        val token = securePrefs.token ?: return@withContext false

        val primaryUrl = securePrefs.serverUrl
        val intranetUrl = securePrefs.intranetUrl
        val extranetUrl = securePrefs.extranetUrl

        val urlsToTry = mutableListOf<String>()
        primaryUrl?.takeIf { it.isNotBlank() }?.let { urlsToTry.add(it) }
        extranetUrl?.takeIf { it.isNotBlank() && !urlsToTry.contains(it) }?.let { urlsToTry.add(it) }
        intranetUrl?.takeIf { it.isNotBlank() && !urlsToTry.contains(it) }?.let { urlsToTry.add(it) }

        if (urlsToTry.isEmpty()) return@withContext false

        val shortClient = okHttpClient.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .build()

        for (baseUrl in urlsToTry) {
            coroutineContext.ensureActive()
            syncSessionGate.ensureValid(sessionToken)
            val probeStartMs = System.currentTimeMillis()
            try {
                val cleanUrl = baseUrl.removeSuffix("/")
                val request = Request.Builder()
                    .url("$cleanUrl/api/auth/me")
                    .header("Authorization", "Bearer $token")
                    .build()

                val call = shortClient.newCall(request)
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                    if (cause != null) call.cancel()
                }
                try {
                    call.execute().use { response ->
                        syncSessionGate.ensureValid(sessionToken)
                        DiagnosticLogger.trace(
                            TAG,
                            "探测线路 $cleanUrl -> HTTP ${response.code} (${System.currentTimeMillis() - probeStartMs}ms)"
                        )
                        if (response.isSuccessful) {
                            val bodyStr = response.body?.string() ?: ""
                            if (bodyStr.contains("lock_pattern")) {
                                val patternMatcher = java.util.regex.Pattern.compile("\"lock_pattern\"\\s*:\\s*\"([^\"]+)\"")
                                val matcher = patternMatcher.matcher(bodyStr)
                                if (matcher.find()) {
                                    val remotePattern = matcher.group(1)
                                    if (!remotePattern.isNullOrBlank()) {
                                        syncSessionGate.ensureValid(sessionToken)
                                        if (securePrefs.serverUrl != baseUrl) {
                                            Log.i(TAG, "Switching active serverUrl to working URL: $baseUrl")
                                            securePrefs.serverUrl = baseUrl
                                        }
                                        val isPatternChanged = remotePattern != securePrefs.lockPattern
                                        if (isPatternChanged) {
                                            Log.i(TAG, "Lock pattern updated remotely: $remotePattern (was ${securePrefs.lockPattern})")
                                            securePrefs.lockPattern = remotePattern
                                            securePrefs.lockVersion = securePrefs.lockVersion + 1
                                        }

                                        if (bodyStr.contains("lock_reset_flag") && bodyStr.contains("default_requested")) {
                                            try {
                                                syncSessionGate.ensureValid(sessionToken)
                                                apiService.updateLockPattern(com.example.dinoroar.network.UserUpdateLock(lock_pattern = securePrefs.lockPattern))
                                                Log.i(TAG, "Confirmed lock reset to server. lock_reset_flag cleared.")
                                            } catch (e: Exception) {
                                                if (e is CancellationException) throw e
                                                Log.w(TAG, "Failed to confirm lock reset to server: ${e.message}")
                                            }
                                        }

                                        return@withContext isPatternChanged
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    cancelHandle?.dispose()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "syncUserProfile fast probe failed for $baseUrl: ${e.message}")
                DiagnosticLogger.trace(
                    TAG,
                    "探测线路失败 $baseUrl (${System.currentTimeMillis() - probeStartMs}ms): ${e.message}"
                )
            }
        }
        return@withContext false
    }

    /**
     * 中断全部进行中的同步协程并挂起等待至空闲，防止清库过程发生旧响应异步回写。
     */
    suspend fun cancelAndAwaitIdle() {
        try {
            beginResetAndAwaitIdle()
        } finally {
            endReset()
        }
    }

    internal suspend fun beginResetAndAwaitIdle() {
        isResetting = true
        syncSessionGate.advanceGeneration()
        val dropped = synchronized(requestLock) {
            val copy = ArrayList(pendingRequests)
            pendingRequests.clear()
            copy
        }
        dropped.forEach { req ->
            runCatching { req.deferred.complete(SyncState.Idle) }
        }
        idleResetJob?.cancel()
        activePipelineJob?.cancel()
        pipelineMutex.withLock {
            activePipelineJob?.join()
        }
        if (_syncState.value is SyncState.Syncing) {
            _syncState.value = SyncState.Idle
        }
    }

    internal fun endReset() {
        isResetting = false
    }

    /**
     * 外部调用的统一同步入口：非阻塞发起、零竞态、绝对不丢更新
     * 所有并发触发自动合并批处理，每个调用方准确挂起等待当前批次执行完成并返回终态
     */
    suspend fun sync(isManual: Boolean = false): SyncState {
        if (isResetting) {
            return SyncState.Idle
        }
        val deferred = CompletableDeferred<SyncState>()
        synchronized(requestLock) {
            if (isResetting) return SyncState.Idle
            pendingRequests.add(SyncRequest(isManual, deferred))
        }
        triggerChannel.trySend(Unit)
        return deferred.await()
    }

    private suspend fun doSyncPipeline(isManual: Boolean): SyncState = withContext(Dispatchers.IO) {
        idleResetJob?.cancel()
        if (isResetting) {
            _syncState.value = SyncState.Idle
            return@withContext SyncState.Idle
        }
        val sessionToken = syncSessionGate.captureToken()

        if (securePrefs.token == null) {
            val err = "Cannot sync: User not authenticated."
            Log.e(TAG, err)
            val errState = SyncState.Error(err)
            _syncState.value = errState
            return@withContext errState
        }

        if (!isNetworkConnected()) {
            val err = "No network connection. Sync queued."
            Log.w(TAG, err)
            val errState = SyncState.Error(err)
            _syncState.value = errState
            return@withContext errState
        }

        _syncState.value = SyncState.Syncing
        val pipelineStartMs = System.currentTimeMillis()
        DiagnosticLogger.trace(TAG, "开始全量同步 isManual=$isManual server=${securePrefs.serverUrl}")

        try {
            syncSessionGate.ensureValid(sessionToken)
            // 阶段0：用户个人信息与解锁序列拉取，配置与贴纸拉取
            DiagnosticLogger.traceStage(TAG, "阶段0a-用户信息与线路探测") { syncUserProfile() }
            syncSessionGate.ensureValid(sessionToken)
            DiagnosticLogger.traceStage(TAG, "阶段0b-恐龙配置") { syncDinoConfig() }
            syncSessionGate.ensureValid(sessionToken)
            DiagnosticLogger.traceStage(TAG, "阶段0c-贴纸库存下行") { stickerAssetSyncer.syncStickerInventoryDown() }
            syncSessionGate.ensureValid(sessionToken)
            DiagnosticLogger.traceStage(TAG, "阶段0d-画布配置与库存") {
                try {
                    canvasRepository.syncCanvasesAndInventory()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e(TAG, "Canvas sync failed gracefully in main pipeline: ${e.message}", e)
                }
            }

            syncSessionGate.ensureValid(sessionToken)
            // 阶段1：关系人/分类同步（优雅降级内部消化，不腰斩主干数据）
            DiagnosticLogger.traceStage(TAG, "阶段1-关系人与分类") { relationshipSyncer.syncRelationship() }

            syncSessionGate.ensureValid(sessionToken)
            // 阶段2：日志同步（受 Room withTransaction 事务保护）
            DiagnosticLogger.traceStage(TAG, "阶段2-日记正文同步") { diaryLogSyncer.syncLogs(isManual) }

            syncSessionGate.ensureValid(sessionToken)
            // 阶段3：附件物理文件上传与MD5秒传同步
            val attachmentResult = DiagnosticLogger.traceStage(TAG, "阶段3-附件同步") { attachmentFileSyncer.syncAttachments(isManual) }

            syncSessionGate.ensureValid(sessionToken)
            // 阶段4：贴纸与蛋能量库存资产同步上报
            DiagnosticLogger.traceStage(TAG, "阶段4-贴纸库存上报") { stickerAssetSyncer.syncStickerInventoryUp() }
            syncSessionGate.ensureValid(sessionToken)

            if (!attachmentResult.isAllSuccess) {
                val partialErrMsg = "日记已同步，但有 ${attachmentResult.failedCount} 个多媒体附件未能上传"
                Log.w(TAG, partialErrMsg)
                DiagnosticLogger.trace(TAG, "同步部分完成，总耗时 ${System.currentTimeMillis() - pipelineStartMs}ms: $partialErrMsg")
                val partialErrState = SyncState.Error(partialErrMsg)
                _syncState.value = partialErrState
                return@withContext partialErrState
            }

            DiagnosticLogger.trace(TAG, "全量同步成功，总耗时 ${System.currentTimeMillis() - pipelineStartMs}ms")
            _syncState.value = SyncState.Success

            // 成功后 3 秒自动平滑复位为 Idle 状态
            idleResetJob?.cancel()
            idleResetJob = coroutineScope.launch {
                delay(3000)
                if (_syncState.value is SyncState.Success) {
                    _syncState.value = SyncState.Idle
                }
            }

            SyncState.Success
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val errMsg = "Sync exception: ${e.message ?: "Unknown error"}"
            Log.e(TAG, errMsg, e)
            val errState = SyncState.Error(errMsg)
            _syncState.value = errState
            errState
        }
    }

    fun scheduleBackgroundSync() {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            
            val syncWorkRequest = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    WorkRequest.MIN_BACKOFF_MILLIS,
                    TimeUnit.MILLISECONDS
                )
                .build()

            WorkManager.getInstance(context)
                .enqueueUniqueWork(
                    "DinoRoarSyncWork",
                    ExistingWorkPolicy.KEEP,
                    syncWorkRequest
                )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule background sync with WorkManager: ${e.message}", e)
        }
    }

    fun isOnline(): Boolean {
        return isNetworkConnected() && securePrefs.token != null
    }

    /**
     * 单篇日记云端强制预拉取代理（Fetch-Before-Edit 机制）
     */
    suspend fun refreshSingleLog(uuid: String): Boolean {
        return diaryLogSyncer.fetchAndPersistLatestLog(uuid)
    }
}
