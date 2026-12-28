package com.example.dinoroar.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.dinoroar.data.local.AiFeedbackDao
import com.example.dinoroar.data.local.AiFeedbackEntity
import com.example.dinoroar.data.local.AiGoldenPhraseDao
import com.example.dinoroar.data.local.AiGoldenPhraseEntity
import com.example.dinoroar.data.local.AiNotificationDao
import com.example.dinoroar.data.local.AiNotificationEntity
import com.example.dinoroar.data.local.AiPhotoPlayDao
import com.example.dinoroar.data.local.AiPhotoPlayEntity
import com.example.dinoroar.data.local.DinoDatabase
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.sync.SessionInvalidatedException
import com.example.dinoroar.data.sync.SyncSessionGate
import com.example.dinoroar.network.AiChildStatusDto
import com.example.dinoroar.network.AiClaimReadRewardRequestDto
import com.example.dinoroar.network.AiClaimReadRewardResponseDto
import com.example.dinoroar.network.AiDiaryFeedbackDto
import com.example.dinoroar.network.AiGoldenPhraseItemDto
import com.example.dinoroar.network.AiGoldenPhraseSyncResponseDto
import com.example.dinoroar.network.AiManualRerunRequestDto
import com.example.dinoroar.network.AiManualRerunResponseDto
import com.example.dinoroar.network.AiMaterialFacetsRequestDto
import com.example.dinoroar.network.AiMaterialFacetsResponseDto
import com.example.dinoroar.network.AiMaterialSearchRequestDto
import com.example.dinoroar.network.AiMaterialSearchResponseDto
import com.example.dinoroar.network.AiNotificationAckRequestDto
import com.example.dinoroar.network.AiNotificationItemDto
import com.example.dinoroar.network.AiPhotoPlayResponseDto
import com.example.dinoroar.network.CompanionApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 写作伙伴数据仓储：管理服务端交互与 Room L3 会话临时区缓存（严格受 SyncSessionGate 保护）。
 */
