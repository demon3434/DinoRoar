package com.example.dinoroar.stt

import android.content.Context
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.network.AuthInterceptor
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.ServerSttStateDto
import com.example.dinoroar.network.SttHostedModelDto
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
    @ApplicationContext private val context: Context,
    private val securePrefs: SecurePrefs,
    private val apiService: DinoApiService,
    private val authInterceptor: AuthInterceptor,
    private val systemSttEngine: SystemSttEngine,
    private val localSherpaEngine: LocalSherpaEngine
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

    // 专用于大体积模型包下载的流式 OkHttpClient（不挂 HttpLoggingInterceptor.Level.BODY，杜绝内存峰值溢出）
    private val downloadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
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
            cleanupResidualsIfIdle()
            reloadLocalState()
            refreshServerStatus(forceRefresh = false)
        }
    }

    fun getModelsRootDir(): File {
        // L1 设备级永久目录：独立保留离线语音模型，不随换号或切服清理
        return StorageDirs.sttModelsDir(context)
    }

    private fun isValidModelDirectory(dir: File): Boolean {
        if (!dir.isDirectory) return false
        val tokens = File(dir, "tokens.txt")
        val hasOnnx = dir.listFiles()?.any {
            it.isFile && it.name.endsWith(".onnx") && it.length() > 1024 * 1024
        } == true
        return tokens.isFile && tokens.length() > 512 && hasOnnx
    }

    fun getValidLocalModelDir(modelId: String): File? {
        val dir = File(getModelsRootDir(), modelId)
        return if (isValidModelDirectory(dir)) dir else null
    }

    /**
     * 若当前无正在进行的下载任务，自动清扫因强杀进程或锁屏断网遗留的孤儿临时文件
     */
    suspend fun cleanupResidualsIfIdle(): Long = withContext(Dispatchers.IO) {
        if (downloadMutex.isLocked || _uiState.value.downloadingModelId != null) {
            return@withContext 0L
        }
        SttModelDownloadHelper.cleanupOrphanResiduals(
            modelsRootDir = getModelsRootDir(),
            isValidModelDir = ::isValidModelDirectory
        )
    }

    private fun readLocalModelSha256(dir: File?): String {
        if (dir == null) return ""
        val marker = File(dir, ".sha256")
        return if (marker.isFile) {
            try { marker.readText().trim().lowercase() } catch (_: Throwable) { "" }
        } else {
            ""
        }
    }

    private fun mergeCatalogWithLocal(dtos: List<SttHostedModelDto>): List<SttModelItemUi> {
        return dtos.map { dto ->
            val validDir = getValidLocalModelDir(dto.id)
            val localSha = readLocalModelSha256(validDir)
            val serverSha = dto.sha256.trim().lowercase()
            val hasUpdate = validDir != null &&
                dto.available_on_server &&
                localSha.isNotEmpty() &&
                serverSha.isNotEmpty() &&
                localSha != serverSha

            SttModelItemUi(
                id = dto.id,
                name = dto.name,
                engineType = dto.engine_type,
                badge = dto.badge,
                description = dto.description,
                approxSizeMb = dto.approx_size_mb,
                serverSizeBytes = dto.size_bytes,
                sha256 = dto.sha256,
                recommended = dto.recommended,
                availableOnServer = dto.available_on_server,
                serverStatus = dto.status,
                serverDownloadProgress = dto.download_progress,
                serverErrorMessage = dto.error_message,
                downloadPath = dto.download_path.ifBlank { "/api/stt/models/${dto.id}/download" },
                isDownloadedLocally = validDir != null,
                localSizeBytes = SttModelDownloadHelper.computePathSize(validDir),
                localSha256 = localSha,
                hasUpdate = hasUpdate
            )
        }
    }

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
        val mergedModels = mergeCatalogWithLocal(currentDtos)
        val totalDisk = SttModelDownloadHelper.computePathSize(getModelsRootDir())
        val effective = arbitrateEffectiveEngine(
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
            val merged = mergeCatalogWithLocal(catalogDtos)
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

            val effective = arbitrateEffectiveEngine(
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
            val merged = mergeCatalogWithLocal(SttArchiveHelper.FALLBACK_MODELS)
            val totalDisk = SttModelDownloadHelper.computePathSize(getModelsRootDir())
            val offlineServerState = _uiState.value.serverStt.copy(online = false)
            val effective = arbitrateEffectiveEngine(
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

    private fun arbitrateEffectiveEngine(
        selected: String,
        serverStt: ServerSttStateDto,
        hasSynced: Boolean,
        models: List<SttModelItemUi>,
        sysSupported: Boolean
    ): String {
        val downloadedModels = models.filter { it.isDownloadedLocally }
        val chosenLocal = downloadedModels.firstOrNull { it.id == selected }
        if (chosenLocal != null) return chosenLocal.id

        if (selected == ENGINE_SYSTEM) {
            if (sysSupported) return ENGINE_SYSTEM
            return downloadedModels.firstOrNull()?.id
                ?: if (!hasSynced || serverStt.enabled) ENGINE_SERVER else ENGINE_NONE
        }

        if (!hasSynced) return ENGINE_SERVER
        if (serverStt.enabled) {
            if (!serverStt.online && downloadedModels.isNotEmpty()) {
                return downloadedModels.first().id
            }
            return ENGINE_SERVER
        }

        if (downloadedModels.isNotEmpty()) return downloadedModels.first().id
        if (sysSupported) return ENGINE_SYSTEM
        return ENGINE_NONE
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
     * 在单例后台作用域启动模型下载（离开设置页或触发应用内锁屏不会中断，重返设置页可无缝续看进度）
     */
    fun startModelDownload(model: SttModelItemUi, isUpdate: Boolean = false) {
        if (!downloadMutex.tryLock()) {
            _downloadEvents.tryEmit(SttDownloadUiEvent.Failed(model.name, "已有模型正在下载中，请稍候"))
            return
        }

        isDownloadCancelRequested = false
        activeDownloadJob = scope.launch {
            try {
                _uiState.update {
                    it.copy(
                        downloadingModelId = model.id,
                        downloadProgress = 0.01f,
                        downloadStageText = "正在连接服务器请求模型..."
                    )
                }

                SttModelDownloadHelper.executeStreamDownload(
                    httpClient = downloadHttpClient,
                    model = model,
                    rootDir = getModelsRootDir(),
                    isCancelledFlag = { isDownloadCancelRequested },
                    onBindCall = { call -> activeDownloadCall = call },
                    onProgress = { progress, stageText ->
                        _uiState.update {
                            it.copy(
                                downloadProgress = progress,
                                downloadStageText = stageText
                            )
                        }
                    },
                    onBeforeReplaceFinalDir = {
                        localSherpaEngine.releaseIfLoaded(model.id)
                    }
                )

                securePrefs.selectedSttEngine = model.id
                DiagnosticLogger.log(TAG, "I", "离线模型 ${model.id} 下载解压并激活成功")
                _uiState.update {
                    it.copy(downloadingModelId = null, downloadProgress = 0f, downloadStageText = "")
                }
                downloadMutex.unlock()
                reloadLocalState()
                _downloadEvents.tryEmit(SttDownloadUiEvent.Completed(model.name, isUpdate))
            } catch (e: CancellationException) {
                DiagnosticLogger.log(TAG, "I", "已取消离线模型 ${model.id} 下载并清除临时文件")
                _uiState.update {
                    it.copy(downloadingModelId = null, downloadProgress = 0f, downloadStageText = "")
                }
                downloadMutex.unlock()
                reloadLocalState()
                _downloadEvents.tryEmit(SttDownloadUiEvent.Cancelled(model.name))
            } catch (e: Throwable) {
                DiagnosticLogger.log(TAG, "E", "下载离线模型 ${model.id} 失败: ${e.message}", e)
                _uiState.update {
                    it.copy(downloadingModelId = null, downloadProgress = 0f, downloadStageText = "")
                }
                downloadMutex.unlock()
                reloadLocalState()
                _downloadEvents.tryEmit(SttDownloadUiEvent.Failed(model.name, e.message ?: "网络异常"))
            } finally {
                activeDownloadCall = null
                activeDownloadJob = null
                if (downloadMutex.isLocked) {
                    try { downloadMutex.unlock() } catch (_: Throwable) {}
                }
            }
        }
    }

    /**
     * 立即中断当前模型下载流并删除未完成的临时包
     */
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

    fun getBestDownloadedLocalModel(): SttModelItemUi? {
        return _uiState.value.models.firstOrNull { it.isDownloadedLocally }
    }

    fun markServerSttOffline() {
        val current = _uiState.value
        val updatedServer = current.serverStt.copy(
            online = false,
            message = "云端语音识别容器暂不可达"
        )
        val effective = arbitrateEffectiveEngine(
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
