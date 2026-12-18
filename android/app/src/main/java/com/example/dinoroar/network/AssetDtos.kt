package com.example.dinoroar.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AssetCollectionDto(
    val id: Int,
    val name: String,
    val description: String? = null,
    val cover_image_url: String? = null,
    val sort_order: Int = 0,
    val is_active: Boolean = true,
    val is_deleted: Boolean = false,
    val created_at: String = "",
    val sticker_series_count: Int = 0,
    val sticker_count: Int = 0,
    val canvas_series_count: Int = 0,
    val canvas_set_count: Int = 0,
    val has_active_promo: Boolean = false
)

@Serializable
data class StickerInventorySyncDto(
    val sticker_inventory: String,
    val egg_energy: Int
)

@Serializable
data class StickerConfigDto(
    val id: Int,
    val series_id: Int? = null,
    val name: String,
    val image_url: String,
    val description: String? = null,
    val sort_order: Int,
    val exchange_price: Int,
    val original_price: Int? = null,
    val is_on_sale: Boolean = false,
    val is_active: Boolean = true,
    val is_deleted: Boolean = false,
    val created_at: String
)

@Serializable
data class StickerSeriesDto(
    val id: Int,
    val collection_id: Int? = null,
    val collection_name: String? = null,
    val collection_sort_order: Int = 0,
    val collection_is_active: Boolean = true,
    val collection_cover_image_url: String? = null,
    val name: String,
    val sort_order: Int,
    val is_active: Boolean = true,
    val is_deleted: Boolean = false,
    val created_at: String,
    val stickers: List<StickerConfigDto> = emptyList()
)

@Serializable
data class StickerExchangeRequest(
    val sticker_id: Int
)

@Serializable
data class CanvasInstanceDto(
    val id: Int,
    val canvas_set_id: Int,
    @SerialName("aspect_ratio") val aspectRatio: String,
    @SerialName("image_url") val imageUrl: String,
    val width: Int = 1440,
    val height: Int,
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("is_deleted") val isDeleted: Boolean = false,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class CanvasSetDto(
    val id: Int,
    val series_id: Int? = null,
    val name: String,
    val description: String? = null,
    val sort_order: Int,
    val exchange_price: Int = 50,
    val original_price: Int? = null,
    val is_on_sale: Boolean = false,
    val is_active: Boolean = true,
    val is_deleted: Boolean = false,
    val created_at: String,
    val instances: List<CanvasInstanceDto> = emptyList()
)

@Serializable
data class CanvasSeriesDto(
    val id: Int,
    val collection_id: Int? = null,
    val collection_name: String? = null,
    val collection_sort_order: Int = 0,
    val collection_is_active: Boolean = true,
    val collection_cover_image_url: String? = null,
    val name: String,
    val sort_order: Int,
    val is_active: Boolean = true,
    val is_deleted: Boolean = false,
    val created_at: String,
    val sets: List<CanvasSetDto> = emptyList()
)

@Serializable
data class CanvasSyncPayload(
    val canvas_inventory: String = "",
    val egg_energy: Int
)

@Serializable
data class CanvasExchangeRequest(
    val canvas_set_id: Int
)

@Serializable
data class StickerRenderItemDto(
    val id: Int,
    val name: String,
    val image_url: String,
    val is_active: Boolean = true,
    val is_deleted: Boolean = false
) {
    fun toConfigDto(): StickerConfigDto = StickerConfigDto(
        id = id,
        series_id = null,
        name = name,
        image_url = image_url,
        description = null,
        sort_order = 0,
        exchange_price = 0,
        is_active = is_active,
        is_deleted = is_deleted,
        created_at = ""
    )
}

