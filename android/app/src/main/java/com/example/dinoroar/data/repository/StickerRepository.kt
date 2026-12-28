package com.example.dinoroar.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.dinoroar.data.local.AssetCollectionDao
import com.example.dinoroar.data.local.AssetCollectionEntity
import com.example.dinoroar.data.local.DinoDatabase
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerDao
import com.example.dinoroar.data.local.StickerEntity
import com.example.dinoroar.data.local.StickerInventoryCodec
import com.example.dinoroar.data.local.StickerSeriesDao
import com.example.dinoroar.data.local.StickerSeriesEntity
import com.example.dinoroar.data.sync.SyncSessionGate
import com.example.dinoroar.data.sync.SyncSessionToken
import com.example.dinoroar.network.AssetCollectionDto
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.StickerConfigCache
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerSeriesDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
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
 *
 * 优化策略：
 * 1. 提供 [loadCachedSnapshot] 从本地 Room 秒开首屏，消除进场转圈等待；
 * 2. [fetchStickersAndInventory] 通过 `coroutineScope` 并发拉取库存、配置与全量合集，消除重复 `/api/collections` 请求；
 * 3. 单事务原子回写 Room（商城模式仅增量更新避免误删策略 B 已购停用贴纸），封面预取与历史 render-map 刷新下沉后台非阻塞执行。
 */
