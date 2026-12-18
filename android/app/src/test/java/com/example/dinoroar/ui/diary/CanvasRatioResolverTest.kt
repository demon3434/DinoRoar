package com.example.dinoroar.ui.diary

import com.example.dinoroar.data.local.CanvasInstanceEntity
import com.example.dinoroar.ui.diary.components.resolveAvailableCanvasRatios
import com.example.dinoroar.ui.diary.components.resolveEffectiveCanvasRatio
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 画布选择器部分长宽比套件的可用比例过滤与回退顺序单元测试。
 */
class CanvasRatioResolverTest {

    private fun inst(id: Int, ratio: String) = CanvasInstanceEntity(
        id = id,
        canvasSetId = 1,
        aspectRatio = ratio,
        imageUrl = "/static/x_$id.jpg",
        width = 1440,
        height = 810,
        isActive = true,
        isDeleted = false
    )

    @Test
    fun availableRatios_filtersMissingAndKeepsStandardOrder() {
        val list = listOf(inst(1, "4:3"), inst(2, "16:9"))
        assertEquals(listOf("16:9", "4:3"), resolveAvailableCanvasRatios(list))
    }

    @Test
    fun effectiveRatio_keepsPreferredWhenAvailable() {
        val list = listOf(inst(1, "4:3"), inst(2, "2:1"))
        assertEquals("2:1", resolveEffectiveCanvasRatio(list, "2:1"))
    }

    @Test
    fun effectiveRatio_fallsBackByPriority() {
        val list = listOf(inst(1, "1:1"), inst(2, "4:3"))
        assertEquals("4:3", resolveEffectiveCanvasRatio(list, "2:1"))
        assertEquals("4:3", resolveEffectiveCanvasRatio(list, null))
    }

    @Test
    fun effectiveRatio_singleInstanceAndEmpty() {
        assertEquals("1:1", resolveEffectiveCanvasRatio(listOf(inst(1, "1:1")), "16:9"))
        assertEquals("16:9", resolveEffectiveCanvasRatio(emptyList(), "2:1"))
    }
}

