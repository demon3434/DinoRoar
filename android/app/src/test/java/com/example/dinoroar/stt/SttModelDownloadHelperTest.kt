package com.example.dinoroar.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class SttModelDownloadHelperTest {

    @Test
    fun `cleanupOrphanResiduals removes tmp files and incomplete folders while keeping valid models`() {
        val tempRoot = Files.createTempDirectory("stt_models_test").toFile()
        try {
            // 1. 模拟强杀进程遗留的半截 .download.tmp 与 .extract.tmp
            val orphanZip = tempRoot.resolve("sensevoice_small_int8.download.tmp").apply {
                writeBytes(ByteArray(4096))
            }
            val orphanExtract = tempRoot.resolve("sensevoice_small_int8.extract.tmp").apply {
                mkdirs()
                resolve("partial.bin").writeBytes(ByteArray(2048))
            }
            // 2. 模拟解压中断留下的残缺模型目录（无 .onnx）
            val brokenDir = tempRoot.resolve("broken_model").apply {
                mkdirs()
                resolve("tokens.txt").writeText("a".repeat(600))
            }
            // 3. 模拟正常完整的离线模型目录
            val validDir = tempRoot.resolve("paraformer_zh_small_int8").apply {
                mkdirs()
                resolve("tokens.txt").writeText("a".repeat(600))
                resolve("model.int8.onnx").writeBytes(ByteArray(1024 * 1024 + 128))
            }

            val freed = SttModelDownloadHelper.cleanupOrphanResiduals(
                modelsRootDir = tempRoot,
                isValidModelDir = { dir ->
                    val tokens = dir.resolve("tokens.txt")
                    val hasOnnx = dir.listFiles()?.any {
                        it.isFile && it.name.endsWith(".onnx") && it.length() > 1024 * 1024
                    } == true
                    tokens.isFile && tokens.length() > 512 && hasOnnx
                }
            )

            assertTrue(freed >= 4096L + 2048L + 600L)
            assertFalse(orphanZip.exists())
            assertFalse(orphanExtract.exists())
            assertFalse(brokenDir.exists())
            assertTrue(validDir.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `formatSpeed and formatStorageSize produce clean readable strings`() {
        assertEquals("512 KB/s", SttModelDownloadHelper.formatSpeed(512 * 1024L))
        assertEquals("2.5 MB/s", SttModelDownloadHelper.formatSpeed((2.5 * 1024 * 1024).toLong()))
        assertEquals("0 MB", SttModelDownloadHelper.formatStorageSize(0L))
        assertEquals("228 MB", SttModelDownloadHelper.formatStorageSize(228L * 1024L * 1024L))
    }
}

