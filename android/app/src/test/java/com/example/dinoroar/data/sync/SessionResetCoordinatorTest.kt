package com.example.dinoroar.data.sync

import android.content.SharedPreferences
import com.example.dinoroar.data.UnsyncedDataSummary
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.network.StickerConfigCache
import com.example.dinoroar.network.StickerConfigDto
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 会话重置协调器、同步代际闸门与全维度未同步统计单元测试（Task 2.5）。
 */
class SessionResetCoordinatorTest {

    private val tempDirs = mutableListOf<File>()

    @After
    fun tearDown() {
        StickerConfigCache.clear()
        tempDirs.forEach { it.deleteRecursively() }
        tempDirs.clear()
    }

    private fun newTempDir(prefix: String): File =
        Files.createTempDirectory(prefix).toFile().also { tempDirs.add(it) }

    @Test
    fun userOnlyResetExecutesInStrictOrderAndPreservesServerScopedAndSttDownload() = runBlocking {
        val events = mutableListOf<String>()
        val actions = ResetPipelineActions(
            advanceSyncGeneration = { events.add("advanceSyncGeneration") },
            cancelWorkManager = { events.add("cancelWorkManager") },
            beginSyncResetAndAwaitIdle = { events.add("beginSyncResetAndAwaitIdle") },
            endSyncReset = { events.add("endSyncReset") },
            cancelSttDownload = { events.add("cancelSttDownload") },
            clearDatabase = { events.add("clearDatabase") },
            clearSessionPrefs = { events.add("clearSessionPrefs") },
            clearStickerMemoryCache = { events.add("clearStickerMemoryCache") },
            clearActiveServerUrl = { events.add("clearActiveServerUrl") },
            clearUserScopedMedia = { events.add("clearUserScopedMedia") },
            clearExoMediaCache = { events.add("clearExoMediaCache") },
            clearServerScopedCache = { events.add("clearServerScopedCache") },
            clearImageCache = { events.add("clearImageCache") },
            cancelAppUpdateDownload = { events.add("cancelAppUpdateDownload") }
        )

        SessionResetCoordinator.executeResetPipeline(
            scope = ResetScope.USER_ONLY,
            clearActiveServerUrl = false,
            actions = actions
        )

        assertEquals(
            listOf(
                "advanceSyncGeneration",
                "cancelWorkManager",
                "beginSyncResetAndAwaitIdle",
                "clearDatabase",
                "clearSessionPrefs",
                "clearStickerMemoryCache",
                "clearUserScopedMedia",
                "clearExoMediaCache",
                "advanceSyncGeneration",
                "endSyncReset"
            ),
            events
        )
    }

    @Test
    fun fullServerResetCancelsSttDownloadAndClearsL2AndOptionalServerUrl() = runBlocking {
        val eventsKeepUrl = mutableListOf<String>()
        SessionResetCoordinator.executeResetPipeline(
            scope = ResetScope.FULL_SERVER_RESET,
            clearActiveServerUrl = false,
            actions = recordingActions(eventsKeepUrl)
        )

        assertEquals(
            listOf(
                "advanceSyncGeneration",
                "cancelWorkManager",
                "beginSyncResetAndAwaitIdle",
                "cancelSttDownload",
                "cancelAppUpdateDownload",
                "clearDatabase",
                "clearSessionPrefs",
                "clearStickerMemoryCache",
                "clearUserScopedMedia",
                "clearExoMediaCache",
                "clearServerScopedCache",
                "clearImageCache",
                "advanceSyncGeneration",
                "endSyncReset"
            ),
            eventsKeepUrl
        )

        val eventsDisconnect = mutableListOf<String>()
        SessionResetCoordinator.executeResetPipeline(
            scope = ResetScope.FULL_SERVER_RESET,
            clearActiveServerUrl = true,
            actions = recordingActions(eventsDisconnect)
        )

        assertTrue(eventsDisconnect.contains("clearActiveServerUrl"))
        assertTrue(eventsDisconnect.indexOf("clearStickerMemoryCache") < eventsDisconnect.indexOf("clearActiveServerUrl"))
        assertTrue(eventsDisconnect.indexOf("clearActiveServerUrl") < eventsDisconnect.indexOf("clearUserScopedMedia"))
    }

