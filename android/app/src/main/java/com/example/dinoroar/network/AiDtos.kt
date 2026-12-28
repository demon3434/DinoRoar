package com.example.dinoroar.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * 孩子端写作伙伴 API DTO（100% 零转换对齐后端 schemas/ai.py）。
 */

@Serializable
data class AiChildTemplateOptionDto(
    val id: Int,
    val name: String = "",
    @SerialName("badge_emoji") val badgeEmoji: String = "✍️",
    @SerialName("badge_label") val badgeLabel: String = "",
    @SerialName("badge_display") val badgeDisplay: String = "",
    val category: String = "",
    @SerialName("category_icon") val categoryIcon: String = "🏷️",
    @SerialName("author_intro") val authorIntro: String = "",
    @SerialName("sample_preview") val samplePreview: String = ""
)

@Serializable
data class AiChildStatusDto(
    val enabled: Boolean = false,
    @SerialName("companion_name") val companionName: String = "小恐龙",
    @SerialName("style_level") val styleLevel: String = "L2_GUIDED",
    @SerialName("read_reward_energy") val readRewardEnergy: Int = 5,
    @SerialName("read_min_seconds") val readMinSeconds: Int = 15,
    @SerialName("read_daily_limit") val readDailyLimit: Int = 3,
    @SerialName("today_reward_count") val todayRewardCount: Int = 0,
    @SerialName("unread_notification_count") val unreadNotificationCount: Int = 0,
    @SerialName("has_history_data") val hasHistoryData: Boolean = false,
    @SerialName("ai_search_available") val aiSearchAvailable: Boolean = false,
    @SerialName("host_online") val hostOnline: Boolean = false,
    @SerialName("host_loaded") val hostLoaded: Boolean = false,
    @SerialName("ai_unavailable_hint") val aiUnavailableHint: String? = null,
    @SerialName("allow_child_template_switch") val allowChildTemplateSwitch: Boolean = true,
    @SerialName("active_template_mode") val activeTemplateMode: String = "random",
    @SerialName("active_template_id") val activeTemplateId: Int? = null,
    @SerialName("active_template_badge") val activeTemplateBadge: String = "",
    @SerialName("style_preference_source") val stylePreferenceSource: String = "global_default",
    @SerialName("default_template_badge") val defaultTemplateBadge: String = "",
    @SerialName("available_templates") val availableTemplates: List<AiChildTemplateOptionDto> = emptyList()
)

@Serializable
data class AiCorrectionIssueDto(
    val category: String = "表达优化",
    val original: String = "",
    val issue: String = "",
    val suggestion: String = ""
)

@Serializable
data class AiDeepDiscussionDto(
    val highlight: String = "",
    val questions: List<String> = emptyList()
)

@Serializable
data class AiDiaryFeedbackDto(
    @SerialName("has_feedback") val hasFeedback: Boolean = false,
    @SerialName("log_uuid") val logUuid: String,
    @SerialName("companion_name") val companionName: String = "小恐龙",
    @SerialName("task_status") val taskStatus: String? = null,
    @SerialName("feedback_id") val feedbackId: Int? = null,
    @SerialName("style_level") val styleLevel: String? = null,
    val summary: String = "",
    val issues: List<AiCorrectionIssueDto> = emptyList(),
    val prompts: List<String> = emptyList(),
    @SerialName("deep_discussion") val deepDiscussion: AiDeepDiscussionDto? = null,
    val badges: List<String> = emptyList(),
    @SerialName("event_summary") val eventSummary: String? = null,
    @SerialName("richness_grade") val richnessGrade: String? = null,
    @SerialName("emotion_arcs") val emotionArcs: List<String> = emptyList(),
    val themes: List<String> = emptyList(),
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("reward_claimed") val rewardClaimed: Boolean = false,
    @SerialName("reward_amount") val rewardAmount: Int = 0,
    @SerialName("read_reward_energy") val readRewardEnergy: Int = 0,
    @SerialName("read_min_seconds") val readMinSeconds: Int = 15,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("response_mode") val responseMode: String = "normal",
    @SerialName("comfort_letter") val comfortLetter: String = "",
    @SerialName("photo_plays") val photoPlays: List<AiDiaryPhotoPlayDto> = emptyList(),
    @SerialName("analyzed_image_count") val analyzedImageCount: Int = 0,
    @SerialName("template_id") val templateId: Int? = null,
    @SerialName("template_name") val templateName: String = "",
    @SerialName("template_badge") val templateBadge: String = "",
    @SerialName("template_intro") val templateIntro: String = ""
)

@Serializable
data class AiPhotoReactionDto(
    val label: String = "",
    val reply: String = ""
)