@Singleton
class StickerRepository @Inject constructor(
    private val database: DinoDatabase,
    private val apiService: DinoApiService,
    private val securePrefs: SecurePrefs,
    private val collectionRepository: CollectionRepository,
    private val assetCollectionDao: AssetCollectionDao,
    private val stickerSeriesDao: StickerSeriesDao,
    private val stickerDao: StickerDao,
    private val syncSessionGate: SyncSessionGate
) {
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 读取本地 Room + SecurePrefs 缓存快照用于首屏秒开；无本地贴纸缓存时返回 null。
     */
    suspend fun loadCachedSnapshot(
        includeOwnedInactive: Boolean = false
    ): StickerSyncResult? = withContext(Dispatchers.IO) {
        val cachedSeries = stickerSeriesDao.getAllNonDeletedSeriesOnce()
        val cachedStickers = stickerDao.getAllNonDeletedStickersOnce()
        if (cachedSeries.isEmpty() || cachedStickers.isEmpty()) return@withContext null

        val cachedCollections = assetCollectionDao.getAllNonDeletedOnce()
        val colById = cachedCollections.associateBy { it.id }
        val invStr = securePrefs.stickerInventory
        val ownedIds = StickerInventoryCodec.parseStickerInventory(invStr)
            .filterValues { it > 0 }
            .keys
        val stickersBySeries = cachedStickers.groupBy { it.seriesId }

        val seriesDtos = cachedSeries.mapNotNull { series ->
            val col = series.collectionId?.let { colById[it] }
            val colActive = if (series.collectionId == null) true else (col?.isActive == true && col.isDeleted == false)
            if (!includeOwnedInactive && (!series.isActive || !colActive)) return@mapNotNull null

            val visibleStickers = stickersBySeries[series.id].orEmpty()
                .filter { st ->
                    val effectiveActive = colActive && series.isActive && st.isActive
                    if (includeOwnedInactive) effectiveActive || st.id in ownedIds else effectiveActive
                }
                .map { st ->
                    StickerConfigDto(
                        id = st.id,
                        series_id = st.seriesId,
                        name = st.name,
                        image_url = st.imageUrl,
                        description = st.description,
                        sort_order = st.sortOrder,
                        exchange_price = st.exchangePrice,
                        is_active = st.isActive,
                        is_deleted = st.isDeleted,
                        created_at = st.createdAt
                    )
                }
            if (visibleStickers.isEmpty()) return@mapNotNull null

            StickerSeriesDto(
                id = series.id,
                collection_id = series.collectionId,
                collection_name = col?.name,
                collection_sort_order = col?.sortOrder ?: 0,
                collection_is_active = colActive,
                collection_cover_image_url = col?.coverImageUrl,
                name = series.name,
                sort_order = series.sortOrder,
                is_active = series.isActive,
                is_deleted = series.isDeleted,
                created_at = series.createdAt,
                stickers = visibleStickers
            )
        }.sortedWith(compareBy({ it.collection_sort_order }, { it.sort_order }, { it.id }))

        if (seriesDtos.isEmpty()) return@withContext null

        val colDtos = filterStickerCollections(
            allCollections = cachedCollections.map { it.toDto() },
            seriesList = seriesDtos,
            includeOwnedInactive = includeOwnedInactive
        )
        StickerSyncResult(
            collections = colDtos,
            seriesList = seriesDtos,
            allStickers = seriesDtos.flatMap { it.stickers },
            stickerInventory = invStr,
            eggEnergy = securePrefs.eggEnergy
        )
    }

    suspend fun fetchStickersAndInventory(
        includeOwnedInactive: Boolean = false
    ): StickerSyncResult = withContext(Dispatchers.IO) {
        val sessionToken = syncSessionGate.captureToken()
        val (serverAsset, rawSeriesList, rawAllCollections) = coroutineScope {
            val invDeferred = async { apiService.getStickerInventory() }
            val cfgDeferred = async {
                apiService.getStickersConfig(
                    includeOwnedInactive = if (includeOwnedInactive) true else null
                )
            }
            val colDeferred = async {
                runCatching {
                    apiService.getCollections(assetType = null, includeOwnedInactive = true)
                }.getOrElse { emptyList() }
            }
            Triple(invDeferred.await(), cfgDeferred.await(), colDeferred.await())
        }
        syncSessionGate.ensureValid(sessionToken)

        val list = rawSeriesList.filter { !it.is_deleted }
        securePrefs.stickerInventory = serverAsset.sticker_inventory
        securePrefs.eggEnergy = serverAsset.egg_energy
        securePrefs.lastSyncedInventory = serverAsset.sticker_inventory

        // 单事务原子落库：仅在 includeOwnedInactive=true（含已购停用）时全量替换贴纸表，
        // 避免商城请求冲掉选择器策略 B 需要展示的已购停用贴纸本地缓存。
        val collectionEntities = rawAllCollections.map { it.toEntity() }
        val seriesEntities = list.map { sDto ->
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
        val stickerEntities = list.flatMap { sDto ->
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
            if (collectionEntities.isNotEmpty()) {
                assetCollectionDao.deleteAll()
                assetCollectionDao.insertOrUpdateAll(collectionEntities)
            }
            if (includeOwnedInactive) {
                stickerSeriesDao.deleteAll()
                stickerDao.deleteAll()
            }
            if (seriesEntities.isNotEmpty()) {
                stickerSeriesDao.insertOrUpdateAll(seriesEntities)
            }
            if (stickerEntities.isNotEmpty()) {
                stickerDao.insertOrUpdateAll(stickerEntities)
            }
        }

        // 合集封面预取与历史 render-map 刷新下沉后台协程，不阻塞首屏返回
        if (collectionEntities.isNotEmpty()) {
            collectionRepository.prefetchCoversInBackground(collectionEntities)
        }
        val fallbackFlat = list.flatMap { it.stickers }
        refreshRenderMapInBackground(sessionToken, fallbackFlat)

        val collections = filterStickerCollections(
            allCollections = rawAllCollections,
            seriesList = list,
            includeOwnedInactive = includeOwnedInactive
        )
        StickerSyncResult(
            collections = collections,
            seriesList = list,
            allStickers = fallbackFlat,
            stickerInventory = serverAsset.sticker_inventory,
            eggEnergy = serverAsset.egg_energy
        )
    }

    private fun refreshRenderMapInBackground(
        sessionToken: SyncSessionToken,
        fallbackFlat: List<StickerConfigDto>
    ) {
        backgroundScope.launch {
            runCatching {
                val renderDtos = runCatching { apiService.getStickerRenderMap() }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.map { it.toConfigDto() }
                    ?: fallbackFlat
                syncSessionGate.ensureValid(sessionToken)
                StickerConfigCache.set(renderDtos)
                securePrefs.stickerConfigCache = renderDtos.joinToString(",") { "${it.id}:${it.image_url}" }
            }.onFailure { err ->
                Log.w("StickerRepository", "后台刷新贴纸渲染映射跳过: ${err.message}")
            }
        }
    }

    private fun filterStickerCollections(
        allCollections: List<AssetCollectionDto>,
        seriesList: List<StickerSeriesDto>,
        includeOwnedInactive: Boolean
    ): List<AssetCollectionDto> {
        val presentColIds = seriesList.mapNotNull { it.collection_id }.toSet()
        val filtered = allCollections.filter { col ->
            !col.is_deleted &&
                (includeOwnedInactive || col.is_active) &&
                (col.id in presentColIds || col.sticker_count > 0)
        }
        return if (filtered.isNotEmpty()) filtered else deriveCollectionsFromSeries(seriesList)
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

private fun AssetCollectionEntity.toDto(): AssetCollectionDto = AssetCollectionDto(
    id = id,
    name = name,
    description = description,
    cover_image_url = coverImageUrl,
    sort_order = sortOrder,
    is_active = isActive,
    is_deleted = isDeleted,
    sticker_series_count = stickerSeriesCount,
    sticker_count = stickerCount,
    canvas_series_count = canvasSeriesCount,
    canvas_set_count = canvasSetCount,
    has_active_promo = hasActivePromo,
    created_at = createdAt
)