    @Test
    fun syncSessionGateRejectsLateResponseAfterResetAndSessionChange() {
        var currentSnapshot = SyncSessionSnapshot(userId = "alice", serverId = "srv-194", hasToken = true)
        val gate = SyncSessionGate.createForTest { currentSnapshot }

        val tokenBeforeSync = gate.captureToken()
        assertTrue(gate.isValid(tokenBeforeSync))
        gate.ensureValid(tokenBeforeSync)

        // 场景 1：推进同步代际后，旧请求返回的延迟响应必须被阻断
        gate.advanceGeneration()
        assertFalse(gate.isValid(tokenBeforeSync))
        assertThrowsInvalidated { gate.ensureValid(tokenBeforeSync) }

        // 场景 2：仅切换账号
        val tokenGen2 = gate.captureToken()
        currentSnapshot = SyncSessionSnapshot(userId = "bob", serverId = "srv-194", hasToken = true)
        assertFalse(gate.isValid(tokenGen2))
        assertThrowsInvalidated { gate.ensureValid(tokenGen2) }

        // 场景 3：仅切换服务器实例指纹
        val bobToken = gate.captureToken()
        currentSnapshot = SyncSessionSnapshot(userId = "bob", serverId = "srv-186", hasToken = true)
        assertFalse(gate.isValid(bobToken))
        assertThrowsInvalidated { gate.ensureValid(bobToken) }

        // 场景 4：Token 被清除（如 401/退登）
        val newServerToken = gate.captureToken()
        currentSnapshot = SyncSessionSnapshot(userId = "bob", serverId = "srv-186", hasToken = false)
        assertFalse(gate.isValid(newServerToken))
        assertThrowsInvalidated { gate.ensureValid(newServerToken) }
    }

