package com.example.dinoroar.ui.diary

import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.LogWithConfig
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.data.sync.AiNotificationCoordinator
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.StickerConfigCache
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.normalizeServerUrl
import com.example.dinoroar.ui.common.PhotoPlayOverlayUiState
import com.example.dinoroar.ui.common.downloadAttachmentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val BackgroundDownloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * 日记详情页 ViewModel：
 * 托管日记数据、关联人物与画布流、贴纸配置拉取、多媒体缓存下载、路人转正与日记软删。
 */
class LogDetailViewModel(
    private val repository: DataRepository,
    private val syncManager: SyncManager,
    private val apiService: DinoApiService,
    val securePrefs: SecurePrefs,
    private val logUuid: String
) : ViewModel() {

    val serverBaseUrl: StateFlow<String> = securePrefs.serverUrlFlow
        .map { normalizeServerUrl(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = normalizeServerUrl(securePrefs.serverUrl)
        )

    val stickersConfig: StateFlow<List<StickerConfigDto>> = combine(
        StickerConfigCache.stickersFlow,
        securePrefs.stickerConfigCacheFlow
    ) { memoryDtos, cacheStr ->
        if (memoryDtos.isNotEmpty()) {
            memoryDtos
        } else {
            StickerConfigCache.parseStickerConfigIntMap(cacheStr).map { (id, url) ->
                StickerConfigDto(
                    id = id,
                    name = "贴纸#$id",
                    image_url = url,
                    sort_order = id,
                    exchange_price = 0,
                    created_at = ""
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = StickerConfigCache.get()
    )

    var logWithConfig by mutableStateOf<LogWithConfig?>(null)
        private set

    val attachments = repository.getAttachmentsForLogFlow(logUuid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val associatedPersons = repository.getPersonsForLogFlow(logUuid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allCategories = repository.allCategories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val logCanvas = repository.getLogCanvasByUuidFlow(logUuid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val canvasImageUrl = repository.getCanvasImageUrlFlow(logUuid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val isDownloadingMap = mutableStateMapOf<String, Boolean>()

    // 托管全屏大图预览与「逗一逗小恐龙」浮层状态（后台队列任务独立持久化，切图/关图绝不取消）
    var previewingImageUuid by mutableStateOf<String?>(null)
        private set

    var photoPlayState by mutableStateOf(PhotoPlayOverlayUiState())
        private set

    init {
        refreshLog()
        viewModelScope.launch {
            try {
                val flatList = apiService.getStickerRenderMap().map { it.toConfigDto() }
                if (flatList.isNotEmpty()) {
                    StickerConfigCache.set(flatList)
                    securePrefs.stickerConfigCache = flatList.joinToString(",") { "${it.id}:${it.image_url}" }
                }
            } catch (e: Exception) {
                Log.e("LogDetailViewModel", "加载贴纸渲染映射失败: ${e.message}")
            }
        }
    }

    /**
     * 重新从本地 Room 加载日记主体与心情配置，保证编辑保存返回后详情视图同步刷新。
     */
    fun refreshLog() {
        viewModelScope.launch {
            logWithConfig = repository.getLogWithConfigByUuid(logUuid)
        }
    }

    /**
     * 确保图片附件本地可用；若不存在则从服务端下载并回写本地缓存路径。
     */
    suspend fun ensureImageDownloaded(context: Context, att: AttachmentEntity, targetFile: File): Boolean {
        if (targetFile.exists()) return true
        isDownloadingMap[att.uuid] = true
        return try {
            Toast.makeText(context, "正在从秘密基地拉取图片留念...", Toast.LENGTH_SHORT).show()
            val ok = downloadAttachmentFile(apiService, att.uuid, targetFile)
            if (!ok) {
                Toast.makeText(context, "拉取图片失败，请检查网络连接！", Toast.LENGTH_SHORT).show()
                false
            } else {
                viewModelScope.launch(Dispatchers.IO) {
                    repository.insertAttachment(att.copy(localFilePath = targetFile.absolutePath))
                }
                true
            }
        } finally {
            isDownloadingMap.remove(att.uuid)
        }
    }

    /**
     * 点击视频时立即锁定播放 URL（防止后台下载完成后触发 recomposition 重建 ExoPlayer）。
     */
    fun resolveVideoPlayUrl(att: AttachmentEntity, localFile: File): String {
        val baseUrl = serverBaseUrl.value
        val tk = securePrefs.token ?: ""
        val localExists = localFile.exists()
        val url = if (localExists) {
            Uri.fromFile(localFile).toString()
        } else {
            "$baseUrl/api/attachments/download/${att.uuid}?token=$tk"
        }
        DiagnosticLogger.log(
            "LogDetailScreen",
            "I",
            "Video thumbnail clicked: uuid=${att.uuid}, fileExists=$localExists, path=${localFile.absolutePath}"
        )
        return url
    }

    /**
     * 视频播放器关闭后静默后台下载并落盘，避免与流媒体播放竞争带宽。
     */
    fun cacheVideoInBackground(att: AttachmentEntity, cacheDir: File) {
        BackgroundDownloadScope.launch {
            val destFile = StorageDirs.resolveUserMediaFile(
                baseOrScopedCacheDir = cacheDir,
                localFilePath = att.localFilePath,
                fileName = "${att.uuid}_video.mp4"
            )
            if (!destFile.exists()) {
                val ok = downloadAttachmentFile(apiService, att.uuid, destFile)
                if (ok) {
                    repository.insertAttachment(att.copy(localFilePath = destFile.absolutePath))
                }
            }
        }
    }

    /**
     * 音频播放结束后静默将录音文件落盘并记录到 Room。
     */
    fun cacheAudioAfterPlayback(att: AttachmentEntity, cacheDir: File) {
        val existingFile = StorageDirs.resolveUserMediaFile(
            baseOrScopedCacheDir = cacheDir,
            localFilePath = att.localFilePath,
            fileName = "${att.uuid}.m4a"
        )
        if (existingFile.exists()) return
        BackgroundDownloadScope.launch {
            val ok = downloadAttachmentFile(apiService, att.uuid, existingFile)
            if (ok) {
                repository.insertAttachment(att.copy(localFilePath = existingFile.absolutePath))
            }
        }
    }

    /**
     * 将临时路人转正为正式关系人物。
     */
    fun promoteTemporaryPerson(
        person: PersonEntity,
        name: String,
        abbrev: String,
        relation: String,
        categoryUuid: String,
        colorTag: String,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            val updated = person.copy(
                name = name.trim(),
                abbreviation = abbrev.uppercase(Locale.US),
                relationship = relation.trim(),
                categoryUuid = categoryUuid,
                colorTag = colorTag,
                isTemporary = false,
                isSynced = false
            )
            repository.insertPerson(updated)
            onSuccess()
        }
    }

    /**
     * 打开全屏大图预览；切图绝不取消已入队的后台任务，带 initialPlayMode 时自动展开对应花样。
     */
    fun openImagePreview(attachmentUuid: String, initialPlayMode: String? = null) {
        previewingImageUuid = attachmentUuid
        photoPlayState = if (photoPlayState.attachmentUuid == attachmentUuid) {
            if (!initialPlayMode.isNullOrBlank()) {
                photoPlayState.copy(expanded = true, selectedMode = initialPlayMode)
            } else {
                photoPlayState
            }
        } else {
            PhotoPlayOverlayUiState(
                attachmentUuid = attachmentUuid,
                expanded = !initialPlayMode.isNullOrBlank(),
                selectedMode = initialPlayMode?.takeIf { it.isNotBlank() }
            )
        }
    }

    /**
     * 关闭全屏大图预览；后台队列仍持续执行并会在完成后推送通知。
     */
    fun closeImagePreview() {
        previewingImageUuid = null
        photoPlayState = PhotoPlayOverlayUiState()
    }

    /**
     * 更新当前正在预览图片对应的互动浮层 UI 状态。
     */
    fun updatePhotoPlayState(newState: PhotoPlayOverlayUiState) {
        val currentAttachment = previewingImageUuid ?: return
        if (newState.attachmentUuid == currentAttachment) {
            photoPlayState = newState
        }
    }

    /**
     * 异步入队「逗一逗小恐龙」看图互动任务（命中缓存秒返、撞限回填 queued_logs 就地解堵）。
     */
    fun enqueuePhotoPlay(
        aiRepository: AiRepository,
        aiNotificationCoordinator: AiNotificationCoordinator?,
        attachmentUuid: String,
        mode: String,
        forceRefresh: Boolean,
        isOnline: Boolean,
        templateMode: String,
        templateId: Int?,
        companionName: String,
        canTriggerPlay: Boolean,
        onToast: (String) -> Unit
    ) {
        val baseState = if (photoPlayState.attachmentUuid == attachmentUuid) {
            photoPlayState
        } else {
            PhotoPlayOverlayUiState(attachmentUuid = attachmentUuid)
        }
        photoPlayState = baseState.copy(
            attachmentUuid = attachmentUuid,
            selectedMode = mode,
            localReactionReply = null,
            hintMessage = null,
            isUnreadableHint = false,
            quotaBlockMessage = null,
            quotaQueuedLogs = emptyList()
        )
        if (!canTriggerPlay) {
            photoPlayState = photoPlayState.copy(hintMessage = "当前账号为只读存档模式，可查看已解锁花样")
            return
        }
        viewModelScope.launch {
            val result = aiRepository.playPhoto(
                attachmentUuid = attachmentUuid,
                playMode = mode,
                forceRefresh = forceRefresh,
                isOnline = isOnline,
                templateMode = templateMode,
                templateId = templateId
            )
            if (photoPlayState.attachmentUuid != attachmentUuid) return@launch
            result.onSuccess { resp ->
                when {
                    resp.quotaExceeded -> {
                        photoPlayState = photoPlayState.copy(
                            quotaBlockMessage = resp.message.ifBlank { "当前排队日记已达上限，请先停止一篇后再试" },
                            quotaQueuedLogs = resp.queuedLogs
                        )
                    }
                    resp.queued -> {
                        val nextStarts = photoPlayState.localStartMsByMode + (mode to System.currentTimeMillis())
                        photoPlayState = photoPlayState.copy(localStartMsByMode = nextStarts)
                        aiNotificationCoordinator?.onPhotoPlayTriggered()
                        onToast(resp.message.ifBlank { "已排上队啦！可以继续逛或先关图哦" })
                    }
                    resp.unreadable -> {
                        photoPlayState = photoPlayState.copy(
                            isUnreadableHint = true,
                            hintMessage = resp.message.ifBlank { "${companionName}揉揉眼睛，这张没看清～" }
                        )
                    }
                    !resp.ok -> {
                        photoPlayState = photoPlayState.copy(
                            hintMessage = resp.message.ifBlank { "${companionName}正在打盹，稍后再试试吧" }
                        )
                    }
                }
            }.onFailure { err ->
                photoPlayState = photoPlayState.copy(
                    hintMessage = err.message ?: "${companionName}暂时联系不上，稍后再试吧"
                )
            }
        }
    }

    fun cancelPhotoPlayMode(
        aiRepository: AiRepository,
        attachmentUuid: String,
        mode: String,
        onToast: (String) -> Unit
    ) {
        viewModelScope.launch {
            aiRepository.photoPlayStore.cancelModeTask(attachmentUuid, mode)
                .onSuccess { resp ->
                    if (photoPlayState.attachmentUuid == attachmentUuid) {
                        photoPlayState = photoPlayState.copy(
                            localStartMsByMode = photoPlayState.localStartMsByMode - mode
                        )
                    }
                    onToast(resp.message.ifBlank { "已停止排队" })
                }
                .onFailure { err ->
                    onToast(err.message ?: "停止失败，请稍后重试")
                }
        }
    }

    fun cancelAllPhotoPlayTasks(
        aiRepository: AiRepository,
        attachmentUuid: String,
        onToast: (String) -> Unit
    ) {
        viewModelScope.launch {
            aiRepository.photoPlayStore.cancelAllTasksForPhoto(attachmentUuid)
                .onSuccess { resp ->
                    if (photoPlayState.attachmentUuid == attachmentUuid) {
                        photoPlayState = photoPlayState.copy(localStartMsByMode = emptyMap())
                    }
                    onToast(resp.message.ifBlank { "已全部停止" })
                }
                .onFailure { err ->
                    onToast(err.message ?: "停止失败，请稍后重试")
                }
        }
    }

    fun cancelQueuedLogPhotoTasks(
        aiRepository: AiRepository,
        targetLogUuid: String,
        onToast: (String) -> Unit
    ) {
        viewModelScope.launch {
            aiRepository.photoPlayStore.cancelLogTasks(targetLogUuid)
                .onSuccess { resp ->
                    val remaining = photoPlayState.quotaQueuedLogs.filterNot { it.logUuid == targetLogUuid }
                    val clearBlock = resp.activeQueuedLogCount < resp.maxQueuedPhotoPlayLogs || remaining.isEmpty()
                    photoPlayState = photoPlayState.copy(
                        quotaBlockMessage = if (clearBlock) null else photoPlayState.quotaBlockMessage,
                        quotaQueuedLogs = if (clearBlock) emptyList() else remaining
                    )
                    onToast(resp.message.ifBlank { "已释放排队名额" })
                }
                .onFailure { err ->
                    onToast(err.message ?: "停止失败，请稍后重试")
                }
        }
    }

    /**
     * 软删除当前日记并触发同步。
     */
    fun deleteLog(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.softDeleteLog(logUuid)
            withContext(Dispatchers.Main) {
                onDeleted()
            }
            launch(Dispatchers.IO) {
                syncManager.sync()
            }
        }
    }

    class Factory(
        private val repository: DataRepository,
        private val syncManager: SyncManager,
        private val apiService: DinoApiService,
        private val securePrefs: SecurePrefs,
        private val logUuid: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LogDetailViewModel(
                repository = repository,
                syncManager = syncManager,
                apiService = apiService,
                securePrefs = securePrefs,
                logUuid = logUuid
            ) as T
        }
    }
}

