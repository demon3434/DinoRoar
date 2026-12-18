package com.example.dinoroar.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.media.DiagnosticLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * DinoRoar 客户端网络自适应路由中枢：
 * 1. 基于 [NetworkSignature] 去重 RSSI/带宽抖动风暴；
 * 2. 拓扑未变时的自动/前台恢复探测冷却节流（不可达态缩短为 4s 快速重试，手动触发豁免）；
 * 3. Wi-Fi/VPN 切入 300ms 防抖等待 DHCP 就绪，内网 200ms 先发竞速窗口；
 * 4. 蜂窝网络对同指纹外网启用 0ms 快轨；选线稳定后通过 [routeReadyEvents] 广播就绪信号。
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
    ) : this(context, securePrefs, connectionManager, { System.currentTimeMillis() }, Unit)

    companion object {
        private const val TAG = "NetworkRouteManager"
        const val AUTO_PROBE_COOLDOWN_MS = 15_000L
        const val RESUME_PROBE_COOLDOWN_MS = 10_000L
        const val UNREACHABLE_RETRY_COOLDOWN_MS = 4_000L
        const val INTRANET_HEAD_START_MS = 200L

        internal fun createForTest(
            securePrefs: SecurePrefs,
            connectionManager: ConnectionManager,
            clockMs: () -> Long = { System.currentTimeMillis() }
        ): NetworkRouteManager = NetworkRouteManager(null, securePrefs, connectionManager, clockMs, Unit)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val switchMutex = Mutex()
    private val signatureLock = Any()
    private var debounceJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile private var lastNetworkSignature: NetworkSignature? = null
    @Volatile private var lastProbeAtMs: Long = 0L
    @Volatile private var lastProbedEndpointsKey: String? = null

    private val _isProbing = MutableStateFlow(false)
    val isProbing: StateFlow<Boolean> = _isProbing.asStateFlow()

    private val _probeMessage = MutableStateFlow<String?>(null)
    val probeMessage: StateFlow<String?> = _probeMessage.asStateFlow()

    private val _isRouteReachable = MutableStateFlow<Boolean?>(null)
    val isRouteReachable: StateFlow<Boolean?> = _isRouteReachable.asStateFlow()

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
            override fun onAvailable(network: Network) =
                handleNetworkChange(cm, networkHint = network, reason = "onAvailable")

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
                handleNetworkChange(cm, networkHint = network, specificCaps = networkCapabilities, reason = "onCapabilitiesChanged")

            override fun onLost(network: Network) =
                handleNetworkChange(cm, reason = "onLost")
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

    /** 供单元测试与回调共用：对网络拓扑签名进行去重，仅在真正变化时驱动路由状态机。 */
    internal fun onSignatureObservedForTest(signature: NetworkSignature): Boolean {
        synchronized(signatureLock) {
            val changed = shouldProcessNetworkSignature(lastNetworkSignature, signature)
            if (changed) lastNetworkSignature = signature
            return changed
        }
    }

    fun markRouteVerified(
        activeUrl: String,
        intranetUrl: String? = securePrefs.intranetUrl,
        extranetUrl: String? = securePrefs.extranetUrl
    ) {
        val cleanActive = normalizeServerUrl(activeUrl)
        val cleanIntra = normalizeServerUrl(intranetUrl)
        val cleanExtra = normalizeServerUrl(extranetUrl)
        lastProbedEndpointsKey = "$cleanIntra|$cleanExtra"
        lastProbeAtMs = clockMs()
        if (cleanActive.isBlank()) return
        val isIntra = (cleanIntra.isNotBlank() && cleanActive == cleanIntra) || (cleanExtra.isBlank() && isPrivateNetwork(cleanActive))
        _isRouteReachable.value = true
        _probeMessage.value = "已连接: ${if (isIntra) "家庭局域网 (极速)" else "云端外网"}"
        DiagnosticLogger.trace(TAG, "外部已校验线路就绪: $cleanActive (isIntra=$isIntra)")
    }

    /** 切服重置或主动断开连接时清空探线状态与冷却计时。 */
    fun resetRouteCache() {
        debounceJob?.cancel()
        lastProbeAtMs = 0L
        lastProbedEndpointsKey = null
        synchronized(signatureLock) { lastNetworkSignature = null }
        _isRouteReachable.value = null
        _probeMessage.value = null
    }

    private fun handleNetworkChange(
        cm: ConnectivityManager,
        networkHint: Network? = null,
        specificCaps: NetworkCapabilities? = null,
        reason: String
    ) {
        val activeNetwork = cm.activeNetwork
        if (activeNetwork == null) {
            val offlineSig = NetworkSignature(0L, NetworkTransportKind.NONE, isVpn = false, isValidated = false, hasInternet = false)
            if (onSignatureObservedForTest(offlineSig)) {
                debounceJob?.cancel()
                _isRouteReachable.value = false
                _probeMessage.value = "物理网络已断开"
                DiagnosticLogger.trace(TAG, "网络拓扑变更[$reason]: 物理网络断开 -> 离线态")
            }
            return
        }

        val targetNetwork = if (networkHint != null && networkHint == activeNetwork) networkHint else activeNetwork
        val caps = if (networkHint == activeNetwork && specificCaps != null) specificCaps else cm.getNetworkCapabilities(targetNetwork)
        val currentSig = extractNetworkSignature(targetNetwork, caps)
        val wasOffline = lastNetworkSignature?.hasInternet != true
        if (!onSignatureObservedForTest(currentSig)) return

        DiagnosticLogger.trace(TAG, "网络拓扑变更[$reason]: transport=${currentSig.transport} vpn=${currentSig.isVpn} validated=${currentSig.isValidated}")
        if (!currentSig.hasInternet) {
            _isRouteReachable.value = false
            _probeMessage.value = "无可用互联网连接"
            return
        }

        val intranetUrl = normalizeServerUrl(securePrefs.intranetUrl)
        val extranetUrl = normalizeServerUrl(securePrefs.extranetUrl)
        val activeServerId = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }

        if (currentSig.transport == NetworkTransportKind.CELLULAR && !currentSig.isVpn && isPrivateNetwork(intranetUrl)) {
            debounceJob?.cancel()
            if (extranetUrl.isBlank()) {
                _isRouteReachable.value = false
                _probeMessage.value = "蜂窝网络无法访问内网地址，请配置外网地址"
            } else if (activeServerId == null || connectionManager.isEndpointVerifiedForServer(extranetUrl, activeServerId)) {
                lastProbedEndpointsKey = "$intranetUrl|$extranetUrl"
                lastProbeAtMs = clockMs()
                applyRoute(extranetUrl, "云端外网 (蜂窝快轨)", emitWhenUnchanged = wasOffline)
            } else {
                debounceJob = scope.launch { probeAndSwitchExtranetOnly(extranetUrl, activeServerId, emitWhenUnchanged = wasOffline) }
            }
            return
        }

        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(300)
            raceAndSwitchRoutesInternal(intranetUrl, extranetUrl, isManualTrigger = false, bypassCooldown = true, cooldownMs = AUTO_PROBE_COOLDOWN_MS, emitWhenUnchanged = wasOffline)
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
                val probe = connectionManager.probeHealth(cleanExtra, ConnectionManager.EXTRANET_PROBE_TIMEOUT_MS)
                lastProbeAtMs = clockMs()
                if (isProbeAcceptableForActiveSession(probe, activeServerId, hasActiveSession)) {
                    applyRoute(cleanExtra, "云端外网 (蜂窝通道)", emitWhenUnchanged = emitWhenUnchanged)
                    true
                } else {
                    val blockedMismatch = probe.isReachable && activeServerId != null
                    _isRouteReachable.value = false
                    _probeMessage.value = if (blockedMismatch) "安全拦截：外网通道服务器指纹与当前会话不匹配" else formatProbeFailureReason("外网", probe)
                    DiagnosticLogger.log(TAG, "W", "蜂窝外网探测失败 url=$cleanExtra ok=${probe.isReachable} code=${probe.httpCode} err=${probe.errorMessage}", alwaysRecord = true)
                    false
                }
            } finally {
                _isProbing.value = false
            }
        }
    }

    /** 前台恢复专用选线入口，受 [RESUME_PROBE_COOLDOWN_MS] 冷却节流，且等待初始 300ms 防抖结束。 */
    suspend fun raceAndSwitchRoutesOnResume(
        intranetUrl: String = normalizeServerUrl(securePrefs.intranetUrl),
        extranetUrl: String = normalizeServerUrl(securePrefs.extranetUrl)
    ): String? {
        val initialDebounce = debounceJob
        if (lastProbeAtMs == 0L && initialDebounce?.isActive == true) initialDebounce.join()
        return raceAndSwitchRoutesInternal(intranetUrl, extranetUrl, isManualTrigger = false, bypassCooldown = false, cooldownMs = RESUME_PROBE_COOLDOWN_MS, emitWhenUnchanged = false)
    }

    suspend fun raceAndSwitchRoutes(
        intranetUrl: String = normalizeServerUrl(securePrefs.intranetUrl),
        extranetUrl: String = normalizeServerUrl(securePrefs.extranetUrl),
        isManualTrigger: Boolean = false
    ): String? = raceAndSwitchRoutesInternal(intranetUrl, extranetUrl, isManualTrigger, isManualTrigger, AUTO_PROBE_COOLDOWN_MS, false)

    /** 同步前置线路确认：手动触发绕过冷却实测；纯蜂窝自动同步直连已验证外网，避免私有内网超时拖慢。 */
    suspend fun ensureRouteForSync(isManual: Boolean): String? {
        val intra = normalizeServerUrl(securePrefs.intranetUrl)
        val extra = normalizeServerUrl(securePrefs.extranetUrl)
        val fallback = normalizeServerUrl(securePrefs.serverUrl)
        if (intra.isBlank() && extra.isBlank() && fallback.isNotBlank()) {
            return raceAndSwitchRoutesInternal(fallback, "", isManual, isManual, AUTO_PROBE_COOLDOWN_MS, false)
        }
        val sig = lastNetworkSignature
        val isPureCellular = !isManual && sig?.transport == NetworkTransportKind.CELLULAR &&
            !sig.isVpn && sig.hasInternet && isPrivateNetwork(intra) && extra.isNotBlank()
        if (isPureCellular) {
            val activeServerId = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }
            if (_isRouteReachable.value == true && normalizeServerUrl(securePrefs.serverUrl) == extra &&
                (activeServerId == null || connectionManager.isEndpointVerifiedForServer(extra, activeServerId))
            ) {
                return extra
            }
            return if (probeAndSwitchExtranetOnly(extra, activeServerId, emitWhenUnchanged = false)) extra else null
        }
        return raceAndSwitchRoutes(isManualTrigger = isManual)
    }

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
                _isRouteReachable.value = false
                _probeMessage.value = "未配置服务器地址"
                return@withContext null
            }

            val endpointsChanged = lastProbedEndpointsKey != null && lastProbedEndpointsKey != endpointsKey
            val effectiveCooldownMs = if (_isRouteReachable.value == false) {
                minOf(cooldownMs, UNREACHABLE_RETRY_COOLDOWN_MS)
            } else {
                cooldownMs
            }
            val nowMs = clockMs()
            if (!shouldAllowRouteProbe(nowMs, lastProbeAtMs, effectiveCooldownMs, bypassCooldown || endpointsChanged)) {
                val reachable = _isRouteReachable.value != false
                DiagnosticLogger.trace(TAG, "命中探测冷却(${effectiveCooldownMs}ms)，reachable=$reachable 当前线路=${securePrefs.serverUrl}")
                return@withContext if (reachable) securePrefs.serverUrl else null
            }

            _isProbing.value = true
            _probeMessage.value = "正在探测最佳线路..."
            DiagnosticLogger.trace(TAG, "开始线路探测 manual=$isManualTrigger bypass=$bypassCooldown")

            try {
                val activeServerId = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }
                val hasActiveSession = !securePrefs.token.isNullOrBlank() || securePrefs.hasCachedSessionAnchor()
                lastProbedEndpointsKey = endpointsKey

                val selected = when {
                    cleanIntra.isNotBlank() && cleanExtra.isBlank() ->
                        probeSingleEndpoint(cleanIntra, "内网", "家庭局域网", ConnectionManager.INTRANET_PROBE_TIMEOUT_MS, activeServerId, hasActiveSession, emitWhenUnchanged)
                    cleanIntra.isBlank() && cleanExtra.isNotBlank() ->
                        probeSingleEndpoint(cleanExtra, "外网", "云端外网", ConnectionManager.EXTRANET_PROBE_TIMEOUT_MS, activeServerId, hasActiveSession, emitWhenUnchanged)
                    else ->
                        raceDualEndpoints(cleanIntra, cleanExtra, activeServerId, hasActiveSession, emitWhenUnchanged)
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
        prefix: String,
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
        val mismatch = probe.isReachable && activeServerId != null
        _isRouteReachable.value = false
        _probeMessage.value = if (mismatch) "安全拦截：候选线路服务器指纹与当前会话不匹配" else formatProbeFailureReason(prefix, probe)
        DiagnosticLogger.log(TAG, "W", "单轨探测不可达 url=$url ok=${probe.isReachable} code=${probe.httpCode} err=${probe.errorMessage}", alwaysRecord = true)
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
        var fallbackReason = "内网不可达"
        var lastIntraProbe: HealthProbeResult? = null
        var lastExtraProbe: HealthProbeResult? = null

        val bestUrl = coroutineScope {
            val intraDeferred = async { connectionManager.probeHealth(cleanIntra, 2000L) }
            // 内网先发 200ms 窗口，避免在家连 Wi-Fi 时同步拉起无意义的外网探测 Socket
            val extraDeferred = async { delay(INTRANET_HEAD_START_MS); connectionManager.probeHealth(cleanExtra, ConnectionManager.EXTRANET_PROBE_TIMEOUT_MS) }

            val intraProbe = intraDeferred.await()
            lastIntraProbe = intraProbe
            if (isProbeAcceptableForActiveSession(intraProbe, activeServerId, hasActiveSession)) {
                extraDeferred.cancel()
                cleanIntra
            } else {
                val intraMismatch = intraProbe.isReachable && activeServerId != null
                if (intraMismatch) {
                    rejectedByMismatch = true
                    DiagnosticLogger.log(TAG, "W", "拦截局域网异服 IP 碰撞: expected=$activeServerId actual=${intraProbe.normalizedServerId}", alwaysRecord = true)
                }
                fallbackReason = formatIntranetFallbackSummary(intraProbe, intraMismatch)
                DiagnosticLogger.trace(TAG, "内网探测未命中 url=$cleanIntra ok=${intraProbe.isReachable} code=${intraProbe.httpCode} err=${intraProbe.errorMessage}")
                val extraProbe = extraDeferred.await()
                lastExtraProbe = extraProbe
                if (isProbeAcceptableForActiveSession(extraProbe, activeServerId, hasActiveSession)) {
                    cleanExtra
                } else {
                    if (extraProbe.isReachable && activeServerId != null) {
                        rejectedByMismatch = true
                        DiagnosticLogger.log(TAG, "W", "拦截异服外网候选: expected=$activeServerId actual=${extraProbe.normalizedServerId}", alwaysRecord = true)
                    }
                    null
                }
            }
        }

        return if (bestUrl != null) {
            val channelDesc = if (bestUrl == cleanIntra) "家庭局域网 (极速)" else "云端外网 ($fallbackReason)"
            applyRoute(bestUrl, channelDesc, emitWhenUnchanged = emitWhenUnchanged)
            bestUrl
        } else {
            _isRouteReachable.value = false
            _probeMessage.value = if (rejectedByMismatch) "安全拦截：候选线路服务器指纹与当前会话不匹配" else formatDualUnreachableSummary(lastIntraProbe, lastExtraProbe)
            DiagnosticLogger.log(TAG, "W", "双轨探测均不可达 mismatch=$rejectedByMismatch intra=($cleanIntra ok=${lastIntraProbe?.isReachable} code=${lastIntraProbe?.httpCode} err=${lastIntraProbe?.errorMessage}) extra=($cleanExtra ok=${lastExtraProbe?.isReachable} code=${lastExtraProbe?.httpCode} err=${lastExtraProbe?.errorMessage})", alwaysRecord = true)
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
            if (securePrefs.cachedAnchorServerId.isNullOrBlank()) securePrefs.cachedAnchorServerId = observedId
        }
        return true
    }

    suspend fun checkHealth(url: String, timeoutMs: Long = ConnectionManager.INTRANET_PROBE_TIMEOUT_MS): Boolean =
        connectionManager.probeHealth(url, timeoutMs).isReachable

    private fun applyRoute(cleanUrl: String, channelDesc: String, emitWhenUnchanged: Boolean = false) {
        val current = normalizeServerUrl(securePrefs.serverUrl)
        val target = normalizeServerUrl(cleanUrl)
        _isRouteReachable.value = true
        _probeMessage.value = "已连接: $channelDesc"
        if (current == target) {
            if (emitWhenUnchanged && target.isNotBlank()) _routeReadyEvents.tryEmit(target)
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
