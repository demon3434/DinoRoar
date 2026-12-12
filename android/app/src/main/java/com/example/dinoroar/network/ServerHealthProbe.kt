package com.example.dinoroar.network

import android.net.Network
import android.net.NetworkCapabilities
import com.example.dinoroar.data.sync.ResetScope
import kotlinx.serialization.json.Json

/**
 * 归一化服务器基地址（去首尾空格与末尾斜杠）。
 */
fun normalizeServerUrl(raw: String?): String = raw?.trim()?.removeSuffix("/") ?: ""

/**
 * 单端 `/api/health` 探测结果。
 */
data class HealthProbeResult(
    val url: String,
    val isReachable: Boolean,
    val serverId: String? = null,
    val httpCode: Int? = null,
    val errorMessage: String? = null
) {
    val normalizedServerId: String?
        get() = serverId?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * 健康检查响应 JSON 解析器，兼容缺少 `server_id` 的老版服务端。
 */
object HealthResponseParser {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun parseResponse(body: String?): HealthCheckResponse? {
        if (body.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString(HealthCheckResponse.serializer(), body)
        }.getOrNull()
    }

    fun parseServerId(body: String?): String? =
        parseResponse(body)?.server_id?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * 内外网双轨端点并发探测与 `server_id` 一致性评估结论。
 */
sealed interface DualEndpointProbeDecision {
    /** 两端均可连通但指纹不一致（含不同非空指纹及新旧混配），必须阻断保存/登录 */
    data class MismatchedEndpoints(
        val intranetResult: HealthProbeResult,
        val extranetResult: HealthProbeResult
    ) : DualEndpointProbeDecision

    /** 至少一端连通且所有连通端返回一致的非空 `server_id` */
    data class ResolvedServer(
        val preferredUrl: String,
        val serverId: String,
        val intranetResult: HealthProbeResult? = null,
        val extranetResult: HealthProbeResult? = null
    ) : DualEndpointProbeDecision

    /** 连通的服务端未提供 `server_id`（老版本后端） */
    data class LegacyServerWithoutId(
        val preferredUrl: String,
        val intranetResult: HealthProbeResult? = null,
        val extranetResult: HealthProbeResult? = null
    ) : DualEndpointProbeDecision

    /** 内外网均不可达或未填写有效地址 */
    data class Unreachable(
        val intranetResult: HealthProbeResult? = null,
        val extranetResult: HealthProbeResult? = null
    ) : DualEndpointProbeDecision
}

/**
 * 根据内网与外网探测结果评估双轨一致性：
 * - 两端均连通且 `normalizedServerId` 不一致（包括一侧有值另一侧为 null）直接判定为 [DualEndpointProbeDecision.MismatchedEndpoints]；
 * - 两端一致且非空（或单端连通且非空）判定为 [DualEndpointProbeDecision.ResolvedServer]，优先选取内网地址；
 * - 连通但无指纹时判定为 [DualEndpointProbeDecision.LegacyServerWithoutId]；
 * - 均不可达时判定为 [DualEndpointProbeDecision.Unreachable]。
 */
fun evaluateDualEndpointProbe(
    intranetResult: HealthProbeResult?,
    extranetResult: HealthProbeResult?
): DualEndpointProbeDecision {
    val intraOk = intranetResult?.takeIf { it.isReachable }
    val extraOk = extranetResult?.takeIf { it.isReachable }

    if (intraOk == null && extraOk == null) {
        return DualEndpointProbeDecision.Unreachable(intranetResult, extranetResult)
    }

    if (intraOk != null && extraOk != null) {
        val intraId = intraOk.normalizedServerId
        val extraId = extraOk.normalizedServerId
        if (intraId != extraId) {
            return DualEndpointProbeDecision.MismatchedEndpoints(intraOk, extraOk)
        }
        return if (intraId != null) {
            DualEndpointProbeDecision.ResolvedServer(
                preferredUrl = intraOk.url,
                serverId = intraId,
                intranetResult = intranetResult,
                extranetResult = extranetResult
            )
        } else {
            DualEndpointProbeDecision.LegacyServerWithoutId(
                preferredUrl = intraOk.url,
                intranetResult = intranetResult,
                extranetResult = extranetResult
            )
        }
    }

    val singleOk = intraOk ?: extraOk!!
    val singleId = singleOk.normalizedServerId
    return if (singleId != null) {
        DualEndpointProbeDecision.ResolvedServer(
            preferredUrl = singleOk.url,
            serverId = singleId,
            intranetResult = intranetResult,
            extranetResult = extranetResult
        )
    } else {
        DualEndpointProbeDecision.LegacyServerWithoutId(
            preferredUrl = singleOk.url,
            intranetResult = intranetResult,
            extranetResult = extranetResult
        )
    }
}

/**
 * 登录提交前的会话归属锚点比对结果。
 */
sealed interface LoginAnchorDecision {
    /** 本地无前序会话残留锚点，直接按新登录执行 */
    data object CleanStart : LoginAnchorDecision

    /** 目标 `(serverId, username)` 与本地残留锚点完全一致，零清理保留离线日记 */
    data object SameSessionResume : LoginAnchorDecision

    /** 账号或服务器发生变更，必须在写凭证前弹窗确认并原子清理前序残留 */
    data class ConflictRequiresReset(
        val resetScope: ResetScope,
        val previousUsername: String,
        val isServerChanged: Boolean,
        val isUserChanged: Boolean
    ) : LoginAnchorDecision
}

/**
 * 校验登录目标 `(targetServerId, inputUsername)` 与本地残留会话锚点是否归属同一会话。
 */
fun evaluateLoginAnchor(
    anchorServerId: String?,
    anchorUsername: String?,
    targetServerId: String?,
    inputUsername: String,
    previousKnownUrls: Set<String> = emptySet(),
    targetUrl: String = ""
): LoginAnchorDecision {
    val normAnchorServerId = anchorServerId?.trim()?.takeIf { it.isNotEmpty() }
    val normAnchorUser = anchorUsername?.trim()?.takeIf { it.isNotEmpty() }
    val normTargetServerId = targetServerId?.trim()?.takeIf { it.isNotEmpty() }
    val normInputUser = inputUsername.trim()
    val normTargetUrl = normalizeServerUrl(targetUrl)
    val normalizedKnownUrls = previousKnownUrls.map { normalizeServerUrl(it) }.filter { it.isNotEmpty() }.toSet()

    if (normAnchorUser == null && normAnchorServerId == null) {
        return LoginAnchorDecision.CleanStart
    }

    val isUserChanged = normAnchorUser != null && normAnchorUser != normInputUser
    val isServerChanged = when {
        normAnchorServerId != null && normTargetServerId != null -> normAnchorServerId != normTargetServerId
        normAnchorServerId != null && normTargetServerId == null -> true
        normAnchorServerId == null && normalizedKnownUrls.isNotEmpty() && normTargetUrl.isNotEmpty() -> {
            normTargetUrl !in normalizedKnownUrls
        }
        else -> false
    }

    if (!isServerChanged && !isUserChanged) {
        return LoginAnchorDecision.SameSessionResume
    }

    return LoginAnchorDecision.ConflictRequiresReset(
        resetScope = if (isServerChanged) ResetScope.FULL_SERVER_RESET else ResetScope.USER_ONLY,
        previousUsername = normAnchorUser.orEmpty(),
        isServerChanged = isServerChanged,
        isUserChanged = isUserChanged
    )
}

/**
 * 物理网络传输通道分类，用于屏蔽同通道下的 RSSI / 带宽抖动。
 */
enum class NetworkTransportKind {
    NONE,
    WIFI,
    CELLULAR,
    ETHERNET,
    OTHER
}

/**
 * 抽象网络拓扑签名：仅提取网络句柄、通道类型、VPN、校验状态与互联网能力。
 */
data class NetworkSignature(
    val networkHandle: Long,
    val transport: NetworkTransportKind,
    val isVpn: Boolean,
    val isValidated: Boolean,
    val hasInternet: Boolean
)

/**
 * 判定网络签名是否发生实质拓扑变更。
 */
fun shouldProcessNetworkSignature(
    previous: NetworkSignature?,
    current: NetworkSignature
): Boolean = previous == null || previous != current

/**
 * 判定路由探测是否满足冷却放行条件。
 */
fun shouldAllowRouteProbe(
    nowMs: Long,
    lastProbeAtMs: Long,
    cooldownMs: Long,
    bypassCooldown: Boolean
): Boolean {
    if (bypassCooldown) return true
    if (lastProbeAtMs <= 0L) return true
    return (nowMs - lastProbeAtMs) >= cooldownMs
}

/**
 * 从系统 [Network] 与 [NetworkCapabilities] 提取防抖拓扑签名。
 */
fun extractNetworkSignature(network: Network, caps: NetworkCapabilities?): NetworkSignature {
    if (caps == null) {
        return NetworkSignature(0L, NetworkTransportKind.NONE, isVpn = false, isValidated = false, hasInternet = false)
    }
    val transport = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransportKind.WIFI
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransportKind.CELLULAR
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransportKind.ETHERNET
        else -> NetworkTransportKind.OTHER
    }
    return NetworkSignature(
        networkHandle = network.networkHandle,
        transport = transport,
        isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
        isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    )
}

/**
 * 判断地址主机名是否归属 RFC 1918 私有局域网或本地回环网段。
 */
fun isPrivateNetworkAddress(url: String): Boolean {
    if (url.isBlank()) return false
    val host = url.trim().removePrefix("http://").removePrefix("https://")
        .substringBefore("/").substringBefore(":").lowercase()
    if (host == "localhost" || host == "127.0.0.1") return true
    if (host.startsWith("192.168.") || host.startsWith("10.")) return true
    if (host.startsWith("172.")) {
        val parts = host.split(".")
        val second = parts.getOrNull(1)?.toIntOrNull() ?: 0
        if (second in 16..31) return true
    }
    return false
}

