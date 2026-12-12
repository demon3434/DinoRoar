package com.example.dinoroar.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.dinoroar.media.DiagnosticLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 敏感加密区 [SecretPrefsVault] 的后台初始化结果。
 */
sealed class SecretVaultInitResult {
    data class Ready(
        val prefs: SharedPreferences,
        val recoveredFromCorruption: Boolean = false
    ) : SecretVaultInitResult()

    data class Degraded(
        val reason: String,
        val error: Throwable? = null
    ) : SecretVaultInitResult()
}

/**
 * 方案 A 敏感凭据加密保险库（仅存取 `jwt_token` 与 `lock_pattern_*`）。
 *
 * 设计要点：
 * 1. 所有 Keystore / [EncryptedSharedPreferences] 初始化严格在单后台工作线程异步执行，禁止阻塞主线程。
 * 2. 挂载 [DEFAULT_KEYSTORE_TIMEOUT_MS]（3 秒）看门狗：若系统 Keystore 服务卡死超时，立刻返回 [SecretVaultInitResult.Degraded]
 *    并置空敏感态引导安全重登，绝不无限挂起应用冷启动，也绝不降级写回明文。
 * 3. 若发生 `AEADBadTagException` 或 `KeyStoreException` 解密损坏，自动删除损坏密文并重建一次；若仍失败则安全降级。
 */