@Serializable
data class AiDiaryPhotoPlayDto(
    @SerialName("attachment_uuid") val attachmentUuid: String,
    val lens: String = "brainstorm",
    @SerialName("lens_label") val lensLabel: String = "脑洞小剧场",
    val headline: String = "",
    val bubble: String = "",
    val reactions: List<AiPhotoReactionDto> = emptyList(),
    @SerialName("visual_tags") val visualTags: List<String> = emptyList()
)

@Serializable
data class AiPhotoPlayRequestDto(
    @SerialName("play_mode") val playMode: String,
    @SerialName("force_refresh") val forceRefresh: Boolean = false,
    @SerialName("template_mode") val templateMode: String = "default",
    @SerialName("template_id") val templateId: Int? = null
)

@Serializable
data class AiPhotoPlayItemDto(
    val id: Int,
    @SerialName("log_uuid") val logUuid: String,
    @SerialName("attachment_uuid") val attachmentUuid: String,
    @SerialName("play_mode") val playMode: String,
    @SerialName("lens_label") val lensLabel: String = "",
    val headline: String = "",
    @SerialName("content_text") val contentText: String = "",
    val extra: JsonObject = JsonObject(emptyMap()),
    @SerialName("companion_name") val companionName: String = "小恐龙",
    @SerialName("template_id") val templateId: Int? = null,
    @SerialName("template_name") val templateName: String = "",
    @SerialName("template_badge") val templateBadge: String = "",
    @SerialName("template_intro") val templateIntro: String = "",
    @SerialName("preferred_template_mode") val preferredTemplateMode: String = "random",
    @SerialName("preferred_template_id") val preferredTemplateId: Int? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = ""
)

@Serializable
data class AiPhotoPlayTaskStatusDto(
    @SerialName("task_id") val taskId: Int,
    @SerialName("attachment_uuid") val attachmentUuid: String,
    @SerialName("play_mode") val playMode: String,
    val status: String,
    @SerialName("requested_template_mode") val requestedTemplateMode: String = "random",
    @SerialName("requested_template_id") val requestedTemplateId: Int? = null,
    @SerialName("result_message") val resultMessage: String = "",
    @SerialName("notification_id") val notificationId: Int? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("started_at") val startedAt: String = "",
    @SerialName("updated_at") val updatedAt: String = ""
)

@Serializable
data class AiPhotoPlayQueuedLogSummaryDto(
    @SerialName("log_uuid") val logUuid: String,
    @SerialName("log_title") val logTitle: String = "",
    @SerialName("incident_date") val incidentDate: String = "",
    @SerialName("pending_count") val pendingCount: Int = 0,
    @SerialName("running_count") val runningCount: Int = 0,
    @SerialName("sleeping_count") val sleepingCount: Int = 0,
    @SerialName("total_active_count") val totalActiveCount: Int = 0
)

@Serializable
data class AiPhotoPlayCancelResponseDto(
    @SerialName("cancelled_count") val cancelledCount: Int = 0,
    @SerialName("active_queued_log_count") val activeQueuedLogCount: Int = 0,
    @SerialName("max_queued_photo_play_logs") val maxQueuedPhotoPlayLogs: Int = 5,
    val message: String = ""
)

@Serializable
data class AiPhotoPlayResponseDto(
    val ok: Boolean = true,
    val cached: Boolean = false,
    val queued: Boolean = false,
    @SerialName("task_id") val taskId: Int? = null,
    @SerialName("task_status") val taskStatus: String? = null,
    @SerialName("quota_exceeded") val quotaExceeded: Boolean = false,
    @SerialName("active_queued_log_count") val activeQueuedLogCount: Int = 0,
    @SerialName("max_queued_photo_play_logs") val maxQueuedPhotoPlayLogs: Int = 5,
    @SerialName("queued_logs") val queuedLogs: List<AiPhotoPlayQueuedLogSummaryDto> = emptyList(),
    val unreadable: Boolean = false,
    @SerialName("host_unavailable") val hostUnavailable: Boolean = false,
    val busy: Boolean = false,
    @SerialName("companion_name") val companionName: String = "小恐龙",
    val message: String = "",
    val item: AiPhotoPlayItemDto? = null,
    @SerialName("active_template_mode") val activeTemplateMode: String? = null,
    @SerialName("active_template_id") val activeTemplateId: Int? = null,
    @SerialName("active_template_badge") val activeTemplateBadge: String? = null,
    @SerialName("style_preference_source") val stylePreferenceSource: String? = null,
    @SerialName("default_template_badge") val defaultTemplateBadge: String? = null
)

