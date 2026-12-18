package com.example.dinoroar.ui.diary

import com.example.dinoroar.data.local.CanvasInstanceEntity
import com.example.dinoroar.data.local.CanvasSeriesEntity
import com.example.dinoroar.data.local.CanvasSetEntity
import com.example.dinoroar.data.local.StickerInventoryCodec
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerSeriesDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 验证贴纸/画布全生命周期策略 B（停售不停用、已购保权）及内置 3001 纯正去硬编码规则。
 */
class AssetDisableRetentionPolicyTest {

    @Test
    fun mallAndPickerStickerFiltersEnforceStrategyBAndHideDepletedOrEmptySeries() {
        val activeSeries = StickerSeriesDto(
            id = 10,
            name = "活跃系列",
            sort_order = 1,
            is_active = true,
            is_deleted = false,
            created_at = "",
            stickers = listOf(
                StickerConfigDto(1001, 10, "在售贴纸", "/a.webp", sort_order = 1, exchange_price = 10, is_active = true, created_at = ""),
                StickerConfigDto(1002, 10, "停用已购", "/b.webp", sort_order = 2, exchange_price = 10, is_active = false, created_at = ""),
                StickerConfigDto(1003, 10, "停用耗尽", "/c.webp", sort_order = 3, exchange_price = 10, is_active = false, created_at = "")
            )
        )
        val disabledSeries = StickerSeriesDto(
            id = 20,
            name = "整系停用",
            sort_order = 2,
            is_active = false,
            is_deleted = false,
            created_at = "",
            stickers = listOf(
                StickerConfigDto(2001, 20, "老用户持有", "/d.webp", sort_order = 1, exchange_price = 15, is_active = true, created_at = ""),
                StickerConfigDto(2002, 20, "未购贴纸", "/e.webp", sort_order = 2, exchange_price = 15, is_active = true, created_at = "")
            )
        )
        val emptyDisabledSeries = StickerSeriesDto(
            id = 30,
            name = "全停未购系列",
            sort_order = 3,
            is_active = false,
            is_deleted = false,
            created_at = "",
            stickers = listOf(
                StickerConfigDto(3001, 30, "无库存", "/f.webp", sort_order = 1, exchange_price = 10, is_active = true, created_at = "")
            )
        )

        val remainingInventory = mapOf(
            1002 to 2, // 单贴纸停用仍有 2 张
            1003 to 0, // 单贴纸停用已耗尽
            2001 to 1, // 停用系列下仍持有 1 张
            2002 to 0,
            3001 to 0
        )

        // 1. 商城模式：只显示 1001，停用系列与单停项全部过滤
        val mallResult = AssetRetentionFilter.filterMallStickerSeries(
            seriesList = listOf(activeSeries, disabledSeries, emptyDisabledSeries),
            inventoryMap = remainingInventory,
            onlyUnowned = false
        )
        assertEquals(1, mallResult.size)
        assertEquals(listOf(1001), mallResult[0].stickers.map { it.id })

        // 2. 选图器策略 B（全览 onlyOwned=false）：1001(在售), 1002(已停售但有库存), 2001(所属系列停用但有库存)；隐藏 1003/2002/空系列 30
        val pickerAll = AssetRetentionFilter.filterPickerStickerSeries(
            seriesList = listOf(activeSeries, disabledSeries, emptyDisabledSeries),
            remainingInventory = remainingInventory,
            onlyOwned = false
        )
        assertEquals(2, pickerAll.size)
        assertEquals(listOf(1001, 1002), pickerAll[0].stickers.map { it.sticker.id })
        assertFalse(pickerAll[0].stickers[0].isDiscontinued)
        assertTrue(pickerAll[0].stickers[1].isDiscontinued)

        assertEquals(listOf(2001), pickerAll[1].stickers.map { it.sticker.id })
        assertTrue(pickerAll[1].stickers[0].isDiscontinued)

        // 3. 选图器策略 B（仅已拥有 onlyOwned=true）：只保留库存 > 0 的 1002 与 2001
        val pickerOwned = AssetRetentionFilter.filterPickerStickerSeries(
            seriesList = listOf(activeSeries, disabledSeries, emptyDisabledSeries),
            remainingInventory = remainingInventory,
            onlyOwned = true
        )
        assertEquals(listOf(1002), pickerOwned[0].stickers.map { it.sticker.id })
        assertEquals(listOf(2001), pickerOwned[1].stickers.map { it.sticker.id })
    }

