package com.example.dinoroar.data.repository

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.example.dinoroar.data.local.AssetCollectionDao
import com.example.dinoroar.data.local.AssetCollectionEntity
import com.example.dinoroar.data.local.DinoDatabase
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.data.sync.SyncSessionGate
import com.example.dinoroar.network.AssetCollectionDto
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.normalizeServerUrl
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 主题合集统一仓储：
 * 1. 拉取 `/api/collections` 并通过 Room 单事务原子刷新 `asset_collections` 表；
 * 2. 遵循 ADR-0003 L2 存储隔离规范，将 4:3 主题封面缓存至 `cacheDir/server_scoped/collections/`，
 *    同服换号复用，切服或断连随 L2 目录自动整目录清空。
 */
@Singleton
class CollectionRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: DinoDatabase,
    private val apiService: DinoApiService,
    private val assetCollectionDao: AssetCollectionDao,
    private val securePrefs: SecurePrefs,
    private val syncSessionGate: SyncSessionGate,
    private val okHttpClient: OkHttpClient
) {
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val activeCollectionsFlow: Flow<List<AssetCollectionEntity>> = assetCollectionDao.getAllActiveFlow()
    val allCollectionsFlow: Flow<List<AssetCollectionEntity>> = assetCollectionDao.getAllNonDeletedFlow()

    suspend fun syncCollections(
        assetType: String? = null,
        includeOwnedInactive: Boolean = true
    ): List<AssetCollectionEntity> = withContext(Dispatchers.IO) {
        val sessionToken = syncSessionGate.captureToken()
        val dtos = apiService.getCollections(
            assetType = assetType,
            includeOwnedInactive = if (includeOwnedInactive) true else null
        )
        syncSessionGate.ensureValid(sessionToken)

        val entities = dtos.map { it.toEntity() }
        // 仅拉取全品类合集列表时整表替换，避免按单品类请求冲掉另一品类独占合集（如 8004）
        if (assetType == null) {
            database.withTransaction {
                assetCollectionDao.deleteAll()
                assetCollectionDao.insertOrUpdateAll(entities)
            }
        } else if (entities.isNotEmpty()) {
            database.withTransaction {
                assetCollectionDao.insertOrUpdateAll(entities)
            }
        }

        // 合集封面磁盘预取异步后台执行，不阻塞首屏列表返回
        prefetchCoversInBackground(entities)
        entities
    }

    /**
     * 在后台协程静默预取主题合集 4:3 封面至 L2 缓存目录，不阻塞 UI 或接口同步返回。
     */
    fun prefetchCoversInBackground(collections: List<AssetCollectionEntity>) {
        if (collections.isEmpty()) return
        prefetchScope.launch {
            prefetchCoversToL2Cache(collections)
        }
    }

    private fun prefetchCoversToL2Cache(collections: List<AssetCollectionEntity>) {
        val baseUrl = normalizeServerUrl(securePrefs.serverUrl)
        if (baseUrl.isBlank()) return
        val cacheDir = StorageDirs.collectionCoversCacheDir(context)
        collections.forEach { col ->
            val rawUrl = col.coverImageUrl?.trim().orEmpty()
            if (rawUrl.isBlank()) return@forEach
            val fileName = safeCoverFileName(rawUrl)
            val destFile = File(cacheDir, fileName)
            if (destFile.exists() && destFile.length() > 0L) return@forEach

            val fullUrl = if (rawUrl.startsWith("http")) rawUrl else "$baseUrl$rawUrl"
            runCatching {
                val req = Request.Builder().url(fullUrl).build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val bytes = resp.body?.bytes()
                        if (bytes != null && bytes.isNotEmpty()) {
                            val tmp = File(cacheDir, "$fileName.tmp")
                            tmp.writeBytes(bytes)
                            tmp.renameTo(destFile)
                        }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w("CollectionRepo", "Prefetch cover skipped (${col.id}): ${err.message}")
            }
        }
    }

    companion object {
        fun safeCoverFileName(coverImageUrl: String): String {
            val clean = coverImageUrl.substringBefore("?").substringAfterLast("/").trim()
            return clean.ifBlank { "cover_${coverImageUrl.hashCode()}.webp" }
        }

        /**
         * 优先返回 ADR-0003 L2 本地封面缓存文件，未命中时返回完整远端 URL。
         */
        fun resolveCoverImageModel(
            context: Context,
            serverBaseUrl: String,
            coverImageUrl: String?
        ): Any? {
            val raw = coverImageUrl?.trim().orEmpty()
            if (raw.isBlank()) return null
            val cacheFile = File(StorageDirs.collectionCoversCacheDir(context), safeCoverFileName(raw))
            if (cacheFile.exists() && cacheFile.length() > 0L) {
                return cacheFile
            }
            return if (raw.startsWith("http")) raw else serverBaseUrl.trimEnd('/') + raw
        }
    }
}

fun AssetCollectionDto.toEntity(): AssetCollectionEntity = AssetCollectionEntity(
    id = id,
    name = name,
    description = description,
    coverImageUrl = cover_image_url,
    sortOrder = sort_order,
    isActive = is_active,
    isDeleted = is_deleted,
    stickerSeriesCount = sticker_series_count,
    stickerCount = sticker_count,
    canvasSeriesCount = canvas_series_count,
    canvasSetCount = canvas_set_count,
    hasActivePromo = has_active_promo,
    createdAt = created_at
)

