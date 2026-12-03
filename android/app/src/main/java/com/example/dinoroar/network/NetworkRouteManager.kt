package com.example.dinoroar.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import com.example.dinoroar.data.local.SecurePrefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * DinoRoar 客户端网络自适应路由中枢：
 * 1. 深度监听 ConnectivityManager 硬件接口与网络能力跳变；
 * 2. 引入 300ms 智能协程防抖，等待 WiFi DHCP 租约与局域网路由就绪；
 * 3. 蜂窝网络仅对同指纹已校验外网启用 0ms 快轨，否则先探活校验 `server_id`；
 * 4. 双轨并发竞速选线（局域网优先），并严格拦截异服指纹端点防止跨服污染；
 * 5. 全状态流维护与响应式 UI 绑定 (isProbing / probeMessage)。
 */
@Singleton
class NetworkRouteManager private constructor(
    private val context: Context?,
    private val securePrefs: SecurePrefs,
    private val connectionManager: ConnectionManager,
    @Suppress("UNUSED_PARAMETER") marker: Unit
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        securePrefs: SecurePrefs,
        connectionManager: ConnectionManager
    ) : this(
        context = context,
        securePrefs = securePrefs,
        connectionManager = connectionManager,
        marker = Unit
    )

    companion object {
        private const val TAG = "NetworkRouteManager"

        /**
         * 纯 JVM 单元测试专用构造工厂。
         */
        internal fun createForTest(
            securePrefs: SecurePrefs,
            connectionManager: ConnectionManager
        ): NetworkRouteManager = NetworkRouteManager(
            context = null,
            securePrefs = securePrefs,
            connectionManager = connectionManager,
            marker = Unit
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val switchMutex = Mutex()
    private var debounceJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val _isProbing = MutableStateFlow(false)
    val isProbing: StateFlow<Boolean> = _isProbing.asStateFlow()

    private val _probeMessage = MutableStateFlow<String?>(null)
    val probeMessage: StateFlow<String?> = _probeMessage.asStateFlow()

    /**
     * 启动网络状态深度监听。
     */
    fun startMonitoring() {
        if (networkCallback != null) return
        val ctx = context ?: return
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Log.d(TAG, "NetworkCallback: onAvailable ($network)")
                handleNetworkChange(cm)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                Log.d(TAG, "NetworkCallback: onCapabilitiesChanged ($network)")
                handleNetworkChange(cm, networkCapabilities)
            }

            override fun onLost(network: Network) {
                Log.d(TAG, "NetworkCallback: onLost ($network)")
                handleNetworkChange(cm)
            }
        }

        networkCallback = callback
        try {
            cm.registerNetworkCallback(request, callback)
            Log.i(TAG, "NetworkCallback registered successfully.")
            handleNetworkChange(cm)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register NetworkCallback: ${e.message}")
        }
    }

    /**
     * 注销网络监听。
     */
    fun stopMonitoring() {
        val callback = networkCallback ?: return
        networkCallback = null
        debounceJob?.cancel()
        val ctx = context ?: return
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(callback)
            Log.i(TAG, "NetworkCallback unregistered.")
        } catch (e: Exception) {
            Log.w(TAG, "Unregister callback error: ${e.message}")
        }
    }

    /**
     * 处理网络硬件或能力跳变。
     */
    private fun handleNetworkChange(cm: ConnectivityManager, specificCaps: NetworkCapabilities? = null) {
        val activeNetwork = cm.activeNetwork
        if (activeNetwork == null) {
            _probeMessage.value = "物理网络已断开"
            Log.w(TAG, "物理网络已断开，转入离线状态")
            return
        }

        val caps = specificCaps ?: cm.getNetworkCapabilities(activeNetwork)
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            _probeMessage.value = "无可用互联网连接"
            return
        }

        val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)

        val intranetUrl = normalizeServerUrl(securePrefs.intranetUrl)
        val extranetUrl = normalizeServerUrl(securePrefs.extranetUrl)
        val activeServerId = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }

        // 1. 蜂窝网络拓扑快轨：仅当外网已通过同指纹校验（或当前无会话指纹约束）时 0ms 直切；否则先探活验指纹
        if (isCellular && !isVpn && isPrivateNetwork(intranetUrl)) {
            debounceJob?.cancel()
            if (extranetUrl.isNotBlank()) {
                if (activeServerId == null || connectionManager.isEndpointVerifiedForServer(extranetUrl, activeServerId)) {
                    Log.i(TAG, "检测到蜂窝移动网络且外网指纹已确认，启用 0ms 快轨直跳外网")
                    applyRoute(extranetUrl, "云端外网 (蜂窝快轨)")
                } else {
                    Log.i(TAG, "检测到蜂窝移动网络，外网指纹待校验，先发起单端探活校验")
                    debounceJob = scope.launch {
                        probeAndSwitchExtranetOnly(extranetUrl, activeServerId)
                    }
                }
            }
            return
        }

        // 2. WiFi / 以太网 / VPN: 智能防抖 300ms 等待 DHCP 租约和路由表就绪
        debounceJob?.cancel()
        debounceJob = scope.launch {
            Log.d(TAG, "接入网络接口，执行 300ms 防抖等待系统 DHCP/路由就绪...")
            delay(300)
            raceAndSwitchRoutes(intranetUrl, extranetUrl, isManualTrigger = false)
        }
    }

    /**
     * 蜂窝网络下外网尚未有同指纹缓存时，先探测外网 `server_id` 与活跃会话一致后再应用切换。
     */
    internal suspend fun probeAndSwitchExtranetOnly(
        extranetUrl: String = normalizeServerUrl(securePrefs.extranetUrl),
        activeServerId: String? = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanExtra = normalizeServerUrl(extranetUrl)
        if (cleanExtra.isBlank()) return@withContext false

        switchMutex.withLock {
            _isProbing.value = true
            _probeMessage.value = "正在校验云端外网通道..."
            try {
                val hasActiveSession = !securePrefs.token.isNullOrBlank() || securePrefs.hasCachedSessionAnchor()
                val probe = connectionManager.probeHealth(cleanExtra, 1500L)
                if (isProbeAcceptableForActiveSession(probe, activeServerId, hasActiveSession)) {
                    applyRoute(cleanExtra, "云端外网 (蜂窝通道)")
                    true
                } else {
                    if (probe.isReachable && activeServerId != null) {
                        _probeMessage.value = "安全拦截：外网通道服务器指纹与当前会话不匹配"
                        Log.w(TAG, "蜂窝切外网被指纹守卫拦截: expected=$activeServerId, actual=${probe.normalizedServerId}")
                    } else {
                        _probeMessage.value = "云端外网不可达"
                    }
                    false
                }
            } finally {
                _isProbing.value = false
            }
        }
    }

    /**
     * 双轨并发竞速选线（局域网极速优先，且强制校验 `server_id` 与当前会话一致）。
     */
    suspend fun raceAndSwitchRoutes(
        intranetUrl: String = normalizeServerUrl(securePrefs.intranetUrl),
        extranetUrl: String = normalizeServerUrl(securePrefs.extranetUrl),
        isManualTrigger: Boolean = false
    ): String? = withContext(Dispatchers.IO) {
        val cleanIntra = normalizeServerUrl(intranetUrl)
        val cleanExtra = normalizeServerUrl(extranetUrl)

        switchMutex.withLock {
            _isProbing.value = true
            _probeMessage.value = "正在探测最佳线路..."
            Log.i(TAG, "发起线路并发竞速选线 (手动=$isManualTrigger, 内网=$cleanIntra, 外网=$cleanExtra)")

            try {
                if (cleanIntra.isBlank() && cleanExtra.isBlank()) {
                    _probeMessage.value = "未配置服务器地址"
                    return@withContext null
                }

                val activeServerId = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }
                val hasActiveSession = !securePrefs.token.isNullOrBlank() || securePrefs.hasCachedSessionAnchor()

                // 仅配置内网单通道
                if (cleanIntra.isNotBlank() && cleanExtra.isBlank()) {
                    val intraProbe = connectionManager.probeHealth(cleanIntra, 1200L)
                    if (isProbeAcceptableForActiveSession(intraProbe, activeServerId, hasActiveSession)) {
                        applyRoute(cleanIntra, "家庭局域网")
                        return@withContext cleanIntra
                    }
                    _probeMessage.value = if (intraProbe.isReachable && activeServerId != null) {
                        "安全拦截：候选线路服务器指纹与当前会话不匹配"
                    } else {
                        "家庭局域网不可达"
                    }
                    return@withContext null
                }

                // 仅配置外网单通道
                if (cleanIntra.isBlank() && cleanExtra.isNotBlank()) {
                    val extraProbe = connectionManager.probeHealth(cleanExtra, 1500L)
                    if (isProbeAcceptableForActiveSession(extraProbe, activeServerId, hasActiveSession)) {
                        applyRoute(cleanExtra, "云端外网")
                        return@withContext cleanExtra
                    }
                    _probeMessage.value = if (extraProbe.isReachable && activeServerId != null) {
                        "安全拦截：候选线路服务器指纹与当前会话不匹配"
                    } else {
                        "云端外网不可达"
                    }
                    return@withContext null
                }

                // 双轨并行竞速：内网 1.2s 优先，外网 1.5s 兜底
                var rejectedByMismatch = false
                var blockedMismatchIntranet = false

                val bestUrl = coroutineScope {
                    val intraDeferred = async { connectionManager.probeHealth(cleanIntra, 1200L) }
                    val extraDeferred = async { connectionManager.probeHealth(cleanExtra, 1500L) }

                    val intraProbe = intraDeferred.await()
                    val intraAccepted = isProbeAcceptableForActiveSession(intraProbe, activeServerId, hasActiveSession)
                    if (intraAccepted) {
                        extraDeferred.cancel()
                        Log.i(TAG, "内网探针极速胜出且指纹匹配，已取消外网探测")
                        cleanIntra
                    } else {
                        if (intraProbe.isReachable && activeServerId != null) {
                            blockedMismatchIntranet = true
                            rejectedByMismatch = true
                            Log.w(
                                TAG,
                                "拦截局域网异服 IP 碰撞: url=$cleanIntra, expected=$activeServerId, actual=${intraProbe.normalizedServerId}"
                            )
                        }
                        val extraProbe = extraDeferred.await()
                        val extraAccepted = isProbeAcceptableForActiveSession(extraProbe, activeServerId, hasActiveSession)
                        if (extraAccepted) {
                            Log.i(TAG, "内网未通过校验，外网探针匹配指纹并胜出")
                            cleanExtra
                        } else {
                            if (extraProbe.isReachable && activeServerId != null) {
                                rejectedByMismatch = true
                                Log.w(
                                    TAG,
                                    "拦截异服外网候选: url=$cleanExtra, expected=$activeServerId, actual=${extraProbe.normalizedServerId}"
                                )
                            }
                            null
                        }
                    }
                }

                if (bestUrl != null) {
                    val isIntra = (bestUrl == cleanIntra)
                    val channelDesc = when {
                        isIntra -> "家庭局域网 (极速)"
                        blockedMismatchIntranet -> "云端外网 (已拦截异服内网)"
                        else -> "云端外网"
                    }
                    applyRoute(bestUrl, channelDesc)
                    bestUrl
                } else {
                    _probeMessage.value = if (rejectedByMismatch) {
                        "安全拦截：候选线路服务器指纹与当前会话不匹配"
                    } else {
                        "内外网线路均不可达"
                    }
                    Log.w(TAG, "双轨探测未选中可用线路 (rejectedByMismatch=$rejectedByMismatch)，维持原有配置")
                    null
                }
            } finally {
                _isProbing.value = false
            }
        }
    }

    /**
     * 校验探测响应是否满足当前活跃会话的服务器指纹约束；
     * 若老版本升级存量会话尚未回填 `activeServerId`，在首次探测到指纹时平滑回填。
     */
    private fun isProbeAcceptableForActiveSession(
        probe: HealthProbeResult,
        activeServerId: String?,
        hasActiveSession: Boolean
    ): Boolean {
        if (!probe.isReachable) return false

        val observedId = probe.normalizedServerId
        if (activeServerId != null) {
            return observedId == activeServerId
        }

        if (hasActiveSession && observedId != null) {
            securePrefs.activeServerId = observedId
            if (securePrefs.cachedAnchorServerId.isNullOrBlank()) {
                securePrefs.cachedAnchorServerId = observedId
            }
        }
        return true
    }

    /**
     * 轻量探针检测（保留对外兼容签名）。
     */
    suspend fun checkHealth(url: String, timeoutMs: Long = 1200L): Boolean {
        return connectionManager.probeHealth(url, timeoutMs).isReachable
    }

    /**
     * 应用选线结果并原子持久化。
     */
    private fun applyRoute(cleanUrl: String, channelDesc: String) {
        val current = normalizeServerUrl(securePrefs.serverUrl)
        val target = normalizeServerUrl(cleanUrl)

        _probeMessage.value = "已连接: $channelDesc"
        if (current == target) {
            Log.d(TAG, "当前已处于目标通道，保持状态: $target ($channelDesc)")
            return
        }

        securePrefs.serverUrl = target
        Log.i(TAG, "成功切换通信基地址 -> $channelDesc: $target")
    }

    /**
     * 判断是否为 RFC 1918 私有局域网网段。
     */
    fun isPrivateNetwork(url: String): Boolean {
        if (url.isBlank()) return false
        val host = url.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
            .substringBefore(":")
            .lowercase()

        if (host == "localhost" || host == "127.0.0.1") return true
        if (host.startsWith("192.168.") || host.startsWith("10.")) return true
        if (host.startsWith("172.")) {
            val parts = host.split(".")
            if (parts.size >= 2) {
                val second = parts[1].toIntOrNull() ?: 0
                if (second in 16..31) return true
            }
        }
        return false
    }

    /**
     * 判断当前 BaseUrl 是否为家庭局域网。
     */
    fun isCurrentIntranet(): Boolean {
        val current = normalizeServerUrl(securePrefs.serverUrl)
        val intra = normalizeServerUrl(securePrefs.intranetUrl)
        if (intra.isNotBlank() && current.startsWith(intra)) return true
        val extra = normalizeServerUrl(securePrefs.extranetUrl)
        if (extra.isNotBlank() && current.startsWith(extra)) return false
        return isPrivateNetwork(current)
    }
}
