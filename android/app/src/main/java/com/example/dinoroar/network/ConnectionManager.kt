package com.example.dinoroar.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

sealed interface ConnectionState {
    object Idle : ConnectionState
    object Scanning : ConnectionState
    object Checking : ConnectionState
    data class Connected(val baseUrl: String) : ConnectionState
    data class Failed(val error: String?) : ConnectionState
}

@Singleton
class ConnectionManager private constructor(
    private val context: Context?,
    private val customHealthProber: ((String, Long) -> HealthProbeResult)?,
    private val customSuspendHealthProber: (suspend (String, Long) -> HealthProbeResult)? = null,
    private val customOkHttpClient: OkHttpClient? = null
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context = context,
        customHealthProber = null,
        customSuspendHealthProber = null,
        customOkHttpClient = null
    )

    companion object {
        private const val TAG = "ConnectionManager"
        private const val DEFAULT_TIMEOUT_MS = 1500L
        const val INTRANET_PROBE_TIMEOUT_MS = 2500L
        const val EXTRANET_PROBE_TIMEOUT_MS = 4000L

        /**
         * 纯 JVM 单元测试专用构造工厂，无需依赖 Android Context 或真实网络。
         */
        internal fun createForTest(
            healthProber: (String, Long) -> HealthProbeResult
        ): ConnectionManager = ConnectionManager(
            context = null,
            customHealthProber = healthProber
        )

        internal fun createForSuspendTest(
            suspendHealthProber: suspend (String, Long) -> HealthProbeResult
        ): ConnectionManager = ConnectionManager(
            context = null,
            customHealthProber = null,
            customSuspendHealthProber = suspendHealthProber
        )

        internal fun createForOkHttpTest(
            okHttpClient: OkHttpClient
        ): ConnectionManager = ConnectionManager(
            context = null,
            customHealthProber = null,
            customSuspendHealthProber = null,
            customOkHttpClient = okHttpClient
        )
    }

    private val okHttpClient = customOkHttpClient ?: OkHttpClient.Builder()
        .proxySelector(LanBypassProxySelector)
        .connectTimeout(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(DEFAULT_TIMEOUT_MS + 500L, TimeUnit.MILLISECONDS)
        .build()

    // 记录已观测并验证过 `server_id` 的端点地址映射（归一化 URL -> server_id），用于 0ms 蜂窝快轨与容灾守卫
    private val verifiedEndpointServerIds = ConcurrentHashMap<String, String>()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    fun setScanning() {
        _connectionState.value = ConnectionState.Scanning
    }

    fun setIdle() {
        _connectionState.value = ConnectionState.Idle
    }

    /**
     * 同步阻塞探测指定基地址的 `/api/health` 并提取 `server_id`。
     */
    fun probeHealthBlocking(baseUrl: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): HealthProbeResult {
        val cleanUrl = normalizeServerUrl(baseUrl)
        if (cleanUrl.isBlank()) {
            return HealthProbeResult(url = "", isReachable = false, errorMessage = "服务器地址为空")
        }

        customHealthProber?.let { prober ->
            val testResult = prober(cleanUrl, timeoutMs).copy(url = cleanUrl)
            if (testResult.isReachable) {
                testResult.normalizedServerId?.let { verifiedEndpointServerIds[cleanUrl] = it }
            }
            return testResult
        }

        val client = if (timeoutMs == DEFAULT_TIMEOUT_MS) {
            okHttpClient
        } else {
            okHttpClient.newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs + 1000L, TimeUnit.MILLISECONDS)
                .build()
        }

        val request = Request.Builder()
            .url("$cleanUrl/api/health")
            .get()
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    val serverId = HealthResponseParser.parseServerId(body)
                    if (serverId != null) {
                        verifiedEndpointServerIds[cleanUrl] = serverId
                    }
                    HealthProbeResult(
                        url = cleanUrl,
                        isReachable = true,
                        serverId = serverId,
                        httpCode = response.code
                    )
                } else {
                    Log.e(TAG, "Health probe failed for $cleanUrl with code: ${response.code}")
                    HealthProbeResult(
                        url = cleanUrl,
                        isReachable = false,
                        httpCode = response.code,
                        errorMessage = "Server responded with code: ${response.code}"
                    )
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Health probe exception for $cleanUrl: ${e.javaClass.simpleName}: ${e.message}")
            HealthProbeResult(
                url = cleanUrl,
                isReachable = false,
                errorMessage = formatExceptionDetail(e)
            )
        }
    }

    private fun formatExceptionDetail(e: Throwable): String =
        listOfNotNull(e.javaClass.simpleName, e.message?.takeIf { it.isNotBlank() }).joinToString(": ")

    /**
     * 挂起探测指定基地址 `/api/health` 并提取 `server_id`。
     * 当所属协程被取消时立即调用 [Call.cancel] 中断底层 TCP Socket，防止半开请求堆积。
     */
    suspend fun probeHealth(baseUrl: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): HealthProbeResult {
        val cleanUrl = normalizeServerUrl(baseUrl)
        if (cleanUrl.isBlank()) {
            return HealthProbeResult(url = "", isReachable = false, errorMessage = "服务器地址为空")
        }

        customSuspendHealthProber?.let { prober ->
            val testResult = prober(cleanUrl, timeoutMs).copy(url = cleanUrl)
            if (testResult.isReachable) {
                testResult.normalizedServerId?.let { verifiedEndpointServerIds[cleanUrl] = it }
            }
            return testResult
        }

        customHealthProber?.let {
            return withContext(Dispatchers.IO) { probeHealthBlocking(cleanUrl, timeoutMs) }
        }

        val client = if (timeoutMs == DEFAULT_TIMEOUT_MS) {
            okHttpClient
        } else {
            okHttpClient.newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs + 1000L, TimeUnit.MILLISECONDS)
                .build()
        }

        val request = Request.Builder()
            .url("$cleanUrl/api/health")
            .get()
            .build()

        return suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation {
                runCatching { call.cancel() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isCompleted) return
                    val detail = formatExceptionDetail(e)
                    runCatching { Log.d(TAG, "Health probe exception for $cleanUrl: $detail") }
                    cont.resume(
                        HealthProbeResult(
                            url = cleanUrl,
                            isReachable = false,
                            errorMessage = detail
                        )
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        if (cont.isCompleted) return
                        val result = if (res.isSuccessful) {
                            val body = res.body?.string()
                            val serverId = HealthResponseParser.parseServerId(body)
                            if (serverId != null) {
                                verifiedEndpointServerIds[cleanUrl] = serverId
                            }
                            HealthProbeResult(
                                url = cleanUrl,
                                isReachable = true,
                                serverId = serverId,
                                httpCode = res.code
                            )
                        } else {
                            runCatching { Log.e(TAG, "Health probe failed for $cleanUrl with code: ${res.code}") }
                            HealthProbeResult(
                                url = cleanUrl,
                                isReachable = false,
                                httpCode = res.code,
                                errorMessage = "Server responded with code: ${res.code}"
                            )
                        }
                        cont.resume(result)
                    }
                }
            })
        }
    }

    /**
     * 并发探测内网与外网端点并校验两者 `server_id` 是否一致。
     */
    suspend fun probeDualEndpoints(
        intranetUrl: String,
        extranetUrl: String,
        intraTimeoutMs: Long = INTRANET_PROBE_TIMEOUT_MS,
        extraTimeoutMs: Long = EXTRANET_PROBE_TIMEOUT_MS
    ): DualEndpointProbeDecision = withContext(Dispatchers.IO) {
        val cleanIntra = normalizeServerUrl(intranetUrl)
        val cleanExtra = normalizeServerUrl(extranetUrl)
        if (cleanIntra.isBlank() && cleanExtra.isBlank()) {
            return@withContext DualEndpointProbeDecision.Unreachable()
        }
        if (cleanIntra.isNotBlank() && cleanIntra == cleanExtra) {
            val single = probeHealth(cleanIntra, intraTimeoutMs)
            return@withContext evaluateDualEndpointProbe(single, null)
        }

        coroutineScope {
            val intraDeferred = if (cleanIntra.isNotBlank()) {
                async { probeHealth(cleanIntra, intraTimeoutMs) }
            } else {
                null
            }
            val extraDeferred = if (cleanExtra.isNotBlank()) {
                async { probeHealth(cleanExtra, extraTimeoutMs) }
            } else {
                null
            }
            evaluateDualEndpointProbe(
                intranetResult = intraDeferred?.await(),
                extranetResult = extraDeferred?.await()
            )
        }
    }

    fun recordEndpointServerId(baseUrl: String, serverId: String) {
        val cleanUrl = normalizeServerUrl(baseUrl)
        val cleanId = serverId.trim()
        if (cleanUrl.isNotBlank() && cleanId.isNotEmpty()) {
            verifiedEndpointServerIds[cleanUrl] = cleanId
        }
    }

    fun getRecordedServerId(baseUrl: String): String? {
        val cleanUrl = normalizeServerUrl(baseUrl)
        if (cleanUrl.isBlank()) return null
        return verifiedEndpointServerIds[cleanUrl]
    }

    fun isEndpointVerifiedForServer(baseUrl: String, expectedServerId: String): Boolean {
        val cleanId = expectedServerId.trim()
        if (cleanId.isEmpty()) return false
        return getRecordedServerId(baseUrl) == cleanId
    }

    /**
     * 将双轨探测中实际可达且带有 `server_id` 的端点写入可信缓存（严禁登记不可达地址）。
     */
    fun registerVerifiedDecision(decision: DualEndpointProbeDecision.ResolvedServer) {
        listOfNotNull(decision.intranetResult, decision.extranetResult).forEach { result ->
            val sid = result.normalizedServerId
            if (result.isReachable && sid != null) {
                recordEndpointServerId(result.url, sid)
            }
        }
    }

    fun clearVerifiedEndpoints() {
        verifiedEndpointServerIds.clear()
    }

    /**
     * 校验候选端点是否与预期服务器实例指纹一致（优先命中内存缓存，未命中时同步探活校验）。
     */
    fun verifyEndpointMatchesServerBlocking(
        baseUrl: String,
        expectedServerId: String?,
        timeoutMs: Long = EXTRANET_PROBE_TIMEOUT_MS
    ): Boolean {
        val cleanUrl = normalizeServerUrl(baseUrl)
        if (cleanUrl.isBlank()) return false

        val expected = expectedServerId?.trim()?.takeIf { it.isNotEmpty() } ?: return true
        val cached = verifiedEndpointServerIds[cleanUrl]
        if (cached != null) {
            return cached == expected
        }

        val probe = probeHealthBlocking(cleanUrl, timeoutMs)
        return probe.isReachable && probe.normalizedServerId == expected
    }

    suspend fun checkConnection(baseUrl: String): Boolean {
        _connectionState.value = ConnectionState.Checking
        val result = probeHealth(baseUrl)
        return if (result.isReachable) {
            _connectionState.value = ConnectionState.Connected(result.url)
            true
        } else {
            _connectionState.value = ConnectionState.Failed(result.errorMessage ?: "连接失败")
            false
        }
    }

    suspend fun checkConnectionSilent(baseUrl: String): Boolean {
        return probeHealth(baseUrl).isReachable
    }

    fun isWifiConnected(): Boolean {
        val ctx = context ?: return false
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val activeNetwork = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } catch (e: Exception) {
            Log.e(TAG, "Error checking wifi connection status: ${e.message}")
            false
        }
    }

    fun forceConnection(baseUrl: String) {
        val cleanUrl = normalizeServerUrl(baseUrl)
        _connectionState.value = ConnectionState.Connected(cleanUrl)
    }

    fun disconnect() {
        _connectionState.value = ConnectionState.Failed("Disconnected manually")
    }
}
