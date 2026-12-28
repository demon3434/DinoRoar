package com.example.dinoroar.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.dinoroar.data.local.AiPhotoPlayDao
import com.example.dinoroar.data.local.AiPhotoPlayEntity
import com.example.dinoroar.data.local.DinoDatabase
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.sync.SessionInvalidatedException
import com.example.dinoroar.data.sync.SyncSessionGate
import com.example.dinoroar.network.AiPhotoPlayCancelResponseDto
import com.example.dinoroar.network.AiPhotoPlayItemDto
import com.example.dinoroar.network.AiPhotoPlayRequestDto
import com.example.dinoroar.network.AiPhotoPlayResponseDto
import com.example.dinoroar.network.AiPhotoPlaysListResponseDto
import com.example.dinoroar.network.AiPhotoPlayTaskStatusDto
import com.example.dinoroar.network.CompanionApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * 层 2 单图多花样看图互动仓储协作者（异步队列 + 三级停止 + 独立单花样风格记忆）：
 * - 缓存落 Room L3 会话区（离线秒开、退登/换号/切服整库清空）；
 * - 活跃任务快照驻留内存 StateFlow（切照片/关大图/锁屏均不取消后台任务）；
 * - 完全解耦日记级 stylePreference，绝不修改 statusFlow 中的日记风格记忆。
 */