    @Test
    fun canvasFiltersEnforcePure3001StrategyBAndExcludeZeroInstanceSets() {
        val seriesWorld = CanvasSeriesEntity(id = 1, name = "恐龙世界", sortOrder = 1, isActive = true)
        val seriesDisabled = CanvasSeriesEntity(id = 2, name = "旧时代", sortOrder = 2, isActive = false)

        val set3001Disabled = CanvasSetEntity(
            id = 3001, seriesId = 1, name = "森林家园", description = null,
            sortOrder = 1, exchangePrice = 50, isActive = false
        )
        val setEmptyActive = CanvasSetEntity(
            id = 3002, seriesId = 1, name = "无图空套", description = null,
            sortOrder = 2, exchangePrice = 50, isActive = true
        )
        val setNormalActive = CanvasSetEntity(
            id = 3003, seriesId = 1, name = "火山营地", description = null,
            sortOrder = 3, exchangePrice = 60, isActive = true
        )
        val setInDisabledSeriesOwned = CanvasSetEntity(
            id = 3004, seriesId = 2, name = "冰川记忆", description = null,
            sortOrder = 1, exchangePrice = 70, isActive = true
        )

        val instances = listOf(
            CanvasInstanceEntity(4001, 3001, "16:9", "/3001.jpg", 1440, 810, isActive = true),
            CanvasInstanceEntity(4003, 3003, "16:9", "/3003.jpg", 1440, 810, isActive = true),
            CanvasInstanceEntity(4004, 3004, "16:9", "/3004.jpg", 1440, 810, isActive = true)
        )

        // 新用户没有任何库存（禁止硬编码 3001）
        val newUserUnlocked = StickerInventoryCodec.parseCanvasInventory("", includeDefaultBuiltin = false)
        assertTrue(newUserUnlocked.isEmpty())

        // 商城模式：仅展示有效在售且有实例的 3003
        val mallSeries = AssetRetentionFilter.filterMallCanvasSeries(
            seriesList = listOf(seriesWorld, seriesDisabled),
            setsList = listOf(set3001Disabled, setEmptyActive, setNormalActive, setInDisabledSeriesOwned),
            instancesList = instances,
            unlockedSetIds = newUserUnlocked,
            onlyUnowned = false
        )
        assertEquals(1, mallSeries.size)
        assertEquals(listOf(3003), mallSeries[0].sets.map { it.set.id })

        // 新用户选图器（无 3001 兜底）：停用的 3001 与无实例 3002 与停用系列 3004 均不可见
        val newUserPicker = AssetRetentionFilter.filterPickerCanvasSeries(
            seriesList = listOf(seriesWorld, seriesDisabled),
            setsList = listOf(set3001Disabled, setEmptyActive, setNormalActive, setInDisabledSeriesOwned),
            instancesList = instances,
            unlockedSetIds = newUserUnlocked,
            onlyOwned = false
        )
        assertEquals(1, newUserPicker.size)
        assertEquals(listOf(3003), newUserPicker[0].sets.map { it.set.id })

        // 老用户原持有 3001 与 3004：两者均在选图器保权可见且标记 isDiscontinued = true
        val oldUserUnlocked = StickerInventoryCodec.parseCanvasInventory("3001,3004", includeDefaultBuiltin = false)
        val oldUserPicker = AssetRetentionFilter.filterPickerCanvasSeries(
            seriesList = listOf(seriesWorld, seriesDisabled),
            setsList = listOf(set3001Disabled, setEmptyActive, setNormalActive, setInDisabledSeriesOwned),
            instancesList = instances,
            unlockedSetIds = oldUserUnlocked,
            onlyOwned = true
        )
        assertEquals(2, oldUserPicker.size)
        assertEquals(listOf(3001), oldUserPicker[0].sets.map { it.set.id })
        assertTrue(oldUserPicker[0].sets[0].isDiscontinued)
        assertEquals(listOf(3004), oldUserPicker[1].sets.map { it.set.id })
        assertTrue(oldUserPicker[1].sets[0].isDiscontinued)
    }
}

