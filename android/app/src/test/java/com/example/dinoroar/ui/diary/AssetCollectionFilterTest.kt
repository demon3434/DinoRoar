package com.example.dinoroar.ui.diary

import com.example.dinoroar.data.local.AssetCollectionEntity
import com.example.dinoroar.data.local.CanvasInstanceEntity
import com.example.dinoroar.data.local.CanvasSeriesEntity
import com.example.dinoroar.data.local.CanvasSetEntity
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.network.AssetCollectionDto
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerSeriesDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 验证主题合集客户端纯函数规则：
 * - 画布商城自动排除 0 画布合集（如仅含贴纸的 8004 泡泡马特）；
 * - 单系列合集判定（用于商城隐藏左侧栏释放 100% 宽度）；
 * - 开启「未拥有」后实时重算进度并隐藏已全部集齐合集；
 * - 策略 B 停用合集对已购用户保权并标记 isDiscontinued，未购用户不可见；
 * - ADR-0003 L2 封面缓存目录落在 `server_scoped/collections/`。
 */
class AssetCollectionFilterTest {

    @Test
    fun canvasMallExcludesStickerOnlyCollectionAndRecalculatesOnlyUnowned() {
        val cols = listOf(
            AssetCollectionEntity(id = 8001, name = "恐龙乐园", sortOrder = 1, isActive = true),
            AssetCollectionEntity(id = 8002, name = "新仙剑奇侠传", sortOrder = 2, isActive = true),
            AssetCollectionEntity(id = 8004, name = "泡泡马特", sortOrder = 3, isActive = true, stickerSeriesCount = 2, canvasSeriesCount = 0)
        )
        val series = listOf(
            CanvasSeriesEntity(id = 1, collectionId = 8001, name = "恐龙世界", sortOrder = 1, isActive = true),
            CanvasSeriesEntity(id = 8, collectionId = 8002, name = "景物", sortOrder = 1, isActive = true),
            CanvasSeriesEntity(id = 9, collectionId = 8002, name = "招式", sortOrder = 2, isActive = true)
        )
        val sets = listOf(
            CanvasSetEntity(id = 3001, seriesId = 1, name = "森林家园", description = null, sortOrder = 1, exchangePrice = 50, isActive = true),
            CanvasSetEntity(id = 3010, seriesId = 8, name = "仙灵岛", description = null, sortOrder = 1, exchangePrice = 80, isActive = true),
            CanvasSetEntity(id = 3011, seriesId = 9, name = "万剑诀", description = null, sortOrder = 1, exchangePrice = 90, isActive = true)
        )
        val insts = listOf(
            CanvasInstanceEntity(id = 1, canvasSetId = 3001, aspectRatio = "16:9", imageUrl = "/a.jpg", height = 900, isActive = true),
            CanvasInstanceEntity(id = 2, canvasSetId = 3010, aspectRatio = "16:9", imageUrl = "/b.jpg", height = 900, isActive = true),
            CanvasInstanceEntity(id = 3, canvasSetId = 3011, aspectRatio = "16:9", imageUrl = "/c.jpg", height = 900, isActive = true)
        )

        // 全览模式：自动排除 8004；8001 为单系列 (seriesCount == 1)，8002 为多系列 (seriesCount == 2)
        val allCards = CollectionRetentionFilter.buildCanvasMallCollections(
            collections = cols,
            seriesList = series,
            setsList = sets,
            instancesList = insts,
            unlockedSetIds = setOf(3001),
            priceInfoMap = mapOf(3010 to Pair(100, true)),
            onlyUnowned = false
        )
        assertEquals(listOf(8001, 8002), allCards.map { it.collectionId })
        assertEquals(1, allCards[0].seriesCount)
        assertEquals(2, allCards[1].seriesCount)
        assertTrue(allCards[1].hasActivePromo)

        // 开启「未拥有」后：8001 的唯一画布 3001 已拥有 -> 8001 被自动隐藏，仅剩 8002
        val unownedOnlyCards = CollectionRetentionFilter.buildCanvasMallCollections(
            collections = cols,
            seriesList = series,
            setsList = sets,
            instancesList = insts,
            unlockedSetIds = setOf(3001),
            priceInfoMap = emptyMap(),
            onlyUnowned = true
        )
        assertEquals(listOf(8002), unownedOnlyCards.map { it.collectionId })
        assertEquals(2, unownedOnlyCards[0].remainingCount)
    }

