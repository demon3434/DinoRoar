package com.example.dinoroar.data.local

import android.content.SharedPreferences
import com.example.dinoroar.data.sync.ResetPipelineActions
import com.example.dinoroar.data.sync.ResetScope
import com.example.dinoroar.data.sync.SessionResetCoordinator
import com.example.dinoroar.network.StickerConfigCache
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.AEADBadTagException

/**
 * 存储隔离架构门禁单测（对应 ADR-0003 与 Task 2.3）。
 *
 * 守护三条底线：
 * 1. L1 `dinoroar_device_prefs` 键集严格处于设备级白名单内，绝不掺入账号/令牌/业务键；
 * 2. 老版本 `dinoroar_secure_prefs` 迁移一次性幂等且无损；
 * 3. 退登/换号/切服清空 Room 全表、L3 会话分区及临时媒体后，L1 `filesDir/stt_models/` 离线模型 100% 完好。
 */
class StorageIsolationGuardTest {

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
    fun devicePrefsKeysMustStrictlyStayInWhitelist() {
        val devicePrefs = InMemorySharedPreferences()
        val sessionPrefs = InMemorySharedPreferences()
        val securePrefs = SecurePrefs.createForTest(devicePrefs, sessionPrefs)

        // 写入全部 L1 与 L3 属性
        securePrefs.serverUrl = "http://192.168.7.186:8081"
        securePrefs.intranetUrl = "http://192.168.7.186:8081"
        securePrefs.extranetUrl = "https://dino.example.com"
        securePrefs.isSttEnabled = true
        securePrefs.selectedSttEngine = "local"

        securePrefs.username = "alice"
        securePrefs.token = "jwt-alice-186"
        securePrefs.nickname = "小恐龙"
        securePrefs.updateSessionAnchor("srv-186", "alice")
        securePrefs.eggEnergy = 320
        securePrefs.stickerInventory = "1001,1002"
        securePrefs.canvasInventory = "4001"
        securePrefs.stickerConfigCache = "1001:/static/1001.png"
        securePrefs.lockPattern = "4,5,6"
        securePrefs.currentThemeId = 3
        securePrefs.globalVideoQuality = "1080p"

        val deviceKeys = securePrefs.devicePrefKeys()
        assertTrue(deviceKeys.isNotEmpty())
        assertTrue(
            "L1 dinoroar_device_prefs 存在白名单外的键: $deviceKeys",
            deviceKeys.all { it in SecurePrefs.DEVICE_PREFS_ALLOWED_KEYS }
        )
        assertFalse(deviceKeys.any { it.contains("alice") || it.contains("token") || it.contains("energy") })
        assertTrue(sessionPrefs.contains("jwt_token"))
        assertTrue(sessionPrefs.contains("active_server_id"))
        assertTrue(sessionPrefs.contains("egg_energy_alice"))
    }

