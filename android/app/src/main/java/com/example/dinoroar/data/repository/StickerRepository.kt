package com.example.dinoroar.data.repository

import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.network.AssetCollectionDto
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.StickerConfigCache
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerSeriesDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class StickerSyncResult(
    val collections: List<AssetCollectionDto> = emptyList(),
    val seriesList: List<StickerSeriesDto>,
    val allStickers: List<StickerConfigDto>,
    val stickerInventory: String,
    val eggEnergy: Int
)

/**
 * 贴纸资产、主题合集与库存统一同步仓储。
 * 收口贴纸选择器与贴纸商城中重复的库存拉取、合集列表同步、配置过滤与本地缓存写入逻辑，
 * 并通过 /api/stickers/render-map 独立维护历史贴纸渲染映射。
 */
@Singleton
class StickerRepository @Inject constructor(
    private val apiService: DinoApiService,
    private val securePrefs: SecurePrefs,
    private val collectionRepository: CollectionRepository
) {
    suspend fun fetchStickersAndInventory(
        includeOwnedInactive: Boolean = false
    ): StickerSyncResult = withContext(Dispatchers.IO) {
        val serverAsset = apiService.getStickerInventory()
        securePrefs.stickerInventory = serverAsset.sticker_inventory
        securePrefs.eggEnergy = serverAsset.egg_energy
        securePrefs.lastSyncedInventory = serverAsset.sticker_inventory

        val list = apiService.getStickersConfig(
            includeOwnedInactive = if (includeOwnedInactive) true else null
        ).filter { !it.is_deleted }

        val fetchedCollections = runCatching {
            apiService.getCollections(
                assetType = "STICKER",
                includeOwnedInactive = if (includeOwnedInactive) true else null
            )
        }.getOrElse { emptyList() }

        // 同步刷新全量本地主题合集与 L2 封面缓存（静默失败不阻塞主流程）
        runCatching { collectionRepository.syncCollections(assetType = null, includeOwnedInactive = true) }

        val collections = if (fetchedCollections.isNotEmpty()) {
            fetchedCollections
        } else {
            deriveCollectionsFromSeries(list)
        }

        val fallbackFlat = list.flatMap { it.stickers }
        val renderDtos = runCatching { apiService.getStickerRenderMap() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.map { it.toConfigDto() }
            ?: fallbackFlat

        StickerConfigCache.set(renderDtos)
        securePrefs.stickerConfigCache = renderDtos.joinToString(",") { "${it.id}:${it.image_url}" }

        StickerSyncResult(
            collections = collections,
            seriesList = list,
            allStickers = renderDtos,
            stickerInventory = serverAsset.sticker_inventory,
            eggEnergy = serverAsset.egg_energy
        )
    }

    private fun deriveCollectionsFromSeries(seriesList: List<StickerSeriesDto>): List<AssetCollectionDto> {
        return seriesList
            .filter { it.collection_id != null }
            .groupBy { it.collection_id!! }
            .entries
            .sortedBy { it.value.first().collection_sort_order }
            .map { (cid, group) ->
                val first = group.first()
                AssetCollectionDto(
                    id = cid,
                    name = first.collection_name ?: "主题合集 #$cid",
                    cover_image_url = first.collection_cover_image_url,
                    sort_order = first.collection_sort_order,
                    is_active = first.collection_is_active,
                    sticker_series_count = group.size,
                    sticker_count = group.sumOf { it.stickers.size }
                )
            }
    }
}