    @Test
    fun stickerMallAndPickerEnforceThreeLayerActiveAndStrategyB() {
        val collections = listOf(
            AssetCollectionDto(id = 8002, name = "新仙剑奇侠传", sort_order = 1, is_active = true),
            AssetCollectionDto(id = 8004, name = "泡泡马特", sort_order = 2, is_active = false)
        )
        val seriesList = listOf(
            StickerSeriesDto(
                id = 109,
                collection_id = 8002,
                collection_name = "新仙剑奇侠传",
                collection_is_active = true,
                name = "角色",
                sort_order = 1,
                is_active = true,
                created_at = "",
                stickers = listOf(
                    StickerConfigDto(501, 109, "逍遥", "/1.webp", sort_order = 1, exchange_price = 20, is_on_sale = true, is_active = true, created_at = "")
                )
            ),
            StickerSeriesDto(
                id = 108,
                collection_id = 8004,
                collection_name = "泡泡马特",
                collection_is_active = false,
                name = "节日盲盒",
                sort_order = 1,
                is_active = true,
                created_at = "",
                stickers = listOf(
                    StickerConfigDto(601, 108, "新年阿奴", "/2.webp", sort_order = 1, exchange_price = 30, is_active = true, created_at = ""),
                    StickerConfigDto(602, 108, "未购盲盒", "/3.webp", sort_order = 2, exchange_price = 30, is_active = true, created_at = "")
                )
            )
        )

        // 商城模式下隐藏停用合集 8004
        val mallCols = CollectionRetentionFilter.buildStickerMallCollections(
            collections = collections,
            seriesList = seriesList,
            inventoryMap = mapOf(601 to 2),
            onlyUnowned = false
        )
        assertEquals(listOf(8002), mallCols.map { it.collectionId })
        assertTrue(mallCols[0].hasActivePromo)

        // 选图器策略 B：用户持有 601 时 8004 必须保留且标记 isDiscontinued = true，未持有的 602 不在其中
        val pickerSeries = AssetRetentionFilter.filterPickerStickerSeries(
            seriesList = seriesList.map { s ->
                // 模拟后端返回时停用合集在系列层面或合集层面 marked inactive
                if (s.collection_id == 8004) s.copy(is_active = false) else s
            },
            remainingInventory = mapOf(601 to 2),
            onlyOwned = false
        )
        val pickerGroups = CollectionRetentionFilter.buildStickerPickerCollections(collections, pickerSeries)
        assertEquals(listOf(8002, 8004), pickerGroups.map { it.collectionId })
        assertFalse(pickerGroups[0].isDiscontinued)
        assertTrue(pickerGroups[1].isDiscontinued)
        assertEquals(listOf(601), pickerGroups[1].seriesList[0].stickers.map { it.sticker.id })
    }

    @Test
    fun storageDirsCollectionCoversResideInServerScopedL2Tier() {
        val tempCache = Files.createTempDirectory("dinoroar_l2_test").toFile()
        try {
            val colDir = StorageDirs.collectionCoversCacheDir(tempCache)
            assertEquals("collections", colDir.name)
            assertEquals(StorageDirs.SERVER_SCOPED_DIR_NAME, colDir.parentFile?.name)

            val coverFile = File(colDir, "col_8001_dino_park.webp").apply { writeText("webp") }
            // L3 清理不得误删 L2 封面缓存
            StorageDirs.clearUserScopedMedia(tempCache)
            assertTrue(coverFile.exists())
            // L2 切服清理必须清空封面缓存
            StorageDirs.clearServerScopedCache(tempCache)
            assertFalse(coverFile.exists())
        } finally {
            tempCache.deleteRecursively()
        }
    }
}

