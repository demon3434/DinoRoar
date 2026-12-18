package com.example.dinoroar.data.repository

import androidx.room.withTransaction
import com.example.dinoroar.data.local.*
import com.example.dinoroar.data.sync.SyncSessionGate
import com.example.dinoroar.network.CanvasExchangeRequest
import com.example.dinoroar.network.CanvasSyncPayload
import com.example.dinoroar.network.DinoApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class CanvasSyncResult(
    val canvasInventory: String,
    val eggEnergy: Int,
    val priceInfoMap: Map<Int, Pair<Int?, Boolean>>
)

/**
 * 画布资产统一仓储。
 * 下沉网络同步、促销价格映射与 Room 事务落库，消除 UI 层直接删库重插引发的闪烁与重复代码。
 */
@Singleton
class CanvasRepository @Inject constructor(
    private val database: DinoDatabase,
    private val apiService: DinoApiService,
    private val securePrefs: SecurePrefs,
    private val canvasSeriesDao: CanvasSeriesDao,
    private val canvasSetDao: CanvasSetDao,
    private val canvasInstanceDao: CanvasInstanceDao,
    private val collectionRepository: CollectionRepository,
    private val syncSessionGate: SyncSessionGate
) {
    val activeCollectionsFlow: Flow<List<AssetCollectionEntity>> = collectionRepository.activeCollectionsFlow
    val allCollectionsFlow: Flow<List<AssetCollectionEntity>> = collectionRepository.allCollectionsFlow

    val activeSeriesFlow: Flow<List<CanvasSeriesEntity>> = canvasSeriesDao.getAllActiveSeriesFlow()
    val activeSetsFlow: Flow<List<CanvasSetEntity>> = canvasSetDao.getAllActiveSetsFlow()
    val activeInstancesFlow: Flow<List<CanvasInstanceEntity>> = canvasInstanceDao.getAllActiveInstancesFlow()

    val allSeriesFlow: Flow<List<CanvasSeriesEntity>> = canvasSeriesDao.getAllNonDeletedSeriesFlow()
    val allSetsFlow: Flow<List<CanvasSetEntity>> = canvasSetDao.getAllNonDeletedSetsFlow()
    val allInstancesFlow: Flow<List<CanvasInstanceEntity>> = canvasInstanceDao.getAllNonDeletedInstancesFlow()

    /** 拉取全量（含已购停用）合集、画布配置及用户背包，并在单个 Room 事务内原子刷新本地缓存 */
    suspend fun syncCanvasesAndInventory(): CanvasSyncResult = withContext(Dispatchers.IO) {
        val sessionToken = syncSessionGate.captureToken()
        runCatching { collectionRepository.syncCollections(assetType = null, includeOwnedInactive = true) }
        val configs = apiService.getCanvasesConfig(includeOwnedInactive = true)
        val inventory = apiService.getCanvasInventory()
        syncSessionGate.ensureValid(sessionToken)

        val priceMap = LinkedHashMap<Int, Pair<Int?, Boolean>>()
        val newSeries = configs.map {
            CanvasSeriesEntity(
                id = it.id,
                collectionId = it.collection_id,
                name = it.name,
                sortOrder = it.sort_order,
                isActive = it.is_active,
                isDeleted = it.is_deleted,
                createdAt = it.created_at
            )
        }
        val newSets = mutableListOf<CanvasSetEntity>()
        val newInstances = mutableListOf<CanvasInstanceEntity>()

        configs.forEach { ser ->
            ser.sets.forEach { setDto ->
                priceMap[setDto.id] = Pair(setDto.original_price, setDto.is_on_sale)
                newSets.add(
                    CanvasSetEntity(
                        id = setDto.id,
                        seriesId = setDto.series_id,
                        name = setDto.name,
                        description = setDto.description,
                        sortOrder = setDto.sort_order,
                        exchangePrice = setDto.exchange_price,
                        isActive = setDto.is_active,
                        isDeleted = setDto.is_deleted,
                        createdAt = setDto.created_at
                    )
                )
                setDto.instances.forEach { instDto ->
                    newInstances.add(
                        CanvasInstanceEntity(
                            instDto.id,
                            instDto.canvas_set_id,
                            instDto.aspectRatio,
                            instDto.imageUrl,
                            instDto.width,
                            instDto.height,
                            instDto.isActive,
                            instDto.isDeleted,
                            instDto.createdAt
                        )
                    )
                }
            }
        }

        syncSessionGate.ensureValid(sessionToken)
        database.withTransaction {
            canvasSeriesDao.deleteAll()
            canvasSetDao.deleteAll()
            canvasInstanceDao.deleteAll()
            canvasSeriesDao.insertOrUpdateAll(newSeries)
            canvasSetDao.insertOrUpdateAll(newSets)
            canvasInstanceDao.insertOrUpdateAll(newInstances)
        }

        syncSessionGate.ensureValid(sessionToken)
        securePrefs.canvasInventory = inventory.canvas_inventory
        securePrefs.eggEnergy = inventory.egg_energy

        CanvasSyncResult(
            canvasInventory = inventory.canvas_inventory,
            eggEnergy = inventory.egg_energy,
            priceInfoMap = priceMap
        )
    }

    /** 消耗蛋能量兑换指定画布套件并同步更新本地缓存 */
    suspend fun exchangeCanvasSet(setId: Int): CanvasSyncPayload = withContext(Dispatchers.IO) {
        val syncPayload = apiService.exchangeCanvas(CanvasExchangeRequest(setId))
        securePrefs.canvasInventory = syncPayload.canvas_inventory
        securePrefs.eggEnergy = syncPayload.egg_energy
        syncPayload
    }
}