    @Test
    fun legacyMigrationIsLosslessAndIdempotent() {
        val devicePrefs = InMemorySharedPreferences()
        val sessionPrefs = InMemorySharedPreferences()
        val legacyPrefs = InMemorySharedPreferences().apply {
            edit()
                .putString("current_username", "alice")
                .putString("jwt_token", "legacy-jwt-alice")
                .putString("nickname", "暴龙饲养员")
                .putString("server_url_alice", "http://192.168.7.194:8081")
                .putString("intranet_url_alice", "http://192.168.7.194:8081")
                .putString("extranet_url_alice", "https://prod.example.com")
                .putBoolean("is_stt_enabled_alice", false)
                .putString("selected_stt_engine_alice", "sherpa_local")
                .putString("internal_server_url_alice", "http://legacy-unused")
                .putInt("egg_energy_alice", 888)
                .putString("lock_pattern_alice", "7,8,9")
                .putString("sticker_inventory_alice", "1001,1003")
                .putString("sticker_config_cache", "1001:/a.png")
                .commit()
        }

        val migrated = SecurePrefs.createForTest(devicePrefs, sessionPrefs, legacyPrefs)

        // 1. L1 已无损迁入且去除账号后缀，严格受白名单保护
        assertEquals("http://192.168.7.194:8081", migrated.serverUrl)
        assertEquals("http://192.168.7.194:8081", migrated.serverUrlFlow.value)
        assertEquals("http://192.168.7.194:8081", migrated.intranetUrl)
        assertEquals("https://prod.example.com", migrated.extranetUrl)
        assertFalse(migrated.isSttEnabled)
        assertEquals("sherpa_local", migrated.selectedSttEngine)
        assertTrue(migrated.devicePrefKeys().all { it in SecurePrefs.DEVICE_PREFS_ALLOWED_KEYS })

        // 2. L3 业务数据与状态流同步无损保留，并自动补充用户名锚点
        assertEquals("alice", migrated.username)
        assertEquals("alice", migrated.currentUserIdFlow.value)
        assertEquals("alice", migrated.cachedAnchorUsername)
        assertEquals("legacy-jwt-alice", migrated.token)
        assertEquals("暴龙饲养员", migrated.nickname)
        assertEquals(888, migrated.eggEnergy)
        assertEquals("7,8,9", migrated.lockPattern)
        assertEquals("7,8,9", migrated.lockPatternFlow.value)
        assertEquals("1001,1003", migrated.stickerInventory)
        assertEquals("1001:/a.png", migrated.stickerConfigCacheFlow.value)
        assertEquals(0, legacyPrefs.all.size)

        // 3. 幂等性验证：登出清会话并改配 186 服务器后，即使再次传入旧数据也不会覆盖新状态
        migrated.clearSessionPrefs()
        migrated.serverUrl = "http://192.168.7.186:8081"
        legacyPrefs.edit()
            .putString("current_username", "alice")
            .putString("server_url_alice", "http://192.168.7.194:8081")
            .putString("jwt_token", "stale-old-token")
            .commit()

        val reopened = SecurePrefs.createForTest(devicePrefs, sessionPrefs, legacyPrefs)
        assertEquals("http://192.168.7.186:8081", reopened.serverUrl)
        assertEquals("", reopened.username)
        assertNull(reopened.token)
    }

    @Test
    fun clearSessionPrefsWipesOnlyL3AndPreservesL1() {
        val devicePrefs = InMemorySharedPreferences()
        val sessionPrefs = InMemorySharedPreferences()
        val securePrefs = SecurePrefs.createForTest(devicePrefs, sessionPrefs)

        securePrefs.serverUrl = "http://192.168.7.186:8081"
        securePrefs.intranetUrl = "http://192.168.7.186:8081"
        securePrefs.extranetUrl = "https://186.example.com"
        securePrefs.isSttEnabled = false
        securePrefs.selectedSttEngine = "local"

        securePrefs.username = "bob"
        securePrefs.token = "jwt-bob"
        securePrefs.updateSessionAnchor("srv-186", "bob")
        securePrefs.lockPattern = "2,5,8"
        securePrefs.stickerConfigCache = "1002:/b.png"
        securePrefs.eggEnergy = 99

        securePrefs.clearSessionPrefs()

        // L3 全清且状态流即时复位
        assertEquals(0, sessionPrefs.all.size)
        assertNull(securePrefs.token)
        assertNull(securePrefs.activeServerId)
        assertNull(securePrefs.cachedAnchorUsername)
        assertEquals("", securePrefs.currentUserIdFlow.value)
        assertEquals("1,2,3", securePrefs.lockPatternFlow.value)
        assertEquals("", securePrefs.stickerConfigCacheFlow.value)

        // L1 完好保留
        assertEquals("http://192.168.7.186:8081", securePrefs.serverUrl)
        assertFalse(securePrefs.isSttEnabled)
        assertEquals("local", securePrefs.selectedSttEngine)

        // 主动断开服务器连接时仅清 URL，仍保留 STT 引擎偏好
        securePrefs.clearActiveServerUrl()
        assertNull(securePrefs.serverUrl)
        assertNull(securePrefs.serverUrlFlow.value)
        assertNull(securePrefs.intranetUrl)
        assertNull(securePrefs.extranetUrl)
        assertFalse(securePrefs.isSttEnabled)
        assertEquals("local", securePrefs.selectedSttEngine)
    }

