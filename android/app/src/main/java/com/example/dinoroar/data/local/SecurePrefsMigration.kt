package com.example.dinoroar.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.dinoroar.media.DiagnosticLogger
import java.io.File

/**
 * 首选项方案 A 升级迁移器：
 * 负责将旧版 v0（`dinoroar_secure_prefs` 单文件）及 v1（加密双文件 `dinoroar_device_prefs` / `dinoroar_session_prefs`）
 * 一次性、幂等且无损地迁移至 v2 三区布局：
 * - L1 极速明文区（`dinoroar_device_plain_prefs`）
 * - L3 非敏感业务明文区（`dinoroar_session_plain_prefs`）
 * - L3 敏感凭据加密区（`dinoroar_session_secret_prefs`，仅保留 `jwt_token` 与 `lock_pattern_*`）
 */
internal object SecurePrefsMigration {
    private const val TAG = "SecurePrefsMigration"

    const val V0_LEGACY_PREFS_NAME = "dinoroar_secure_prefs"
    const val V1_DEVICE_PREFS_NAME = "dinoroar_device_prefs"
    const val V1_SESSION_PREFS_NAME = "dinoroar_session_prefs"
    const val TARGET_MIGRATION_VERSION = 2

    private val V0_DEVICE_PREFIXES = setOf(
        SecurePrefs.KEY_SERVER_URL,
        SecurePrefs.KEY_INTRANET_URL,
        SecurePrefs.KEY_EXTRANET_URL,
        "internal_server_url",
        "external_server_url",
        SecurePrefs.KEY_IS_STT_ENABLED,
        SecurePrefs.KEY_SELECTED_STT_ENGINE
    )

    /**
     * 在后台线程检测并打开旧版加密 XML（仅当旧文件确实存在且尚未迁移至 v2 时才会触发 Keystore 解密）。
     * 若敏感加密库已处于降级态或读取旧加密库超时，立刻暂缓迁移并保留原文件以防永久丢数据。
     */
    suspend fun migrateAndroidIfNeeded(
        context: Context,
        devicePlainPrefs: SharedPreferences,
        sessionPlainPrefs: SharedPreferences,
        secretVault: SecretPrefsVault
    ) {
        if (devicePlainPrefs.getInt(SecurePrefs.KEY_MIGRATION_VERSION, 0) >= TARGET_MIGRATION_VERSION) {
            return
        }

        val v1DeviceFileExists = sharedPrefsXmlExists(context, V1_DEVICE_PREFS_NAME)
        val v1SessionFileExists = sharedPrefsXmlExists(context, V1_SESSION_PREFS_NAME)
        val v0LegacyFileExists = sharedPrefsXmlExists(context, V0_LEGACY_PREFS_NAME)

        if (!v1DeviceFileExists && !v1SessionFileExists && !v0LegacyFileExists) {
            devicePlainPrefs.edit().putInt(SecurePrefs.KEY_MIGRATION_VERSION, TARGET_MIGRATION_VERSION).apply()
            return
        }

        if (secretVault.isDegradedFlow.value) {
            DiagnosticLogger.log(
                TAG,
                "W",
                "敏感加密库当前处于降级态，暂缓旧加密分区迁移以保留原数据待下次启动重试",
                alwaysRecord = true
            )
            return
        }

        val openOutcome = SecretPrefsVault.runWithKeystoreTimeout {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val v1Device = if (v1DeviceFileExists) {
                openOldEncryptedSafely(context, masterKey, V1_DEVICE_PREFS_NAME)
            } else null
            val v1Session = if (v1SessionFileExists) {
                openOldEncryptedSafely(context, masterKey, V1_SESSION_PREFS_NAME)
            } else null
            val v0Legacy = if (v0LegacyFileExists) {
                openOldEncryptedSafely(context, masterKey, V0_LEGACY_PREFS_NAME)
            } else null
            Triple(v1Device, v1Session, v0Legacy)
        }

        if (openOutcome == null) {
            DiagnosticLogger.log(
                TAG,
                "W",
                "读取旧加密分区超过 Keystore 超时阈值，暂缓迁移并保留原数据待下次重试",
                alwaysRecord = true
            )
            return
        }

        if (openOutcome.isFailure) {
            DiagnosticLogger.log(
                TAG,
                "W",
                "初始化旧版 MasterKey 异常，暂缓迁移待下次重试: ${openOutcome.exceptionOrNull()?.message}",
                alwaysRecord = true
            )
            return
        }

        val (v1DevicePrefs, v1SessionPrefs, v0LegacyPrefs) = openOutcome.getOrThrow()

        migrateIfNeeded(
            devicePlainPrefs = devicePlainPrefs,
            sessionPlainPrefs = sessionPlainPrefs,
            secretVault = secretVault,
            legacyV0Prefs = v0LegacyPrefs,
            v1DevicePrefs = v1DevicePrefs,
            v1SessionPrefs = v1SessionPrefs
        )

        // 若旧版加密库成功打开迁移或已损坏不可读，统一移除残留文件引用避免重复探测
        if (v1DeviceFileExists) SecretPrefsVault.deleteSharedPrefsXml(context, V1_DEVICE_PREFS_NAME)
        if (v1SessionFileExists) SecretPrefsVault.deleteSharedPrefsXml(context, V1_SESSION_PREFS_NAME)
        if (v0LegacyFileExists) SecretPrefsVault.deleteSharedPrefsXml(context, V0_LEGACY_PREFS_NAME)
    }

