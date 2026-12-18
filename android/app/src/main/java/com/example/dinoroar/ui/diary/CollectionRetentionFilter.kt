package com.example.dinoroar.ui.diary

import com.example.dinoroar.data.local.AssetCollectionEntity
import com.example.dinoroar.data.local.CanvasInstanceEntity
import com.example.dinoroar.data.local.CanvasSeriesEntity
import com.example.dinoroar.data.local.CanvasSetEntity
import com.example.dinoroar.network.AssetCollectionDto
import com.example.dinoroar.network.StickerSeriesDto

/** 商城（B1 封面墙）单张主题合集卡片模型 */
data class CollectionMallCardModel(
    val collectionId: Int,
    val name: String,
    val description: String?,
    val coverImageUrl: String?,
    val sortOrder: Int,
    val ownedCount: Int,
    val totalCount: Int,
    val remainingCount: Int,
    val seriesCount: Int,
    val hasActivePromo: Boolean,
    val isDiscontinued: Boolean = false
)

/** 选择器（D 方案）按主题合集聚合后的分组模型 */
data class PickerCollectionGroup<T>(
    val collectionId: Int,
    val name: String,
    val coverImageUrl: String?,
    val sortOrder: Int,
    val isDiscontinued: Boolean,
    val seriesList: List<T>
)

/**
 * 主题合集维度的纯函数过滤、进度重算、0 资产排除与策略 B 分组逻辑。
 */
object CollectionRetentionFilter {

    /**
     * 构建贴纸商城 B1 封面墙列表：
     * - 过滤停用/已删除合集及 0 贴纸合集；
     * - 始终基于全量启用贴纸计算真实收集进度 (`owned / total`)；
     * - 当 `onlyUnowned = true` 时仅保留仍存在未拥有贴纸 (`remainingCount > 0`) 的合集。
     */
    fun buildStickerMallCollections(
        collections: List<AssetCollectionDto>,
        seriesList: List<StickerSeriesDto>,
        inventoryMap: Map<Int, Int>,
        onlyUnowned: Boolean
    ): List<CollectionMallCardModel> {
        val activeSeriesByCol = seriesList
            .filter { it.collection_is_active && it.is_active && !it.is_deleted }
            .groupBy { it.collection_id }

        val effectiveCollections = if (collections.isNotEmpty()) {
            collections
        } else {
            deriveStickerCollections(seriesList)
        }

        return effectiveCollections
            .filter { it.is_active && !it.is_deleted }
            .sortedWith(compareBy<AssetCollectionDto> { it.sort_order }.thenBy { it.id })
            .mapNotNull { col ->
                val seriesInCol = activeSeriesByCol[col.id].orEmpty()
                    .filter { ser -> ser.stickers.any { st -> st.is_active && !st.is_deleted } }
                if (seriesInCol.isEmpty()) return@mapNotNull null

                var total = 0
                var owned = 0
                var anyOnSale = col.has_active_promo
                seriesInCol.forEach { ser ->
                    ser.stickers.filter { st -> st.is_active && !st.is_deleted }.forEach { st ->
                        total += 1
                        if ((inventoryMap[st.id] ?: 0) > 0) owned += 1
                        if (st.is_on_sale) anyOnSale = true
                    }
                }
                if (total == 0) return@mapNotNull null
                val remaining = (total - owned).coerceAtLeast(0)
                if (onlyUnowned && remaining == 0) return@mapNotNull null

                CollectionMallCardModel(
                    collectionId = col.id,
                    name = col.name,
                    description = col.description,
                    coverImageUrl = col.cover_image_url,
                    sortOrder = col.sort_order,
                    ownedCount = owned,
                    totalCount = total,
                    remainingCount = remaining,
                    seriesCount = seriesInCol.size,
                    hasActivePromo = anyOnSale,
                    isDiscontinued = false
                )
            }
    }

    /**
     * 构建画布商城 B1 封面墙列表：
     * - 自动排除 0 画布合集（如仅有贴纸的 `8004 泡泡马特`）及停用合集；
     * - 仅统计有效（系列+套件+至少1个活跃实例）画布套件；
     * - `onlyUnowned = true` 时隐藏已全集齐的合集。
     */
    fun buildCanvasMallCollections(
        collections: List<AssetCollectionEntity>,
        seriesList: List<CanvasSeriesEntity>,
        setsList: List<CanvasSetEntity>,
        instancesList: List<CanvasInstanceEntity>,
        unlockedSetIds: Set<Int>,
        priceInfoMap: Map<Int, Pair<Int?, Boolean>>,
        onlyUnowned: Boolean
    ): List<CollectionMallCardModel> {
        val activeMallSeries = AssetRetentionFilter.filterMallCanvasSeries(
            seriesList = seriesList,
            setsList = setsList,
            instancesList = instancesList,
            unlockedSetIds = unlockedSetIds,
            onlyUnowned = false
        )
        val seriesByCol = activeMallSeries.groupBy { it.series.collectionId }

        return collections
            .filter { it.isActive && !it.isDeleted }
            .sortedWith(compareBy<AssetCollectionEntity> { it.sortOrder }.thenBy { it.id })
            .mapNotNull { col ->
                val serList = seriesByCol[col.id].orEmpty()
                if (serList.isEmpty()) return@mapNotNull null

                var total = 0
                var owned = 0
                var anyOnSale = col.hasActivePromo
                serList.forEach { gs ->
                    gs.sets.forEach { entry ->
                        total += 1
                        if (entry.set.id in unlockedSetIds) owned += 1
                        if (priceInfoMap[entry.set.id]?.second == true) anyOnSale = true
                    }
                }
                if (total == 0) return@mapNotNull null
                val remaining = (total - owned).coerceAtLeast(0)
                if (onlyUnowned && remaining == 0) return@mapNotNull null

                CollectionMallCardModel(
                    collectionId = col.id,
                    name = col.name,
                    description = col.description,
                    coverImageUrl = col.coverImageUrl,
                    sortOrder = col.sortOrder,
                    ownedCount = owned,
                    totalCount = total,
                    remainingCount = remaining,
                    seriesCount = serList.size,
                    hasActivePromo = anyOnSale,
                    isDiscontinued = false
                )
            }
    }

