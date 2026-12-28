package com.example.dinoroar.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AiFeedbackDao {
    @Query("SELECT * FROM ai_feedbacks WHERE logUuid = :logUuid LIMIT 1")
    fun observeByLogUuid(logUuid: String): Flow<AiFeedbackEntity?>

    @Query("SELECT * FROM ai_feedbacks ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<AiFeedbackEntity>>

    @Query("SELECT * FROM ai_feedbacks WHERE logUuid = :logUuid LIMIT 1")
    suspend fun getByLogUuid(logUuid: String): AiFeedbackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AiFeedbackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AiFeedbackEntity>)

    @Query("DELETE FROM ai_feedbacks")
    suspend fun deleteAll()
}

@Dao
interface AiGoldenPhraseDao {
    @Query("SELECT * FROM ai_golden_phrases ORDER BY id DESC")
    fun observeAll(): Flow<List<AiGoldenPhraseEntity>>

    @Query(
        "SELECT * FROM ai_golden_phrases " +
            "WHERE phrase LIKE '%' || :keyword || '%' OR explanation LIKE '%' || :keyword || '%' " +
            "ORDER BY id DESC"
    )
    fun search(keyword: String): Flow<List<AiGoldenPhraseEntity>>

    @Query("SELECT * FROM ai_golden_phrases WHERE id = :id LIMIT 1")
    suspend fun getById(id: Int): AiGoldenPhraseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AiGoldenPhraseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AiGoldenPhraseEntity>)

    @Query("UPDATE ai_golden_phrases SET isFavorite = :isFavorite, favoritedAt = :favoritedAt WHERE id = :id")
    suspend fun updateFavoriteLocal(id: Int, isFavorite: Boolean, favoritedAt: String?)

    @Query("DELETE FROM ai_golden_phrases WHERE id = :id")
    suspend fun deleteByIdLocal(id: Int)

    @Query("DELETE FROM ai_golden_phrases")
    suspend fun deleteAll()
}

@Dao
interface AiNotificationDao {
    @Query("SELECT * FROM ai_notifications ORDER BY id DESC")
    fun observeAll(): Flow<List<AiNotificationEntity>>

    @Query("SELECT COUNT(*) FROM ai_notifications WHERE isRead = 0")
    fun observeUnreadCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AiNotificationEntity>)

    @Query("UPDATE ai_notifications SET isRead = 1 WHERE id IN (:ids)")
    suspend fun markReadLocal(ids: List<Int>)

    @Query("UPDATE ai_notifications SET isPushed = 1 WHERE id IN (:ids)")
    suspend fun markPushedLocal(ids: List<Int>)

    @Query("DELETE FROM ai_notifications")
    suspend fun deleteAll()
}

@Dao
interface AiPhotoPlayDao {
    @Query("SELECT * FROM ai_photo_plays WHERE attachmentUuid = :attachmentUuid ORDER BY id ASC")
    fun observeByAttachment(attachmentUuid: String): Flow<List<AiPhotoPlayEntity>>

    @Query("SELECT * FROM ai_photo_plays WHERE attachmentUuid = :attachmentUuid AND playMode = :playMode LIMIT 1")
    suspend fun getByAttachmentAndMode(attachmentUuid: String, playMode: String): AiPhotoPlayEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AiPhotoPlayEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AiPhotoPlayEntity>)

    @Query("DELETE FROM ai_photo_plays WHERE attachmentUuid = :attachmentUuid")
    suspend fun deleteByAttachment(attachmentUuid: String)

    @Query("DELETE FROM ai_photo_plays")
    suspend fun deleteAll()
}