    /**
     * 纯 SharedPreferences 迁移内核，可直接由 JVM 单元测试验证幂等性与无损性。
     */
    fun migrateIfNeeded(
        devicePlainPrefs: SharedPreferences,
        sessionPlainPrefs: SharedPreferences,
        secretVault: SecretPrefsVault,
        legacyV0Prefs: SharedPreferences? = null,
        v1DevicePrefs: SharedPreferences? = null,
        v1SessionPrefs: SharedPreferences? = null
    ) {
        if (devicePlainPrefs.getInt(SecurePrefs.KEY_MIGRATION_VERSION, 0) >= TARGET_MIGRATION_VERSION) {
            return
        }

        val v1DeviceAll = runCatching { v1DevicePrefs?.all.orEmpty() }.getOrDefault(emptyMap())
        val v1SessionAll = runCatching { v1SessionPrefs?.all.orEmpty() }.getOrDefault(emptyMap())
        val legacyV0All = runCatching { legacyV0Prefs?.all.orEmpty() }.getOrDefault(emptyMap())

        val deviceEditor = devicePlainPrefs.edit()
        val sessionEditor = sessionPlainPrefs.edit()

        if (v1DeviceAll.isNotEmpty() || v1SessionAll.isNotEmpty()) {
            copyAllowedDeviceKeys(v1DeviceAll, devicePlainPrefs, deviceEditor)
            val activeUser = (v1SessionAll[SecurePrefs.KEY_CURRENT_USERNAME] as? String).orEmpty()
            v1SessionAll.forEach { (key, value) ->
                routeSessionEntry(key, value, sessionPlainPrefs, sessionEditor, secretVault)
            }
            backfillCachedAnchorUser(activeUser, v1SessionAll, sessionPlainPrefs, sessionEditor)
        } else if (legacyV0All.isNotEmpty()) {
            val activeUser = (legacyV0All[SecurePrefs.KEY_CURRENT_USERNAME] as? String).orEmpty()
            copyV0DeviceKeys(legacyV0All, activeUser, devicePlainPrefs, deviceEditor)
            legacyV0All.forEach { (key, value) ->
                if (!isV0DeviceKey(key)) {
                    routeSessionEntry(key, value, sessionPlainPrefs, sessionEditor, secretVault)
                }
            }
            backfillCachedAnchorUser(activeUser, legacyV0All, sessionPlainPrefs, sessionEditor)
        }

        deviceEditor.putInt(SecurePrefs.KEY_MIGRATION_VERSION, TARGET_MIGRATION_VERSION).commit()
        sessionEditor.commit()

        v1DevicePrefs?.let { runCatching { it.edit().clear().commit() } }
        v1SessionPrefs?.let { runCatching { it.edit().clear().commit() } }
        legacyV0Prefs?.let { runCatching { it.edit().clear().commit() } }

        DiagnosticLogger.trace(
            TAG,
            "首选项方案 A 迁移完成 v1Device=${v1DeviceAll.size} v1Session=${v1SessionAll.size} v0=${legacyV0All.size}"
        )
    }

    private fun openOldEncryptedSafely(
        context: Context,
        masterKey: MasterKey,
        prefsName: String
    ): SharedPreferences? {
        return runCatching {
            EncryptedSharedPreferences.create(
                context,
                prefsName,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            ).also { it.all }
        }.onFailure { err ->
            DiagnosticLogger.log(
                TAG,
                "W",
                "读取旧加密分区 $prefsName 失败，已跳过损坏源: ${err.javaClass.simpleName}",
                alwaysRecord = true
            )
        }.getOrNull()
    }

    private fun sharedPrefsXmlExists(context: Context, prefsName: String): Boolean {
        val xmlFile = File(context.applicationInfo.dataDir, "shared_prefs/$prefsName.xml")
        return xmlFile.exists()
    }

