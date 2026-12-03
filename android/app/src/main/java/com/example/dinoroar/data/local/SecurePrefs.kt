package com.example.dinoroar.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 双分区加密首选项管理器（遵循 ADR-0003 三层存储隔离标准）。
 *
 * - L1 设备级持久区（[DEVICE_PREFS_NAME]）：严格白名单门禁，仅存放全局服务器线路与端侧 STT 偏好，
 *   退登、换号、切服均不整文件删除；仅在主动断开服务器连接时按需清理服务器 URL。
 * - L3 会话隔离区（[SESSION_PREFS_NAME]）：存放鉴权令牌、账号与服务器指纹锚点、背包、蛋能量、
 *   锁屏/主题设置及未来新商城业务键值；退登/换号/切服一键整文件清空，杜绝跨账号或跨服串库。
 */
@Singleton
class SecurePrefs private constructor(
    private val devicePrefs: SharedPreferences,
    private val sessionPrefs: SharedPreferences,
    legacyPrefs: SharedPreferences?
) {
    private constructor(bundle: PartitionedPrefs) : this(
        devicePrefs = bundle.devicePrefs,
        sessionPrefs = bundle.sessionPrefs,
        legacyPrefs = bundle.legacyPrefs
    )

    @Inject
    constructor(@ApplicationContext context: Context) : this(openPartitionedPrefs(context))

    private class PartitionedPrefs(
        val devicePrefs: SharedPreferences,
        val sessionPrefs: SharedPreferences,
        val legacyPrefs: SharedPreferences?
    )

    companion object {
        const val DEVICE_PREFS_NAME = "dinoroar_device_prefs"
        const val SESSION_PREFS_NAME = "dinoroar_session_prefs"
        const val LEGACY_PREFS_NAME = "dinoroar_secure_prefs"
        const val CURRENT_PREFS_MIGRATION_VERSION = 1

        private const val KEY_TOKEN = "jwt_token"
        private const val KEY_CURRENT_USERNAME = "current_username"
        private const val KEY_NICKNAME = "nickname"
        private const val KEY_STICKER_CONFIG_CACHE = "sticker_config_cache"
        private const val KEY_ACTIVE_SERVER_ID = "active_server_id"
        private const val KEY_CACHED_ANCHOR_SERVER_ID = "cached_anchor_server_id"
        private const val KEY_CACHED_ANCHOR_USERNAME = "cached_anchor_username"

        const val KEY_SERVER_URL = "server_url"
        const val KEY_INTRANET_URL = "intranet_url"
        const val KEY_EXTRANET_URL = "extranet_url"
        const val KEY_IS_STT_ENABLED = "is_stt_enabled"
        const val KEY_SELECTED_STT_ENGINE = "selected_stt_engine"
        const val KEY_MIGRATION_VERSION = "prefs_migration_version"

        private const val KEY_LOCK_PATTERN = "lock_pattern"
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

        private const val DEFAULT_PATTERN = "1,2,3" // 霸王龙 -> 三角龙 -> 翼龙
        private const val DEFAULT_UNLOCKED_DINOS = "T-Rex_proud,Triceratops,Pterodactyl_happy"

        private val LEGACY_DEVICE_PREFIXES = setOf(
            KEY_SERVER_URL,
            KEY_INTRANET_URL,
            KEY_EXTRANET_URL,
            "internal_server_url",
            "external_server_url",
            KEY_IS_STT_ENABLED,
            KEY_SELECTED_STT_ENGINE
        )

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

        private fun createEncryptedPrefs(
            context: Context,
            masterKey: MasterKey,
            prefsName: String
        ): SharedPreferences {
            return EncryptedSharedPreferences.create(
                context,
                prefsName,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        private fun openPartitionedPrefs(context: Context): PartitionedPrefs {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val devicePrefs = createEncryptedPrefs(context, masterKey, DEVICE_PREFS_NAME)
            val sessionPrefs = createEncryptedPrefs(context, masterKey, SESSION_PREFS_NAME)
            val needsMigration = devicePrefs.getInt(KEY_MIGRATION_VERSION, 0) < CURRENT_PREFS_MIGRATION_VERSION
            val legacyXml = File(context.applicationInfo.dataDir, "shared_prefs/$LEGACY_PREFS_NAME.xml")
            val legacyPrefs = if (needsMigration && legacyXml.exists()) {
                createEncryptedPrefs(context, masterKey, LEGACY_PREFS_NAME)
            } else {
                null
            }
            return PartitionedPrefs(devicePrefs, sessionPrefs, legacyPrefs)
        }

        /**
         * 纯 JVM 单元测试专用构造工厂，无需依赖 Android Keystore。
         */
        internal fun createForTest(
            devicePrefs: SharedPreferences,
            sessionPrefs: SharedPreferences,
            legacyPrefs: SharedPreferences? = null
        ): SecurePrefs = SecurePrefs(devicePrefs, sessionPrefs, legacyPrefs)
    }

    init {
        migrateFromLegacyIfNeeded(legacyPrefs)
    }

    // 运行时临时跳出相机的内存锁（严禁持久化到磁盘）
    @Volatile
    var isCameraActive: Boolean = false

    // ==========================================
    // L1 设备级全局共享区（严禁使用 _$user 后缀）
    // ==========================================

    private val _serverUrlFlow = MutableStateFlow(devicePrefs.getString(KEY_SERVER_URL, null))
    val serverUrlFlow: StateFlow<String?> = _serverUrlFlow.asStateFlow()

    var serverUrl: String?
        get() = devicePrefs.getString(KEY_SERVER_URL, null)
        set(value) {
            putDeviceString(KEY_SERVER_URL, value, syncCommit = true)
            _serverUrlFlow.value = value
        }

    var intranetUrl: String?
        get() = devicePrefs.getString(KEY_INTRANET_URL, null)
        set(value) = putDeviceString(KEY_INTRANET_URL, value, syncCommit = false)

    var extranetUrl: String?
        get() = devicePrefs.getString(KEY_EXTRANET_URL, null)
        set(value) = putDeviceString(KEY_EXTRANET_URL, value, syncCommit = false)

    var isSttEnabled: Boolean
        get() = devicePrefs.getBoolean(KEY_IS_STT_ENABLED, true)
        set(value) = putDeviceBoolean(KEY_IS_STT_ENABLED, value)

    var selectedSttEngine: String
        get() = devicePrefs.getString(KEY_SELECTED_STT_ENGINE, "server") ?: "server"
        set(value) = putDeviceString(KEY_SELECTED_STT_ENGINE, value, syncCommit = false)

    // ==========================================
    // L3 会话与业务隔离区（随退登/换号/切服整文件清空）
    // ==========================================

    var token: String?
        get() = sessionPrefs.getString(KEY_TOKEN, null)
        set(value) {
            sessionPrefs.edit().putString(KEY_TOKEN, value).commit()
        }

    var activeServerId: String?
        get() = sessionPrefs.getString(KEY_ACTIVE_SERVER_ID, null)
        set(value) {
            sessionPrefs.edit().putString(KEY_ACTIVE_SERVER_ID, value).commit()
        }

    var cachedAnchorServerId: String?
        get() = sessionPrefs.getString(KEY_CACHED_ANCHOR_SERVER_ID, null)
        set(value) {
            sessionPrefs.edit().putString(KEY_CACHED_ANCHOR_SERVER_ID, value).commit()
        }

    var cachedAnchorUsername: String?
        get() = sessionPrefs.getString(KEY_CACHED_ANCHOR_USERNAME, null)
        set(value) {
            sessionPrefs.edit().putString(KEY_CACHED_ANCHOR_USERNAME, value).commit()
        }

    private val _currentUserIdFlow = MutableStateFlow(username)
    val currentUserIdFlow: StateFlow<String> = _currentUserIdFlow.asStateFlow()

    var username: String
        get() = sessionPrefs.getString(KEY_CURRENT_USERNAME, "") ?: ""
        set(value) {
            sessionPrefs.edit().putString(KEY_CURRENT_USERNAME, value).commit()
            _currentUserIdFlow.value = value
            _lockPatternFlow.value = lockPattern
        }

    val currentUserId: String
        get() = username

    var nickname: String
        get() = sessionPrefs.getString(KEY_NICKNAME, "") ?: ""
        set(value) = sessionPrefs.edit().putString(KEY_NICKNAME, value).apply()

    private val _lockPatternFlow = MutableStateFlow(
        run {
            val user = sessionPrefs.getString(KEY_CURRENT_USERNAME, "") ?: ""
            val key = userScopedKey(KEY_LOCK_PATTERN, user)
            sessionPrefs.getString(key, DEFAULT_PATTERN) ?: DEFAULT_PATTERN
        }
    )
    val lockPatternFlow: StateFlow<String> = _lockPatternFlow.asStateFlow()

    var lockPattern: String
        get() = sessionPrefs.getString(userScopedKey(KEY_LOCK_PATTERN, username), DEFAULT_PATTERN)
            ?: DEFAULT_PATTERN
        set(value) {
            sessionPrefs.edit().putString(userScopedKey(KEY_LOCK_PATTERN, username), value).apply()
            _lockPatternFlow.value = value
        }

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
        get() = sessionPrefs.getInt(userScopedKey(KEY_EGG_ENERGY, username), 0)
        set(value) = sessionPrefs.edit().putInt(userScopedKey(KEY_EGG_ENERGY, username), value).apply()

    var stickerInventory: String
        get() = sessionPrefs.getString(userScopedKey(KEY_STICKER_INVENTORY, username), "") ?: ""
        set(value) = sessionPrefs.edit().putString(userScopedKey(KEY_STICKER_INVENTORY, username), value).apply()

    var canvasInventory: String
        get() = sessionPrefs.getString(userScopedKey(KEY_CANVAS_INVENTORY, username), "") ?: ""
        set(value) = sessionPrefs.edit().putString(userScopedKey(KEY_CANVAS_INVENTORY, username), value).apply()

    private val _stickerConfigCacheFlow = MutableStateFlow(
        sessionPrefs.getString(KEY_STICKER_CONFIG_CACHE, "") ?: ""
    )
    val stickerConfigCacheFlow: StateFlow<String> = _stickerConfigCacheFlow.asStateFlow()

    var stickerConfigCache: String
        get() = sessionPrefs.getString(KEY_STICKER_CONFIG_CACHE, "") ?: ""
        set(value) {
            sessionPrefs.edit().putString(KEY_STICKER_CONFIG_CACHE, value).apply()
            _stickerConfigCacheFlow.value = value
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

    /**
     * 更新当前已认证会话归属锚点，供 401 重登及换号/切服检测比对。
     */
    fun updateSessionAnchor(serverId: String?, username: String) {
        sessionPrefs.edit()
            .putString(KEY_ACTIVE_SERVER_ID, serverId)
            .putString(KEY_CACHED_ANCHOR_SERVER_ID, serverId)
            .putString(KEY_CACHED_ANCHOR_USERNAME, username)
            .commit()
    }

    /**
     * 判断本地是否仍保有 401 超时重登前的上一任会话锚点。
     */
    fun hasCachedSessionAnchor(): Boolean = !cachedAnchorUsername.isNullOrBlank()

    /**
     * 仅清除失效鉴权令牌，保留服务器锚点、用户名与未同步本地数据以等待同账号重登恢复。
     */
    fun clearAuthTokenOnly() {
        sessionPrefs.edit().remove(KEY_TOKEN).commit()
    }

    /**
     * 整文件同步清空 L3 会话分区，同时刷新内存观察流；绝对不触碰 L1 设备区。
     */
    fun clearSessionPrefs() {
        sessionPrefs.edit().clear().commit()
        _currentUserIdFlow.value = ""
        _lockPatternFlow.value = DEFAULT_PATTERN
        _stickerConfigCacheFlow.value = ""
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
        _serverUrlFlow.value = null
    }

    /**
     * 向后兼容默认清理入口：仅清理 L3 会话区。
     */
    fun clear() {
        clearSessionPrefs()
    }

    /**
     * 暴露当前 L1 分区的全部键名，供单元测试与存储守卫门禁校验。
     */
    fun devicePrefKeys(): Set<String> = devicePrefs.all.keys.toSet()

    private fun userScopedKey(prefix: String, user: String): String =
        if (user.isBlank()) prefix else "${prefix}_$user"

    private fun putDeviceString(key: String, value: String?, syncCommit: Boolean) {
        require(key in DEVICE_PREFS_ALLOWED_KEYS) {
            "禁止向 L1 设备级白名单外写入键: $key"
        }
        val editor = devicePrefs.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        if (syncCommit) editor.commit() else editor.apply()
    }

    private fun putDeviceBoolean(key: String, value: Boolean) {
        require(key in DEVICE_PREFS_ALLOWED_KEYS) {
            "禁止向 L1 设备级白名单外写入键: $key"
        }
        devicePrefs.edit().putBoolean(key, value).apply()
    }

    /**
     * 从旧版单文件 `dinoroar_secure_prefs` 执行一次性、幂等且无损的分区迁移。
     */
    private fun migrateFromLegacyIfNeeded(legacyPrefs: SharedPreferences?) {
        if (devicePrefs.getInt(KEY_MIGRATION_VERSION, 0) >= CURRENT_PREFS_MIGRATION_VERSION) {
            return
        }

        val legacyAll = legacyPrefs?.all.orEmpty()
        val deviceEditor = devicePrefs.edit()
        if (legacyAll.isNotEmpty()) {
            val activeUser = (legacyAll[KEY_CURRENT_USERNAME] as? String).orEmpty()

            if (!devicePrefs.contains(KEY_SERVER_URL)) {
                pickLegacyString(legacyAll, KEY_SERVER_URL, activeUser)?.let {
                    deviceEditor.putString(KEY_SERVER_URL, it)
                }
            }
            if (!devicePrefs.contains(KEY_INTRANET_URL)) {
                pickLegacyString(legacyAll, KEY_INTRANET_URL, activeUser)?.let {
                    deviceEditor.putString(KEY_INTRANET_URL, it)
                }
            }
            if (!devicePrefs.contains(KEY_EXTRANET_URL)) {
                pickLegacyString(legacyAll, KEY_EXTRANET_URL, activeUser)?.let {
                    deviceEditor.putString(KEY_EXTRANET_URL, it)
                }
            }
            if (!devicePrefs.contains(KEY_IS_STT_ENABLED)) {
                pickLegacyBoolean(legacyAll, KEY_IS_STT_ENABLED, activeUser)?.let {
                    deviceEditor.putBoolean(KEY_IS_STT_ENABLED, it)
                }
            }
            if (!devicePrefs.contains(KEY_SELECTED_STT_ENGINE)) {
                pickLegacyString(legacyAll, KEY_SELECTED_STT_ENGINE, activeUser)?.let {
                    deviceEditor.putString(KEY_SELECTED_STT_ENGINE, it)
                }
            }

            val sessionEditor = sessionPrefs.edit()
            legacyAll.forEach { (key, value) ->
                if (isLegacyDeviceKey(key) || sessionPrefs.contains(key)) return@forEach
                putGenericPrefValue(sessionEditor, key, value)
            }
            if (
                activeUser.isNotBlank() &&
                !sessionPrefs.contains(KEY_CACHED_ANCHOR_USERNAME) &&
                !legacyAll.containsKey(KEY_CACHED_ANCHOR_USERNAME)
            ) {
                sessionEditor.putString(KEY_CACHED_ANCHOR_USERNAME, activeUser)
            }
            sessionEditor.commit()
        }

        deviceEditor.putInt(KEY_MIGRATION_VERSION, CURRENT_PREFS_MIGRATION_VERSION).commit()
        legacyPrefs?.edit()?.clear()?.commit()
    }

    private fun isLegacyDeviceKey(key: String): Boolean {
        return LEGACY_DEVICE_PREFIXES.any { prefix ->
            key == prefix || key.startsWith("${prefix}_")
        }
    }

    private fun pickLegacyString(
        legacyAll: Map<String, *>,
        prefix: String,
        activeUser: String
    ): String? {
        if (activeUser.isNotBlank()) {
            val userSpecific = (legacyAll["${prefix}_$activeUser"] as? String)?.takeIf { it.isNotBlank() }
            if (userSpecific != null) return userSpecific
        }
        val plain = (legacyAll[prefix] as? String)?.takeIf { it.isNotBlank() }
        if (plain != null) return plain
        return legacyAll.entries
            .firstOrNull { (key, value) ->
                key.startsWith("${prefix}_") && value is String && value.isNotBlank()
            }
            ?.value as? String
    }

    private fun pickLegacyBoolean(
        legacyAll: Map<String, *>,
        prefix: String,
        activeUser: String
    ): Boolean? {
        if (activeUser.isNotBlank()) {
            (legacyAll["${prefix}_$activeUser"] as? Boolean)?.let { return it }
        }
        (legacyAll[prefix] as? Boolean)?.let { return it }
        return legacyAll.entries
            .firstOrNull { (key, value) -> key.startsWith("${prefix}_") && value is Boolean }
            ?.value as? Boolean
    }

    @Suppress("UNCHECKED_CAST")
    private fun putGenericPrefValue(editor: SharedPreferences.Editor, key: String, value: Any?) {
        when (value) {
            is String -> editor.putString(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Set<*> -> editor.putStringSet(key, value as Set<String>)
        }
    }
}
