package com.example.dinoroar.ui.common

import com.example.dinoroar.DinoApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 公共图片缓存键归一化、画布缩略图 URL 与 L2 磁盘缓存上限单测。
 */
class AssetImageRequestsTest {

    @Test
    fun intranetAndExtranetUrlsProduceIdenticalCacheKey() {
        val intra = "http://192.168.7.186:8081/static/uploads/stickers/series_1001/abc123.webp"
        val extra = "https://dino.example.com:8443/static/uploads/stickers/series_1001/abc123.webp"
        val rel = "/static/uploads/stickers/series_1001/abc123.webp"

        val k1 = AssetImageRequests.buildAssetCacheKey("srv-prod-01", intra)
        val k2 = AssetImageRequests.buildAssetCacheKey("srv-prod-01", extra)
        val k3 = AssetImageRequests.buildAssetCacheKey("srv-prod-01", rel)

        assertEquals("srv-prod-01:/static/uploads/stickers/series_1001/abc123.webp", k1)
        assertEquals(k1, k2)
        assertEquals(k1, k3)
    }

    @Test
    fun canvasThumbUrlAndCacheKeyPreserveQueryAcrossRoutes() {
        val intraThumb = AssetImageRequests.buildCanvasThumbUrl("http://192.168.7.186:8081/", 4001)
        val extraThumb = AssetImageRequests.buildCanvasThumbUrl("https://dino.example.com", 4001, 540)

        assertEquals("http://192.168.7.186:8081/api/canvases/instances/4001/thumb?w=540", intraThumb)
        assertEquals("https://dino.example.com/api/canvases/instances/4001/thumb?w=540", extraThumb)

        assertEquals(
            "srv-01:/api/canvases/instances/4001/thumb?w=540",
            AssetImageRequests.buildAssetCacheKey("srv-01", intraThumb)
        )
        assertEquals(
            AssetImageRequests.buildAssetCacheKey("srv-01", intraThumb),
            AssetImageRequests.buildAssetCacheKey("srv-01", extraThumb)
        )
    }

    @Test
    fun nonPublicExternalUrlDoesNotGetServerScopedCacheKey() {
        assertNull(AssetImageRequests.buildAssetCacheKey("srv-01", "https://cdn.other.com/avatar.png"))
        assertNull(AssetImageRequests.buildAssetCacheKey("srv-01", "content://media/external/images/1"))
    }

    @Test
    fun fallbackCacheControlMatchesServerTiers() {
        assertEquals(
            "public, max-age=2592000, immutable",
            AssetImageRequests.resolveFallbackCacheControl("/static/uploads/stickers/series_1001/a.webp")
        )
        assertEquals(
            "public, max-age=86400",
            AssetImageRequests.resolveFallbackCacheControl("/static/uploads/canvases/series_2001/c.jpg")
        )
        assertEquals(
            "public, max-age=86400",
            AssetImageRequests.resolveFallbackCacheControl("/api/canvases/instances/4001/thumb")
        )
        assertEquals(
            "public, max-age=604800",
            AssetImageRequests.resolveFallbackCacheControl("/static/images/logo.png")
        )
        assertNull(AssetImageRequests.resolveFallbackCacheControl("/api/stickers/config"))
    }

    @Test
    fun imageDiskCacheMaxBytesClampsBetween64MbAnd512Mb() {
        val mb = 1024L * 1024L
        assertEquals(64L * mb, DinoApplication.computeImageDiskCacheMaxBytes(100L * mb))
        assertEquals(200L * mb, DinoApplication.computeImageDiskCacheMaxBytes(4000L * mb))
        assertEquals(512L * mb, DinoApplication.computeImageDiskCacheMaxBytes(100L * 1024L * mb))
    }
}

