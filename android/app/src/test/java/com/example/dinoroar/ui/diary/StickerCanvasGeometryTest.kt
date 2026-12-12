package com.example.dinoroar.ui.diary

import com.example.dinoroar.ui.main.StickerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class StickerCanvasGeometryTest {

    @Test
    fun `applyStickerPickerResult enforces 12 sticker cap and places items in 4x3 non-overlapping grid`() {
        assertEquals(12, STICKER_MAX_COUNT)
        val stickers = mutableListOf<StickerInfo>()
        var overflowCount = 0
        val ids = (101..114).map { it.toString() }

        applyStickerPickerResult(ids, stickers) {
            overflowCount++
        }

        assertEquals(12, stickers.size)
        assertEquals(2, overflowCount)

        val bounds21 = computeStickerBounds(1.0f, STICKER_CANVAS_LOGICAL_H)
        stickers.forEach { st ->
            assertTrue("x=${st.x} out of bounds", st.x in bounds21.xMin..bounds21.xMax)
            assertTrue("y=${st.y} out of bounds", st.y in bounds21.yMin..bounds21.yMax)
        }
        assertEquals(12, stickers.map { it.x to it.y }.toSet().size)
    }

    @Test
    fun `portrait sticker on 16-9 canvas stops vertically at top and bottom walls while sliding horizontally`() {
        val h = parseCanvasAspectMetrics("16:9").logicalHeight
        val portraitAspect = 305f / 338f
        val maxScale = computeMaxStickerScale(h, portraitAspect, 0f)
        assertEquals(h / STICKER_SIZE_DP, maxScale, 0.001f)

        val boundsAtMax = computeStickerBounds(maxScale, h, portraitAspect, 0f)
        assertEquals(boundsAtMax.yMin, boundsAtMax.yMax, 0.001f)
        assertTrue("水平方向仍应在左右两壁之间滑动", boundsAtMax.xMax > boundsAtMax.xMin)

        val (unitHalfW, unitHalfH) = computeRotatedUnitHalfExtents(portraitAspect, 0f)
        val halfExtX = maxScale * unitHalfW
        val halfExtY = maxScale * unitHalfH
        val centerXAtLeft = boundsAtMax.xMin + STICKER_SIZE_DP / 2f
        val centerXAtRight = boundsAtMax.xMax + STICKER_SIZE_DP / 2f
        val centerY = boundsAtMax.yMin + STICKER_SIZE_DP / 2f
        assertEquals(0f, centerXAtLeft - halfExtX, 0.01f)
        assertEquals(STICKER_CANVAS_LOGICAL_W, centerXAtRight + halfExtX, 0.01f)
        assertEquals(0f, centerY - halfExtY, 0.01f)
        assertEquals(h, centerY + halfExtY, 0.01f)
    }

    @Test
    fun `landscape spell sticker scales higher on 16-9 canvas without vertical lock`() {
        val h = parseCanvasAspectMetrics("16:9").logicalHeight
        val spellAspect = 512f / 344f
        val maxScale = computeMaxStickerScale(h, spellAspect, 0f)
        val expectedMax = h / (STICKER_SIZE_DP / spellAspect)
        assertEquals(expectedMax, maxScale, 0.01f)
        assertTrue("横幅仙术最大缩放应大于 5 倍", maxScale > 5.3f)

        val boundsAt45 = computeStickerBounds(4.5f, h, spellAspect, 0f)
        assertTrue("4.5x 时水平方向仍可自由移动", boundsAt45.xMax > boundsAt45.xMin)
        assertTrue("4.5x 时竖直方向仍可自由移动", boundsAt45.yMax > boundsAt45.yMin)
    }

    @Test
    fun `rotated sticker bounds touch exact canvas walls at all 4 extremes`() {
        val h = parseCanvasAspectMetrics("16:9").logicalHeight
        listOf(305f / 338f, 1f, 512f / 344f, 2.169f).forEach { aspect ->
            listOf(0f, 30f, 45f, 90f).forEach { deg ->
                val maxScale = computeMaxStickerScale(h, aspect, deg)
                val testScale = ((STICKER_MIN_SCALE + maxScale) / 2f).coerceIn(STICKER_MIN_SCALE, maxScale)
                val bounds = computeStickerBounds(testScale, h, aspect, deg)
                assertTrue("aspect=$aspect deg=$deg xMin<=xMax", bounds.xMin <= bounds.xMax)
                assertTrue("aspect=$aspect deg=$deg yMin<=yMax", bounds.yMin <= bounds.yMax)

                val (unitHalfW, unitHalfH) = computeRotatedUnitHalfExtents(aspect, deg)
                val halfExtX = testScale * unitHalfW
                val halfExtY = testScale * unitHalfH
                val leftEdge = (bounds.xMin + STICKER_SIZE_DP / 2f) - halfExtX
                val rightEdge = (bounds.xMax + STICKER_SIZE_DP / 2f) + halfExtX
                val topEdge = (bounds.yMin + STICKER_SIZE_DP / 2f) - halfExtY
                val bottomEdge = (bounds.yMax + STICKER_SIZE_DP / 2f) + halfExtY
                assertEquals("left edge aspect=$aspect deg=$deg", 0f, leftEdge, 0.01f)
                assertEquals("right edge aspect=$aspect deg=$deg", STICKER_CANVAS_LOGICAL_W, rightEdge, 0.01f)
                assertEquals("top edge aspect=$aspect deg=$deg", 0f, topEdge, 0.01f)
                assertEquals("bottom edge aspect=$aspect deg=$deg", h, bottomEdge, 0.01f)
            }
        }
    }

    @Test
    fun `clampStickersToAspectRatio uses known aspect when provided and outer ceiling before decode`() {
        val wideSpell = StickerInfo(dinoId = "2001", x = 300f, y = 250f, scale = 5.0f, rotation = 0f)
        val preDecodeList = mutableListOf(wideSpell)
        clampStickersToAspectRatio(preDecodeList, "16:9")
        assertEquals("未解码宽高比前不应误砍宽幅贴纸合法大缩放", 5.0f, preDecodeList[0].scale, 0.001f)

        val decodedList = mutableListOf(
            StickerInfo(dinoId = "2001", x = 320f, y = 240f, scale = 9.0f, rotation = 0f)
        )
        val spellAspect = 512f / 344f
        clampStickersToAspectRatio(decodedList, "16:9", mapOf("2001" to spellAspect))

        val h = parseCanvasAspectMetrics("16:9").logicalHeight
        val expectedMax = computeMaxStickerScale(h, spellAspect, 0f)
        val expectedBounds = computeStickerBounds(expectedMax, h, spellAspect, 0f)
        assertEquals(expectedMax, decodedList[0].scale, 0.001f)
        assertTrue(decodedList[0].x in expectedBounds.xMin..expectedBounds.xMax)
        assertTrue(decodedList[0].y in expectedBounds.yMin..expectedBounds.yMax)
    }

    @Test
    fun `reorderStickerLayer moves target sticker cleanly across all four Z-order actions`() {
        val list = mutableListOf(
            StickerInfo("101", 0f, 0f),
            StickerInfo("102", 10f, 0f),
            StickerInfo("103", 20f, 0f)
        )
        val id0 = list[0].id
        assertTrue(reorderStickerLayer(list, id0, StickerLayerAction.MOVE_FORWARD))
        assertEquals(listOf("102", "101", "103"), list.map { it.dinoId })
        assertTrue(reorderStickerLayer(list, id0, StickerLayerAction.BRING_TO_FRONT))
        assertEquals(listOf("102", "103", "101"), list.map { it.dinoId })
        assertTrue(reorderStickerLayer(list, id0, StickerLayerAction.MOVE_BACKWARD))
        assertEquals(listOf("102", "101", "103"), list.map { it.dinoId })
        assertTrue(reorderStickerLayer(list, id0, StickerLayerAction.SEND_TO_BACK))
        assertEquals(listOf("101", "102", "103"), list.map { it.dinoId })
    }

    private fun toWorldPoint(
        offset: HandleOffsetDp,
        centerX: Float,
        centerY: Float,
        rotationDeg: Float,
        flipH: Boolean,
        flipV: Boolean
    ): Pair<Float, Float> {
        val sx = if (flipH) -1f else 1f
        val sy = if (flipV) -1f else 1f
        val fx = offset.xDp * sx
        val fy = offset.yDp * sy
        val rad = Math.toRadians(rotationDeg.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        return (centerX + fx * cosA - fy * sinA) to (centerY + fx * sinA + fy * cosA)
    }

    @Test
    fun `computeStickerHandleLayout pulls R reset, rotate, and corner handles inside canvas when scaled to max`() {
        val canvasW = 360f
        val canvasH = 202.5f
        val layout = computeStickerHandleLayout(
            canvasWDp = canvasW,
            canvasHDp = canvasH,
            centerXDp = 180f,
            centerYDp = canvasH / 2f,
            imgWDp = 182.7f,
            imgHDp = canvasH,
            rotationDeg = 0f,
            flipH = false,
            flipV = false
        )
        listOf(
            layout.topStart,
            layout.topEnd,
            layout.bottomStart,
            layout.bottomEnd,
            layout.rotate,
            layout.reset
        ).forEach { h ->
            val (wx, wy) = toWorldPoint(h, 180f, canvasH / 2f, 0f, false, false)
            assertTrue("wx=$wx out of [15..345]", wx in 14.99f..345.01f)
            assertTrue("wy=$wy out of [15..187.5]", wy in 14.99f..(canvasH - 14.99f))
        }
        assertTrue("R 内收后连接线应向下指向底框", layout.resetStemEnd.yDp > 0f)
        assertTrue("旋转柄内收后连接线应向上指向顶框", layout.rotateStemEnd.yDp < 0f)
    }

    @Test
    fun `computeStickerHandleLayout keeps handles inside canvas under flipV, flipH, and 90 or 180 rotation`() {
        val canvasW = 360f
        val canvasH = 202.5f
        listOf(
            Triple(90f, true, false),
            Triple(180f, false, true),
            Triple(45f, true, true)
        ).forEach { (rot, fh, fv) ->
            val layout = computeStickerHandleLayout(
                canvasWDp = canvasW,
                canvasHDp = canvasH,
                centerXDp = 180f,
                centerYDp = canvasH / 2f,
                imgWDp = canvasH,
                imgHDp = 140f,
                rotationDeg = rot,
                flipH = fh,
                flipV = fv
            )
            listOf(
                layout.topStart,
                layout.topEnd,
                layout.bottomStart,
                layout.bottomEnd,
                layout.rotate,
                layout.reset
            ).forEach { h ->
                val (wx, wy) = toWorldPoint(h, 180f, canvasH / 2f, rot, fh, fv)
                assertTrue("rot=$rot fh=$fh fv=$fv wx=$wx", wx in 14.9f..345.1f)
                assertTrue("rot=$rot fh=$fh fv=$fv wy=$wy", wy in 14.9f..(canvasH - 14.9f))
            }
        }
    }

    @Test
    fun `computeStickerHandleLayout prevents handle overlap on narrow 1x sticker touching canvas edge`() {
        val canvasW = 360f
        val canvasH = 202.5f
        val layout = computeStickerHandleLayout(
            canvasWDp = canvasW,
            canvasHDp = canvasH,
            centerXDp = 16f,
            centerYDp = canvasH - 28f,
            imgWDp = 32f,
            imgHDp = 56f
        )
        assertTrue(
            "左上/右上角柄不应重叠",
            hypot(layout.topEnd.xDp - layout.topStart.xDp, layout.topEnd.yDp - layout.topStart.yDp) >= 25.5f
        )
        assertTrue(
            "R 还原柄与左下角柄不应重叠",
            hypot(layout.reset.xDp - layout.bottomStart.xDp, layout.reset.yDp - layout.bottomStart.yDp) >= 25.5f
        )
        assertTrue(
            "R 还原柄与右下角柄不应重叠",
            hypot(layout.reset.xDp - layout.bottomEnd.xDp, layout.reset.yDp - layout.bottomEnd.yDp) >= 25.5f
        )
    }

    @Test
    fun `resetStickerTransform restores default transform and clamps position`() {
        val list = mutableListOf(
            StickerInfo("2001", x = 152f, y = 73.25f, scale = 3.5f, rotation = 45f, flipH = true, flipV = true)
        )
        val id = list[0].id
        assertTrue(hasStickerTransformChanged(list[0]))

        val updated = resetStickerTransform(list, id, "16:9", 305f / 338f)
        assertNotNull(updated)
        assertEquals(1.0f, updated!!.scale, 0.001f)
        assertEquals(0.0f, updated.rotation, 0.001f)
        assertFalse(updated.flipH)
        assertFalse(updated.flipV)
        assertFalse(hasStickerTransformChanged(updated))
    }
}

