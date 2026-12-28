package com.example.dinoroar.data.repository

import androidx.room.withTransaction
import com.example.dinoroar.data.local.AiGoldenPhraseDao
import com.example.dinoroar.data.local.AiGoldenPhraseEntity
import com.example.dinoroar.data.local.DinoDatabase
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.sync.SyncSessionGate
import com.example.dinoroar.network.AiGoldenPhraseFavoriteRequestDto
import com.example.dinoroar.network.AiGoldenPhraseItemDto
import com.example.dinoroar.network.AiGoldenPhraseSyncResponseDto
import com.example.dinoroar.network.CompanionApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 好词好句本专用仓储协作者（自 AiRepository 拆分以守住 500 行上限）：
 * - 调用 `/api/ai/golden-phrases/sync` 全量单事务原子替换 L3 缓存（突破 100 条截断）；
 * - 支持联网乐观收藏标星与软移除（失败自动回滚本地状态，断网直接温和拦截）。
 */
class AiPhraseStore(
    private val database: DinoDatabase,
    private val companionApi: CompanionApiService,
    private val goldenPhraseDao: AiGoldenPhraseDao,
    private val securePrefs: SecurePrefs,
    private val syncSessionGate: SyncSessionGate,
    private val codecJson: Json
) {
    suspend fun syncAllGoldenPhrases(): Result<AiGoldenPhraseSyncResponseDto> = withContext(Dispatchers.IO) {
        if (securePrefs.token.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("当前未登录"))
        }
        val gate = syncSessionGate.captureToken()
        try {
            val resp = companionApi.syncGoldenPhrases()
            syncSessionGate.ensureValid(gate)
            database.withTransaction {
                syncSessionGate.ensureValid(gate)
                goldenPhraseDao.deleteAll()
                if (resp.items.isNotEmpty()) {
                    goldenPhraseDao.upsertAll(resp.items.map { it.toEntity() })
                }
            }
            Result.success(resp)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun toggleFavorite(
        phraseId: Int,
        targetFavorite: Boolean,
        isOnline: Boolean
    ): Result<AiGoldenPhraseItemDto> = withContext(Dispatchers.IO) {
        if (!isOnline) {
            return@withContext Result.failure(IllegalStateException("当前处于离线状态，联网后即可收藏或取消收藏"))
        }
        if (securePrefs.token.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("当前未登录，请联网后重试"))
        }
        val gate = syncSessionGate.captureToken()
        val previous = goldenPhraseDao.getById(phraseId)
        goldenPhraseDao.updateFavoriteLocal(
            id = phraseId,
            isFavorite = targetFavorite,
            favoritedAt = if (targetFavorite) previous?.favoritedAt else null
        )
        try {
            val updated = companionApi.setGoldenPhraseFavorite(
                phraseId = phraseId,
                payload = AiGoldenPhraseFavoriteRequestDto(isFavorite = targetFavorite)
            )
            syncSessionGate.ensureValid(gate)
            goldenPhraseDao.upsert(updated.toEntity())
            Result.success(updated)
        } catch (ce: CancellationException) {
            if (previous != null) goldenPhraseDao.upsert(previous)
            throw ce
        } catch (e: Exception) {
            if (previous != null) goldenPhraseDao.upsert(previous)
            Result.failure(e)
        }
    }

    suspend fun removePhrase(
        phraseId: Int,
        isOnline: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isOnline) {
            return@withContext Result.failure(IllegalStateException("当前处于离线状态，联网后即可移出词句"))
        }
        if (securePrefs.token.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("当前未登录，请联网后重试"))
        }
        val gate = syncSessionGate.captureToken()
        val previous = goldenPhraseDao.getById(phraseId)
        goldenPhraseDao.deleteByIdLocal(phraseId)
        try {
            companionApi.deleteGoldenPhrase(phraseId)
            syncSessionGate.ensureValid(gate)
            Result.success(Unit)
        } catch (ce: CancellationException) {
            if (previous != null) goldenPhraseDao.upsert(previous)
            throw ce
        } catch (e: Exception) {
            if (previous != null) goldenPhraseDao.upsert(previous)
            Result.failure(e)
        }
    }

    private fun AiGoldenPhraseItemDto.toEntity(): AiGoldenPhraseEntity = AiGoldenPhraseEntity(
        id = id,
        logUuid = logUuid,
        phrase = phrase,
        category = category,
        canonicalCategory = canonicalCategory,
        phraseKind = phraseKind,
        sourceType = sourceType,
        explanation = explanation,
        diaryTitle = diaryTitle,
        incidentDate = incidentDate,
        diaryThemesJson = codecJson.encodeToString(diaryThemes),
        diaryEmotionsJson = codecJson.encodeToString(diaryEmotions),
        isFavorite = isFavorite,
        favoritedAt = favoritedAt,
        createdAt = createdAt
    )
}

