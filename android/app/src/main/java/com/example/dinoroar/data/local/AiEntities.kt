package com.example.dinoroar.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * L3 会话临时区：伙伴建议卡本地离线缓存实体（随退登/换号/切服整库清空）。
 */
@Entity(tableName = "ai_feedbacks")
data class AiFeedbackEntity(
    @PrimaryKey val logUuid: String,
    val feedbackId: Int? = null,
    val companionName: String = "小恐龙",
    val taskStatus: String? = null,
    val styleLevel: String? = null,
    val summary: String = "",
    val issuesJson: String = "[]",
    val promptsJson: String = "[]",
    val deepDiscussionJson: String? = null,
    val badgesJson: String = "[]",
    val eventSummary: String? = null,
    val richnessGrade: String? = null,
    val emotionArcsJson: String = "[]",
    val themesJson: String = "[]",
    val isRead: Boolean = false,
    val rewardClaimed: Boolean = false,
    val rewardAmount: Int = 0,
    val readRewardEnergy: Int = 0,
    val readMinSeconds: Int = 15,
    val updatedAt: String? = null,
    val responseMode: String = "normal",
    val comfortLetter: String? = null,
    val photoPlaysJson: String = "[]",
    val analyzedImageCount: Int = 0,
    val templateId: Int? = null,
    val templateName: String = "",
    val templateBadge: String = "",
    val templateIntro: String = ""
)

/**
 * L3 会话临时区：单图按需多花样看图互动缓存实体（主键沿用服务端 17001+ 自增 ID）。
 */
@Entity(
    tableName = "ai_photo_plays",
    indices = [
        Index(value = ["attachmentUuid", "playMode"], unique = true),
        Index(value = ["logUuid"])
    ]
)
data class AiPhotoPlayEntity(
    @PrimaryKey val id: Int,
    val logUuid: String,
    val attachmentUuid: String,
    val playMode: String,
    val lensLabel: String = "",
    val headline: String = "",
    val contentText: String = "",
    val extraJson: String = "{}",
    val companionName: String = "小恐龙",
    val createdAt: String = "",
    val updatedAt: String = "",
    val templateId: Int? = null,
    val templateName: String = "",
    val templateBadge: String = "",
    val templateIntro: String = "",
    val preferredTemplateMode: String = "random",
    val preferredTemplateId: Int? = null
)

/**
 * L3 会话临时区：好词好句本本地缓存实体。
 */
@Entity(
    tableName = "ai_golden_phrases",
    indices = [Index(value = ["logUuid"])]
)
data class AiGoldenPhraseEntity(
    @PrimaryKey val id: Int,
    val logUuid: String,
    val phrase: String,
    val category: String = "好词好句",
    val canonicalCategory: String = "表达润色",
    val phraseKind: String = "sentence",
    val sourceType: String = "companion_suggested",
    val explanation: String = "",
    val diaryTitle: String = "",
    val incidentDate: String = "",
    val diaryThemesJson: String = "[]",
    val diaryEmotionsJson: String = "[]",
    val isFavorite: Boolean = false,
    val favoritedAt: String? = null,
    val createdAt: String = ""
)

/**
 * L3 会话临时区：APP 内部写作伙伴通知本地缓存实体。
 */
@Entity(
    tableName = "ai_notifications",
    indices = [Index(value = ["logUuid"])]
)
data class AiNotificationEntity(
    @PrimaryKey val id: Int,
    val logUuid: String,
    val feedbackId: Int,
    val title: String,
    val previewText: String = "",
    val isRead: Boolean = false,
    val isPushed: Boolean = false,
    val createdAt: String = "",
    val notifType: String = "diary_feedback",
    val attachmentUuid: String? = null,
    val playMode: String? = null
)

