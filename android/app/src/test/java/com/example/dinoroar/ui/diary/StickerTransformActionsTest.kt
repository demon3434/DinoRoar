package com.example.dinoroar.ui.diary

import com.example.dinoroar.ui.main.StickerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerTransformActionsTest {

    @Test
    fun `normalizeStickerRotation wraps arbitrary angles cleanly into -180 to 180`() {
        assertEquals(0f, normalizeStickerRotation(0f), 0.001f)
        assertEquals(0f, normalizeStickerRotation(-0.0f), 0.001f)
        assertEquals(0f, normalizeStickerRotation(Float.NaN), 0.001f)
        assertEquals(0f, normalizeStickerRotation(Float.POSITIVE_INFINITY), 0.001f)
        assertEquals(180f, normalizeStickerRotation(180f), 0.001f)
        assertEquals(-180f, normalizeStickerRotation(-180f), 0.001f)
        assertEquals(-170f, normalizeStickerRotation(190f), 0.001f)
        assertEquals(170f, normalizeStickerRotation(-190f), 0.001f)
        assertEquals(10f, normalizeStickerRotation(370f), 0.001f)
        assertEquals(-20f, normalizeStickerRotation(-380f), 0.001f)
    }

    @Test
    fun `snapRotationNearZero snaps within threshold and preserves outside angles`() {
        assertEquals(0f, snapRotationNearZero(2.5f), 0.001f)
        assertEquals(0f, snapRotationNearZero(-3.0f), 0.001f)
        assertEquals(0f, snapRotationNearZero(362.0f), 0.001f)
        assertEquals(4.0f, snapRotationNearZero(4.0f), 0.001f)
        assertEquals(-10.0f, snapRotationNearZero(-10.0f), 0.001f)
    }

    @Test
    fun `stepStickerRotation steps by 10 degrees, wraps boundary, and clamps scale against canvas walls`() {
        val aspect = 305f / 338f
        val list = mutableListOf(StickerInfo("101", x = 100f, y = 80f, scale = 1.0f, rotation = 175f, id = "s1"))

        val afterCw = stepStickerRotation(list, "s1", STICKER_ROTATION_STEP_DEG, "16:9", aspect)
        assertNotNull(afterCw)
        assertEquals(-175f, afterCw!!.rotation, 0.001f)

        val afterCcw = stepStickerRotation(list, "s1", -STICKER_ROTATION_STEP_DEG, "16:9", aspect)
        assertEquals(175f, afterCcw!!.rotation, 0.001f)

        // 宽屏贴纸横放接近上限时旋转 90 度应自动安全缩回四壁允许倍数
        val h = parseCanvasAspectMetrics("2:1").logicalHeight
        val wideAspect = 2.0f
        val maxAt0 = computeMaxStickerScale(h, wideAspect, 0f)
        val wideList = mutableListOf(
            StickerInfo("2001", x = 152f, y = 62f, scale = maxAt0, rotation = 0f, id = "wide")
        )
        val rotated90 = applyStickerRotation(wideList, "wide", 90f, "2:1", wideAspect)
        assertNotNull(rotated90)
        val maxAt90 = computeMaxStickerScale(h, wideAspect, 90f)
        val bounds90 = computeStickerBounds(rotated90!!.scale, h, wideAspect, 90f)
        assertTrue(rotated90.scale <= maxAt90 + 0.001f)
        assertTrue(rotated90.x in bounds90.xMin..bounds90.xMax)
        assertTrue(rotated90.y in bounds90.yMin..bounds90.yMax)
    }

    @Test
    fun `applyStickerScale and stepStickerScale clamp between 1x and real-aspect canvas max`() {
        val spellAspect = 512f / 344f
        val h = parseCanvasAspectMetrics("16:9").logicalHeight
        val expectedMax = computeMaxStickerScale(h, spellAspect, 0f)
        val list = mutableListOf(StickerInfo("2001", x = 10f, y = 10f, scale = 1.2f, id = "s1"))

        val steppedUp = stepStickerScale(list, "s1", STICKER_SCALE_STEP, "16:9", spellAspect)
        assertEquals(1.3f, steppedUp!!.scale, 0.001f)

        val clampedMin = applyStickerScale(list, "s1", 0.2f, "16:9", spellAspect)
        assertEquals(STICKER_MIN_SCALE, clampedMin!!.scale, 0.001f)

        val clampedMax = applyStickerScale(list, "s1", 99f, "16:9", spellAspect)
        assertEquals(expectedMax, clampedMax!!.scale, 0.001f)
        val bounds = computeStickerBounds(expectedMax, h, spellAspect, 0f)
        assertTrue(clampedMax.x in bounds.xMin..bounds.xMax)
        assertTrue(clampedMax.y in bounds.yMin..bounds.yMax)
    }

    @Test
    fun `centerStickerOnCanvas moves sticker to canvas center across all aspect ratios`() {
        listOf("16:9", "4:3", "1:1", "2:1").forEach { ratio ->
            val list = mutableListOf(StickerInfo("101", x = 10f, y = 15f, scale = 1.5f, rotation = 20f, id = "s1"))
            assertFalse(isStickerCenteredOnCanvas(list[0], ratio, 1f))

            val centered = centerStickerOnCanvas(list, "s1", ratio, 1f)
            assertNotNull(centered)
            assertTrue("ratio=$ratio should be centered", isStickerCenteredOnCanvas(centered!!, ratio, 1f))

            val (expectedX, expectedY) = computeCanvasCenterOrigin(ratio)
            assertEquals(expectedX, centered.x, 0.5f)
            assertEquals(expectedY, centered.y, 0.5f)
        }
    }

    @Test
    fun `toggleStickerFlip and removeStickerById update and delete target sticker cleanly`() {
        val list = mutableListOf(
            StickerInfo("101", x = 10f, y = 10f, id = "s1"),
            StickerInfo("102", x = 30f, y = 30f, id = "s2")
        )
        val flippedH = toggleStickerFlip(list, "s1", horizontal = true)
        assertTrue(flippedH!!.flipH)
        assertFalse(flippedH.flipV)

        val flippedV = toggleStickerFlip(list, "s1", horizontal = false)
        assertTrue(flippedV!!.flipH)
        assertTrue(flippedV.flipV)

        assertNull(toggleStickerFlip(list, "missing", horizontal = true))
        assertFalse(removeStickerById(list, "missing"))
        assertTrue(removeStickerById(list, "s1"))
        assertEquals(listOf("s2"), list.map { it.id })
    }

    @Test
    fun `selectAdjacentSticker cycles across layers and returns null for single or empty lists`() {
        val list = listOf(
            StickerInfo("101", 0f, 0f, id = "s1"),
            StickerInfo("102", 10f, 0f, id = "s2"),
            StickerInfo("103", 20f, 0f, id = "s3")
        )
        assertEquals("s2", selectAdjacentSticker(list, "s1", 1)?.id)
        assertEquals("s3", selectAdjacentSticker(list, "s1", -1)?.id)
        assertEquals("s1", selectAdjacentSticker(list, "s3", 1)?.id)
        assertEquals("s2", selectAdjacentSticker(list, "s3", -1)?.id)
        assertNull(selectAdjacentSticker(list, "s1", 0))
        assertNull(selectAdjacentSticker(list, "missing", 1))
        assertNull(selectAdjacentSticker(list.take(1), "s1", 1))
        assertNull(selectAdjacentSticker(emptyList(), "s1", 1))
    }
}

