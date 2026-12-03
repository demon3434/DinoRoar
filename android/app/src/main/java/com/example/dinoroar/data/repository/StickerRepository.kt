package com.example.dinoroar.data.repository

import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.StickerConfigCache
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerSeriesDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class StickerSyncResult(
    val activeSeriesList: List<StickerSeriesDto>,
    val allStickers: List<StickerConfigDto>,
    val stickerInventory: String,
    val eggEnergy: Int
)

/**
 * 贴纸资产与库存统一同步仓储。
 * 收口贴纸选择器与贴纸商城中重复的库存拉取、配置过滤与本地缓存写入逻辑。
 */
@Singleton
class StickerRepository @Inject constructor(
    private val apiService: DinoApiService,
    private val securePrefs: SecurePrefs
) {
    suspend fun fetchStickersAndInventory(): StickerSyncResult = withContext(Dispatchers.IO) {
        val serverAsset = apiService.getStickerInventory()
        securePrefs.stickerInventory = serverAsset.sticker_inventory
        securePrefs.eggEnergy = serverAsset.egg_energy
        securePrefs.lastSyncedInventory = serverAsset.sticker_inventory

        val list = apiService.getStickersConfig()
        val allStickers = list.flatMap { it.stickers }
        StickerConfigCache.set(allStickers)
        securePrefs.stickerConfigCache = allStickers.joinToString(",") { "${it.id}:${it.image_url}" }

        StickerSyncResult(
            activeSeriesList = list.filter { it.is_active && !it.is_deleted },
            allStickers = allStickers,
            stickerInventory = serverAsset.sticker_inventory,
            eggEnergy = serverAsset.egg_energy
        )
    }
}