@Serializable
data class AiPhotoPlaysListResponseDto(
    @SerialName("companion_name") val companionName: String = "小恐龙",
    @SerialName("attachment_uuid") val attachmentUuid: String,
    val items: List<AiPhotoPlayItemDto> = emptyList(),
    val tasks: List<AiPhotoPlayTaskStatusDto> = emptyList(),
    @SerialName("active_queued_log_count") val activeQueuedLogCount: Int = 0,
    @SerialName("max_queued_photo_play_logs") val maxQueuedPhotoPlayLogs: Int = 5
)

@Serializable
data class AiPhotoPlaysSyncResponseDto(
    @SerialName("companion_name") val companionName: String = "小恐龙",
    val items: List<AiPhotoPlayItemDto> = emptyList()
)

@Serializable
data class AiFeedbackSyncResponseDto(
    @SerialName("companion_name") val companionName: String = "小恐龙",
    val items: List<AiDiaryFeedbackDto> = emptyList()
)

@Serializable
data class AiManualRerunRequestDto(
    @SerialName("template_mode") val templateMode: String = "default",
    @SerialName("template_id") val templateId: Int? = null
)

@Serializable
data class AiManualRerunResponseDto(
    val enqueued: Boolean = false,
    @SerialName("task_id") val taskId: Int? = null,
    @SerialName("task_status") val taskStatus: String = "pending",
    val message: String = "",
    @SerialName("active_template_mode") val activeTemplateMode: String = "random",
    @SerialName("active_template_id") val activeTemplateId: Int? = null,
    @SerialName("active_template_badge") val activeTemplateBadge: String = "",
    @SerialName("style_preference_source") val stylePreferenceSource: String = "global_default",
    @SerialName("default_template_badge") val defaultTemplateBadge: String = ""
)

@Serializable
data class AiClaimReadRewardRequestDto(
    @SerialName("read_seconds") val readSeconds: Int,
    @SerialName("scrolled_to_bottom") val scrolledToBottom: Boolean
)

@Serializable
data class AiClaimReadRewardResponseDto(
    val claimed: Boolean = false,
    @SerialName("already_claimed") val alreadyClaimed: Boolean = false,
    @SerialName("reward_amount") val rewardAmount: Int = 0,
    @SerialName("new_balance") val newBalance: Int? = null,
    @SerialName("today_reward_count") val todayRewardCount: Int = 0,
    @SerialName("read_daily_limit") val readDailyLimit: Int = 3,
    val message: String = ""
)

