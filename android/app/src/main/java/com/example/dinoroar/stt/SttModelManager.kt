package com.example.dinoroar.stt

import android.content.Context
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.network.AuthInterceptor
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.ServerSttStateDto
import com.example.dinoroar.network.SttHostedModelDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 语音识别状态、模型下载校验与多引擎动态仲裁中心。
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

    init {
        scope.launch {
            reloadLocalState()
            refreshServerStatus(forceRefresh = false)
        }
    }

    fun getModelsRootDir(): File {
        val dir = File(context.filesDir, "stt_models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getValidLocalModelDir(modelId: String): File? {
        val dir = File(getModelsRootDir(), modelId)
        if (!dir.isDirectory) return null
        val tokens = File(dir, "tokens.txt")
        val hasOnnx = dir.listFiles()?.any { it.isFile && it.name.endsWith(".onnx") && it.length() > 1024 * 1024 } == true
        return if (tokens.isFile && tokens.length() > 512 && hasOnnx) dir else null
    }

    private fun computeDirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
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
                localSizeBytes = computeDirSize(validDir),
                localSha256 = localSha,
                hasUpdate = hasUpdate
            )
        }
    }

    suspend fun reloadLocalState() = withContext(Dispatchers.IO) {
        val sysSupported = systemSttEngine.isAvailable()
        val enabled = securePrefs.isSttEnabled
        val selected = securePrefs.selectedSttEngine
        val currentDtos = if (_uiState.value.models.isEmpty()) SttArchiveHelper.FALLBACK_MODELS else _uiState.value.models.map {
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
        val mergedModels = mergeCatalogWithLocal(currentDtos)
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
                models = mergedModels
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
                    models = merged
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            DiagnosticLogger.log(TAG, "W", "拉取服务端 STT 状态失败（可能处于离线状态）: ${e.message}")
            val merged = mergeCatalogWithLocal(SttArchiveHelper.FALLBACK_MODELS)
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
                    models = merged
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

        if (!hasSynced) {
            return ENGINE_SERVER
        }

        if (serverStt.enabled) {
            if (!serverStt.online && downloadedModels.isNotEmpty()) {
                return downloadedModels.first().id
            }
            return ENGINE_SERVER
        }

        if (downloadedModels.isNotEmpty()) {
            return downloadedModels.first().id
        }
        if (sysSupported) {
            return ENGINE_SYSTEM
        }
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

    suspend fun downloadAndActivateModel(model: SttModelItemUi): Result<Unit> = withContext(Dispatchers.IO) {
        if (!downloadMutex.tryLock()) {
            return@withContext Result.failure(IllegalStateException("已有模型正在下载中，请稍候"))
        }

        val rootDir = getModelsRootDir()
        val tempZip = File(rootDir, "${model.id}.download.tmp")
        val stagingExtractDir = File(rootDir, "${model.id}.extract.tmp")
        val finalDir = File(rootDir, model.id)

        try {
            _uiState.update {
                it.copy(
                    downloadingModelId = model.id,
                    downloadProgress = 0.01f,
                    downloadStageText = "正在连接服务器下载模型..."
                )
            }

            tempZip.delete()
            stagingExtractDir.deleteRecursively()

            val relPath = if (model.downloadPath.startsWith("/")) model.downloadPath else "/${model.downloadPath}"
            val req = Request.Builder().url("http://localhost$relPath").get().build()

            var expectedSha256 = model.sha256.trim().lowercase()
            val digest = MessageDigest.getInstance("SHA-256")

            downloadHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = try { resp.body?.string().orEmpty() } catch (_: Throwable) { "" }
                    throw RuntimeException("服务器响应异常 (${resp.code}): ${errBody.take(120)}")
                }
                val headerSha = resp.header("X-Model-Sha256")?.trim()?.lowercase().orEmpty()
                if (headerSha.isNotEmpty()) expectedSha256 = headerSha

                val body = resp.body ?: throw RuntimeException("服务器返回空数据流")
                val totalBytes = body.contentLength().takeIf { it > 0 } ?: model.serverSizeBytes

                body.byteStream().use { input ->
                    FileOutputStream(tempZip).use { output ->
                        val buf = ByteArray(32 * 1024)
                        var downloaded = 0L
                        var lastEmitTime = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            digest.update(buf, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (totalBytes > 0 && now - lastEmitTime >= 80L) {
                                lastEmitTime = now
                                val progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0.01f, 0.90f)
                                val mbDone = downloaded / (1024 * 1024)
                                val mbTotal = totalBytes / (1024 * 1024)
                                _uiState.update {
                                    it.copy(
                                        downloadProgress = progress,
                                        downloadStageText = "正在局域网下载 ($mbDone / $mbTotal MB)..."
                                    )
                                }
                            }
                        }
                    }
                }
            }

            _uiState.update {
                it.copy(downloadProgress = 0.92f, downloadStageText = "正在校验 SHA256 完整性...")
            }

            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha256.isNotEmpty() && actualSha256 != expectedSha256) {
                throw SecurityException("模型文件 SHA256 校验不一致，已丢弃损坏文件")
            }

            _uiState.update {
                it.copy(downloadProgress = 0.95f, downloadStageText = "正在流式解压语音模型...")
            }

            SttArchiveHelper.extractZipSafely(tempZip, stagingExtractDir)
            tempZip.delete()

            val checkTokens = File(stagingExtractDir, "tokens.txt")
            val checkOnnx = stagingExtractDir.listFiles()?.any { it.isFile && it.name.endsWith(".onnx") } == true
            if (!checkTokens.isFile || !checkOnnx) {
                throw IllegalStateException("解压后的模型缺少核心权重或词表文件")
            }

            // 写入服务端归档包的 SHA256 标记，供后续服务端更新权重时自动检测热更新
            try {
                File(stagingExtractDir, ".sha256").writeText(actualSha256)
            } catch (_: Throwable) {}

            localSherpaEngine.releaseIfLoaded(model.id)
            if (finalDir.exists()) finalDir.deleteRecursively()
            if (!stagingExtractDir.renameTo(finalDir)) {
                stagingExtractDir.copyRecursively(finalDir, overwrite = true)
                stagingExtractDir.deleteRecursively()
            }

            securePrefs.selectedSttEngine = model.id
            reloadLocalState()
            DiagnosticLogger.log(TAG, "I", "离线模型 ${model.id} 下载解压并激活成功")
            Result.success(Unit)
        } catch (e: CancellationException) {
            tempZip.delete()
            stagingExtractDir.deleteRecursively()
            throw e
        } catch (e: Throwable) {
            DiagnosticLogger.log(TAG, "E", "下载离线模型 ${model.id} 失败: ${e.message}", e)
            tempZip.delete()
            stagingExtractDir.deleteRecursively()
            Result.failure(e)
        } finally {
            _uiState.update {
                it.copy(downloadingModelId = null, downloadProgress = 0f, downloadStageText = "")
            }
            downloadMutex.unlock()
        }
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

    /**
     * 当运行中云端 STT 请求突发失败（容器宕机/网络中断）时，立即在内存中将服务端标记为离线，
     * 并触发重新仲裁使后续语音输入自动切换至手机本地模型。
     */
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