    private fun copyAllowedDeviceKeys(
        source: Map<String, *>,
        targetPrefs: SharedPreferences,
        editor: SharedPreferences.Editor
    ) {
        source.forEach { (key, value) ->
            if (key == SecurePrefs.KEY_MIGRATION_VERSION) return@forEach
            if (key in SecurePrefs.DEVICE_PREFS_ALLOWED_KEYS && !targetPrefs.contains(key)) {
                putGenericPrefValue(editor, key, value)
            }
        }
    }

    private fun copyV0DeviceKeys(
        legacyAll: Map<String, *>,
        activeUser: String,
        targetPrefs: SharedPreferences,
        editor: SharedPreferences.Editor
    ) {
        if (!targetPrefs.contains(SecurePrefs.KEY_SERVER_URL)) {
            pickLegacyString(legacyAll, SecurePrefs.KEY_SERVER_URL, activeUser)?.let {
                editor.putString(SecurePrefs.KEY_SERVER_URL, it)
            }
        }
        if (!targetPrefs.contains(SecurePrefs.KEY_INTRANET_URL)) {
            pickLegacyString(legacyAll, SecurePrefs.KEY_INTRANET_URL, activeUser)?.let {
                editor.putString(SecurePrefs.KEY_INTRANET_URL, it)
            }
        }
        if (!targetPrefs.contains(SecurePrefs.KEY_EXTRANET_URL)) {
            pickLegacyString(legacyAll, SecurePrefs.KEY_EXTRANET_URL, activeUser)?.let {
                editor.putString(SecurePrefs.KEY_EXTRANET_URL, it)
            }
        }
        if (!targetPrefs.contains(SecurePrefs.KEY_IS_STT_ENABLED)) {
            pickLegacyBoolean(legacyAll, SecurePrefs.KEY_IS_STT_ENABLED, activeUser)?.let {
                editor.putBoolean(SecurePrefs.KEY_IS_STT_ENABLED, it)
            }
        }
        if (!targetPrefs.contains(SecurePrefs.KEY_SELECTED_STT_ENGINE)) {
            pickLegacyString(legacyAll, SecurePrefs.KEY_SELECTED_STT_ENGINE, activeUser)?.let {
                editor.putString(SecurePrefs.KEY_SELECTED_STT_ENGINE, it)
            }
        }
    }

    private fun routeSessionEntry(
        key: String,
        value: Any?,
        sessionPlainPrefs: SharedPreferences,
        sessionEditor: SharedPreferences.Editor,
        secretVault: SecretPrefsVault
    ) {
        if (SecretPrefsVault.isSensitiveKey(key)) {
            val strVal = value as? String ?: return
            if (key == SecretPrefsVault.KEY_TOKEN) {
                if (!secretVault.hasKey(key)) {
                    secretVault.setToken(strVal, syncCommit = true)
                }
            } else if (!secretVault.hasKey(key)) {
                secretVault.setLockPattern(key, strVal, syncCommit = true)
            }
            return
        }
        if (!sessionPlainPrefs.contains(key)) {
            putGenericPrefValue(sessionEditor, key, value)
        }
    }

    private fun backfillCachedAnchorUser(
        activeUser: String,
        sourceAll: Map<String, *>,
        sessionPlainPrefs: SharedPreferences,
        sessionEditor: SharedPreferences.Editor
    ) {
        if (
            activeUser.isNotBlank() &&
            !sessionPlainPrefs.contains(SecurePrefs.KEY_CACHED_ANCHOR_USERNAME) &&
            !sourceAll.containsKey(SecurePrefs.KEY_CACHED_ANCHOR_USERNAME)
        ) {
            sessionEditor.putString(SecurePrefs.KEY_CACHED_ANCHOR_USERNAME, activeUser)
        }
    }

    private fun isV0DeviceKey(key: String): Boolean =
        V0_DEVICE_PREFIXES.any { prefix -> key == prefix || key.startsWith("${prefix}_") }

    private fun pickLegacyString(legacyAll: Map<String, *>, prefix: String, activeUser: String): String? {
        if (activeUser.isNotBlank()) {
            (legacyAll["${prefix}_$activeUser"] as? String)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        (legacyAll[prefix] as? String)?.takeIf { it.isNotBlank() }?.let { return it }
        return legacyAll.entries
            .firstOrNull { (k, v) -> k.startsWith("${prefix}_") && v is String && v.isNotBlank() }
            ?.value as? String
    }

    private fun pickLegacyBoolean(legacyAll: Map<String, *>, prefix: String, activeUser: String): Boolean? {
        if (activeUser.isNotBlank()) {
            (legacyAll["${prefix}_$activeUser"] as? Boolean)?.let { return it }
        }
        (legacyAll[prefix] as? Boolean)?.let { return it }
        return legacyAll.entries
            .firstOrNull { (k, v) -> k.startsWith("${prefix}_") && v is Boolean }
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
