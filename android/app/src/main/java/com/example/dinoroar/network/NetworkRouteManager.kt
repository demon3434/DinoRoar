package com.example.dinoroar.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.media.DiagnosticLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * DinoRoar 客户端网络自适应路由中枢：
 * 1. 基于 [NetworkSignature] 去重 `onCapabilitiesChanged` 中的 RSSI/带宽波动风暴；
 * 2. 拓扑未变时的自动探测冷却（15 秒）与 `onResume` 冷却（10 秒，手动触发豁免）；
 * 3. Wi-Fi/VPN 切入执行 300ms 智能防抖等待 DHCP 就绪，并给予内网 200ms 先发竞速窗口；
 * 4. 蜂窝网络仅对同指纹外网启用 0ms 快轨；选线稳定后通过 [routeReadyEvents] 广播就绪信号。
 */
@Singleton
class NetworkRouteManager private constructor(
    private val context: Context?,
    private val securePrefs: SecurePrefs,
    private val connectionManager: ConnectionManager,
    private val clockMs: () -> Long,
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
        clockMs = { System.currentTimeMillis() },
        marker = Unit
    )

    companion object {
        private const val TAG = "NetworkRouteManager"
        const val AUTO_PROBE_COOLDOWN_MS = 15_000L
        const val RESUME_PROBE_COOLDOWN_MS = 10_000L
        const val INTRANET_HEAD_START_MS = 200L

        internal fun createForTest(
            securePrefs: SecurePrefs,
            connectionManager: ConnectionManager,
            clockMs: () -> Long = { System.currentTimeMillis() }
        ): NetworkRouteManager = NetworkRouteManager(
            context = null,
            securePrefs = securePrefs,
            connectionManager = connectionManager,
            clockMs = clockMs,
            marker = Unit
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val switchMutex = Mutex()
    private val signatureLock = Any()
    private var debounceJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var lastNetworkSignature: NetworkSignature? = null

    @Volatile
    private var lastProbeAtMs: Long = 0L

    @Volatile
    private var lastProbedEndpointsKey: String? = null

    private val _isProbing = MutableStateFlow(false)
    val isProbing: StateFlow<Boolean> = _isProbing.asStateFlow()

    private val _probeMessage = MutableStateFlow<String?>(null)
    val probeMessage: StateFlow<String?> = _probeMessage.asStateFlow()

    private val _routeReadyEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val routeReadyEvents: SharedFlow<String> = _routeReadyEvents.asSharedFlow()

    fun startMonitoring() {
        if (networkCallback != null) return
        val ctx = context ?: return
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handleNetworkChange(cm, networkHint = network, reason = "onAvailable")
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                handleNetworkChange(
                    cm = cm,
                    networkHint = network,
                    specificCaps = networkCapabilities,
                    reason = "onCapabilitiesChanged"
                )
            }

            override fun onLost(network: Network) {
                handleNetworkChange(cm, reason = "onLost")
            }
        }

        networkCallback = callback
        try {
            cm.registerNetworkCallback(request, callback)
            DiagnosticLogger.trace(TAG, "NetworkCallback 注册成功，开始监听网络拓扑变化")
            handleNetworkChange(cm, reason = "startMonitoring")
        } catch (e: Exception) {
            DiagnosticLogger.log(TAG, "E", "注册 NetworkCallback 失败: ${e.message}", e)
        }
    }

    fun stopMonitoring() {
        val callback = networkCallback ?: return
        networkCallback = null
        debounceJob?.cancel()
        val ctx = context ?: return
        runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(callback)
            DiagnosticLogger.trace(TAG, "NetworkCallback 已注销")
        }
    }

    /**
     * 供单元测试与回调共用：对网络拓扑签名进行去重，仅在真正变化时驱动路由状态机。
     */
    internal fun onSignatureObservedForTest(signature: NetworkSignature): Boolean {
        synchronized(signatureLock) {
            val changed = shouldProcessNetworkSignature(lastNetworkSignature, signature)
            if (changed) {
                lastNetworkSignature = signature
            }
            return changed
        }
    }

    private fun handleNetworkChange(
        cm: ConnectivityManager,
        networkHint: Network? = null,
        specificCaps: NetworkCapabilities? = null,
        reason: String
    ) {
        val activeNetwork = cm.activeNetwork
        if (activeNetwork == null) {
            val offlineSig = NetworkSignature(
                networkHandle = 0L,
                transport = NetworkTransportKind.NONE,
                isVpn = false,
                isValidated = false,
                hasInternet = false
            )
            if (onSignatureObservedForTest(offlineSig)) {
                debounceJob?.cancel()
                _probeMessage.value = "物理网络已断开"
                DiagnosticLogger.trace(TAG, "网络拓扑变更[$reason]: 物理网络断开 -> 离线态")
            }
            return
        }

        val targetNetwork = if (networkHint != null && networkHint == activeNetwork) networkHint else activeNetwork
        val caps = if (networkHint == activeNetwork && specificCaps != null) {
            specificCaps
        } else {
            cm.getNetworkCapabilities(targetNetwork)
        }

        val currentSig = extractNetworkSignature(targetNetwork, caps)
        val wasOffline = lastNetworkSignature?.hasInternet != true
        if (!onSignatureObservedForTest(currentSig)) {
            return
        }

        DiagnosticLogger.trace(
            TAG,
            "网络拓扑变更[$reason]: transport=${currentSig.transport} vpn=${currentSig.isVpn} validated=${currentSig.isValidated}"
        )

        if (!currentSig.hasInternet) {
            _probeMessage.value = "无可用互联网连接"
            return
        }

        val intranetUrl = normalizeServerUrl(securePrefs.intranetUrl)
        val extranetUrl = normalizeServerUrl(securePrefs.extranetUrl)
        val activeServerId = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }

        if (currentSig.transport == NetworkTransportKind.CELLULAR &&
            !currentSig.isVpn &&
            isPrivateNetwork(intranetUrl)
        ) {
            debounceJob?.cancel()
            if (extranetUrl.isNotBlank()) {
                if (activeServerId == null || connectionManager.isEndpointVerifiedForServer(extranetUrl, activeServerId)) {
                    applyRoute(extranetUrl, "云端外网 (蜂窝快轨)", emitWhenUnchanged = wasOffline)
                } else {
                    debounceJob = scope.launch {
                        probeAndSwitchExtranetOnly(extranetUrl, activeServerId, emitWhenUnchanged = wasOffline)
                    }
                }
            }
            return
        }

        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(300)
            raceAndSwitchRoutesInternal(
                intranetUrl = intranetUrl,
                extranetUrl = extranetUrl,
                isManualTrigger = false,
                bypassCooldown = true,
                cooldownMs = AUTO_PROBE_COOLDOWN_MS,
                emitWhenUnchanged = wasOffline
            )
        }
    }

    internal suspend fun probeAndSwitchExtranetOnly(
        extranetUrl: String = normalizeServerUrl(securePrefs.extranetUrl),
        activeServerId: String? = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() },
        emitWhenUnchanged: Boolean = false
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
                    lastProbeAtMs = clockMs()
                    applyRoute(cleanExtra, "云端外网 (蜂窝通道)", emitWhenUnchanged = emitWhenUnchanged)
                    true
                } else {
                    _probeMessage.value = if (probe.isReachable && activeServerId != null) {
                        "安全拦截：外网通道服务器指纹与当前会话不匹配"
                    } else {
                        "云端外网不可达"
                    }
                    false
                }
            } finally {
                _isProbing.value = false
            }
        }
    }

    /**
     * 前台恢复专用选线入口，受 [RESUME_PROBE_COOLDOWN_MS]（10 秒）冷却节流保护。
     */
    suspend fun raceAndSwitchRoutesOnResume(
        intranetUrl: String = normalizeServerUrl(securePrefs.intranetUrl),
        extranetUrl: String = normalizeServerUrl(securePrefs.extranetUrl)
    ): String? = raceAndSwitchRoutesInternal(
        intranetUrl = intranetUrl,
        extranetUrl = extranetUrl,
        isManualTrigger = false,
        bypassCooldown = false,
        cooldownMs = RESUME_PROBE_COOLDOWN_MS,
        emitWhenUnchanged = false
    )

    suspend fun raceAndSwitchRoutes(
        intranetUrl: String = normalizeServerUrl(securePrefs.intranetUrl),
        extranetUrl: String = normalizeServerUrl(securePrefs.extranetUrl),
        isManualTrigger: Boolean = false
    ): String? = raceAndSwitchRoutesInternal(
        intranetUrl = intranetUrl,
        extranetUrl = extranetUrl,
        isManualTrigger = isManualTrigger,
        bypassCooldown = isManualTrigger,
        cooldownMs = AUTO_PROBE_COOLDOWN_MS,
        emitWhenUnchanged = false
    )

    private suspend fun raceAndSwitchRoutesInternal(
        intranetUrl: String,
        extranetUrl: String,
        isManualTrigger: Boolean,
        bypassCooldown: Boolean,
        cooldownMs: Long,
        emitWhenUnchanged: Boolean
    ): String? = withContext(Dispatchers.IO) {
        val cleanIntra = normalizeServerUrl(intranetUrl)
        val cleanExtra = normalizeServerUrl(extranetUrl)
        val endpointsKey = "$cleanIntra|$cleanExtra"

        switchMutex.withLock {
            if (cleanIntra.isBlank() && cleanExtra.isBlank()) {
                _probeMessage.value = "未配置服务器地址"
                return@withContext null
            }

            val endpointsChanged = lastProbedEndpointsKey != null && lastProbedEndpointsKey != endpointsKey
            val nowMs = clockMs()
            if (!shouldAllowRouteProbe(nowMs, lastProbeAtMs, cooldownMs, bypassCooldown || endpointsChanged)) {
                DiagnosticLogger.trace(TAG, "命中探测冷却窗口(${cooldownMs}ms)，复用当前线路=${securePrefs.serverUrl}")
                return@withContext securePrefs.serverUrl
            }

            _isProbing.value = true
            _probeMessage.value = "正在探测最佳线路..."
            DiagnosticLogger.trace(TAG, "开始线路探测 manual=$isManualTrigger bypass=$bypassCooldown")

            try {
                val activeServerId = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }
                val hasActiveSession = !securePrefs.token.isNullOrBlank() || securePrefs.hasCachedSessionAnchor()
                lastProbedEndpointsKey = endpointsKey

                val selected = when {
                    cleanIntra.isNotBlank() && cleanExtra.isBlank() -> {
                        probeSingleEndpoint(cleanIntra, "家庭局域网", 1200L, activeServerId, hasActiveSession, emitWhenUnchanged)
                    }
                    cleanIntra.isBlank() && cleanExtra.isNotBlank() -> {
                        probeSingleEndpoint(cleanExtra, "云端外网", 1500L, activeServerId, hasActiveSession, emitWhenUnchanged)
                    }
                    else -> {
                        raceDualEndpoints(cleanIntra, cleanExtra, activeServerId, hasActiveSession, emitWhenUnchanged)
                    }
                }
                lastProbeAtMs = clockMs()
                selected
            } finally {
                _isProbing.value = false
            }
        }
    }

    private suspend fun probeSingleEndpoint(
        url: String,
        label: String,
        timeoutMs: Long,
        activeServerId: String?,
        hasActiveSession: Boolean,
        emitWhenUnchanged: Boolean
    ): String? {
        val probe = connectionManager.probeHealth(url, timeoutMs)
        if (isProbeAcceptableForActiveSession(probe, activeServerId, hasActiveSession)) {
            applyRoute(url, label, emitWhenUnchanged = emitWhenUnchanged)
            return url
        }
        _probeMessage.value = if (probe.isReachable && activeServerId != null) {
            "安全拦截：候选线路服务器指纹与当前会话不匹配"
        } else {
            "${label}不可达"
        }
        return null
    }

    private suspend fun raceDualEndpoints(
        cleanIntra: String,
        cleanExtra: String,
        activeServerId: String?,
        hasActiveSession: Boolean,
        emitWhenUnchanged: Boolean
    ): String? {
        var rejectedByMismatch = false
        var blockedMismatchIntranet = false

        val bestUrl = coroutineScope {
            val intraDeferred = async { connectionManager.probeHealth(cleanIntra, 1200L) }
            // 内网先发 200ms 窗口，避免在家连 Wi-Fi 时同步拉起无意义的外网探测 Socket
            val extraDeferred = async {
                delay(INTRANET_HEAD_START_MS)
                connectionManager.probeHealth(cleanExtra, 1500L)
            }

            val intraProbe = intraDeferred.await()
            val intraAccepted = isProbeAcceptableForActiveSession(intraProbe, activeServerId, hasActiveSession)
            if (intraAccepted) {
                extraDeferred.cancel()
                cleanIntra
            } else {
                if (intraProbe.isReachable && activeServerId != null) {
                    blockedMismatchIntranet = true
                    rejectedByMismatch = true
                    DiagnosticLogger.log(
                        TAG, "W",
                        "拦截局域网异服 IP 碰撞: expected=$activeServerId actual=${intraProbe.normalizedServerId}",
                        alwaysRecord = true
                    )
                }
                val extraProbe = extraDeferred.await()
                val extraAccepted = isProbeAcceptableForActiveSession(extraProbe, activeServerId, hasActiveSession)
                if (extraAccepted) {
                    cleanExtra
                } else {
                    if (extraProbe.isReachable && activeServerId != null) {
                        rejectedByMismatch = true
                        DiagnosticLogger.log(
                            TAG, "W",
                            "拦截异服外网候选: expected=$activeServerId actual=${extraProbe.normalizedServerId}",
                            alwaysRecord = true
                        )
                    }
                    null
                }
            }
        }

        return if (bestUrl != null) {
            val channelDesc = when {
                bestUrl == cleanIntra -> "家庭局域网 (极速)"
                blockedMismatchIntranet -> "云端外网 (已拦截异服内网)"
                else -> "云端外网"
            }
            applyRoute(bestUrl, channelDesc, emitWhenUnchanged = emitWhenUnchanged)
            bestUrl
        } else {
            _probeMessage.value = if (rejectedByMismatch) {
                "安全拦截：候选线路服务器指纹与当前会话不匹配"
            } else {
                "内外网线路均不可达"
            }
            DiagnosticLogger.log(TAG, "W", "双轨探测均不可用 mismatch=$rejectedByMismatch", alwaysRecord = true)
            null
        }
    }

    private fun isProbeAcceptableForActiveSession(
        probe: HealthProbeResult,
        activeServerId: String?,
        hasActiveSession: Boolean
    ): Boolean {
        if (!probe.isReachable) return false
        val observedId = probe.normalizedServerId
        if (activeServerId != null) return observedId == activeServerId
        if (hasActiveSession && observedId != null) {
            securePrefs.activeServerId = observedId
            if (securePrefs.cachedAnchorServerId.isNullOrBlank()) {
                securePrefs.cachedAnchorServerId = observedId
            }
        }
        return true
    }

    suspend fun checkHealth(url: String, timeoutMs: Long = 1200L): Boolean =
        connectionManager.probeHealth(url, timeoutMs).isReachable

    private fun applyRoute(cleanUrl: String, channelDesc: String, emitWhenUnchanged: Boolean = false) {
        val current = normalizeServerUrl(securePrefs.serverUrl)
        val target = normalizeServerUrl(cleanUrl)
        _probeMessage.value = "已连接: $channelDesc"
        if (current == target) {
            if (emitWhenUnchanged && target.isNotBlank()) {
                _routeReadyEvents.tryEmit(target)
            }
            return
        }
        securePrefs.serverUrl = target
        _routeReadyEvents.tryEmit(target)
        DiagnosticLogger.trace(TAG, "路由切换完成 [$channelDesc] -> $target")
    }

    fun isPrivateNetwork(url: String): Boolean = isPrivateNetworkAddress(url)

    fun isCurrentIntranet(): Boolean {
        val current = normalizeServerUrl(securePrefs.serverUrl)
        val intra = normalizeServerUrl(securePrefs.intranetUrl)
        if (intra.isNotBlank() && current.startsWith(intra)) return true
        val extra = normalizeServerUrl(securePrefs.extranetUrl)
        if (extra.isNotBlank() && current.startsWith(extra)) return false
        return isPrivateNetwork(current)
    }
}