    @Test
    fun storageDirsIsolationPreservesSttModelsAcrossUserAndServerReset() {
        val rootDir = newTempDir("dinoroar_storage_")
        val filesDir = File(rootDir, "files").apply { mkdirs() }
        val cacheDir = File(rootDir, "cache").apply { mkdirs() }

        // L1 离线 STT 模型文件
        val sttModelFile = File(StorageDirs.sttModelsDir(filesDir), "sensevoice/tokens.txt").apply {
            parentFile?.mkdirs()
            writeText("token_0\ntoken_1\n")
        }

        // L2 服务器公共素材（含未来背景音乐与贴纸图包）
        val canvasAsset = File(StorageDirs.serverAssetSubDir(cacheDir, "canvas"), "3001_bg.png").apply {
            writeText("canvas-bytes")
        }
        val musicAsset = File(StorageDirs.serverAssetSubDir(cacheDir, "music"), "8001_bgm.mp3").apply {
            writeText("bgm-bytes")
        }
        val imageCacheEntry = File(StorageDirs.imageCacheDir(cacheDir), "sticker_1001.webp").apply {
            writeText("cached-webp")
        }

        // L3 用户隐私媒体 + 历史散落根目录文件
        val scopedVideo = File(StorageDirs.userMediaCacheDir(cacheDir), "log1_video.mp4").apply {
            writeText("user-video")
        }
        val legacyRootCap = File(cacheDir, "CAP_20261203.jpg").apply { writeText("legacy-cap") }
        val legacyRootUuid = File(cacheDir, "12345678-1234-1234-1234-1234567890ab.png").apply {
            writeText("legacy-uuid")
        }

        // 解析优先级验证：user_scoped 与历史根目录回退
        assertEquals(scopedVideo.absolutePath, StorageDirs.resolveUserMediaFile(cacheDir, null, "log1_video.mp4").absolutePath)
        assertEquals(
            legacyRootUuid.absolutePath,
            StorageDirs.resolveUserMediaFile(cacheDir, null, "12345678-1234-1234-1234-1234567890ab.png").absolutePath
        )

        // 1. 同服退登/换号仅清 L3，保留 L2 公共素材与 L1 模型
        StorageDirs.clearUserScopedMedia(cacheDir)
        assertFalse(File(cacheDir, StorageDirs.USER_SCOPED_DIR_NAME).exists())
        assertFalse(legacyRootCap.exists())
        assertFalse(legacyRootUuid.exists())
        assertTrue(canvasAsset.exists())
        assertTrue(musicAsset.exists())
        assertTrue(imageCacheEntry.exists())
        assertTrue(sttModelFile.exists())

        // 2. 切服清理 L2，依然 100% 保留 L1 离线 STT 模型
        StorageDirs.clearServerScopedCache(cacheDir)
        assertFalse(File(cacheDir, StorageDirs.SERVER_SCOPED_DIR_NAME).exists())
        assertFalse(imageCacheEntry.exists())
        assertTrue(sttModelFile.exists())
        assertEquals("token_0\ntoken_1\n", sttModelFile.readText())
    }

