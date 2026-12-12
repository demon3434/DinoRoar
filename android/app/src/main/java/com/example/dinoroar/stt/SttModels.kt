package com.example.dinoroar.stt

import com.example.dinoroar.network.ServerSttStateDto
import com.example.dinoroar.network.SttHostedModelDto
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

data class SttModelItemUi(
    val id: String,
    val name: String,
    val engineType: String,
    val badge: String,
    val description: String,
    val approxSizeMb: Int,
    val serverSizeBytes: Long,
    val sha256: String,
    val recommended: Boolean,
    val availableOnServer: Boolean,
    val serverStatus: String,
    val serverDownloadProgress: Int,
    val serverErrorMessage: String,
    val downloadPath: String,
    val isDownloadedLocally: Boolean,
    val localSizeBytes: Long,
    val localSha256: String = "",
    val hasUpdate: Boolean = false
)

data class SttUiState(
    val isFeatureEnabled: Boolean = true,
    val selectedEngineId: String = SttModelManager.ENGINE_SERVER,
    val effectiveEngineId: String = SttModelManager.ENGINE_SERVER,
    val serverStt: ServerSttStateDto = ServerSttStateDto(enabled = true, online = false),
    val hasSyncedServerStatus: Boolean = false,
    val isRefreshingStatus: Boolean = false,
    val isSystemSttSupported: Boolean = false,
    val models: List<SttModelItemUi> = emptyList(),
    val downloadingModelId: String? = null,
    val downloadProgress: Float = 0f,
    val downloadStageText: String = "",
    val totalLocalDiskBytes: Long = 0L
)

sealed interface SttDownloadUiEvent {
    data class Completed(val modelName: String, val isUpdate: Boolean) : SttDownloadUiEvent
    data class Cancelled(val modelName: String) : SttDownloadUiEvent
    data class Failed(val modelName: String, val reason: String) : SttDownloadUiEvent
}

internal object SttArchiveHelper {

    val FALLBACK_MODELS = listOf(
        SttHostedModelDto(
            id = SttModelManager.MODEL_SENSEVOICE_INT8,
            name = "SenseVoiceSmall 中文增强版",
            engine_type = "offline_sensevoice",
            badge = "推荐 · 中文高精",
            description = "阿里通义多语种中文语音模型，普通话、方言与中英混杂准确率极高，原生自带中文标点与数字转换",
            archive_name = "sensevoice_small_int8.zip",
            approx_size_mb = 228,
            recommended = true,
            download_path = "/api/stt/models/sensevoice_small_int8/download"
        ),
        SttHostedModelDto(
            id = SttModelManager.MODEL_PARAFORMER_SMALL_INT8,
            name = "Paraformer 纯中文轻量版",
            engine_type = "offline_paraformer",
            badge = "省空间 · 纯中文",
            description = "阿里达摩院纯中文非自回归轻量模型，存储与运行内存占用极低，适合小内存或存储紧张机型",
            archive_name = "paraformer_zh_small_int8.zip",
            approx_size_mb = 75,
            recommended = false,
            download_path = "/api/stt/models/paraformer_zh_small_int8/download"
        )
    )

    /**
     * 带防目录穿越校验与取消中断响应的 16KB 缓冲流式 ZIP 解压
     */
    fun extractZipSafely(
        zipFile: File,
        targetDir: File,
        checkCancelled: (() -> Unit)? = null
    ) {
        targetDir.mkdirs()
        val canonicalRoot = targetDir.canonicalPath + File.separator
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                checkCancelled?.invoke()
                val entry = zis.nextEntry ?: break
                val cleanName = File(entry.name).name
                if (!entry.isDirectory && cleanName.isNotEmpty()) {
                    val outFile = File(targetDir, cleanName)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        throw SecurityException("检测到非法压缩包路径条目: ${entry.name}")
                    }
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            checkCancelled?.invoke()
                            val n = zis.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    fun isValidModelDir(dir: File): Boolean {
        if (!dir.isDirectory) return false
        val tokens = File(dir, "tokens.txt")
        val hasOnnx = dir.listFiles()?.any {
            it.isFile && it.name.endsWith(".onnx") && it.length() > 1024 * 1024
        } == true
        return tokens.isFile && tokens.length() > 512 && hasOnnx
    }

    fun readLocalModelSha256(dir: File?): String {
        if (dir == null) return ""
        val marker = File(dir, ".sha256")
        return if (marker.isFile) {
            runCatching { marker.readText().trim().lowercase() }.getOrDefault("")
        } else {
            ""
        }
    }

    fun mergeCatalogWithLocal(
        dtos: List<SttHostedModelDto>,
        modelsRootDir: File,
        computeSize: (File?) -> Long
    ): List<SttModelItemUi> {
        return dtos.map { dto ->
            val candidateDir = File(modelsRootDir, dto.id)
            val validDir = if (isValidModelDir(candidateDir)) candidateDir else null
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
                localSizeBytes = computeSize(validDir),
                localSha256 = localSha,
                hasUpdate = hasUpdate
            )
        }
    }

    fun arbitrateEffectiveEngine(
        selected: String,
        serverStt: ServerSttStateDto,
        hasSynced: Boolean,
        models: List<SttModelItemUi>,
        sysSupported: Boolean
    ): String {
        val downloadedModels = models.filter { it.isDownloadedLocally }
        downloadedModels.firstOrNull { it.id == selected }?.let { return it.id }

        if (selected == SttModelManager.ENGINE_SYSTEM) {
            if (sysSupported) return SttModelManager.ENGINE_SYSTEM
            return downloadedModels.firstOrNull()?.id
                ?: if (!hasSynced || serverStt.enabled) SttModelManager.ENGINE_SERVER else SttModelManager.ENGINE_NONE
        }

        if (!hasSynced) return SttModelManager.ENGINE_SERVER
        if (serverStt.enabled) {
            if (!serverStt.online && downloadedModels.isNotEmpty()) {
                return downloadedModels.first().id
            }
            return SttModelManager.ENGINE_SERVER
        }

        if (downloadedModels.isNotEmpty()) return downloadedModels.first().id
        if (sysSupported) return SttModelManager.ENGINE_SYSTEM
        return SttModelManager.ENGINE_NONE
    }
}

