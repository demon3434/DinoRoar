package com.example.dinoroar.media

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DiagnosticFileStoreTest {
    private val tempDirs = mutableListOf<File>()

    @After
    fun tearDown() {
        DiagnosticLogger.attachFileStoreForTest(null)
        DiagnosticLogger.clear()
        tempDirs.forEach { it.deleteRecursively() }
        tempDirs.clear()
    }

    private fun newLogsDir(): File =
        Files.createTempDirectory("diag_store_test").toFile().also { tempDirs.add(it) }

    @Test
    fun rotatesCurrentToPreviousWhenMaxBytesExceededAndPreservesBoth() {
        val dir = newLogsDir()
        // 使用较小阈值验证精确轮转逻辑（生产默认 DEFAULT_MAX_FILE_BYTES == 256 KB）
        assertEquals(256L * 1024L, DiagnosticFileStore.DEFAULT_MAX_FILE_BYTES)

        val store = DiagnosticFileStore(dir, maxFileBytes = 256L)
        repeat(10) { idx ->
            store.appendAsync("[2026-12-06 17:30:0$idx] [I/NetworkRouteManager] route probe event sequence number=$idx padding=xxxxxxxxxxxx")
        }
        assertTrue(store.flush(2000L))

        val currentFile = File(dir, DiagnosticFileStore.CURRENT_LOG_FILE_NAME)
        val prevFile = File(dir, DiagnosticFileStore.PREVIOUS_LOG_FILE_NAME)
        assertTrue(currentFile.exists())
        assertTrue("达到单文件上限后应自动轮转归档至 diag_prev.log", prevFile.exists())
        assertTrue(currentFile.length() <= 256L)
        assertTrue(prevFile.length() <= 256L)

        val combined = store.readCombinedLogs()
        assertTrue(combined.contains(DiagnosticFileStore.PREVIOUS_LOG_FILE_NAME))
        assertTrue(combined.contains("sequence number=9"))

        store.clear()
        assertFalse(currentFile.exists())
        assertFalse(prevFile.exists())
        assertEquals("", store.readCombinedLogs())
    }

    @Test
    fun fatalCrashHandlerPersistsSynchronouslyBeforeExit() {
        val dir = newLogsDir()
        val store = DiagnosticFileStore(dir)
        DiagnosticLogger.attachFileStoreForTest(store)

        DiagnosticLogger.trace("AppStartup", "cold start warmup complete")
        DiagnosticLogger.recordFatalCrash(
            Thread.currentThread(),
            IllegalStateException("simulated fatal crash on main")
        )

        val persisted = DiagnosticLogger.getPersistedLogs()
        assertTrue(persisted.contains("FATAL CRASH"))
        assertTrue(persisted.contains("simulated fatal crash on main"))
        assertTrue(persisted.contains("cold start warmup complete"))
    }
}

