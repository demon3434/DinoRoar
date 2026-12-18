package com.example.dinoroar.data.sync

import android.util.Log
import androidx.room.withTransaction
import com.example.dinoroar.data.local.DinoDatabase
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerDao
import com.example.dinoroar.data.local.StickerEntity
import com.example.dinoroar.data.local.StickerSeriesDao
import com.example.dinoroar.data.local.StickerSeriesEntity
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.StickerConfigCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StickerAssetSyncer @Inject constructor(
    private val database: DinoDatabase,
    private val securePrefs: SecurePrefs,
    private val apiService: DinoApiService,
    private val stickerDao: StickerDao,
    private val stickerSeriesDao: StickerSeriesDao,
    private val syncSessionGate: SyncSessionGate
) {
    private val TAG = "StickerAssetSyncer"

    suspend fun syncStickerConfigDown() = withContext(Dispatchers.IO) {
        val sessionToken = syncSessionGate.captureToken()
        try {
            val seriesListDto = apiService.getStickersConfig(includeOwnedInactive = true)
            syncSessionGate.ensureValid(sessionToken)

            val seriesEntities = seriesListDto.map { sDto ->
                StickerSeriesEntity(
                    id = sDto.id,
                    collectionId = sDto.collection_id,
                    name = sDto.name,
                    sortOrder = sDto.sort_order,
                    isActive = sDto.is_active,
                    isDeleted = sDto.is_deleted,
                    createdAt = sDto.created_at
                )
            }
            val flatDtos = seriesListDto.flatMap { it.stickers }
            val stickerEntities = seriesListDto.flatMap { sDto ->
                sDto.stickers.map { stDto ->
                    StickerEntity(
                        id = stDto.id,
                        seriesId = stDto.series_id ?: sDto.id,
                        name = stDto.name,
                        imageUrl = stDto.image_url,
                        description = stDto.description,
                        sortOrder = stDto.sort_order,
                        exchangePrice = stDto.exchange_price,
                        isActive = stDto.is_active,
                        isDeleted = stDto.is_deleted,
                        createdAt = stDto.created_at
                    )
                }
            }
            syncSessionGate.ensureValid(sessionToken)
            database.withTransaction {
                stickerSeriesDao.deleteAll()
                stickerDao.deleteAll()
                stickerSeriesDao.insertOrUpdateAll(seriesEntities)
                stickerDao.insertOrUpdateAll(stickerEntities)
            }

            val renderDtos = runCatching { apiService.getStickerRenderMap() }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.map { it.toConfigDto() }
                ?: flatDtos
            syncSessionGate.ensureValid(sessionToken)
            StickerConfigCache.set(renderDtos)
            val cacheStr = renderDtos.joinToString(",") { "${it.id}:${it.image_url}" }
            securePrefs.stickerConfigCache = cacheStr
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Failed to pull sticker configs: ${e.message}", e)
        }
    }

    suspend fun syncStickerInventoryDown() = withContext(Dispatchers.IO) {
        val sessionToken = syncSessionGate.captureToken()
        try {
            syncStickerConfigDown()
            syncSessionGate.ensureValid(sessionToken)
            val localInv = securePrefs.stickerInventory
            val lastSynced = securePrefs.lastSyncedInventory
            val shouldPull = localInv.isBlank() || localInv == lastSynced || !securePrefs.hasSyncedStickers
            if (shouldPull) {
                val serverAsset = apiService.getStickerInventory()
                syncSessionGate.ensureValid(sessionToken)
                securePrefs.stickerInventory = serverAsset.sticker_inventory
                securePrefs.eggEnergy = serverAsset.egg_energy
                securePrefs.lastSyncedInventory = serverAsset.sticker_inventory
            }
            syncSessionGate.ensureValid(sessionToken)
            securePrefs.hasSyncedStickers = true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Failed to pull sticker inventory: ${e.message}", e)
        }
    }

    suspend fun syncStickerInventoryUp() = withContext(Dispatchers.IO) {
        val sessionToken = syncSessionGate.captureToken()
        try {
            val serverAsset = apiService.getStickerInventory()
            syncSessionGate.ensureValid(sessionToken)
            securePrefs.stickerInventory = serverAsset.sticker_inventory
            securePrefs.eggEnergy = serverAsset.egg_energy
            securePrefs.lastSyncedInventory = serverAsset.sticker_inventory
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Failed to sync sticker inventory down: ${e.message}", e)
        }
    }
}
