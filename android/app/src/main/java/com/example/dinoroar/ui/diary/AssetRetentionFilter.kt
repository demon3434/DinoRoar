package com.example.dinoroar.ui.diary

import com.example.dinoroar.data.local.CanvasInstanceEntity
import com.example.dinoroar.data.local.CanvasSeriesEntity
import com.example.dinoroar.data.local.CanvasSetEntity
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerSeriesDto

/** 选图器单张贴纸条目（携带是否已停售标识） */
data class PickerStickerEntry(
    val sticker: StickerConfigDto,
    val isDiscontinued: Boolean
)

/** 选图器贴纸系列分组 */
data class PickerStickerSeries(
    val series: StickerSeriesDto,
    val stickers: List<PickerStickerEntry>
)

/** 选图器单个画布套件条目（携带有效比例实例列表与是否已停售标识） */
data class PickerCanvasSetEntry(
    val set: CanvasSetEntity,
    val instances: List<CanvasInstanceEntity>,
    val isDiscontinued: Boolean
)

/** 选图器/商城画布系列分组 */
data class PickerCanvasSeries(
    val series: CanvasSeriesEntity,
    val sets: List<PickerCanvasSetEntry>
)

/**
 * 贴纸/画布全生命周期纯函数过滤策略（策略 B：停售不停用，已购保权，3001 无硬编码兜底）。
 */
object AssetRetentionFilter {

    /**
     * 贴纸商城过滤：仅保留所属合集、所属系列与贴纸均处于启用且未删除态的非空系列（可选过滤未拥有）。
     */
    fun filterMallStickerSeries(
        seriesList: List<StickerSeriesDto>,
        inventoryMap: Map<Int, Int>,
        onlyUnowned: Boolean
    ): List<StickerSeriesDto> {
        return seriesList
            .filter { it.collection_is_active && it.is_active && !it.is_deleted }
            .sortedWith(compareBy<StickerSeriesDto> { it.collection_sort_order }.thenBy { it.sort_order }.thenBy { it.id })
            .mapNotNull { series ->
                val validStickers = series.stickers
                    .filter { st ->
                        st.is_active && !st.is_deleted &&
                            (!onlyUnowned || (inventoryMap[st.id] ?: 0) == 0)
                    }
                    .sortedBy { it.sort_order }
                if (validStickers.isEmpty()) null else series.copy(stickers = validStickers)
            }
    }

    /**
     * 贴纸选图器（策略 B）过滤：
     * - 有效启用（系列与贴纸均启用）：始终可见（`isDiscontinued = false`）
     * - 停用（系列或贴纸任一停用）：仅当剩余库存 `> 0` 时保留并标记 `isDiscontinued = true`；
     *   未购买或耗尽（库存 `== 0`）的停用贴纸彻底隐藏。
     */
    fun filterPickerStickerSeries(
        seriesList: List<StickerSeriesDto>,
        remainingInventory: Map<Int, Int>,
        onlyOwned: Boolean
    ): List<PickerStickerSeries> {
        return seriesList
            .filter { !it.is_deleted }
            .sortedBy { it.sort_order }
            .mapNotNull { series ->
                val entries = series.stickers
                    .filter { !it.is_deleted }
                    .sortedBy { it.sort_order }
                    .mapNotNull { st ->
                        val count = remainingInventory[st.id] ?: 0
                        val effectiveActive = series.collection_is_active && series.is_active && st.is_active
                        val keepByStatus = effectiveActive || count > 0
                        val keepByOwnedFilter = !onlyOwned || count > 0
                        if (keepByStatus && keepByOwnedFilter) {
                            PickerStickerEntry(
                                sticker = st,
                                isDiscontinued = !effectiveActive
                            )
                        } else {
                            null
                        }
                    }
                if (entries.isEmpty()) null else PickerStickerSeries(series = series, stickers = entries)
            }
    }

    /**
     * 画布商城过滤：仅保留系列/套件/实例均有效启用的非空套与非空系列，无任何内置 3001 硬编码兜底。
     */
    fun filterMallCanvasSeries(
        seriesList: List<CanvasSeriesEntity>,
        setsList: List<CanvasSetEntity>,
        instancesList: List<CanvasInstanceEntity>,
        unlockedSetIds: Set<Int>,
        onlyUnowned: Boolean
    ): List<PickerCanvasSeries> {
        val activeInstancesBySet = instancesList
            .filter { it.isActive && !it.isDeleted }
            .groupBy { it.canvasSetId }

        return seriesList
            .filter { it.isActive && !it.isDeleted }
            .sortedBy { it.sortOrder }
            .mapNotNull { series ->
                val entries = setsList
                    .filter { set ->
                        set.seriesId == series.id && set.isActive && !set.isDeleted &&
                            (!onlyUnowned || set.id !in unlockedSetIds)
                    }
                    .sortedBy { it.sortOrder }
                    .mapNotNull { set ->
                        val validInsts = activeInstancesBySet[set.id].orEmpty()
                        if (validInsts.isEmpty()) null
                        else PickerCanvasSetEntry(set = set, instances = validInsts, isDiscontinued = false)
                    }
                if (entries.isEmpty()) null else PickerCanvasSeries(series = series, sets = entries)
            }
    }

    /**
     * 画布选图器（策略 B）过滤：
     * - 套件须拥有至少 1 个活跃未删实例；
     * - 有效启用（系列与套件均启用）OR 用户已在背包解锁（`set.id in unlockedSetIds`）；
     * - 停用且已解锁的画布标记 `isDiscontinued = true`；严禁对内置 3001 做任何无条件硬编码放行。
     */
    fun filterPickerCanvasSeries(
        seriesList: List<CanvasSeriesEntity>,
        setsList: List<CanvasSetEntity>,
        instancesList: List<CanvasInstanceEntity>,
        unlockedSetIds: Set<Int>,
        onlyOwned: Boolean,
        collectionActiveMap: Map<Int, Boolean>? = null
    ): List<PickerCanvasSeries> {
        val activeInstancesBySet = instancesList
            .filter { it.isActive && !it.isDeleted }
            .groupBy { it.canvasSetId }

        return seriesList
            .filter { !it.isDeleted }
            .sortedBy { it.sortOrder }
            .mapNotNull { series ->
                val colActive = series.collectionId?.let { collectionActiveMap?.get(it) ?: true } ?: true
                val entries = setsList
                    .filter { set -> set.seriesId == series.id && !set.isDeleted }
                    .sortedBy { it.sortOrder }
                    .mapNotNull { set ->
                        val validInsts = activeInstancesBySet[set.id].orEmpty()
                        if (validInsts.isEmpty()) return@mapNotNull null

                        val effectiveActive = colActive && series.isActive && set.isActive
                        val isOwned = set.id in unlockedSetIds
                        val keepByStatus = effectiveActive || isOwned
                        val keepByOwnedFilter = !onlyOwned || isOwned
                        if (keepByStatus && keepByOwnedFilter) {
                            PickerCanvasSetEntry(
                                set = set,
                                instances = validInsts,
                                isDiscontinued = !effectiveActive
                            )
                        } else {
                            null
                        }
                    }
                if (entries.isEmpty()) null else PickerCanvasSeries(series = series, sets = entries)
            }
    }
}

