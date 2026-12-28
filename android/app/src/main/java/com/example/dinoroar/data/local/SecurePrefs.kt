package com.example.dinoroar.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.dinoroar.media.DiagnosticLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 方案 A 三区性能与隔离首选项管理器（遵循 ADR-0003 三层存储隔离标准）。
 *
 * - **L1 设备极速明文区（[DEVICE_PLAIN_PREFS_NAME]）**：严格白名单门禁，仅存放全局服务器线路与端侧 STT 偏好，
 *   冷启动零 Keystore 阻塞；退登/换号/切服均保留，仅在主动断连时清除服务器 URL。
 * - **L3 业务非敏感明文区（[SESSION_PLAIN_PREFS_NAME]）**：存放账号、锚点、主题、蛋能量、背包及业务同步标志，
 *   消除热路径同步锁与 Keystore 竞争，退登/换号/切服整区清空。
 * - **L3 敏感凭据加密区（[SecretPrefsVault] / `dinoroar_session_secret_prefs`）**：仅加密保存 `jwt_token` 与
 *   `lock_pattern_*`，后台异步预热 + 3 秒超时/损坏自愈降级（降级时置空敏感状态引导重登，严禁明文写盘）。
 */
@Singleton
class SecurePrefs private constructor(
    private val appContext: Context?,
    private val devicePrefs: SharedPreferences,
    private val sessionPrefs: SharedPreferences,
    private val secretVault: SecretPrefsVault,
    private val pendingV0Prefs: SharedPreferences? = null,
    private val pendingV1DevicePrefs: SharedPreferences? = null,
    private val pendingV1SessionPrefs: SharedPreferences? = null
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        appContext = context.applicationContext ?: context,
        devicePrefs = (context.applicationContext ?: context)
            .getSharedPreferences(DEVICE_PLAIN_PREFS_NAME, Context.MODE_PRIVATE),
        sessionPrefs = (context.applicationContext ?: context)
            .getSharedPreferences(SESSION_PLAIN_PREFS_NAME, Context.MODE_PRIVATE),
        secretVault = SecretPrefsVault.createAndroid(context)
    )

    companion object {
        private const val TAG = "SecurePrefs"

        const val DEVICE_PLAIN_PREFS_NAME = "dinoroar_device_plain_prefs"
        const val SESSION_PLAIN_PREFS_NAME = "dinoroar_session_plain_prefs"
        const val DEVICE_PREFS_NAME = DEVICE_PLAIN_PREFS_NAME
        const val SESSION_PREFS_NAME = SESSION_PLAIN_PREFS_NAME
        const val SECRET_PREFS_NAME = SecretPrefsVault.SECRET_PREFS_NAME
        const val LEGACY_PREFS_NAME = SecurePrefsMigration.V0_LEGACY_PREFS_NAME
        const val CURRENT_PREFS_MIGRATION_VERSION = SecurePrefsMigration.TARGET_MIGRATION_VERSION

        internal const val KEY_TOKEN = SecretPrefsVault.KEY_TOKEN
        internal const val KEY_LOCK_PATTERN = SecretPrefsVault.KEY_LOCK_PATTERN
        internal const val KEY_CURRENT_USERNAME = "current_username"
        private const val KEY_NICKNAME = "nickname"
        private const val KEY_STICKER_CONFIG_CACHE = "sticker_config_cache"
        private const val KEY_ACTIVE_SERVER_ID = "active_server_id"
        private const val KEY_CACHED_ANCHOR_SERVER_ID = "cached_anchor_server_id"
        internal const val KEY_CACHED_ANCHOR_USERNAME = "cached_anchor_username"

        const val KEY_SERVER_URL = "server_url"
        const val KEY_INTRANET_URL = "intranet_url"
        const val KEY_EXTRANET_URL = "extranet_url"
        const val KEY_IS_STT_ENABLED = "is_stt_enabled"
        const val KEY_SELECTED_STT_ENGINE = "selected_stt_engine"
        const val KEY_MIGRATION_VERSION = "prefs_migration_version"

        private const val KEY_IS_CAMOUFLAGE_ENABLED = "is_camouflage_enabled"
        private const val KEY_IS_WIFI_ONLY = "is_wifi_only"
        private const val KEY_CURRENT_THEME_ID = "current_theme_id"
        private const val KEY_GLOBAL_VIDEO_QUALITY = "global_video_quality"
        private const val KEY_EGG_ENERGY = "egg_energy"
        private const val KEY_STICKER_INVENTORY = "sticker_inventory"
        private const val KEY_CANVAS_INVENTORY = "canvas_inventory"
        private const val KEY_UNLOCKED_DINOS = "unlocked_dinos"
        private const val KEY_HAS_SYNCED_STICKERS = "has_synced_stickers"
        private const val KEY_LAST_SYNCED_INVENTORY = "last_synced_inventory"
        private const val KEY_LOCK_VERSION = "lock_version"
        private const val KEY_ACTIVE_ENERGY_BOOST_JSON = "active_energy_boost_json"

        private const val DEFAULT_PATTERN = "1,2,3" // 霸王龙 -> 三角龙 -> 翼龙
        private const val DEFAULT_UNLOCKED_DINOS = "T-Rex_proud,Triceratops,Pterodactyl_happy"

        /**
         * L1 设备级首选项严格白名单：禁止写入任何账号、令牌或业务状态键。
         */
        val DEVICE_PREFS_ALLOWED_KEYS: Set<String> = setOf(
            KEY_SERVER_URL,
            KEY_INTRANET_URL,
            KEY_EXTRANET_URL,
            KEY_IS_STT_ENABLED,
            KEY_SELECTED_STT_ENGINE,
            KEY_MIGRATION_VERSION
        )

        /**
         * 纯 JVM 单元测试向后兼容工厂（默认将测试 sessionPrefs 复用为加密库模拟后端）。
         */
        internal fun createForTest(
            devicePrefs: SharedPreferences,
            sessionPrefs: SharedPreferences,
            legacyPrefs: SharedPreferences? = null
        ): SecurePrefs = createWithVaultForTest(
            devicePlainPrefs = devicePrefs,
            sessionPlainPrefs = sessionPrefs,
            secretVault = SecretPrefsVault.attachImmediateForTest(sessionPrefs),
            legacyV0Prefs = legacyPrefs
        )

        /**
         * 方案 A 专用三分区单元测试工厂，可传入独立 [SecretPrefsVault] 验证敏感/明文物理隔离与超时降级。
         */
        internal fun createWithVaultForTest(
            devicePlainPrefs: SharedPreferences,
            sessionPlainPrefs: SharedPreferences,
            secretVault: SecretPrefsVault,
            legacyV0Prefs: SharedPreferences? = null,
            v1DevicePrefs: SharedPreferences? = null,
            v1SessionPrefs: SharedPreferences? = null
        ): SecurePrefs = SecurePrefs(
            appContext = null,
            devicePrefs = devicePlainPrefs,
            sessionPrefs = sessionPlainPrefs,
            secretVault = secretVault,
            pendingV0Prefs = legacyV0Prefs,
            pendingV1DevicePrefs = v1DevicePrefs,
            pendingV1SessionPrefs = v1SessionPrefs
        )
    }

    private val warmUpScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val warmUpLock = Any()

    @Volatile
    private var warmUpJob: Job? = null

    private val _isReadyFlow = MutableStateFlow(false)
    val isReadyFlow: StateFlow<Boolean> = _isReadyFlow.asStateFlow()

    val isSecretDegradedFlow: StateFlow<Boolean> = secretVault.isDegradedFlow

    // 运行时临时跳出相机的内存锁（严禁持久化到磁盘）
    @Volatile
    var isCameraActive: Boolean = false

    @Volatile
    private var serverUrlCache: String? = devicePrefs.getString(KEY_SERVER_URL, null)

    @Volatile
    private var usernameCache: String = sessionPrefs.getString(KEY_CURRENT_USERNAME, "") ?: ""

    private val _serverUrlFlow = MutableStateFlow(serverUrlCache)
    val serverUrlFlow: StateFlow<String?> = _serverUrlFlow.asStateFlow()

    private val _currentUserIdFlow = MutableStateFlow(usernameCache)
    val currentUserIdFlow: StateFlow<String> = _currentUserIdFlow.asStateFlow()

    private val _lockPatternFlow = MutableStateFlow(DEFAULT_PATTERN)
    val lockPatternFlow: StateFlow<String> = _lockPatternFlow.asStateFlow()

    private val _eggEnergyFlow = MutableStateFlow(readEggEnergyLocked(usernameCache))
    val eggEnergyFlow: StateFlow<Int> = _eggEnergyFlow.asStateFlow()

    private val _stickerConfigCacheFlow = MutableStateFlow(
        sessionPrefs.getString(KEY_STICKER_CONFIG_CACHE, "") ?: ""
    )
    val stickerConfigCacheFlow: StateFlow<String> = _stickerConfigCacheFlow.asStateFlow()

    private val _activeEnergyBoostJsonFlow = MutableStateFlow(
        sessionPrefs.getString(userScopedKey(KEY_ACTIVE_ENERGY_BOOST_JSON, usernameCache), "") ?: ""
    )
    val activeEnergyBoostJsonFlow: StateFlow<String> = _activeEnergyBoostJsonFlow.asStateFlow()

    init {
        if (secretVault.isReadyFlow.value) {
            SecurePrefsMigration.migrateIfNeeded(
                devicePlainPrefs = devicePrefs,
                sessionPlainPrefs = sessionPrefs,
                secretVault = secretVault,
                legacyV0Prefs = pendingV0Prefs,
                v1DevicePrefs = pendingV1DevicePrefs,
                v1SessionPrefs = pendingV1SessionPrefs
            )
            refreshFlowsFromStorage()
            _isReadyFlow.value = true
        }
    }

    /**
     * 在后台 IO 线程预热敏感加密区并按需完成历史旧库迁移，支持幂等重复调用。
     */
    fun warmUpAsync(): Job {
        warmUpJob?.let { return it }
        synchronized(warmUpLock) {
            warmUpJob?.let { return it }
            val job = warmUpScope.launch {
                val t0 = System.currentTimeMillis()
                secretVault.initialize()
                if (appContext != null) {
                    SecurePrefsMigration.migrateAndroidIfNeeded(
                        context = appContext,
                        devicePlainPrefs = devicePrefs,
                        sessionPlainPrefs = sessionPrefs,
                        secretVault = secretVault
                    )
                } else {
                    SecurePrefsMigration.migrateIfNeeded(
                        devicePlainPrefs = devicePrefs,
                        sessionPlainPrefs = sessionPrefs,
                        secretVault = secretVault,
                        legacyV0Prefs = pendingV0Prefs,
                        v1DevicePrefs = pendingV1DevicePrefs,
                        v1SessionPrefs = pendingV1SessionPrefs
                    )
                }
                refreshFlowsFromStorage()
                _isReadyFlow.value = true
                DiagnosticLogger.trace(
                    TAG,
                    "首选项预热就绪 耗时 ${System.currentTimeMillis() - t0}ms degraded=${secretVault.isDegradedFlow.value}"
                )
            }
            warmUpJob = job
            return job
        }
    }

    /**
     * 挂起等待首选项预热与历史迁移完成（用于认证拦截、启动同步等后台阶段）。
     */
    suspend fun awaitReady() {
        if (_isReadyFlow.value) return
        warmUpAsync()
        _isReadyFlow.first { it }
    }

    private fun refreshFlowsFromStorage() {
        val currentServer = devicePrefs.getString(KEY_SERVER_URL, null)
        serverUrlCache = currentServer
        _serverUrlFlow.value = currentServer

        val currentUser = sessionPrefs.getString(KEY_CURRENT_USERNAME, "") ?: ""
        usernameCache = currentUser
        _currentUserIdFlow.value = currentUser

        _lockPatternFlow.value = secretVault.getLockPattern(
            scopedKey = userScopedKey(KEY_LOCK_PATTERN, currentUser),
            defaultPattern = DEFAULT_PATTERN
        )
        _eggEnergyFlow.value = readEggEnergyLocked(currentUser)
        _stickerConfigCacheFlow.value = sessionPrefs.getString(KEY_STICKER_CONFIG_CACHE, "") ?: ""
        _activeEnergyBoostJsonFlow.value = sessionPrefs.getString(userScopedKey(KEY_ACTIVE_ENERGY_BOOST_JSON, currentUser), "") ?: ""
    }

    // ==========================================
    // L1 设备级全局共享区（严禁使用 _$user 后缀）
    // ==========================================

    var serverUrl: String?
        get() = serverUrlCache ?: devicePrefs.getString(KEY_SERVER_URL, null)
        set(value) {
            serverUrlCache = value
            _serverUrlFlow.value = value
            putDeviceString(KEY_SERVER_URL, value)
        }

    var intranetUrl: String?
        get() = devicePrefs.getString(KEY_INTRANET_URL, null)
        set(value) = putDeviceString(KEY_INTRANET_URL, value)

    var extranetUrl: String?
        get() = devicePrefs.getString(KEY_EXTRANET_URL, null)
        set(value) = putDeviceString(KEY_EXTRANET_URL, value)

    var isSttEnabled: Boolean
        get() = devicePrefs.getBoolean(KEY_IS_STT_ENABLED, true)
        set(value) = putDeviceBoolean(KEY_IS_STT_ENABLED, value)

    var selectedSttEngine: String
        get() = devicePrefs.getString(KEY_SELECTED_STT_ENGINE, "server") ?: "server"
        set(value) = putDeviceString(KEY_SELECTED_STT_ENGINE, value)

    // ==========================================
    // L3 会话敏感区（委托 SecretPrefsVault 异步加密存储）
    // ==========================================

    var token: String?
        get() = secretVault.getToken()
        set(value) {
            secretVault.setToken(value, syncCommit = false)
        }

    var lockPattern: String
        get() = secretVault.getLockPattern(userScopedKey(KEY_LOCK_PATTERN, username), DEFAULT_PATTERN)
        set(value) {
            secretVault.setLockPattern(userScopedKey(KEY_LOCK_PATTERN, username), value, syncCommit = false)
            _lockPatternFlow.value = value
        }

    // ==========================================
    // L3 会话业务明文区（随退登/换号/切服清空）
    // ==========================================

    var activeServerId: String?
        get() = sessionPrefs.getString(KEY_ACTIVE_SERVER_ID, null)
        set(value) {
            sessionPrefs.edit().putString(KEY_ACTIVE_SERVER_ID, value).apply()
        }

    var cachedAnchorServerId: String?
        get() = sessionPrefs.getString(KEY_CACHED_ANCHOR_SERVER_ID, null)
        set(value) {
            sessionPrefs.edit().putString(KEY_CACHED_ANCHOR_SERVER_ID, value).apply()
        }

    var cachedAnchorUsername: String?
        get() = sessionPrefs.getString(KEY_CACHED_ANCHOR_USERNAME, null)
        set(value) {
            sessionPrefs.edit().putString(KEY_CACHED_ANCHOR_USERNAME, value).apply()
        }

    var username: String
        get() = sessionPrefs.getString(KEY_CURRENT_USERNAME, "") ?: usernameCache
        set(value) {
            usernameCache = value
            sessionPrefs.edit().putString(KEY_CURRENT_USERNAME, value).apply()
            _currentUserIdFlow.value = value
            _lockPatternFlow.value = secretVault.getLockPattern(
                scopedKey = userScopedKey(KEY_LOCK_PATTERN, value),
                defaultPattern = DEFAULT_PATTERN
            )
            _eggEnergyFlow.value = readEggEnergyLocked(value)
            _activeEnergyBoostJsonFlow.value = sessionPrefs.getString(userScopedKey(KEY_ACTIVE_ENERGY_BOOST_JSON, value), "") ?: ""
        }

    val currentUserId: String
        get() = username

    var nickname: String
        get() = sessionPrefs.getString(KEY_NICKNAME, "") ?: ""
        set(value) = sessionPrefs.edit().putString(KEY_NICKNAME, value).apply()

    var lockVersion: Int
        get() = sessionPrefs.getInt(userScopedKey(KEY_LOCK_VERSION, username), 1)
        set(value) = sessionPrefs.edit().putInt(userScopedKey(KEY_LOCK_VERSION, username), value).apply()

    fun resetLockToDefault() {
        lockPattern = DEFAULT_PATTERN
        lockVersion = 1
    }

    var isCamouflageEnabled: Boolean
        get() = sessionPrefs.getBoolean(userScopedKey(KEY_IS_CAMOUFLAGE_ENABLED, username), true)
        set(value) = sessionPrefs.edit().putBoolean(userScopedKey(KEY_IS_CAMOUFLAGE_ENABLED, username), value).apply()

    var isWifiOnlyEnabled: Boolean
        get() = sessionPrefs.getBoolean(userScopedKey(KEY_IS_WIFI_ONLY, username), true)
        set(value) = sessionPrefs.edit().putBoolean(userScopedKey(KEY_IS_WIFI_ONLY, username), value).apply()

    var currentThemeId: Int
        get() = sessionPrefs.getInt(userScopedKey(KEY_CURRENT_THEME_ID, username), 8)
        set(value) = sessionPrefs.edit().putInt(userScopedKey(KEY_CURRENT_THEME_ID, username), value).apply()

    var globalVideoQuality: String
        get() = sessionPrefs.getString(userScopedKey(KEY_GLOBAL_VIDEO_QUALITY, username), "720p") ?: "720p"
        set(value) = sessionPrefs.edit().putString(userScopedKey(KEY_GLOBAL_VIDEO_QUALITY, username), value).apply()

    var eggEnergy: Int
        get() = readEggEnergyLocked(username)
        set(value) {
            sessionPrefs.edit().putInt(userScopedKey(KEY_EGG_ENERGY, username), value).apply()
            _eggEnergyFlow.value = value
        }

    var stickerInventory: String
        get() = sessionPrefs.getString(userScopedKey(KEY_STICKER_INVENTORY, username), "") ?: ""
        set(value) = sessionPrefs.edit().putString(userScopedKey(KEY_STICKER_INVENTORY, username), value).apply()

    var canvasInventory: String
        get() = sessionPrefs.getString(userScopedKey(KEY_CANVAS_INVENTORY, username), "") ?: ""
        set(value) = sessionPrefs.edit().putString(userScopedKey(KEY_CANVAS_INVENTORY, username), value).apply()

    var stickerConfigCache: String
        get() = sessionPrefs.getString(KEY_STICKER_CONFIG_CACHE, "") ?: ""
        set(value) {
            sessionPrefs.edit().putString(KEY_STICKER_CONFIG_CACHE, value).apply()
            _stickerConfigCacheFlow.value = value
        }

    var activeEnergyBoostJson: String
        get() = sessionPrefs.getString(userScopedKey(KEY_ACTIVE_ENERGY_BOOST_JSON, username), "") ?: ""
        set(value) {
            sessionPrefs.edit().putString(userScopedKey(KEY_ACTIVE_ENERGY_BOOST_JSON, username), value).apply()
            _activeEnergyBoostJsonFlow.value = value
        }

    var unlockedDinos: String
        get() = sessionPrefs.getString(userScopedKey(KEY_UNLOCKED_DINOS, username), DEFAULT_UNLOCKED_DINOS)
            ?: DEFAULT_UNLOCKED_DINOS
        set(value) = sessionPrefs.edit().putString(userScopedKey(KEY_UNLOCKED_DINOS, username), value).apply()

    var hasSyncedStickers: Boolean
        get() = sessionPrefs.getBoolean(userScopedKey(KEY_HAS_SYNCED_STICKERS, username), false)
        set(value) = sessionPrefs.edit().putBoolean(userScopedKey(KEY_HAS_SYNCED_STICKERS, username), value).apply()

    var lastSyncedInventory: String
        get() = sessionPrefs.getString(userScopedKey(KEY_LAST_SYNCED_INVENTORY, username), "") ?: ""
        set(value) = sessionPrefs.edit().putString(userScopedKey(KEY_LAST_SYNCED_INVENTORY, username), value).apply()

    // ==========================================
    // 会话锚点与分区清理操作
    // ==========================================

    fun updateSessionAnchor(serverId: String?, username: String) {
        sessionPrefs.edit()
            .putString(KEY_ACTIVE_SERVER_ID, serverId)
            .putString(KEY_CACHED_ANCHOR_SERVER_ID, serverId)
            .putString(KEY_CACHED_ANCHOR_USERNAME, username)
            .apply()
    }

    fun hasCachedSessionAnchor(): Boolean = !cachedAnchorUsername.isNullOrBlank()

    fun clearAuthTokenOnly() {
        secretVault.clearTokenOnly()
    }

    /**
     * 同步清空 L3 业务明文区与敏感加密区，并重置内存态流；绝不触碰 L1 设备区。
     */
    fun clearSessionPrefs() {
        sessionPrefs.edit().clear().commit()
        secretVault.clearAllSecrets(syncCommit = true)
        usernameCache = ""
        _currentUserIdFlow.value = ""
        _lockPatternFlow.value = DEFAULT_PATTERN
        _eggEnergyFlow.value = 0
        _stickerConfigCacheFlow.value = ""
        _activeEnergyBoostJsonFlow.value = ""
    }

    /**
     * 仅在主动断开服务器连接时抹除 L1 中的活跃服务器地址配置，保留 STT 引擎偏好与离线模型。
     */
    fun clearActiveServerUrl() {
        devicePrefs.edit()
            .remove(KEY_SERVER_URL)
            .remove(KEY_INTRANET_URL)
            .remove(KEY_EXTRANET_URL)
            .commit()
        serverUrlCache = null
        _serverUrlFlow.value = null
    }

    fun clear() {
        clearSessionPrefs()
    }

    fun devicePrefKeys(): Set<String> = devicePrefs.all.keys.toSet()

    fun sessionPlainPrefKeys(): Set<String> = sessionPrefs.all.keys.toSet()

    fun readUserSessionString(keyPrefix: String): String =
        sessionPrefs.getString(userScopedKey(keyPrefix, username), "") ?: ""

    fun writeUserSessionString(keyPrefix: String, value: String) {
        val k = userScopedKey(keyPrefix, username)
        sessionPrefs.edit().apply { if (value.isEmpty()) remove(k) else putString(k, value) }.apply()
    }

    private fun readEggEnergyLocked(user: String): Int =
        sessionPrefs.getInt(userScopedKey(KEY_EGG_ENERGY, user), 0)

    private fun userScopedKey(prefix: String, user: String): String =
        if (user.isBlank()) prefix else "${prefix}_$user"

    private fun putDeviceString(key: String, value: String?) {
        require(key in DEVICE_PREFS_ALLOWED_KEYS) {
            "禁止向 L1 设备级白名单外写入键: $key"
        }
        val editor = devicePrefs.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        editor.apply()
    }

    private fun putDeviceBoolean(key: String, value: Boolean) {
        require(key in DEVICE_PREFS_ALLOWED_KEYS) {
            "禁止向 L1 设备级白名单外写入键: $key"
        }
        devicePrefs.edit().putBoolean(key, value).apply()
    }
}