@Singleton
class AiRepository @Inject constructor(
    private val database: DinoDatabase,
    private val companionApi: CompanionApiService,
    private val feedbackDao: AiFeedbackDao,
    private val goldenPhraseDao: AiGoldenPhraseDao,
    private val notificationDao: AiNotificationDao,
    private val photoPlayDao: AiPhotoPlayDao,
    private val securePrefs: SecurePrefs,
    private val syncSessionGate: SyncSessionGate
) {
    companion object {
        private const val TAG = "AiRepository"
        val ACTIVE_TASK_STATUSES: Set<String> = setOf("submitting", "pending", "running", "sleeping")
        internal val codecJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

        internal fun nextInFlightMap(
            current: Map<String, String>,
            logUuid: String,
            status: String?
        ): Map<String, String> {
            val active = status?.takeIf { it in ACTIVE_TASK_STATUSES }
            return if (active != null) current + (logUuid to active) else current - logUuid
        }

        internal suspend fun executeManualRerunWithLock(
            stateFlow: MutableStateFlow<Map<String, String>>,
            logUuid: String,
            companionName: String,
            onStatusChanged: suspend (String?) -> Unit,
            callApi: suspend () -> AiManualRerunResponseDto
        ): Result<AiManualRerunResponseDto> {
            val active = stateFlow.value[logUuid]
            if (active != null && active in ACTIVE_TASK_STATUSES) {
                val busyMsg = when (active) {
                    "running" -> "${companionName}正在认真思考这篇日记啦，请稍等一会儿"
                    "sleeping" -> "${companionName}正在打盹休息，醒来后会第一时间帮你看这篇日记"
                    else -> "这篇日记已经在排队啦，前面读完马上就轮到${companionName}看看"
                }
                return Result.success(
                    AiManualRerunResponseDto(
                        enqueued = false,
                        taskStatus = active,
                        message = busyMsg
                    )
                )
            }
            stateFlow.value = nextInFlightMap(stateFlow.value, logUuid, "submitting")
            return try {
                val resp = callApi()
                val nextStatus = if (resp.enqueued || resp.taskStatus in ACTIVE_TASK_STATUSES) {
                    resp.taskStatus.ifBlank { "pending" }
                } else {
                    null
                }
                onStatusChanged(nextStatus)
                Result.success(resp)
            } catch (ce: CancellationException) {
                onStatusChanged(null)
                throw ce
            } catch (e: Exception) {
                onStatusChanged(null)
                Result.failure(e)
            }
        }
    }

    private val phraseStore = AiPhraseStore(
        database = database,
        companionApi = companionApi,
        goldenPhraseDao = goldenPhraseDao,
        securePrefs = securePrefs,
        syncSessionGate = syncSessionGate,
        codecJson = codecJson
    )

    val photoPlayStore = AiPhotoPlayStore(
        database = database,
        companionApi = companionApi,
        photoPlayDao = photoPlayDao,
        securePrefs = securePrefs,
        syncSessionGate = syncSessionGate,
        codecJson = codecJson
    )

    private val _statusFlow = MutableStateFlow<AiChildStatusDto?>(null)
    val statusFlow: StateFlow<AiChildStatusDto?> = _statusFlow.asStateFlow()

    // 内存级进行中任务状态锁：确保跨退出重进仍能即刻阻止重复触发，切号/登出时随 clearMemoryState() 清空
    private val _inFlightTasksFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    val inFlightTasksFlow: StateFlow<Map<String, String>> = _inFlightTasksFlow.asStateFlow()

    val unreadNotificationCountFlow: Flow<Int> = notificationDao.observeUnreadCount()
    val notificationsFlow: Flow<List<AiNotificationEntity>> = notificationDao.observeAll()
    val goldenPhrasesFlow: Flow<List<AiGoldenPhraseEntity>> = goldenPhraseDao.observeAll()

    fun observeFeedback(logUuid: String): Flow<AiFeedbackEntity?> =
        feedbackDao.observeByLogUuid(logUuid)

    fun searchCachedGoldenPhrases(keyword: String): Flow<List<AiGoldenPhraseEntity>> =
        goldenPhraseDao.search(keyword)

    fun clearMemoryState() {
        _statusFlow.value = null
        _inFlightTasksFlow.value = emptyMap()
        photoPlayStore.clearMemoryState()
    }

    private suspend fun updateInFlightStatus(logUuid: String, status: String?) {
        _inFlightTasksFlow.value = nextInFlightMap(_inFlightTasksFlow.value, logUuid, status)
        val existing = feedbackDao.getByLogUuid(logUuid)
        if (existing != null && existing.taskStatus != status) {
            feedbackDao.upsert(existing.copy(taskStatus = status))
        }
    }

    suspend fun refreshStatus(refreshHost: Boolean = false): AiChildStatusDto? = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) return@withContext null
        val gate = syncSessionGate.captureToken()
        try {
            val status = companionApi.getStatus(refreshHost = refreshHost)
            syncSessionGate.ensureValid(gate)
            _statusFlow.value = status
            status
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "拉取写作伙伴状态失败: ${e.message}")
            null
        }
    }

    suspend fun syncFeedbacksQuietly(): Boolean = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) return@withContext false
        val gate = syncSessionGate.captureToken()
        try {
            val resp = companionApi.syncFeedbacks()
            syncSessionGate.ensureValid(gate)
            val entities = resp.items.map { it.toEntity(codecJson) }
            database.withTransaction {
                syncSessionGate.ensureValid(gate)
                feedbackDao.deleteAll()
                if (entities.isNotEmpty()) {
                    feedbackDao.upsertAll(entities)
                }
            }
            val syncedActive = resp.items
                .mapNotNull { item -> item.taskStatus?.takeIf { it in ACTIVE_TASK_STATUSES }?.let { item.logUuid to it } }
                .toMap()
            val preservedLocal = _inFlightTasksFlow.value.filterValues { it == "submitting" }
            _inFlightTasksFlow.value = syncedActive + preservedLocal
            true
        } catch (e: SessionInvalidatedException) {
            false
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "静默同步伙伴建议卡失败: ${e.message}")
            false
        }
    }

    suspend fun fetchSingleFeedback(logUuid: String): AiDiaryFeedbackDto? = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) return@withContext null
        val gate = syncSessionGate.captureToken()
        try {
            val dto = companionApi.getFeedback(logUuid)
            syncSessionGate.ensureValid(gate)
            if (dto.hasFeedback) {
                database.withTransaction {
                    syncSessionGate.ensureValid(gate)
                    feedbackDao.upsert(dto.toEntity(codecJson))
                }
            }
            updateInFlightStatus(logUuid, dto.taskStatus)
            dto
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "拉取单篇建议卡失败 ($logUuid): ${e.message}")
            null
        }
    }

    suspend fun requestManualRerun(
        logUuid: String,
        templateMode: String = "default",
        templateId: Int? = null
    ): Result<AiManualRerunResponseDto> =
        withContext(Dispatchers.IO) {
            if (securePrefs.token.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("当前未登录，请联网后重试"))
            }
            val companionName = _statusFlow.value?.companionName?.takeIf { it.isNotBlank() } ?: "小恐龙"
            executeManualRerunWithLock(
                stateFlow = _inFlightTasksFlow,
                logUuid = logUuid,
                companionName = companionName,
                onStatusChanged = { updateInFlightStatus(logUuid, it) },
                callApi = {
                    val resp = companionApi.requestManualRerun(logUuid, AiManualRerunRequestDto(templateMode, templateId))
                    _statusFlow.value = _statusFlow.value?.applyStylePref(
                        resp.activeTemplateMode, resp.activeTemplateId, resp.activeTemplateBadge,
                        resp.stylePreferenceSource, resp.defaultTemplateBadge
                    )
                    resp
                }
            )
        }

    suspend fun claimReadReward(
        logUuid: String,
        readSeconds: Int,
        scrolledToBottom: Boolean
    ): Result<AiClaimReadRewardResponseDto> = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("当前处于离线状态，联网后即可领取奖励"))
        }
        val gate = syncSessionGate.captureToken()
        try {
            val resp = companionApi.claimReadReward(
                logUuid = logUuid,
                payload = AiClaimReadRewardRequestDto(
                    readSeconds = readSeconds,
                    scrolledToBottom = scrolledToBottom
                )
            )
            syncSessionGate.ensureValid(gate)
            database.withTransaction {
                syncSessionGate.ensureValid(gate)
                val existing = feedbackDao.getByLogUuid(logUuid)
                if (existing != null) {
                    feedbackDao.upsert(
                        existing.copy(
                            isRead = true,
                            rewardClaimed = existing.rewardClaimed || resp.claimed || resp.alreadyClaimed,
                            rewardAmount = if (resp.rewardAmount > 0) resp.rewardAmount else existing.rewardAmount
                        )
                    )
                }
            }
            if (resp.newBalance != null) {
                securePrefs.eggEnergy = resp.newBalance
            }
            Result.success(resp)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 拉取通知并同步入 Room L3 缓存，返回尚未弹出本地系统通知的未读条目列表。
     */
    suspend fun pullUnpushedNotifications(): List<AiNotificationItemDto> = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) return@withContext emptyList()
        val gate = syncSessionGate.captureToken()
        try {
            val resp = companionApi.getNotifications(onlyUnread = false, limit = 30)
            syncSessionGate.ensureValid(gate)
            database.withTransaction {
                syncSessionGate.ensureValid(gate)
                notificationDao.deleteAll()
                if (resp.items.isNotEmpty()) {
                    notificationDao.upsertAll(resp.items.map { it.toEntity() })
                }
            }
            val currentStatus = _statusFlow.value
            if (currentStatus != null) {
                _statusFlow.value = currentStatus.copy(
                    companionName = resp.companionName,
                    unreadNotificationCount = resp.unreadCount
                )
            }
            resp.items.filter { !it.isRead && !it.isPushed }
        } catch (e: SessionInvalidatedException) {
            emptyList()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "拉取伙伴通知失败: ${e.message}")
            emptyList()
        }
    }

    suspend fun ackNotificationsPushed(ids: List<Int>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty() || securePrefs.token.isNullOrBlank()) return@withContext
        val gate = syncSessionGate.captureToken()
        try {
            companionApi.ackNotifications(
                AiNotificationAckRequestDto(notificationIds = ids, markPushed = true)
            )
            syncSessionGate.ensureValid(gate)
            notificationDao.markPushedLocal(ids)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "回执本地通知送达状态失败: ${e.message}")
        }
    }

    suspend fun markNotificationsRead(ids: List<Int>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty() || securePrefs.token.isNullOrBlank()) return@withContext
        val gate = syncSessionGate.captureToken()
        try {
            companionApi.ackNotifications(
                AiNotificationAckRequestDto(notificationIds = ids, markRead = true)
            )
            syncSessionGate.ensureValid(gate)
            notificationDao.markReadLocal(ids)
            refreshStatus()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "标记通知已读失败: ${e.message}")
        }
    }

    suspend fun syncGoldenPhrases(): Result<AiGoldenPhraseSyncResponseDto> =
        phraseStore.syncAllGoldenPhrases()

    suspend fun toggleGoldenPhraseFavorite(
        phraseId: Int,
        targetFavorite: Boolean,
        isOnline: Boolean
    ): Result<AiGoldenPhraseItemDto> =
        phraseStore.toggleFavorite(phraseId, targetFavorite, isOnline)

    suspend fun removeGoldenPhrase(
        phraseId: Int,
        isOnline: Boolean
    ): Result<Unit> =
        phraseStore.removePhrase(phraseId, isOnline)

    fun observePhotoPlays(attachmentUuid: String): Flow<List<AiPhotoPlayEntity>> =
        photoPlayStore.observeByAttachment(attachmentUuid)

    suspend fun fetchAttachmentPhotoPlays(attachmentUuid: String): List<Int> =
        photoPlayStore.fetchAttachmentPlays(attachmentUuid)

    suspend fun syncPhotoPlaysQuietly(): Boolean =
        photoPlayStore.syncAllQuietly()

    suspend fun playPhoto(
        attachmentUuid: String,
        playMode: String,
        forceRefresh: Boolean,
        isOnline: Boolean,
        templateMode: String = "default",
        templateId: Int? = null
    ): Result<AiPhotoPlayResponseDto> =
        photoPlayStore.playPhoto(
            attachmentUuid, playMode, forceRefresh, isOnline,
            _statusFlow.value?.companionName?.takeIf { it.isNotBlank() } ?: "小恐龙",
            templateMode, templateId
        )

    suspend fun fetchMaterialFacets(
        selectedEmotionArcs: List<String> = emptyList(),
        selectedThemes: List<String> = emptyList(),
        selectedScenes: List<String> = emptyList(),
        selectedCharacters: List<String> = emptyList(),
        selectedKeywords: List<String> = emptyList(),
        tagQuery: String = "",
        maxKeywords: Int = 500
    ): Result<AiMaterialFacetsResponseDto> = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("联网后才能加载标签哦"))
        }
        try {
            val resp = companionApi.fetchMaterialFacets(
                AiMaterialFacetsRequestDto(
                    selectedEmotionArcs = selectedEmotionArcs,
                    selectedThemes = selectedThemes,
                    selectedScenes = selectedScenes,
                    selectedCharacters = selectedCharacters,
                    selectedKeywords = selectedKeywords,
                    tagQuery = tagQuery.trim(),
                    maxKeywords = maxKeywords
                )
            )
            Result.success(resp)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun searchMaterials(
        query: String = "",
        searchKind: String = "keyword",
        emotionArcs: List<String> = emptyList(),
        themes: List<String> = emptyList(),
        scenes: List<String> = emptyList(),
        characters: List<String> = emptyList(),
        keywords: List<String> = emptyList(),
        includeFacets: Boolean = false,
        includeRawLogs: Boolean = true,
        limit: Int = 20,
        mode: String = if (searchKind == "prompt") "ai" else "local"
    ): Result<AiMaterialSearchResponseDto> = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("联网后才能翻找素材哦"))
        }
        try {
            val resp = companionApi.searchMaterials(
                AiMaterialSearchRequestDto(
                    query = query.trim(),
                    limit = limit,
                    mode = mode,
                    searchKind = searchKind,
                    emotionArcs = emotionArcs,
                    themes = themes,
                    scenes = scenes,
                    characters = characters,
                    keywords = keywords,
                    includeFacets = includeFacets,
                    includeRawLogs = includeRawLogs
                )
            )
            // 若深度检索返回了最新主机线路快照，同步回写状态流
            val currentStatus = _statusFlow.value
            if (currentStatus != null && resp.hostOnline != null) {
                _statusFlow.value = currentStatus.copy(
                    companionName = resp.companionName.ifBlank { currentStatus.companionName },
                    aiSearchAvailable = resp.aiSearchAvailable,
                    hostOnline = resp.hostOnline,
                    hostLoaded = resp.hostLoaded ?: currentStatus.hostLoaded
                )
            }
            Result.success(resp)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