    @Test
    fun resetPipelineClearsAllSimulatedRoomTablesAndSessionPrefsWhilePreservingStt() = runBlocking {
        val rootDir = newTempDir("dinoroar_full_reset_")
        val filesDir = File(rootDir, "files").apply { mkdirs() }
        val cacheDir = File(rootDir, "cache").apply { mkdirs() }
        val sttFile = File(StorageDirs.sttModelsDir(filesDir), "model.onnx").apply {
            writeText("stt-binary-content")
        }
        File(StorageDirs.serverAssetSubDir(cacheDir, "canvas"), "bg.webp").writeText("bg")
        File(StorageDirs.userMediaCacheDir(cacheDir), "secret.m4a").writeText("audio")

        val devicePrefs = InMemorySharedPreferences()
        val sessionPrefs = InMemorySharedPreferences()
        val securePrefs = SecurePrefs.createForTest(devicePrefs, sessionPrefs).apply {
            serverUrl = "http://192.168.7.194:8081"
            isSttEnabled = true
            selectedSttEngine = "local"
            username = "alice"
            token = "jwt-194"
            updateSessionAnchor("srv-194", "alice")
            eggEnergy = 500
        }

        // 模拟 Room 全表（含现有业务表与未来新商城表 music_tracks）
        val simulatedRoomTables = linkedMapOf(
            "logs" to mutableListOf("log-1"),
            "stickers" to mutableListOf("1001"),
            "canvas_instances" to mutableListOf("4001"),
            "persons" to mutableListOf("person-1"),
            "music_tracks" to mutableListOf("8001")
        )

        val actions = ResetPipelineActions(
            advanceSyncGeneration = {},
            cancelWorkManager = {},
            beginSyncResetAndAwaitIdle = {},
            endSyncReset = {},
            cancelSttDownload = {},
            clearDatabase = { simulatedRoomTables.values.forEach { it.clear() } },
            clearSessionPrefs = { securePrefs.clearSessionPrefs() },
            clearStickerMemoryCache = { StickerConfigCache.clear() },
            clearActiveServerUrl = { securePrefs.clearActiveServerUrl() },
            clearUserScopedMedia = { StorageDirs.clearUserScopedMedia(cacheDir) },
            clearExoMediaCache = {},
            clearServerScopedCache = { StorageDirs.clearServerScopedCache(cacheDir) },
            clearImageCache = {}
        )

        SessionResetCoordinator.executeResetPipeline(
            scope = ResetScope.FULL_SERVER_RESET,
            clearActiveServerUrl = false,
            actions = actions
        )

        assertTrue(simulatedRoomTables.values.all { it.isEmpty() })
        assertEquals(0, sessionPrefs.all.size)
        assertFalse(File(cacheDir, StorageDirs.USER_SCOPED_DIR_NAME).exists())
        assertFalse(File(cacheDir, StorageDirs.SERVER_SCOPED_DIR_NAME).exists())
        assertTrue(sttFile.exists())
        assertEquals("stt-binary-content", sttFile.readText())
        assertEquals("http://192.168.7.194:8081", securePrefs.serverUrl)
        assertTrue(securePrefs.devicePrefKeys().all { it in SecurePrefs.DEVICE_PREFS_ALLOWED_KEYS })
    }

    @Test
    fun optionASplitsPlainSessionAndEncryptedSecretsAndReactsOnEggEnergy() {
        val devicePlain = InMemorySharedPreferences()
        val sessionPlain = InMemorySharedPreferences()
        val secretBacking = InMemorySharedPreferences()
        val vault = SecretPrefsVault.attachImmediateForTest(secretBacking)
        val securePrefs = SecurePrefs.createWithVaultForTest(
            devicePlainPrefs = devicePlain,
            sessionPlainPrefs = sessionPlain,
            secretVault = vault
        )

        securePrefs.serverUrl = "http://192.168.7.52:8080"
        securePrefs.username = "dino_kid"
        securePrefs.token = "secret-jwt-token"
        securePrefs.lockPattern = "2,3,4"
        securePrefs.eggEnergy = 88
        securePrefs.stickerInventory = "{\"1001\":2}"

        // 明文会话库严禁落盘任何敏感凭据或锁屏序列
        assertFalse(sessionPlain.contains("jwt_token"))
        assertFalse(sessionPlain.contains("lock_pattern"))
        assertFalse(sessionPlain.contains("lock_pattern_dino_kid"))
        assertEquals(88, securePrefs.eggEnergyFlow.value)

        // 加密保险库仅存储 token 与 lock_pattern_*
        assertEquals("secret-jwt-token", secretBacking.getString("jwt_token", null))
        assertEquals("2,3,4", secretBacking.getString("lock_pattern_dino_kid", null))

        // 清空 L3 必须同步清理明文会话与加密保险库，绝不波及 L1
        securePrefs.clearSessionPrefs()
        assertEquals(0, sessionPlain.all.size)
        assertEquals(0, secretBacking.all.size)
        assertNull(securePrefs.token)
        assertEquals(0, securePrefs.eggEnergyFlow.value)
        assertEquals("http://192.168.7.52:8080", securePrefs.serverUrl)
    }