@Serializable
data class AiNotificationItemDto(
    val id: Int,
    @SerialName("log_uuid") val logUuid: String,
    @SerialName("feedback_id") val feedbackId: Int,
    @SerialName("notif_type") val notifType: String = "diary_feedback",
    @SerialName("attachment_uuid") val attachmentUuid: String? = null,
    @SerialName("play_mode") val playMode: String? = null,
    val title: String,
    @SerialName("preview_text") val previewText: String = "",
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("is_pushed") val isPushed: Boolean = false,
    @SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class AiNotificationListResponseDto(
    @SerialName("companion_name") val companionName: String = "小恐龙",
    @SerialName("unread_count") val unreadCount: Int = 0,
    val items: List<AiNotificationItemDto> = emptyList()
)

@Serializable
data class AiNotificationAckRequestDto(
    @SerialName("notification_ids") val notificationIds: List<Int>,
    @SerialName("mark_read") val markRead: Boolean = false,
    @SerialName("mark_pushed") val markPushed: Boolean = false
)

@Serializable
data class AiNotificationAckResponseDto(
    val updated: Int = 0
)

@Serializable
data class AiGoldenPhraseItemDto(
    val id: Int,
    @SerialName("log_uuid") val logUuid: String,
    val phrase: String,
    val category: String = "好词好句",
    @SerialName("canonical_category") val canonicalCategory: String = "表达润色",
    @SerialName("phrase_kind") val phraseKind: String = "sentence",
    @SerialName("source_type") val sourceType: String = "companion_suggested",
    val explanation: String = "",
    @SerialName("diary_title") val diaryTitle: String = "",
    @SerialName("incident_date") val incidentDate: String = "",
    @SerialName("diary_themes") val diaryThemes: List<String> = emptyList(),
    @SerialName("diary_emotions") val diaryEmotions: List<String> = emptyList(),
    @SerialName("is_favorite") val isFavorite: Boolean = false,
    @SerialName("favorited_at") val favoritedAt: String? = null,
    @SerialName("matched_terms") val matchedTerms: List<String> = emptyList(),
    @SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class AiGoldenPhrasePageResponseDto(
    val total: Int = 0,
    val page: Int = 1,
    val limit: Int = 20,
    @SerialName("companion_name") val companionName: String = "小恐龙",
    val items: List<AiGoldenPhraseItemDto> = emptyList()
)

@Serializable
data class AiGoldenPhraseSyncResponseDto(
    @SerialName("companion_name") val companionName: String = "小恐龙",
    val total: Int = 0,
    val items: List<AiGoldenPhraseItemDto> = emptyList()
)

@Serializable
data class AiGoldenPhraseFavoriteRequestDto(
    @SerialName("is_favorite") val isFavorite: Boolean
)

@Serializable
data class AiGoldenPhraseDeleteResponseDto(
    val removed: Boolean = true,
    val id: Int
)

@Serializable
data class AiMaterialFacetItemDto(
    val tag: String,
    val count: Int = 0,
    @SerialName("matched_count") val matchedCount: Int = 0,
    val selected: Boolean = false
)

@Serializable
data class AiMaterialFacetsRequestDto(
    @SerialName("selected_emotion_arcs") val selectedEmotionArcs: List<String> = emptyList(),
    @SerialName("selected_themes") val selectedThemes: List<String> = emptyList(),
    @SerialName("selected_scenes") val selectedScenes: List<String> = emptyList(),
    @SerialName("selected_characters") val selectedCharacters: List<String> = emptyList(),
    @SerialName("selected_keywords") val selectedKeywords: List<String> = emptyList(),
    @SerialName("tag_query") val tagQuery: String = "",
    @SerialName("max_keywords") val maxKeywords: Int = 300
)

@Serializable
data class AiMaterialFacetsResponseDto(
    @SerialName("total_materials") val totalMaterials: Int = 0,
    @SerialName("filtered_count") val filteredCount: Int = 0,
    @SerialName("total_tag_count") val totalTagCount: Int = 0,
    @SerialName("total_keywords_count") val totalKeywordsCount: Int = 0,
    @SerialName("emotion_arcs") val emotionArcs: List<AiMaterialFacetItemDto> = emptyList(),
    val themes: List<AiMaterialFacetItemDto> = emptyList(),
    val scenes: List<AiMaterialFacetItemDto> = emptyList(),
    val characters: List<AiMaterialFacetItemDto> = emptyList(),
    val keywords: List<AiMaterialFacetItemDto> = emptyList()
)

@Serializable
data class AiMaterialSearchRequestDto(
    val query: String = "",
    val theme: String? = null,
    @SerialName("emotion_arc") val emotionArc: String? = null,
    val limit: Int = 12,
    val mode: String = "auto",
    @SerialName("search_kind") val searchKind: String? = null,
    @SerialName("emotion_arcs") val emotionArcs: List<String> = emptyList(),
    val themes: List<String> = emptyList(),
    val scenes: List<String> = emptyList(),
    val characters: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    @SerialName("include_facets") val includeFacets: Boolean = false,
    @SerialName("include_raw_logs") val includeRawLogs: Boolean = true
)

@Serializable
data class AiMaterialMatchItemDto(
    @SerialName("log_uuid") val logUuid: String,
    val title: String = "",
    @SerialName("incident_date") val incidentDate: String = "",
    @SerialName("event_summary") val eventSummary: String = "",
    @SerialName("richness_score") val richnessScore: Double = 0.0,
    @SerialName("richness_grade") val richnessGrade: String = "NORMAL",
    @SerialName("source_type") val sourceType: String = "analyzed",
    val excerpt: String = "",
    @SerialName("emotion_arcs") val emotionArcs: List<String> = emptyList(),
    val themes: List<String> = emptyList(),
    @SerialName("key_details") val keyDetails: List<String> = emptyList(),
    @SerialName("matched_terms") val matchedTerms: List<String> = emptyList(),
    val reason: String = "",
    @SerialName("suggested_section") val suggestedSection: String = "",
    @SerialName("skip_fluff") val skipFluff: String = ""
)

@Serializable
data class AiMaterialSearchResponseDto(
    @SerialName("companion_name") val companionName: String = "小恐龙",
    @SerialName("search_kind") val searchKind: String = "keyword",
    @SerialName("search_mode") val searchMode: String = "local",
    val degraded: Boolean = false,
    @SerialName("degraded_message") val degradedMessage: String? = null,
    @SerialName("ai_search_available") val aiSearchAvailable: Boolean = false,
    @SerialName("host_online") val hostOnline: Boolean? = null,
    @SerialName("host_loaded") val hostLoaded: Boolean? = null,
    @SerialName("raw_match_count") val rawMatchCount: Int = 0,
    val facets: AiMaterialFacetsResponseDto? = null,
    val matches: List<AiMaterialMatchItemDto> = emptyList(),
    val outline: List<String> = emptyList(),
    @SerialName("writing_tips") val writingTips: String = "",
    @SerialName("related_phrases") val relatedPhrases: List<AiGoldenPhraseItemDto> = emptyList()
)