class SecretPrefsVault private constructor(
    private val timeoutMs: Long,
    private val prefsOpener: () -> SecretVaultInitResult,
    immediatePrefs: SharedPreferences? = null
) {
    private val _isReady = MutableStateFlow(immediatePrefs != null)
    val isReadyFlow: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isDegraded = MutableStateFlow(false)
    val isDegradedFlow: StateFlow<Boolean> = _isDegraded.asStateFlow()

    @Volatile
    private var backingPrefs: SharedPreferences? = immediatePrefs

    @Volatile
    private var inMemoryTokenFallback: String? = null

    @Volatile
    private var tokenLoaded: Boolean = false

    private val isImmediateMode: Boolean = immediatePrefs != null
    private val inMemoryLockPatternFallback = HashMap<String, String>()
    private val initGuardLock = Any()

    @Volatile
    private var lastInitResult: SecretVaultInitResult? =
        immediatePrefs?.let { SecretVaultInitResult.Ready(it) }

    companion object {
        private const val TAG = "SecretPrefsVault"
        const val SECRET_PREFS_NAME = "dinoroar_session_secret_prefs"
        const val DEFAULT_KEYSTORE_TIMEOUT_MS = 3000L

        const val KEY_TOKEN = "jwt_token"
        const val KEY_LOCK_PATTERN = "lock_pattern"

        private val keystoreExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "dinoroar-keystore-init").apply {
                isDaemon = true
            }
        }

        /**
         * 在专用 Keystore 后台线程中带超时保护执行阻塞操作，超时返回 `null` 并取消 Future。
         */
        internal suspend fun <T> runWithKeystoreTimeout(
            timeoutMs: Long = DEFAULT_KEYSTORE_TIMEOUT_MS,
            block: () -> T
        ): Result<T>? {
            val deferred = CompletableDeferred<Result<T>>()
            val completed = AtomicBoolean(false)
            val future = runCatching {
                keystoreExecutor.submit {
                    val outcome = runCatching { block() }
                    if (completed.compareAndSet(false, true)) {
                        deferred.complete(outcome)
                    }
                }
            }.getOrElse { submitErr ->
                return Result.failure(submitErr)
            }

            val timed = withTimeoutOrNull(timeoutMs.coerceAtLeast(50L)) {
                deferred.await()
            }
            if (timed == null) {
                completed.set(true)
                runCatching { future.cancel(true) }
                return null
            }
            return timed
        }

        fun isSensitiveKey(key: String): Boolean =
            key == KEY_TOKEN || key == KEY_LOCK_PATTERN || key.startsWith("${KEY_LOCK_PATTERN}_")

        fun createAndroid(
            context: Context,
            timeoutMs: Long = DEFAULT_KEYSTORE_TIMEOUT_MS
        ): SecretPrefsVault {
            val appContext = context.applicationContext ?: context
            return SecretPrefsVault(
                timeoutMs = timeoutMs,
                prefsOpener = { openAndroidEncryptedVaultWithSelfHeal(appContext) }
            )
        }

        internal fun attachImmediateForTest(prefs: SharedPreferences): SecretPrefsVault =
            SecretPrefsVault(
                timeoutMs = DEFAULT_KEYSTORE_TIMEOUT_MS,
                prefsOpener = { SecretVaultInitResult.Ready(prefs) },
                immediatePrefs = prefs
            )

        internal fun createForTest(
            timeoutMs: Long = DEFAULT_KEYSTORE_TIMEOUT_MS,
            opener: () -> SharedPreferences
        ): SecretPrefsVault = SecretPrefsVault(
            timeoutMs = timeoutMs,
            prefsOpener = {
                try {
                    SecretVaultInitResult.Ready(opener())
                } catch (e: Throwable) {
                    SecretVaultInitResult.Degraded(reason = e.message ?: "test_error", error = e)
                }
            }
        )

        private fun openAndroidEncryptedVaultWithSelfHeal(context: Context): SecretVaultInitResult {
            val firstError: Throwable = try {
                val prefs = createEncryptedPrefsAndVerify(context)
                return SecretVaultInitResult.Ready(prefs = prefs, recoveredFromCorruption = false)
            } catch (t: Throwable) {
                t
            }

            DiagnosticLogger.log(
                TAG,
                "W",
                "加密敏感库初次加载失败，尝试清理损坏密文自愈重建: ${firstError.javaClass.simpleName}: ${firstError.message}",
                alwaysRecord = true
            )
            deleteSharedPrefsXml(context, SECRET_PREFS_NAME)

            return try {
                val recovered = createEncryptedPrefsAndVerify(context)
                DiagnosticLogger.trace(TAG, "加密敏感库自愈重建成功，将引导用户重新登录")
                SecretVaultInitResult.Ready(prefs = recovered, recoveredFromCorruption = true)
            } catch (secondError: Throwable) {
                DiagnosticLogger.log(
                    TAG,
                    "E",
                    "加密敏感库重建失败，进入内存安全降级模式（不落盘明文凭据）",
                    secondError
                )
                SecretVaultInitResult.Degraded(
                    reason = "rebuild_failed:${secondError.javaClass.simpleName}",
                    error = secondError
                )
            }
        }

        private fun createEncryptedPrefsAndVerify(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val prefs = EncryptedSharedPreferences.create(
                context,
                SECRET_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            // 触发一次真实解密探测，确保坏密钥或损坏条目当场暴露并进入自愈链路
            prefs.getString(KEY_TOKEN, null)
            return prefs
        }

        internal fun deleteSharedPrefsXml(context: Context, prefsName: String) {
            runCatching {
                val xmlFile = File(context.applicationInfo.dataDir, "shared_prefs/$prefsName.xml")
                if (xmlFile.exists()) {
                    xmlFile.delete()
                }
                val bakFile = File(context.applicationInfo.dataDir, "shared_prefs/$prefsName.xml.bak")
                if (bakFile.exists()) {
                    bakFile.delete()
                }
            }
        }
    }

    /**
     * 在后台线程初始化加密保险库，超时 [timeoutMs] 毫秒后自动降级，绝不长期阻塞冷启动。
     */
    suspend fun initialize(): SecretVaultInitResult {
        lastInitResult?.let { return it }

        val t0 = System.currentTimeMillis()
        val timedOutcome = runWithKeystoreTimeout(timeoutMs) {
            prefsOpener()
        }

        val finalResult = when {
            timedOutcome == null -> {
                DiagnosticLogger.log(
                    TAG,
                    "E",
                    "Keystore 敏感库初始化超过 ${timeoutMs}ms 看门狗超时，已降级为空敏感态引导重登",
                    alwaysRecord = true
                )
                SecretVaultInitResult.Degraded(reason = "keystore_timeout_${timeoutMs}ms")
            }
            timedOutcome.isSuccess -> timedOutcome.getOrThrow()
            else -> {
                val err = timedOutcome.exceptionOrNull()
                SecretVaultInitResult.Degraded(
                    reason = err?.javaClass?.simpleName ?: "keystore_error",
                    error = err
                )
            }
        }

        applyResult(finalResult, System.currentTimeMillis() - t0)
        return finalResult
    }

    private fun applyResult(result: SecretVaultInitResult, costMs: Long) {
        synchronized(initGuardLock) {
            if (lastInitResult != null) return
            lastInitResult = result
            when (result) {
                is SecretVaultInitResult.Ready -> {
                    backingPrefs = result.prefs
                    inMemoryTokenFallback = runCatching {
                        result.prefs.getString(KEY_TOKEN, null)
                    }.getOrNull()
                    tokenLoaded = true
                    _isDegraded.value = false
                    DiagnosticLogger.trace(
                        TAG,
                        "敏感加密库预热完成 耗时 ${costMs}ms recovered=${result.recoveredFromCorruption}"
                    )
                }
                is SecretVaultInitResult.Degraded -> {
                    backingPrefs = null
                    inMemoryTokenFallback = null
                    tokenLoaded = true
                    synchronized(inMemoryLockPatternFallback) {
                        inMemoryLockPatternFallback.clear()
                    }
                    _isDegraded.value = true
                }
            }
            _isReady.value = true
        }
    }

    fun hasKey(key: String): Boolean = backingPrefs?.contains(key) == true

    fun getToken(): String? {
        if (isImmediateMode) {
            return backingPrefs?.let { runCatching { it.getString(KEY_TOKEN, null) }.getOrNull() }
                ?: inMemoryTokenFallback
        }
        if (tokenLoaded || backingPrefs == null) return inMemoryTokenFallback
        val prefs = backingPrefs ?: return inMemoryTokenFallback
        val value = runCatching { prefs.getString(KEY_TOKEN, null) }.getOrNull()
        inMemoryTokenFallback = value
        tokenLoaded = true
        return value
    }

    fun setToken(value: String?, syncCommit: Boolean = false) {
        inMemoryTokenFallback = value
        tokenLoaded = true
        val prefs = backingPrefs ?: return
        runCatching {
            val editor = prefs.edit()
            if (value == null) editor.remove(KEY_TOKEN) else editor.putString(KEY_TOKEN, value)
            if (syncCommit) editor.commit() else editor.apply()
        }
    }

    fun clearTokenOnly() {
        inMemoryTokenFallback = null
        tokenLoaded = true
        val prefs = backingPrefs ?: return
        runCatching {
            prefs.edit().remove(KEY_TOKEN).apply()
        }
    }

    fun getLockPattern(scopedKey: String, defaultPattern: String): String {
        if (!isImmediateMode) {
            synchronized(inMemoryLockPatternFallback) {
                inMemoryLockPatternFallback[scopedKey]?.let { return it }
            }
        }
        val prefs = backingPrefs ?: return defaultPattern
        val loaded = runCatching { prefs.getString(scopedKey, defaultPattern) }.getOrNull() ?: defaultPattern
        if (!isImmediateMode) {
            synchronized(inMemoryLockPatternFallback) {
                inMemoryLockPatternFallback[scopedKey] = loaded
            }
        }
        return loaded
    }

    fun setLockPattern(scopedKey: String, pattern: String, syncCommit: Boolean = false) {
        synchronized(inMemoryLockPatternFallback) {
            inMemoryLockPatternFallback[scopedKey] = pattern
        }
        val prefs = backingPrefs ?: return
        runCatching {
            val editor = prefs.edit().putString(scopedKey, pattern)
            if (syncCommit) editor.commit() else editor.apply()
        }
    }

    fun clearAllSecrets(syncCommit: Boolean = false) {
        inMemoryTokenFallback = null
        tokenLoaded = true
        synchronized(inMemoryLockPatternFallback) {
            inMemoryLockPatternFallback.clear()
        }
        val prefs = backingPrefs ?: return
        runCatching {
            val editor = prefs.edit().clear()
            if (syncCommit) editor.commit() else editor.apply()
        }
    }
}