    @Test
    fun v1ToV2MigrationPreservesAllPartitionsIdempotentlyAndZeroLoss() {
        val v1Device = InMemorySharedPreferences().apply {
            edit()
                .putString(SecurePrefs.KEY_SERVER_URL, "https://dino.example.com")
                .putString(SecurePrefs.KEY_INTRANET_URL, "http://192.168.7.52:8080")
                .putString(SecurePrefs.KEY_EXTRANET_URL, "https://dino.example.com")
                .putBoolean(SecurePrefs.KEY_IS_STT_ENABLED, false)
                .putString(SecurePrefs.KEY_SELECTED_STT_ENGINE, "sensevoice_small_int8")
                .putInt(SecurePrefs.KEY_MIGRATION_VERSION, 1)
                .commit()
        }
        val v1Session = InMemorySharedPreferences().apply {
            edit()
                .putString("jwt_token", "v1-jwt")
                .putString("current_username", "alice")
                .putString("active_server_id", "srv-52")
                .putString("lock_pattern_alice", "4,5,6")
                .putInt("egg_energy_alice", 320)
                .putString("sticker_inventory_alice", "{\"1002\":5}")
                .putString("canvas_inventory_alice", "{\"4001\":1}")
                .commit()
        }

        val v2DevicePlain = InMemorySharedPreferences()
        val v2SessionPlain = InMemorySharedPreferences()
        val v2SecretBacking = InMemorySharedPreferences()
        val vault = SecretPrefsVault.attachImmediateForTest(v2SecretBacking)

        val securePrefs = SecurePrefs.createWithVaultForTest(
            devicePlainPrefs = v2DevicePlain,
            sessionPlainPrefs = v2SessionPlain,
            secretVault = vault,
            v1DevicePrefs = v1Device,
            v1SessionPrefs = v1Session
        )

        assertEquals("https://dino.example.com", securePrefs.serverUrl)
        assertEquals("http://192.168.7.52:8080", securePrefs.intranetUrl)
        assertFalse(securePrefs.isSttEnabled)
        assertEquals("sensevoice_small_int8", securePrefs.selectedSttEngine)
        assertEquals("v1-jwt", securePrefs.token)
        assertEquals("4,5,6", securePrefs.lockPattern)
        assertEquals(320, securePrefs.eggEnergy)
        assertEquals("{\"1002\":5}", securePrefs.stickerInventory)
        assertEquals("{\"4001\":1}", securePrefs.canvasInventory)
        assertEquals("alice", securePrefs.cachedAnchorUsername)
        assertFalse(v2SessionPlain.contains("jwt_token"))
        assertFalse(v2SessionPlain.contains("lock_pattern_alice"))
        assertEquals(0, v1Device.all.size)
        assertEquals(0, v1Session.all.size)

        // 幂等性校验：二次运行迁移器不覆盖新写入
        securePrefs.eggEnergy = 450
        SecurePrefsMigration.migrateIfNeeded(
            devicePlainPrefs = v2DevicePlain,
            sessionPlainPrefs = v2SessionPlain,
            secretVault = vault,
            v1DevicePrefs = InMemorySharedPreferences().apply {
                edit().putString(SecurePrefs.KEY_SERVER_URL, "https://stale.example.com").commit()
            },
            v1SessionPrefs = InMemorySharedPreferences().apply {
                edit().putInt("egg_energy_alice", 10).commit()
            }
        )
        assertEquals(450, securePrefs.eggEnergy)
        assertEquals("https://dino.example.com", securePrefs.serverUrl)
    }

