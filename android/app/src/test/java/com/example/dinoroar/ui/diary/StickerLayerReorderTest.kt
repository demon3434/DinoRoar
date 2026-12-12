package com.example.dinoroar.ui.diary

import com.example.dinoroar.ui.main.StickerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerLayerReorderTest {

    private fun sampleList(): MutableList<StickerInfo> = mutableListOf(
        StickerInfo(dinoId = "101", x = 10f, y = 10f, id = "s1"),
        StickerInfo(dinoId = "102", x = 20f, y = 20f, id = "s2"),
        StickerInfo(dinoId = "103", x = 30f, y = 30f, id = "s3")
    )

    @Test
    fun `bring to front and send to back move item to expected bounds`() {
        val list = sampleList()
        assertTrue(reorderStickerLayer(list, "s1", StickerLayerAction.BRING_TO_FRONT))
        assertEquals(listOf("s2", "s3", "s1"), list.map { it.id })

        assertTrue(reorderStickerLayer(list, "s1", StickerLayerAction.SEND_TO_BACK))
        assertEquals(listOf("s1", "s2", "s3"), list.map { it.id })
    }

    @Test
    fun `move forward and backward swap single step`() {
        val list = sampleList()
        assertTrue(reorderStickerLayer(list, "s2", StickerLayerAction.MOVE_FORWARD))
        assertEquals(listOf("s1", "s3", "s2"), list.map { it.id })

        assertTrue(reorderStickerLayer(list, "s2", StickerLayerAction.MOVE_BACKWARD))
        assertEquals(listOf("s1", "s2", "s3"), list.map { it.id })
    }

    @Test
    fun `boundary actions return false without mutating list`() {
        val list = sampleList()
        assertFalse(reorderStickerLayer(list, "s3", StickerLayerAction.BRING_TO_FRONT))
        assertFalse(reorderStickerLayer(list, "s3", StickerLayerAction.MOVE_FORWARD))
        assertFalse(reorderStickerLayer(list, "s1", StickerLayerAction.SEND_TO_BACK))
        assertFalse(reorderStickerLayer(list, "s1", StickerLayerAction.MOVE_BACKWARD))
        assertEquals(listOf("s1", "s2", "s3"), list.map { it.id })
    }

    @Test
    fun `empty single or missing sticker safely returns false`() {
        val empty = mutableListOf<StickerInfo>()
        assertFalse(reorderStickerLayer(empty, "missing", StickerLayerAction.BRING_TO_FRONT))

        val single = mutableListOf(StickerInfo(dinoId = "101", x = 0f, y = 0f, id = "only"))
        assertFalse(reorderStickerLayer(single, "only", StickerLayerAction.MOVE_FORWARD))
        assertFalse(reorderStickerLayer(single, "other", StickerLayerAction.MOVE_BACKWARD))
    }
}