    /**
     * 贴纸选择器（策略 B）按主题合集分组：
     * - 输入已经由 `AssetRetentionFilter.filterPickerStickerSeries` 按三层启用态+已购库存过滤；
     * - 若整盒停用但用户仍持有其下贴纸，该合集自动保留并标记 `isDiscontinued = true`；
     * - 未拥有任何库存的停用合集已被上游系列过滤为空，自动彻底隐藏。
     */
    fun buildStickerPickerCollections(
        collections: List<AssetCollectionDto>,
        pickerSeriesList: List<PickerStickerSeries>
    ): List<PickerCollectionGroup<PickerStickerSeries>> {
        val grouped = pickerSeriesList.groupBy { it.series.collection_id ?: -1 }
        val effectiveCols = if (collections.isNotEmpty()) {
            collections
        } else {
            deriveStickerCollections(pickerSeriesList.map { it.series })
        }
        val colMetaMap = effectiveCols.filter { !it.is_deleted }.associateBy { it.id }

        val result = mutableListOf<PickerCollectionGroup<PickerStickerSeries>>()
        val visited = HashSet<Int>()

        effectiveCols
            .filter { !it.is_deleted }
            .sortedWith(compareBy<AssetCollectionDto> { it.sort_order }.thenBy { it.id })
            .forEach { col ->
                val list = grouped[col.id].orEmpty()
                if (list.isNotEmpty()) {
                    visited.add(col.id)
                    result.add(
                        PickerCollectionGroup(
                            collectionId = col.id,
                            name = col.name,
                            coverImageUrl = col.cover_image_url,
                            sortOrder = col.sort_order,
                            isDiscontinued = !col.is_active || list.all { s -> !s.series.collection_is_active },
                            seriesList = list.sortedWith(compareBy<PickerStickerSeries> { it.series.sort_order }.thenBy { it.series.id })
                        )
                    )
                }
            }

        // 兜底：若系列携带 collection_id 但尚未出现在合集主表中
        grouped.entries
            .filter { (cid, list) -> cid != -1 && cid !in visited && list.isNotEmpty() }
            .sortedBy { it.value.first().series.collection_sort_order }
            .forEach { (cid, list) ->
                val first = list.first().series
                val meta = colMetaMap[cid]
                result.add(
                    PickerCollectionGroup(
                        collectionId = cid,
                        name = meta?.name ?: first.collection_name ?: "主题合集 #$cid",
                        coverImageUrl = meta?.cover_image_url ?: first.collection_cover_image_url,
                        sortOrder = meta?.sort_order ?: first.collection_sort_order,
                        isDiscontinued = meta?.let { !it.is_active } ?: !first.collection_is_active,
                        seriesList = list
                    )
                )
            }

        return result
    }

    /**
     * 画布选择器（策略 B）按主题合集分组，自动跳过空合集并保留已解锁的停用合集。
     */
    fun buildCanvasPickerCollections(
        collections: List<AssetCollectionEntity>,
        pickerSeriesList: List<PickerCanvasSeries>
    ): List<PickerCollectionGroup<PickerCanvasSeries>> {
        val grouped = pickerSeriesList.groupBy { it.series.collectionId ?: -1 }
        val result = collections
            .filter { !it.isDeleted }
            .sortedWith(compareBy<AssetCollectionEntity> { it.sortOrder }.thenBy { it.id })
            .mapNotNull { col ->
                val list = grouped[col.id].orEmpty()
                if (list.isEmpty()) return@mapNotNull null
                PickerCollectionGroup(
                    collectionId = col.id,
                    name = col.name,
                    coverImageUrl = col.coverImageUrl,
                    sortOrder = col.sortOrder,
                    isDiscontinued = !col.isActive,
                    seriesList = list.sortedWith(compareBy<PickerCanvasSeries> { it.series.sortOrder }.thenBy { it.series.id })
                )
            }
            .toMutableList()

        // 兜底兼容 v18->v19 离线首开尚未同步合集表时，不丢失已解锁画布可见性
        val mappedColIds = result.map { it.collectionId }.toSet()
        val unmapped = grouped.entries.filter { (cid, list) -> cid !in mappedColIds && list.isNotEmpty() }
            .flatMap { it.value }
        if (unmapped.isNotEmpty()) {
            result.add(
                PickerCollectionGroup(
                    collectionId = -1,
                    name = "全部画布",
                    coverImageUrl = null,
                    sortOrder = Int.MAX_VALUE,
                    isDiscontinued = false,
                    seriesList = unmapped
                )
            )
        }
        return result
    }

    private fun deriveStickerCollections(seriesList: List<StickerSeriesDto>): List<AssetCollectionDto> {
        return seriesList
            .filter { it.collection_id != null && !it.is_deleted }
            .groupBy { it.collection_id!! }
            .entries
            .map { (cid, group) ->
                val first = group.first()
                AssetCollectionDto(
                    id = cid,
                    name = first.collection_name ?: "主题合集 #$cid",
                    cover_image_url = first.collection_cover_image_url,
                    sort_order = first.collection_sort_order,
                    is_active = first.collection_is_active
                )
            }
    }
}