    @Test
    fun fullServerResetNeverDeletesDownloadedSttModelsOnDisk() = runBlocking {
        val rootDir = newTempDir("dinoroar_stt_survive_")
        val filesDir = File(rootDir, "files").apply { mkdirs() }
        val cacheDir = File(rootDir, "cache").apply { mkdirs() }
        val modelBinary = File(StorageDirs.sttModelsDir(filesDir), "sensevoice/model.int8.onnx").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3, 4, 5, 42))
        }
        File(StorageDirs.serverAssetSubDir(cacheDir, "sticker"), "1001.png").writeText("sticker-png")
        File(StorageDirs.userMediaCacheDir(cacheDir), "draft_img.jpg").writeText("private-photo")

        var snapshot = SyncSessionSnapshot(userId = "alice", serverId = "srv-194", hasToken = true)
        val gate = SyncSessionGate.createForTest { snapshot }
        val inFlightToken = gate.captureToken()

        val devicePrefs = LocalMemorySharedPreferences()
        val sessionPrefs = LocalMemorySharedPreferences()
        val securePrefs = SecurePrefs.createForTest(devicePrefs, sessionPrefs).apply {
            serverUrl = "http://192.168.7.194:8081"
            isSttEnabled = true
            selectedSttEngine = "local"
            username = "alice"
            token = "jwt-alice"
            updateSessionAnchor("srv-194", "alice")
        }
        StickerConfigCache.set(
            listOf(
                StickerConfigDto(
                    id = 1001,
                    name = "开心暴龙",
                    image_url = "/static/1001.png",
                    sort_order = 1,
                    exchange_price = 10,
                    created_at = "2026-12-03T00:00:00Z"
                )
            )
        )

        val actions = ResetPipelineActions(
            advanceSyncGeneration = { gate.advanceGeneration() },
            cancelWorkManager = {},
            beginSyncResetAndAwaitIdle = {},
            endSyncReset = {},
            cancelSttDownload = {},
            clearDatabase = {},
            clearSessionPrefs = {
                securePrefs.clearSessionPrefs()
                snapshot = SyncSessionSnapshot(userId = "", serverId = null, hasToken = false)
            },
            clearStickerMemoryCache = { StickerConfigCache.clear() },
            clearActiveServerUrl = { securePrefs.clearActiveServerUrl() },
            clearUserScopedMedia = { StorageDirs.clearUserScopedMedia(cacheDir) },
            clearExoMediaCache = {},
            clearServerScopedCache = { StorageDirs.clearServerScopedCache(cacheDir) },
            clearImageCache = {}
        )

        SessionResetCoordinator.executeResetPipeline(
            scope = ResetScope.FULL_SERVER_RESET,
            clearActiveServerUrl = true,
            actions = actions
        )

        // 重置前飞行中的同步请求必须被闸门拦截
        assertThrowsInvalidated { gate.ensureValid(inFlightToken) }
        assertTrue(StickerConfigCache.isEmpty())
        assertNull(securePrefs.serverUrl)
        assertTrue(securePrefs.isSttEnabled)
        assertEquals("local", securePrefs.selectedSttEngine)
        assertFalse(File(cacheDir, StorageDirs.SERVER_SCOPED_DIR_NAME).exists())
        assertFalse(File(cacheDir, StorageDirs.USER_SCOPED_DIR_NAME).exists())
        assertTrue(modelBinary.exists())
        assertEquals(listOf<Byte>(1, 2, 3, 4, 5, 42), modelBinary.readBytes().toList())
    }

    @Test
    fun unsyncedDataSummaryCountsAllDimensionsAndFormatsDisplayText() {
        val empty = UnsyncedDataSummary()
        assertEquals(0, empty.totalPendingCount)
        assertFalse(empty.hasAnyUnsyncedData)
        assertEquals("", empty.toDisplaySummary())

        val populated = UnsyncedDataSummary(
            activeLogsCount = 2,
            pendingDeleteLogsCount = 1,
            unsyncedAttachmentsCount = 3,
            pendingDeleteAttachmentsCount = 2,
            unsyncedPersonsCount = 4,
            unsyncedCategoriesCount = 1
        )
        assertEquals(13, populated.totalPendingCount)
        assertTrue(populated.hasAnyUnsyncedData)
        assertEquals(
            "未上传日记 2 篇、待同步删除日记 1 篇、待同步多媒体附件 5 个、待同步人物/分组 5 项",
            populated.toDisplaySummary()
        )
    }

    private fun recordingActions(events: MutableList<String>): ResetPipelineActions = ResetPipelineActions(
        advanceSyncGeneration = { events.add("advanceSyncGeneration") },
        cancelWorkManager = { events.add("cancelWorkManager") },
        beginSyncResetAndAwaitIdle = { events.add("beginSyncResetAndAwaitIdle") },
        endSyncReset = { events.add("endSyncReset") },
        cancelSttDownload = { events.add("cancelSttDownload") },
        clearDatabase = { events.add("clearDatabase") },
        clearSessionPrefs = { events.add("clearSessionPrefs") },
        clearStickerMemoryCache = { events.add("clearStickerMemoryCache") },
        clearActiveServerUrl = { events.add("clearActiveServerUrl") },
        clearUserScopedMedia = { events.add("clearUserScopedMedia") },
        clearExoMediaCache = { events.add("clearExoMediaCache") },
        clearServerScopedCache = { events.add("clearServerScopedCache") },
        clearImageCache = { events.add("clearImageCache") },
        cancelAppUpdateDownload = { events.add("cancelAppUpdateDownload") }
    )

    private fun assertThrowsInvalidated(block: () -> Unit) {
        try {
            block()
            fail("期望抛出 SessionInvalidatedException，但校验未拦截")
        } catch (_: SessionInvalidatedException) {
            // 预期行为
        }
    }

    private class LocalMemorySharedPreferences : SharedPreferences {
        private val backing = linkedMapOf<String, Any>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(backing)
        override fun getString(key: String?, defValue: String?): String? =
            if (key != null && backing.containsKey(key)) backing[key] as? String else defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (key?.let { backing[it] } as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (key?.let { backing[it] } as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (key?.let { backing[it] } as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (key?.let { backing[it] } as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (key?.let { backing[it] } as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = key != null && backing.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val tombstone = Any()
            private var clearAll = false
            private val staged = linkedMapOf<String, Any>()

            override fun putString(k: String?, v: String?) = apply { if (k != null) staged[k] = v ?: tombstone }
            override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { if (k != null) staged[k] = v?.toSet() ?: tombstone }
            override fun putInt(k: String?, v: Int) = apply { if (k != null) staged[k] = v }
            override fun putLong(k: String?, v: Long) = apply { if (k != null) staged[k] = v }
            override fun putFloat(k: String?, v: Float) = apply { if (k != null) staged[k] = v }
            override fun putBoolean(k: String?, v: Boolean) = apply { if (k != null) staged[k] = v }
            override fun remove(k: String?) = apply { if (k != null) staged[k] = tombstone }
            override fun clear() = apply { clearAll = true; staged.clear() }
            override fun commit(): Boolean {
                if (clearAll) backing.clear()
                staged.forEach { (k, v) -> if (v === tombstone) backing.remove(k) else backing[k] = v }
                return true
            }
            override fun apply() { commit() }
        }
    }
}
