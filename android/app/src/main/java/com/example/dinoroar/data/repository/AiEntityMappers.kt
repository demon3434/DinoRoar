package com.example.dinoroar.data.repository

import com.example.dinoroar.data.local.AiFeedbackEntity
import com.example.dinoroar.data.local.AiNotificationEntity
import com.example.dinoroar.data.local.AiPhotoPlayEntity
import com.example.dinoroar.network.AiChildStatusDto
import com.example.dinoroar.network.AiDiaryFeedbackDto
import com.example.dinoroar.network.AiNotificationItemDto
import com.example.dinoroar.network.AiPhotoPlayItemDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 写作伙伴 DTO ↔ Room L3 实体零转换映射工具（从 AiRepository 拆出控制单文件 ≤ 500 行）。
 */
internal fun AiDiaryFeedbackDto.toEntity(codecJson: Json): AiFeedbackEntity = AiFeedbackEntity(
    logUuid = logUuid,
    feedbackId = feedbackId,
    companionName = companionName,
    taskStatus = taskStatus,
    styleLevel = styleLevel,
    summary = summary,
    issuesJson = codecJson.encodeToString(issues),
    promptsJson = codecJson.encodeToString(prompts),
    deepDiscussionJson = deepDiscussion?.let { codecJson.encodeToString(it) },
    badgesJson = codecJson.encodeToString(badges),
    eventSummary = eventSummary,
    richnessGrade = richnessGrade,
    emotionArcsJson = codecJson.encodeToString(emotionArcs),
    themesJson = codecJson.encodeToString(themes),
    isRead = isRead,
    rewardClaimed = rewardClaimed,
    rewardAmount = rewardAmount,
    readRewardEnergy = readRewardEnergy,
    readMinSeconds = readMinSeconds,
    updatedAt = updatedAt,
    responseMode = responseMode.ifBlank { "normal" },
    comfortLetter = comfortLetter.takeIf { it.isNotBlank() },
    photoPlaysJson = codecJson.encodeToString(photoPlays),
    analyzedImageCount = analyzedImageCount,
    templateId = templateId,
    templateName = templateName,
    templateBadge = templateBadge,
    templateIntro = templateIntro
)

internal fun AiNotificationItemDto.toEntity(): AiNotificationEntity = AiNotificationEntity(
    id = id,
    logUuid = logUuid,
    feedbackId = feedbackId,
    title = title,
    previewText = previewText,
    isRead = isRead,
    isPushed = isPushed,
    createdAt = createdAt,
    notifType = notifType.ifBlank { "diary_feedback" },
    attachmentUuid = attachmentUuid,
    playMode = playMode
)

internal fun AiPhotoPlayItemDto.toEntity(codecJson: Json): AiPhotoPlayEntity = AiPhotoPlayEntity(
    id = id,
    logUuid = logUuid,
    attachmentUuid = attachmentUuid,
    playMode = playMode,
    lensLabel = lensLabel,
    headline = headline,
    contentText = contentText,
    extraJson = codecJson.encodeToString(extra),
    companionName = companionName,
    createdAt = createdAt,
    updatedAt = updatedAt,
    templateId = templateId,
    templateName = templateName,
    templateBadge = templateBadge,
    templateIntro = templateIntro,
    preferredTemplateMode = if (preferredTemplateMode == "fixed" && preferredTemplateId != null) "fixed" else "random",
    preferredTemplateId = if (preferredTemplateMode == "fixed") preferredTemplateId else null
)

internal fun AiChildStatusDto.applyStylePref(
    mode: String?,
    templateId: Int?,
    badge: String?,
    source: String?,
    defaultBadge: String?
): AiChildStatusDto = copy(
    activeTemplateMode = mode?.takeIf { it.isNotBlank() } ?: activeTemplateMode,
    activeTemplateId = if (mode != null) templateId else activeTemplateId,
    activeTemplateBadge = badge ?: activeTemplateBadge,
    stylePreferenceSource = source?.takeIf { it.isNotBlank() } ?: stylePreferenceSource,
    defaultTemplateBadge = defaultBadge?.takeIf { it.isNotBlank() } ?: defaultTemplateBadge
)