class AiPhotoPlayStore(
    private val database: DinoDatabase,
    private val companionApi: CompanionApiService,
    private val photoPlayDao: AiPhotoPlayDao,
    private val securePrefs: SecurePrefs,
    private val syncSessionGate: SyncSessionGate,
    private val codecJson: Json
) {
    companion object {
        private const val TAG = "AiPhotoPlayStore"
        val ACTIVE_STATUSES: Set<String> = setOf("pending", "running", "sleeping")
    }

    private val _tasksByAttachmentFlow = MutableStateFlow<Map<String, List<AiPhotoPlayTaskStatusDto>>>(emptyMap())
    val tasksByAttachmentFlow: StateFlow<Map<String, List<AiPhotoPlayTaskStatusDto>>> =
        _tasksByAttachmentFlow.asStateFlow()

    fun clearMemoryState() {
        _tasksByAttachmentFlow.value = emptyMap()
    }

    fun observeByAttachment(attachmentUuid: String): Flow<List<AiPhotoPlayEntity>> =
        photoPlayDao.observeByAttachment(attachmentUuid)

    suspend fun syncAllQuietly(): Boolean = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) return@withContext false
        val gate = syncSessionGate.captureToken()
        try {
            val resp = companionApi.syncPhotoPlays()
            syncSessionGate.ensureValid(gate)
            val entities = resp.items.map { it.toEntity(codecJson) }
            database.withTransaction {
                syncSessionGate.ensureValid(gate)
                photoPlayDao.deleteAll()
                if (entities.isNotEmpty()) photoPlayDao.upsertAll(entities)
            }
            true
        } catch (e: SessionInvalidatedException) {
            false
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "静默同步看图互动缓存失败: ${e.message}")
            false
        }
    }

    /**
     * 拉取指定照片的缓存条目与任务队列状态；返回需要前台静默标已读的 photo_play 通知 ID 列表。
     */
    suspend fun fetchAttachmentPlays(attachmentUuid: String): List<Int> = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) return@withContext emptyList()
        val gate = syncSessionGate.captureToken()
        try {
            val resp: AiPhotoPlaysListResponseDto = companionApi.getAttachmentPhotoPlays(attachmentUuid)
            syncSessionGate.ensureValid(gate)
            val entities = resp.items.map { it.toEntity(codecJson) }
            database.withTransaction {
                syncSessionGate.ensureValid(gate)
                photoPlayDao.deleteByAttachment(attachmentUuid)
                if (entities.isNotEmpty()) photoPlayDao.upsertAll(entities)
            }
            _tasksByAttachmentFlow.value = _tasksByAttachmentFlow.value + (attachmentUuid to resp.tasks)
            resp.tasks.filter { it.status == "completed" && it.notificationId != null }
                .mapNotNull { it.notificationId }
        } catch (e: SessionInvalidatedException) {
            emptyList()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "拉取单图互动缓存与任务态失败 ($attachmentUuid): ${e.message}")
            emptyList()
        }
    }

    suspend fun playPhoto(
        attachmentUuid: String,
        playMode: String,
        forceRefresh: Boolean,
        isOnline: Boolean,
        companionName: String,
        templateMode: String = "default",
        templateId: Int? = null
    ): Result<AiPhotoPlayResponseDto> = withContext(Dispatchers.IO) {
        // 默认模式未强制重刷且无活跃任务时优先命中本地 Room 缓存（断网也可离线秒开）
        val hasLocalActive = _tasksByAttachmentFlow.value[attachmentUuid]
            ?.any { it.playMode == playMode && it.status in ACTIVE_STATUSES } == true
        if (!forceRefresh && templateMode == "default" && !hasLocalActive) {
            val cachedLocal = photoPlayDao.getByAttachmentAndMode(attachmentUuid, playMode)
            if (cachedLocal != null) {
                return@withContext Result.success(
                    AiPhotoPlayResponseDto(
                        ok = true,
                        cached = true,
                        companionName = cachedLocal.companionName.ifBlank { companionName },
                        item = AiPhotoPlayItemDto(
                            id = cachedLocal.id,
                            logUuid = cachedLocal.logUuid,
                            attachmentUuid = cachedLocal.attachmentUuid,
                            playMode = cachedLocal.playMode,
                            lensLabel = cachedLocal.lensLabel,
                            headline = cachedLocal.headline,
                            contentText = cachedLocal.contentText,
                            extra = runCatching {
                                codecJson.decodeFromString<JsonObject>(cachedLocal.extraJson)
                            }.getOrDefault(JsonObject(emptyMap())),
                            companionName = cachedLocal.companionName,
                            templateId = cachedLocal.templateId,
                            templateName = cachedLocal.templateName,
                            templateBadge = cachedLocal.templateBadge,
                            templateIntro = cachedLocal.templateIntro,
                            preferredTemplateMode = cachedLocal.preferredTemplateMode,
                            preferredTemplateId = cachedLocal.preferredTemplateId,
                            createdAt = cachedLocal.createdAt,
                            updatedAt = cachedLocal.updatedAt
                        )
                    )
                )
            }
        }

        if (!isOnline || securePrefs.token.isNullOrBlank()) {
            val tip = if (forceRefresh || templateMode != "default") {
                "当前处于离线状态，联网后就能请${companionName}换个新风格或新角度啦"
            } else {
                "当前处于离线状态，联网后就能陪${companionName}玩这个新花样啦"
            }
            return@withContext Result.failure(IllegalStateException(tip))
        }

        val gate = syncSessionGate.captureToken()
        try {
            val resp = companionApi.playPhoto(
                attachmentUuid = attachmentUuid,
                payload = AiPhotoPlayRequestDto(
                    playMode = playMode,
                    forceRefresh = forceRefresh,
                    templateMode = templateMode,
                    templateId = if (templateMode == "fixed") templateId else null
                )
            )
            syncSessionGate.ensureValid(gate)
            val freshItem = resp.item
            if (resp.cached && freshItem != null) {
                database.withTransaction {
                    syncSessionGate.ensureValid(gate)
                    photoPlayDao.upsert(freshItem.toEntity(codecJson))
                }
            }
            if (resp.queued && resp.taskId != null) {
                val nextTask = AiPhotoPlayTaskStatusDto(
                    taskId = resp.taskId,
                    attachmentUuid = attachmentUuid,
                    playMode = playMode,
                    status = resp.taskStatus ?: "pending",
                    requestedTemplateMode = if (templateMode == "fixed" && templateId != null) "fixed" else "random",
                    requestedTemplateId = if (templateMode == "fixed") templateId else null
                )
                val existingList = _tasksByAttachmentFlow.value[attachmentUuid].orEmpty()
                    .filterNot { it.playMode == playMode }
                _tasksByAttachmentFlow.value = _tasksByAttachmentFlow.value + (attachmentUuid to (existingList + nextTask))
            }
            Result.success(resp)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun cancelModeTask(attachmentUuid: String, playMode: String): Result<AiPhotoPlayCancelResponseDto> =
        withContext(Dispatchers.IO) {
            if (securePrefs.token.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("当前处于离线状态，联网后再停止排队哦"))
            }
            try {
                val resp = companionApi.cancelPhotoPlayModeTask(attachmentUuid, playMode)
                val nextList = _tasksByAttachmentFlow.value[attachmentUuid].orEmpty()
                    .filterNot { it.playMode == playMode && it.status in ACTIVE_STATUSES }
                _tasksByAttachmentFlow.value = _tasksByAttachmentFlow.value + (attachmentUuid to nextList)
                Result.success(resp)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun cancelAllTasksForPhoto(attachmentUuid: String): Result<AiPhotoPlayCancelResponseDto> =
        withContext(Dispatchers.IO) {
            if (securePrefs.token.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("当前处于离线状态，联网后再停止排队哦"))
            }
            try {
                val resp = companionApi.cancelAllPhotoPlayTasks(attachmentUuid)
                val nextList = _tasksByAttachmentFlow.value[attachmentUuid].orEmpty()
                    .filterNot { it.status in ACTIVE_STATUSES }
                _tasksByAttachmentFlow.value = _tasksByAttachmentFlow.value + (attachmentUuid to nextList)
                Result.success(resp)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun cancelLogTasks(logUuid: String): Result<AiPhotoPlayCancelResponseDto> =
        withContext(Dispatchers.IO) {
            if (securePrefs.token.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("当前处于离线状态，联网后再停止排队哦"))
            }
            try {
                Result.success(companionApi.cancelLogPhotoPlayTasks(logUuid))
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
