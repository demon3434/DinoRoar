package com.example.dinoroar.network

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * 孩子端写作伙伴独立 Retrofit 接口（独立长超时客户端，避免影响 DinoApiService 500 行上限）。
 */
interface CompanionApiService {

    @GET("api/ai/status")
    suspend fun getStatus(
        @Query("refresh_host") refreshHost: Boolean = false
    ): AiChildStatusDto

    @GET("api/ai/feedback/{log_uuid}")
    suspend fun getFeedback(
        @Path("log_uuid") logUuid: String
    ): AiDiaryFeedbackDto

    @GET("api/ai/feedbacks/sync")
    suspend fun syncFeedbacks(): AiFeedbackSyncResponseDto

    @POST("api/ai/feedback/{log_uuid}/rerun")
    suspend fun requestManualRerun(
        @Path("log_uuid") logUuid: String,
        @Body payload: AiManualRerunRequestDto = AiManualRerunRequestDto()
    ): AiManualRerunResponseDto

    @POST("api/ai/feedback/{log_uuid}/claim-read-reward")
    suspend fun claimReadReward(
        @Path("log_uuid") logUuid: String,
        @Body payload: AiClaimReadRewardRequestDto
    ): AiClaimReadRewardResponseDto

    @GET("api/ai/notifications")
    suspend fun getNotifications(
        @Query("only_unread") onlyUnread: Boolean = false,
        @Query("limit") limit: Int = 30
    ): AiNotificationListResponseDto

    @POST("api/ai/notifications/ack")
    suspend fun ackNotifications(
        @Body payload: AiNotificationAckRequestDto
    ): AiNotificationAckResponseDto

    @GET("api/ai/golden-phrases")
    suspend fun getGoldenPhrases(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 50,
        @Query("query") query: String? = null,
        @Query("category") category: String? = null
    ): AiGoldenPhrasePageResponseDto

    @GET("api/ai/golden-phrases/sync")
    suspend fun syncGoldenPhrases(): AiGoldenPhraseSyncResponseDto

    @PATCH("api/ai/golden-phrases/{phrase_id}/favorite")
    suspend fun setGoldenPhraseFavorite(
        @Path("phrase_id") phraseId: Int,
        @Body payload: AiGoldenPhraseFavoriteRequestDto
    ): AiGoldenPhraseItemDto

    @DELETE("api/ai/golden-phrases/{phrase_id}")
    suspend fun deleteGoldenPhrase(
        @Path("phrase_id") phraseId: Int
    ): AiGoldenPhraseDeleteResponseDto

    @POST("api/ai/materials/facets")
    suspend fun fetchMaterialFacets(
        @Body payload: AiMaterialFacetsRequestDto
    ): AiMaterialFacetsResponseDto

    @POST("api/ai/materials/search")
    suspend fun searchMaterials(
        @Body payload: AiMaterialSearchRequestDto
    ): AiMaterialSearchResponseDto

    @GET("api/ai/photos/sync")
    suspend fun syncPhotoPlays(): AiPhotoPlaysSyncResponseDto

    @GET("api/ai/photos/{attachment_uuid}/plays")
    suspend fun getAttachmentPhotoPlays(
        @Path("attachment_uuid") attachmentUuid: String
    ): AiPhotoPlaysListResponseDto

    @POST("api/ai/photos/{attachment_uuid}/play")
    suspend fun playPhoto(
        @Path("attachment_uuid") attachmentUuid: String,
        @Body payload: AiPhotoPlayRequestDto
    ): AiPhotoPlayResponseDto

    @DELETE("api/ai/photos/{attachment_uuid}/play-tasks/{play_mode}")
    suspend fun cancelPhotoPlayModeTask(
        @Path("attachment_uuid") attachmentUuid: String,
        @Path("play_mode") playMode: String
    ): AiPhotoPlayCancelResponseDto

    @DELETE("api/ai/photos/{attachment_uuid}/play-tasks")
    suspend fun cancelAllPhotoPlayTasks(
        @Path("attachment_uuid") attachmentUuid: String
    ): AiPhotoPlayCancelResponseDto

    @DELETE("api/ai/photos/logs/{log_uuid}/play-tasks")
    suspend fun cancelLogPhotoPlayTasks(
        @Path("log_uuid") logUuid: String
    ): AiPhotoPlayCancelResponseDto
}