    @Test
    fun secretPrefsVaultDegradesOnKeystoreTimeoutAndCorruptionWithoutWritingPlaintext() = runBlocking {
        // 1. Keystore 卡死超过 80ms -> 看门狗超时降级，token 为 null 且绝不写入明文分区
        val slowVault = SecretPrefsVault.createForTest(timeoutMs = 80L) {
            Thread.sleep(350L)
            InMemorySharedPreferences()
        }
        val slowSessionPlain = InMemorySharedPreferences()
        val slowDevicePlain = InMemorySharedPreferences()
        val slowPrefs = SecurePrefs.createWithVaultForTest(
            devicePlainPrefs = slowDevicePlain,
            sessionPlainPrefs = slowSessionPlain,
            secretVault = slowVault
        )
        assertFalse(slowPrefs.isReadyFlow.value)

        val finishedInTime = withTimeoutOrNull(1000L) {
            slowPrefs.awaitReady()
            true
        } ?: false
        assertTrue("超时降级必须在短时间内解除阻塞", finishedInTime)
        assertTrue(slowPrefs.isReadyFlow.value)
        assertTrue(slowPrefs.isSecretDegradedFlow.value)
        assertNull(slowPrefs.token)
        assertFalse(slowSessionPlain.contains("jwt_token"))
        assertFalse(slowDevicePlain.contains("jwt_token"))

        // 2. 密文损坏 AEADBadTagException -> 同样进入安全降级并拒绝写明文
        val corruptVault = SecretPrefsVault.createForTest(timeoutMs = 500L) {
            throw AEADBadTagException("corrupt keystore cipher")
        }
        val corruptPrefs = SecurePrefs.createWithVaultForTest(
            devicePlainPrefs = InMemorySharedPreferences(),
            sessionPlainPrefs = InMemorySharedPreferences(),
            secretVault = corruptVault
        )
        corruptPrefs.awaitReady()
        assertTrue(corruptPrefs.isSecretDegradedFlow.value)
        assertNull(corruptPrefs.token)
    }

    @Test
    fun l1DiagnosticLogsDirSurvivesUserAndServerCacheClear() {
        val filesDir = newTempDir("files_l1_logs")
        val cacheDir = newTempDir("cache_reset")
        val logsDir = StorageDirs.logsDir(filesDir)
        val diagLog = File(logsDir, "diag_current.log").apply { writeText("crash-trace") }

        StorageDirs.clearUserScopedMedia(cacheDir)
        StorageDirs.clearServerScopedCache(cacheDir)

        assertTrue(diagLog.exists())
        assertEquals("crash-trace", diagLog.readText())
    }

    /**
     * 纯 JVM 内存版 SharedPreferences，完整模拟 Android clear + commit 语义。
     */
    private class InMemorySharedPreferences : SharedPreferences {
        private val backing = linkedMapOf<String, Any>()

        override fun getAll(): MutableMap<String, *> = synchronized(backing) {
            LinkedHashMap(backing)
        }

        override fun getString(key: String?, defValue: String?): String? = synchronized(backing) {
            if (key == null || !backing.containsKey(key)) defValue else backing[key] as? String
        }

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            synchronized(backing) {
                val raw = if (key == null) null else backing[key] as? Set<String>
                raw?.toMutableSet() ?: defValues
            }

        override fun getInt(key: String?, defValue: Int): Int = synchronized(backing) {
            (key?.let { backing[it] } as? Int) ?: defValue
        }

        override fun getLong(key: String?, defValue: Long): Long = synchronized(backing) {
            (key?.let { backing[it] } as? Long) ?: defValue
        }

        override fun getFloat(key: String?, defValue: Float): Float = synchronized(backing) {
            (key?.let { backing[it] } as? Float) ?: defValue
        }

        override fun getBoolean(key: String?, defValue: Boolean): Boolean = synchronized(backing) {
            (key?.let { backing[it] } as? Boolean) ?: defValue
        }

        override fun contains(key: String?): Boolean = synchronized(backing) {
            key != null && backing.containsKey(key)
        }

        override fun edit(): SharedPreferences.Editor = EditorImpl()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val tombstone = Any()
            private var clearRequested = false
            private val staged = linkedMapOf<String, Any>()

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = value ?: tombstone
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = values?.toSet() ?: tombstone
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = tombstone
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearRequested = true
                staged.clear()
            }

            override fun commit(): Boolean {
                synchronized(backing) {
                    if (clearRequested) {
                        backing.clear()
                    }
                    staged.forEach { (k, v) ->
                        if (v === tombstone) backing.remove(k) else backing[k] = v
                    }
                }
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }
}

