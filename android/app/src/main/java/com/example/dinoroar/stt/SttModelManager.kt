package com.example.dinoroar.stt

import android.content.Context
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.network.AuthInterceptor
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.NetworkRouteManager
import com.example.dinoroar.network.SttHostedModelDto
import com.example.dinoroar.network.normalizeServerUrl
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 语音识别状态、后台常驻模型下载控制与多引擎动态仲裁中心。
 */
@Singleton
class SttModelManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val securePrefs: SecurePrefs,
    private val apiService: DinoApiService,
    private val authInterceptor: AuthInterceptor,
    private val systemSttEngine: SystemSttEngine,
    private val localSherpaEngine: LocalSherpaEngine,
    private val networkRouteManager: NetworkRouteManager
) {
    companion object {
        private const val TAG = "SttModelManager"
        const val ENGINE_SERVER = "server"
        const val ENGINE_SYSTEM = "system"
        const val ENGINE_NONE = "none"
        const val MODEL_SENSEVOICE_INT8 = "sensevoice_small_int8"
        const val MODEL_PARAFORMER_SMALL_INT8 = "paraformer_zh_small_int8"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadMutex = Mutex()

    @Volatile
    private var activeDownloadCall: Call? = null
    @Volatile
    private var activeDownloadJob: Job? = null
    @Volatile
    private var isDownloadCancelRequested: Boolean = false
    @Volatile
    private var routeSwitchRestartRequested: Boolean = false

    // 专用于大体积模型包下载的流式 OkHttpClient（30s 流读取超时快速感知半开断网，无 BODY 日志缓冲）
    private val downloadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(authInterceptor)
            .build()
    }

    private val _uiState = MutableStateFlow(SttUiState())
    val uiState: StateFlow<SttUiState> = _uiState.asStateFlow()

    private val _downloadEvents = MutableSharedFlow<SttDownloadUiEvent>(extraBufferCapacity = 4)
    val downloadEvents: SharedFlow<SttDownloadUiEvent> = _downloadEvents.asSharedFlow()

    init {
        scope.launch {
            securePrefs.awaitReady()
            cleanupResidualsIfIdle()
            reloadLocalState()
            refreshServerStatus(forceRefresh = false)
        }
    }

    fun getModelsRootDir(): File = StorageDirs.sttModelsDir(context)

    fun getValidLocalModelDir(modelId: String): File? {
        val dir = File(getModelsRootDir(), modelId)
        return if (SttArchiveHelper.isValidModelDir(dir)) dir else null
    }

    suspend fun cleanupResidualsIfIdle(): Long = withContext(Dispatchers.IO) {
        if (downloadMutex.isLocked || _uiState.value.downloadingModelId != null) {
            return@withContext 0L
        }
        SttModelDownloadHelper.cleanupOrphanResiduals(
            modelsRootDir = getModelsRootDir(),
            isValidModelDir = SttArchiveHelper::isValidModelDir
        )
    }

    private fun mergeModels(dtos: List<SttHostedModelDto>): List<SttModelItemUi> =
        SttArchiveHelper.mergeCatalogWithLocal(
            dtos = dtos,
            modelsRootDir = getModelsRootDir(),
            computeSize = SttModelDownloadHelper::computePathSize
        )

    suspend fun reloadLocalState() = withContext(Dispatchers.IO) {
        cleanupResidualsIfIdle()
        val sysSupported = systemSttEngine.isAvailable()
        val enabled = securePrefs.isSttEnabled
        val selected = securePrefs.selectedSttEngine
        val currentDtos = if (_uiState.value.models.isEmpty()) {
            SttArchiveHelper.FALLBACK_MODELS
        } else {
            _uiState.value.models.map {
                SttHostedModelDto(
                    id = it.id,
                    name = it.name,
                    engine_type = it.engineType,
                    badge = it.badge,
                    description = it.description,
                    approx_size_mb = it.approxSizeMb,
                    size_bytes = it.serverSizeBytes,
                    sha256 = it.sha256,
                    recommended = it.recommended,
                    available_on_server = it.availableOnServer,
                    status = it.serverStatus,
                    download_progress = it.serverDownloadProgress,
                    error_message = it.serverErrorMessage,
                    download_path = it.downloadPath
                )
            }
        }
        val mergedModels = mergeModels(currentDtos)
        val totalDisk = SttModelDownloadHelper.computePathSize(getModelsRootDir())
        val effective = SttArchiveHelper.arbitrateEffectiveEngine(
            selected = selected,
            serverStt = _uiState.value.serverStt,
            hasSynced = _uiState.value.hasSyncedServerStatus,
            models = mergedModels,
            sysSupported = sysSupported
        )
        _uiState.update {
            it.copy(
                isFeatureEnabled = enabled,
                selectedEngineId = selected,
                effectiveEngineId = effective,
                isSystemSttSupported = sysSupported,
                models = mergedModels,
                totalLocalDiskBytes = totalDisk
            )
        }
    }

    suspend fun refreshServerStatus(forceRefresh: Boolean = false) = withContext(Dispatchers.IO) {
        _uiState.update { it.copy(isRefreshingStatus = true) }
        val sysSupported = systemSttEngine.isAvailable()
        try {
            val statusResp = apiService.getSttStatus(refresh = forceRefresh)
            val catalogDtos = statusResp.models.ifEmpty { SttArchiveHelper.FALLBACK_MODELS }
            val merged = mergeModels(catalogDtos)
            val totalDisk = SttModelDownloadHelper.computePathSize(getModelsRootDir())

            var selected = securePrefs.selectedSttEngine
            if (!statusResp.server_stt.enabled && selected == ENGINE_SERVER) {
                val fallbackLocal = merged.firstOrNull { it.isDownloadedLocally }?.id
                    ?: if (sysSupported) ENGINE_SYSTEM else ENGINE_NONE
                if (fallbackLocal != ENGINE_NONE) {
                    securePrefs.selectedSttEngine = fallbackLocal
                    selected = fallbackLocal
                }
            }

            val effective = SttArchiveHelper.arbitrateEffectiveEngine(
                selected = selected,
                serverStt = statusResp.server_stt,
                hasSynced = true,
                models = merged,
                sysSupported = sysSupported
            )

            _uiState.update {
                it.copy(
                    isFeatureEnabled = securePrefs.isSttEnabled,
                    selectedEngineId = selected,
                    effectiveEngineId = effective,
                    serverStt = statusResp.server_stt,
                    hasSyncedServerStatus = true,
                    isRefreshingStatus = false,
                    isSystemSttSupported = sysSupported,
                    models = merged,
                    totalLocalDiskBytes = totalDisk
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            DiagnosticLogger.log(TAG, "W", "拉取服务端 STT 状态失败（可能处于离线状态）: ${e.message}")
            val merged = mergeModels(SttArchiveHelper.FALLBACK_MODELS)
            val totalDisk = SttModelDownloadHelper.computePathSize(getModelsRootDir())
            val offlineServerState = _uiState.value.serverStt.copy(online = false)
            val effective = SttArchiveHelper.arbitrateEffectiveEngine(
                selected = securePrefs.selectedSttEngine,
                serverStt = offlineServerState,
                hasSynced = _uiState.value.hasSyncedServerStatus,
                models = merged,
                sysSupported = sysSupported
            )
            _uiState.update {
                it.copy(
                    isFeatureEnabled = securePrefs.isSttEnabled,
                    selectedEngineId = securePrefs.selectedSttEngine,
                    effectiveEngineId = effective,
                    serverStt = offlineServerState,
                    isRefreshingStatus = false,
                    isSystemSttSupported = sysSupported,
                    models = merged,
                    totalLocalDiskBytes = totalDisk
                )
            }
        }
    }

    suspend fun setFeatureEnabled(enabled: Boolean) {
        securePrefs.isSttEnabled = enabled
        if (!enabled) {
            localSherpaEngine.release()
            systemSttEngine.cancel()
        }
        reloadLocalState()
    }

    suspend fun selectEngine(engineId: String) {
        val prev = securePrefs.selectedSttEngine
        securePrefs.selectedSttEngine = engineId
        if (prev != engineId) {
            localSherpaEngine.release()
        }
        reloadLocalState()
    }

    suspend fun triggerServerModelSync(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val resp = apiService.syncSttModels()
            refreshServerStatus(forceRefresh = true)
            Result.success(resp.message.ifBlank { "已通知服务器后台拉取模型" })
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * 在单例后台作用域启动模型下载：若在外网下载过程中检测到切换回家庭内网，
     * 立即中断外网半开 TCP 流、清理碎片并以高速内网自动重启一次。
     */
    fun startModelDownload(model: SttModelItemUi, isUpdate: Boolean = false) {
        if (!downloadMutex.tryLock()) {
            _downloadEvents.tryEmit(SttDownloadUiEvent.Failed(model.name, "已有模型正在下载中，请稍候"))
            return
        }

        isDownloadCancelRequested = false
        routeSwitchRestartRequested = false
        activeDownloadJob = scope.launch {
            val initialUrl = normalizeServerUrl(securePrefs.serverUrl)
            val startedOnExtranet = !networkRouteManager.isCurrentIntranet()
            var autoRestartedOnIntranet = false
            DiagnosticLogger.trace(
                TAG,
                "开始下载模型 id=${model.id} intranet=${!startedOnExtranet} isUpdate=$isUpdate"
            )

            val routeWatcherJob = if (startedOnExtranet) {
                launch {
                    securePrefs.serverUrlFlow.collect { latestUrl ->
                        val normLatest = normalizeServerUrl(latestUrl)
                        if (normLatest != initialUrl &&
                            networkRouteManager.isCurrentIntranet() &&
                            !autoRestartedOnIntranet &&
                            !isDownloadCancelRequested &&
                            !routeSwitchRestartRequested
                        ) {
                            routeSwitchRestartRequested = true
                            DiagnosticLogger.trace(
                                TAG,
                                "下载中检测到切换至内网($normLatest)，中断外网流并准备内网重下 model=${model.id}"
                            )
                            _uiState.update {
                                it.copy(
                                    downloadProgress = 0.02f,
                                    downloadStageText = "检测到已切回内网，正在切换内网高速重连..."
                                )
                            }
                            activeDownloadCall?.cancel()
                        }
                    }
                }
            } else null

            try {
                _uiState.update {
                    it.copy(
                        downloadingModelId = model.id,
                        downloadProgress = 0.01f,
                        downloadStageText = "正在连接服务器请求模型..."
                    )
                }

                while (true) {
                    routeSwitchRestartRequested = false
                    try {
                        SttModelDownloadHelper.executeStreamDownload(
                            httpClient = downloadHttpClient,
                            model = model,
                            rootDir = getModelsRootDir(),
                            isCancelledFlag = { isDownloadCancelRequested },
                            isRouteSwitchRestartFlag = { routeSwitchRestartRequested },
                            onBindCall = { call -> activeDownloadCall = call },
                            onProgress = { progress, stageText ->
                                _uiState.update {
                                    it.copy(downloadProgress = progress, downloadStageText = stageText)
                                }
                            },
                            onBeforeReplaceFinalDir = {
                                localSherpaEngine.releaseIfLoaded(model.id)
                            }
                        )
                        break
                    } catch (switchAbort: RouteSwitchedDownloadAbortException) {
                        if (autoRestartedOnIntranet || isDownloadCancelRequested) {
                            throw CancellationException("模型下载因切网取消", switchAbort)
                        }
                        autoRestartedOnIntranet = true
                        routeSwitchRestartRequested = false
                        DiagnosticLogger.trace(TAG, "已清理外网碎片，开始通过内网重新下载 model=${model.id}")
                        _uiState.update {
                            it.copy(
                                downloadProgress = 0.02f,
                                downloadStageText = "已切入高速内网，正在重新开始下载..."
                            )
                        }
                    } catch (e: Throwable) {
                        val canSwitchFallback = startedOnExtranet &&
                            !autoRestartedOnIntranet &&
                            !isDownloadCancelRequested &&
                            networkRouteManager.isCurrentIntranet()
                        if (canSwitchFallback && e !is CancellationException) {
                            autoRestartedOnIntranet = true
                            routeSwitchRestartRequested = false
                            DiagnosticLogger.trace(
                                TAG,
                                "外网下载失败(${e.message})且已切入内网，自动以内网重试 model=${model.id}"
                            )
                            _uiState.update {
                                it.copy(
                                    downloadProgress = 0.02f,
                                    downloadStageText = "检测到已切入内网，正在使用内网重试下载..."
                                )
                            }
                        } else {
                            throw e
                        }
                    }
                }

                securePrefs.selectedSttEngine = model.id
                DiagnosticLogger.trace(TAG, "离线模型 ${model.id} 下载解压并激活成功 restarted=$autoRestartedOnIntranet")
                _uiState.update {
                    it.copy(downloadingModelId = null, downloadProgress = 0f, downloadStageText = "")
                }
                routeWatcherJob?.cancel()
                downloadMutex.unlock()
                reloadLocalState()
                _downloadEvents.tryEmit(SttDownloadUiEvent.Completed(model.name, isUpdate))
            } catch (e: CancellationException) {
                DiagnosticLogger.trace(TAG, "已取消离线模型 ${model.id} 下载并清除临时文件")
                _uiState.update {
                    it.copy(downloadingModelId = null, downloadProgress = 0f, downloadStageText = "")
                }
                routeWatcherJob?.cancel()
                downloadMutex.unlock()
                reloadLocalState()
                _downloadEvents.tryEmit(SttDownloadUiEvent.Cancelled(model.name))
            } catch (e: Throwable) {
                DiagnosticLogger.log(TAG, "E", "下载离线模型 ${model.id} 失败: ${e.message}", e)
                _uiState.update {
                    it.copy(downloadingModelId = null, downloadProgress = 0f, downloadStageText = "")
                }
                routeWatcherJob?.cancel()
                downloadMutex.unlock()
                reloadLocalState()
                _downloadEvents.tryEmit(SttDownloadUiEvent.Failed(model.name, e.message ?: "网络异常"))
            } finally {
                routeWatcherJob?.cancel()
                activeDownloadCall = null
                activeDownloadJob = null
                if (downloadMutex.isLocked) {
                    runCatching { downloadMutex.unlock() }
                }
            }
        }
    }

    fun cancelCurrentDownload() {
        if (_uiState.value.downloadingModelId == null) return
        isDownloadCancelRequested = true
        _uiState.update { it.copy(downloadStageText = "正在中断连接并清理临时文件...") }
        activeDownloadCall?.cancel()
        activeDownloadJob?.cancel(CancellationException("用户手动取消模型下载"))
    }

    suspend fun deleteLocalModel(modelId: String) = withContext(Dispatchers.IO) {
        localSherpaEngine.releaseIfLoaded(modelId)
        val dir = File(getModelsRootDir(), modelId)
        if (dir.exists()) dir.deleteRecursively()
        val state = _uiState.value
        if (securePrefs.selectedSttEngine == modelId) {
            val nextLocal = state.models.firstOrNull { it.id != modelId && getValidLocalModelDir(it.id) != null }?.id
            val nextEngine = when {
                nextLocal != null -> nextLocal
                state.serverStt.enabled -> ENGINE_SERVER
                state.isSystemSttSupported -> ENGINE_SYSTEM
                else -> ENGINE_SERVER
            }
            securePrefs.selectedSttEngine = nextEngine
        }
        reloadLocalState()
        DiagnosticLogger.log(TAG, "I", "已清理本地离线模型缓存: $modelId")
    }

    fun getBestDownloadedLocalModel(): SttModelItemUi? =
        _uiState.value.models.firstOrNull { it.isDownloadedLocally }

    fun markServerSttOffline() {
        val current = _uiState.value
        val updatedServer = current.serverStt.copy(
            online = false,
            message = "云端语音识别容器暂不可达"
        )
        val effective = SttArchiveHelper.arbitrateEffectiveEngine(
            selected = current.selectedEngineId,
            serverStt = updatedServer,
            hasSynced = true,
            models = current.models,
            sysSupported = current.isSystemSttSupported
        )
        _uiState.update {
            it.copy(
                serverStt = updatedServer,
                hasSyncedServerStatus = true,
                effectiveEngineId = effective
            )
        }
        DiagnosticLogger.log(TAG, "W", "检测到云端 STT 突发不可用，当前生效引擎已切换为: $effective")
    }

    fun getCurrentEngineDisplayName(): String {
        val st = _uiState.value
        if (!st.isFeatureEnabled) return "已停用"
        return when (val eff = st.effectiveEngineId) {
            ENGINE_SERVER -> "秘密基地服务器"
            ENGINE_SYSTEM -> "系统自带语音"
            ENGINE_NONE -> "待下载离线模型"
            else -> st.models.firstOrNull { it.id == eff }?.name ?: eff
        }
    }
}
