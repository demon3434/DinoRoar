package com.example.dinoroar.ui.diary

import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.DiaryDraftAttachmentSnapshot
import com.example.dinoroar.data.local.DiaryDraftSnapshot
import com.example.dinoroar.data.local.DiaryDraftStickerSnapshot
import com.example.dinoroar.data.local.DiaryDraftStore
import com.example.dinoroar.data.local.EnergyBoostCacheStore
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.media.AudioRecorder
import com.example.dinoroar.media.MediaCompressor
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.StickerConfigCache
import com.example.dinoroar.network.normalizeServerUrl
import com.example.dinoroar.ui.main.StickerInfo
import com.example.dinoroar.ui.main.getDinoName
import com.example.dinoroar.utils.DateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

class LogCreateViewModel(
    private val repository: DataRepository,
    private val syncManager: SyncManager,
    private val audioRecorder: AudioRecorder,
    private val mediaCompressor: MediaCompressor,
    private val securePrefs: SecurePrefs,
    private val apiService: DinoApiService
) : ViewModel() {

    var currentSessionUuid: String? = null
        private set
    private var editingLogUuid: String? = null
    private var isInitialized = false

    private val mediaManager = LogCreateMediaManager(
        repository = repository,
        mediaCompressor = mediaCompressor,
        securePrefs = securePrefs,
        scope = viewModelScope
    )
    private val saveUseCase = DiarySaveUseCase(
        repository = repository,
        syncManager = syncManager,
        securePrefs = securePrefs
    )
    private val draftStore = DiaryDraftStore(securePrefs)

    // 1. 核心表单状态
    var selectedMoodDinoId by mutableStateOf(1)
    var title by mutableStateOf("")
    var content by mutableStateOf("")
    var ownThoughts by mutableStateOf("")
    var selectedPersonUuids by mutableStateOf(setOf<String>())
    var isEditMode by mutableStateOf(false)
    var selectedVideoResolution by mutableStateOf("720p")

    val stickers = mutableStateListOf<StickerInfo>()
    var cleanContentHasBeenParsed by mutableStateOf(false)

    // 背景画布状态
    var canvasInstanceId by mutableStateOf<Int?>(null)
    var canvasCollectionId by mutableStateOf<Int?>(null)
    var canvasAspectRatio by mutableStateOf("2:1")
    var canvasImageUrl by mutableStateOf<String?>(null)
    val initialStickerIds = mutableStateListOf<String>()

    // 响应式服务器基地址与贴纸配置映射（随切线/同步即时刷新）
    val serverBaseUrl: StateFlow<String> = securePrefs.serverUrlFlow
        .map { normalizeServerUrl(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = normalizeServerUrl(securePrefs.serverUrl)
        )

    val stickerCacheMap: StateFlow<Map<Int, String>> = securePrefs.stickerConfigCacheFlow
        .map { StickerConfigCache.parseStickerConfigIntMap(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = StickerConfigCache.parseStickerConfigIntMap(securePrefs.stickerConfigCache)
        )

    // 2. 多媒体附件状态（委托给 LogCreateMediaManager）
    val selectedImageUris: SnapshotStateList<Uri> get() = mediaManager.selectedImageUris
    val selectedVideoUris: SnapshotStateList<Uri> get() = mediaManager.selectedVideoUris
    val recordedFiles: SnapshotStateList<File> get() = mediaManager.recordedFiles
    val initialAttachments: SnapshotStateList<AttachmentEntity> get() = mediaManager.initialAttachments
    val tempAttachments: SnapshotStateList<TempAttachment> get() = mediaManager.tempAttachments

    // 3. 阻塞/加载状态
    var isCompressing by mutableStateOf(false)
    var isRefreshingRemote by mutableStateOf(false)
    var showRestoredDraftBanner by mutableStateOf(false)
        private set

    init {
        initStickerCache()
    }

    private fun initStickerCache() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val flatList = apiService.getStickerRenderMap().map { it.toConfigDto() }
                if (flatList.isNotEmpty()) {
                    StickerConfigCache.set(flatList)
                    securePrefs.stickerConfigCache = flatList.joinToString(",") { "${it.id}:${it.image_url}" }
                }
            } catch (e: Exception) {
                Log.e("LogCreateViewModel", "Failed to refresh sticker render map: ${e.message}")
            }
        }
    }

    /**
     * 初始化会话。如果 sessionUuid 没变且已初始化，直接复用状态；
     * 否则清空表单并根据 editingLogUuid 重新从 Room 异步加载。
     */
    fun setupSession(sessionUuid: String, editingLogUuid: String?, cacheDir: File) {
        if (currentSessionUuid == sessionUuid && isInitialized) return

        currentSessionUuid = sessionUuid
        isInitialized = true
        resetForm()
        this.editingLogUuid = editingLogUuid

        viewModelScope.launch {
            try {
                // Fetch-Before-Edit: 编辑既有日记且在线时先从服务端预拉取最新状态
                if (editingLogUuid != null && syncManager.isOnline()) {
                    isRefreshingRemote = true
                    try {
                        syncManager.refreshSingleLog(editingLogUuid)
                    } catch (e: Exception) {
                        Log.w("LogCreateViewModel", "Fetch-Before-Edit prefetch failed: ${e.message}")
                    } finally {
                        isRefreshingRemote = false
                    }
                }

                loadCanvasState(editingLogUuid)

                if (editingLogUuid != null) {
                    isEditMode = true
                    val log = repository.getLogByUuid(editingLogUuid)
                    if (log != null) {
                        selectedMoodDinoId = log.moodDinoId
                        title = log.title ?: ""
                        ownThoughts = log.ownThoughts ?: ""

                        val parsed = parseStickerList(log.content)
                        stickers.clear()
                        stickers.addAll(parsed)
                        initialStickerIds.clear()
                        initialStickerIds.addAll(parsed.map { it.dinoId })
                        clampStickersToAspectRatio(stickers, canvasAspectRatio)

                        content = stripStickerTags(log.content)
                        cleanContentHasBeenParsed = true

                        selectedPersonUuids = repository.getPersonsForLog(editingLogUuid).map { it.uuid }.toSet()
                        val initialAtts = repository.getAttachmentsForLogFlow(editingLogUuid).first()
                        mediaManager.loadExistingAttachments(initialAtts, cacheDir)
                    }
                } else {
                    restoreNewDiaryDraftIfPresent()
                }
            } catch (e: Exception) {
                Log.e("LogCreateViewModel", "Load attachments or canvas failed", e)
            }
        }
    }

    private suspend fun restoreNewDiaryDraftIfPresent() {
        val draft = draftStore.loadNewDraft() ?: return
        selectedMoodDinoId = draft.selectedMoodDinoId
        title = draft.title
        content = draft.content
        ownThoughts = draft.ownThoughts
        selectedPersonUuids = draft.selectedPersonUuids.toSet()
        canvasInstanceId = draft.canvasInstanceId?.takeIf { it > 0 }
        canvasAspectRatio = draft.canvasAspectRatio.ifBlank { "2:1" }
        canvasImageUrl = draft.canvasImageUrl?.takeIf { it.isNotBlank() }
        canvasCollectionId = canvasInstanceId?.let { id ->
            withContext(Dispatchers.IO) { repository.getCanvasCollectionId(id) }
        }
        stickers.clear()
        stickers.addAll(
            draft.stickers.map {
                StickerInfo(
                    dinoId = it.dinoId,
                    x = it.x,
                    y = it.y,
                    scale = it.scale,
                    rotation = it.rotation,
                    flipH = it.flipH,
                    flipV = it.flipV
                )
            }
        )
        clampStickersToAspectRatio(stickers, canvasAspectRatio)
        cleanContentHasBeenParsed = true
        mediaManager.restoreDraftAttachments(draft.attachments)
        showRestoredDraftBanner = true
    }

    /** 仅针对新建日记立即落盘当前草稿（防止拍照切出、系统杀进程或异常丢失）。 */
    fun persistDraftNow() {
        if (isEditMode || !isInitialized || isCompressing) return
        val attSnapshots = tempAttachments.mapNotNull { att ->
            val file = att.file
            if (att.status == "ready" && file != null && file.exists()) {
                DiaryDraftAttachmentSnapshot(
                    uuid = att.uuid,
                    type = att.type.name,
                    filePath = file.absolutePath,
                    md5 = att.md5,
                    title = att.title
                )
            } else null
        }
        val snapshot = DiaryDraftSnapshot(
            selectedMoodDinoId = selectedMoodDinoId,
            title = title,
            content = content,
            ownThoughts = ownThoughts,
            selectedPersonUuids = selectedPersonUuids.toList(),
            stickers = stickers.map {
                DiaryDraftStickerSnapshot(
                    dinoId = it.dinoId,
                    x = it.x,
                    y = it.y,
                    scale = it.scale,
                    rotation = it.rotation,
                    flipH = it.flipH,
                    flipV = it.flipV
                )
            },
            canvasInstanceId = canvasInstanceId?.takeIf { it > 0 },
            canvasAspectRatio = canvasAspectRatio,
            canvasImageUrl = canvasImageUrl,
            attachments = attSnapshots,
            savedAtEpochMs = System.currentTimeMillis()
        )
        draftStore.saveNewDraft(snapshot)
    }

    fun dismissRestoredDraftBanner() {
        showRestoredDraftBanner = false
    }

    fun discardRestoredDraft() {
        draftStore.clearNewDraft()
        resetForm()
        showRestoredDraftBanner = false
    }

    fun discardDraftAndClearSession() {
        if (!isEditMode) {
            draftStore.clearNewDraft()
        }
        clearSession()
    }

    private suspend fun loadCanvasState(editingLogUuid: String?) {
        if (editingLogUuid == null) {
            canvasInstanceId = null
            canvasCollectionId = null
            canvasAspectRatio = "2:1"
            canvasImageUrl = null
            return
        }
        val logCanvas = repository.getLogCanvasByUuid(editingLogUuid)
        if (logCanvas != null) {
            val validId = logCanvas.canvasInstanceId?.takeIf { it > 0 }
            canvasInstanceId = validId
            canvasCollectionId = validId?.let { id -> repository.getCanvasCollectionId(id) }
            canvasAspectRatio = logCanvas.canvasAspectRatio
            canvasImageUrl = logCanvas.canvasImageUrl?.takeIf { it.isNotBlank() }
                ?: validId?.let { id -> repository.getCanvasInstanceById(id)?.imageUrl }
        } else {
            canvasInstanceId = null
            canvasCollectionId = null
            canvasAspectRatio = "2:1"
            canvasImageUrl = null
        }
    }

    /** 更新画布并执行贴纸的物理截断限位，同时异步刷新所属主题合集 ID 供贴纸选择器同主题定位 */
    fun updateCanvas(instanceId: Int?, ratio: String, imageUrl: String?) {
        canvasInstanceId = instanceId
        canvasAspectRatio = ratio
        canvasImageUrl = imageUrl
        clampStickersToAspectRatio(stickers, ratio)
        val validId = instanceId?.takeIf { it > 0 }
        if (validId == null) {
            canvasCollectionId = null
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                canvasCollectionId = repository.getCanvasCollectionId(validId)
            }
        }
    }

    fun processAndAddImage(context: Context, uri: Uri) = mediaManager.processAndAddImage(context, uri)
    fun processAndAddVideo(context: Context, uri: Uri) = mediaManager.processAndAddVideo(context, uri)
    fun processAndAddAudio(context: Context, file: File) = mediaManager.processAndAddAudio(context, file)
    fun importAudio(context: Context, uri: Uri) = mediaManager.importAudio(context, uri)
    fun removeImage(uri: Uri) = mediaManager.removeImage(uri)
    fun removeVideo(uri: Uri) = mediaManager.removeVideo(uri)
    fun removeAudio(file: File) = mediaManager.removeAudio(file)

    /** 保存日记业务逻辑，委托 [DiarySaveUseCase] 执行事务落库与同步调度 */
    fun saveDiary(
        context: Context,
        skipSync: Boolean,
        onResult: (success: Boolean, message: String?) -> Unit
    ) {
        if (isCompressing) return
        val params = DiarySaveParams(
            editingLogUuid = editingLogUuid,
            isEditMode = isEditMode,
            title = title,
            content = content,
            ownThoughts = ownThoughts,
            selectedMoodDinoId = selectedMoodDinoId,
            selectedPersonUuids = selectedPersonUuids,
            stickers = stickers.toList(),
            canvasInstanceId = canvasInstanceId,
            canvasAspectRatio = canvasAspectRatio,
            canvasImageUrl = canvasImageUrl,
            initialAttachments = initialAttachments.toList(),
            tempAttachments = tempAttachments.toList(),
            recordedFilesCount = recordedFiles.size,
            skipSync = skipSync
        )

        val validationError = saveUseCase.validate(params)
        if (validationError != null) {
            onResult(false, validationError)
            return
        }

        isCompressing = true
        viewModelScope.launch {
            when (val result = saveUseCase.execute(params)) {
                is DiarySaveResult.Success -> {
                    if (!isEditMode) {
                        draftStore.clearNewDraft()
                    }
                    clearSession()
                    isCompressing = false
                    result.rewardedDinoId?.let { dinoId ->
                        Toast.makeText(
                            context,
                            "🎉 守护蛋能量爆发！恭喜获得 1 张【${getDinoName(dinoId)}】贴纸！已送入您的手账仓库～",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    val boostMsg = if (!skipSync && result.boostBonusEnergy > 0 && result.boostMultiplier != null) {
                        val mulText = EnergyBoostCacheStore.formatMultiplier(result.boostMultiplier)
                        "🔥 触发「${result.boostCampaignName ?: "蛋能量加倍"}」${mulText}×！预计 +${result.estimatedEnergy} 蛋能量（加赠 +${result.boostBonusEnergy}）正在传送～"
                    } else null
                    onResult(true, boostMsg)
                }
                is DiarySaveResult.Failure -> {
                    isCompressing = false
                    onResult(false, result.message)
                }
            }
        }
    }

    /** 新建随笔人物 */
    fun createPerson(
        name: String,
        abbrev: String,
        relation: String,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pUuid = "p-" + UUID.randomUUID().toString()
                val newPerson = PersonEntity(
                    uuid = pUuid,
                    name = name,
                    abbreviation = abbrev.uppercase(Locale.US),
                    relationship = relation,
                    createdAt = DateUtils.nowIsoLocal()
                )
                repository.insertPerson(newPerson)
                withContext(Dispatchers.Main) {
                    selectedPersonUuids = selectedPersonUuids + pUuid
                    onComplete()
                }
            } catch (e: Exception) {
                Log.e("LogCreateViewModel", "Failed to create person", e)
            }
        }
    }

    private fun resetForm() {
        selectedMoodDinoId = 1
        title = ""
        content = ""
        ownThoughts = ""
        selectedPersonUuids = emptySet()
        isEditMode = false
        selectedVideoResolution = "720p"

        mediaManager.clear()
        stickers.clear()
        cleanContentHasBeenParsed = false
        canvasInstanceId = null
        canvasCollectionId = null
        canvasAspectRatio = "2:1"
        canvasImageUrl = null
        initialStickerIds.clear()
        isCompressing = false
        isRefreshingRemote = false
        showRestoredDraftBanner = false
        editingLogUuid = null
    }

    /** 用户保存成功或确认放弃时，清理会话标识并清空状态 */
    fun clearSession() {
        currentSessionUuid = null
        isInitialized = false
        resetForm()
    }
}
