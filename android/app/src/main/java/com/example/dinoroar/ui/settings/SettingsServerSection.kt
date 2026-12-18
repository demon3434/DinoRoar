package com.example.dinoroar.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.ServerEndpointsMismatchDialog
import com.example.dinoroar.ServerFingerprintUnknownDialog
import com.example.dinoroar.ServerSwitchConfirmDialog
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.UnsyncedDataSummary
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.network.ConnectionManager
import com.example.dinoroar.network.DualEndpointProbeDecision
import com.example.dinoroar.network.NetworkRouteManager
import com.example.dinoroar.network.NsdHelper
import com.example.dinoroar.network.normalizeServerUrl
import com.example.dinoroar.theme.LocalAppColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private sealed interface ServerSaveDialogState {
    data class Mismatch(
        val intranetUrl: String,
        val intranetServerId: String?,
        val extranetUrl: String,
        val extranetServerId: String?
    ) : ServerSaveDialogState

    data class SwitchServer(
        val cleanIntra: String,
        val cleanExtra: String,
        val decision: DualEndpointProbeDecision.ResolvedServer,
        val unsyncedSummary: UnsyncedDataSummary,
        val unverifiedOtherChannelHint: String?
    ) : ServerSaveDialogState

    data class UnknownFingerprint(
        val cleanIntra: String,
        val cleanExtra: String,
        val fallbackUrl: String,
        val isOfflineUnreachable: Boolean,
        val missingActiveServerIdOnly: Boolean,
        val resolvedDecision: DualEndpointProbeDecision.ResolvedServer?,
        val unsyncedSummary: UnsyncedDataSummary
    ) : ServerSaveDialogState
}

/**
 * 内网与外网秘密同步服务器地址配置、NSD 自动发现及双轨 `server_id` 切服守卫区块。
 */
@Composable
fun ServerAddressSettingsSection(
    securePrefs: SecurePrefs,
    nsdHelper: NsdHelper,
    connectionManager: ConnectionManager,
    repository: DataRepository,
    coroutineScope: CoroutineScope,
    textPrimary: Color,
    textSecondary: Color,
    neonBlue: Color,
    neonGreen: Color,
    neonAmber: Color,
    neonRed: Color,
    cardBg: Color,
    onSaveComplete: () -> Unit,
    onConfirmServerSwitchReset: suspend (
        intranetUrl: String,
        extranetUrl: String,
        preferredUrl: String,
        probeDecision: DualEndpointProbeDecision?
    ) -> Unit,
    networkRouteManager: NetworkRouteManager? = null
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    var internalUrl by remember { mutableStateOf(securePrefs.intranetUrl ?: "") }
    var externalUrl by remember { mutableStateOf(securePrefs.extranetUrl ?: "") }

    var isScanningForServer by remember { mutableStateOf(false) }
    var isProbing by remember { mutableStateOf(false) }
    var dialogState by remember { mutableStateOf<ServerSaveDialogState?>(null) }
    val discoveredService by nsdHelper.discoveredService.collectAsState()

    LaunchedEffect(discoveredService, isScanningForServer) {
        if (isScanningForServer) {
            discoveredService?.let { service ->
                internalUrl = "http://${service.hostAddress}:${service.port}"
                isScanningForServer = false
                nsdHelper.stopDiscovery()
                Toast.makeText(context, "已成功自动发现内网服务器！", Toast.LENGTH_SHORT).show()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            nsdHelper.stopDiscovery()
        }
    }

    Text(
        text = "🌐 填写秘密同步服务器地址",
        color = textPrimary,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace
    )

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "🏠 内网同步服务器地址 (WiFi私有网络):",
                color = textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = internalUrl,
                onValueChange = { internalUrl = it },
                placeholder = { Text("例如: http://192.168.1.100:8080", color = textSecondary, fontSize = 12.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = textPrimary,
                    unfocusedTextColor = textPrimary,
                    focusedBorderColor = neonBlue,
                    unfocusedBorderColor = textSecondary
                ),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !isProbing
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "提示: 局域网基舱调试，同步媒体速度极快",
                color = textSecondary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    nsdHelper.startDiscovery()
                    isScanningForServer = true
                    Toast.makeText(context, "正在寻找局域网内秘密服务器...", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = neonGreen),
                modifier = Modifier.fillMaxWidth(),
                enabled = !isProbing
            ) {
                Text(
                    text = if (isScanningForServer) "正在扫描内网服务..." else "🔍 自动发现内网服务",
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "🌍 外网同步服务器地址 (互联网云端端点):",
                color = textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = externalUrl,
                onValueChange = { externalUrl = it },
                placeholder = { Text("例如: http://your-cloud-server.com:8080", color = textSecondary, fontSize = 12.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = textPrimary,
                    unfocusedTextColor = textPrimary,
                    focusedBorderColor = neonBlue,
                    unfocusedBorderColor = textSecondary
                ),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !isProbing
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "提示: 户外移动网络下与家人跨区域同步",
                color = textSecondary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }

    Button(
        onClick = {
            if (isProbing) return@Button
            nsdHelper.stopDiscovery()
            isScanningForServer = false

            val cleanIntra = normalizeServerUrl(internalUrl)
            val cleanExtra = normalizeServerUrl(externalUrl)
            if (cleanIntra.isBlank() && cleanExtra.isBlank()) {
                Toast.makeText(context, "请至少填写一个内网或外网服务器地址", Toast.LENGTH_SHORT).show()
                return@Button
            }

            if (cleanIntra == normalizeServerUrl(securePrefs.intranetUrl) &&
                cleanExtra == normalizeServerUrl(securePrefs.extranetUrl)
            ) {
                Toast.makeText(context, "服务器地址未发生变更", Toast.LENGTH_SHORT).show()
                onSaveComplete()
                return@Button
            }

            isProbing = true
            coroutineScope.launch {
                try {
                    // 老版本存量登录会话若尚未回填 activeServerId，先尝试从原地址补齐一次
                    var activeServerId = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }
                    val previousServerUrl = normalizeServerUrl(securePrefs.serverUrl)
                    if (activeServerId == null && !securePrefs.token.isNullOrBlank() && previousServerUrl.isNotBlank()) {
                        val oldProbe = connectionManager.probeHealth(previousServerUrl, 1200L)
                        oldProbe.normalizedServerId?.let { observedOldId ->
                            activeServerId = observedOldId
                            securePrefs.activeServerId = observedOldId
                            if (securePrefs.cachedAnchorServerId.isNullOrBlank()) {
                                securePrefs.cachedAnchorServerId = observedOldId
                            }
                        }
                    }

                    when (val decision = connectionManager.probeDualEndpoints(cleanIntra, cleanExtra)) {
                        is DualEndpointProbeDecision.MismatchedEndpoints -> {
                            dialogState = ServerSaveDialogState.Mismatch(
                                intranetUrl = decision.intranetResult.url,
                                intranetServerId = decision.intranetResult.normalizedServerId,
                                extranetUrl = decision.extranetResult.url,
                                extranetServerId = decision.extranetResult.normalizedServerId
                            )
                        }

                        is DualEndpointProbeDecision.ResolvedServer -> {
                            if (activeServerId != null && activeServerId == decision.serverId) {
                                persistSameServerAddresses(
                                    securePrefs = securePrefs,
                                    connectionManager = connectionManager,
                                    networkRouteManager = networkRouteManager,
                                    cleanIntra = cleanIntra,
                                    cleanExtra = cleanExtra,
                                    preferredUrl = decision.preferredUrl,
                                    resolvedDecision = decision
                                )
                                Toast.makeText(context, "已识别为同一服务器，地址已无缝保存！", Toast.LENGTH_SHORT).show()
                                onSaveComplete()
                            } else if (activeServerId != null) {
                                val summary = repository.getUnsyncedDataSummary()
                                val hint = buildUnverifiedOtherChannelHint(cleanIntra, cleanExtra, decision)
                                dialogState = ServerSaveDialogState.SwitchServer(
                                    cleanIntra = cleanIntra,
                                    cleanExtra = cleanExtra,
                                    decision = decision,
                                    unsyncedSummary = summary,
                                    unverifiedOtherChannelHint = hint
                                )
                            } else {
                                val summary = repository.getUnsyncedDataSummary()
                                dialogState = ServerSaveDialogState.UnknownFingerprint(
                                    cleanIntra = cleanIntra,
                                    cleanExtra = cleanExtra,
                                    fallbackUrl = decision.preferredUrl,
                                    isOfflineUnreachable = false,
                                    missingActiveServerIdOnly = true,
                                    resolvedDecision = decision,
                                    unsyncedSummary = summary
                                )
                            }
                        }

                        is DualEndpointProbeDecision.LegacyServerWithoutId -> {
                            val summary = repository.getUnsyncedDataSummary()
                            dialogState = ServerSaveDialogState.UnknownFingerprint(
                                cleanIntra = cleanIntra,
                                cleanExtra = cleanExtra,
                                fallbackUrl = decision.preferredUrl,
                                isOfflineUnreachable = false,
                                missingActiveServerIdOnly = false,
                                resolvedDecision = null,
                                unsyncedSummary = summary
                            )
                        }

                        is DualEndpointProbeDecision.Unreachable -> {
                            val summary = repository.getUnsyncedDataSummary()
                            dialogState = ServerSaveDialogState.UnknownFingerprint(
                                cleanIntra = cleanIntra,
                                cleanExtra = cleanExtra,
                                fallbackUrl = cleanIntra.ifBlank { cleanExtra },
                                isOfflineUnreachable = true,
                                missingActiveServerIdOnly = false,
                                resolvedDecision = null,
                                unsyncedSummary = summary
                            )
                        }
                    }
                } finally {
                    isProbing = false
                }
            }
        },
        colors = ButtonDefaults.buttonColors(containerColor = neonAmber),
        enabled = !isProbing,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        if (isProbing) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = Color.Black,
                strokeWidth = 2.dp
            )
        } else {
            Text("保存配置地址", color = Color.Black, fontWeight = FontWeight.Bold)
        }
    }

    when (val currentDialog = dialogState) {
        is ServerSaveDialogState.Mismatch -> {
            ServerEndpointsMismatchDialog(
                intranetUrl = currentDialog.intranetUrl,
                intranetServerId = currentDialog.intranetServerId,
                extranetUrl = currentDialog.extranetUrl,
                extranetServerId = currentDialog.extranetServerId,
                appColors = appColors,
                onDismiss = { dialogState = null }
            )
        }

        is ServerSaveDialogState.SwitchServer -> {
            ServerSwitchConfirmDialog(
                unsyncedSummary = currentDialog.unsyncedSummary,
                unverifiedOtherChannelHint = currentDialog.unverifiedOtherChannelHint,
                appColors = appColors,
                onDismiss = { dialogState = null },
                onConfirmSwitch = {
                    dialogState = null
                    coroutineScope.launch {
                        onConfirmServerSwitchReset(
                            currentDialog.cleanIntra,
                            currentDialog.cleanExtra,
                            currentDialog.decision.preferredUrl,
                            currentDialog.decision
                        )
                    }
                }
            )
        }

        is ServerSaveDialogState.UnknownFingerprint -> {
            ServerFingerprintUnknownDialog(
                isOfflineUnreachable = currentDialog.isOfflineUnreachable,
                missingActiveServerIdOnly = currentDialog.missingActiveServerIdOnly,
                unsyncedSummary = currentDialog.unsyncedSummary,
                appColors = appColors,
                onSaveUrlOnly = {
                    dialogState = null
                    persistSameServerAddresses(
                        securePrefs = securePrefs,
                        connectionManager = connectionManager,
                        networkRouteManager = networkRouteManager,
                        cleanIntra = currentDialog.cleanIntra,
                        cleanExtra = currentDialog.cleanExtra,
                        preferredUrl = currentDialog.fallbackUrl,
                        resolvedDecision = currentDialog.resolvedDecision
                    )
                    Toast.makeText(context, "同步端点服务器地址已保存！", Toast.LENGTH_SHORT).show()
                    onSaveComplete()
                },
                onSwitchAndReset = {
                    dialogState = null
                    coroutineScope.launch {
                        onConfirmServerSwitchReset(
                            currentDialog.cleanIntra,
                            currentDialog.cleanExtra,
                            currentDialog.fallbackUrl,
                            currentDialog.resolvedDecision
                        )
                    }
                },
                onDismiss = { dialogState = null }
            )
        }

        null -> Unit
    }
}

private fun persistSameServerAddresses(
    securePrefs: SecurePrefs,
    connectionManager: ConnectionManager,
    networkRouteManager: NetworkRouteManager?,
    cleanIntra: String,
    cleanExtra: String,
    preferredUrl: String,
    resolvedDecision: DualEndpointProbeDecision.ResolvedServer?
) {
    connectionManager.clearVerifiedEndpoints()
    securePrefs.intranetUrl = cleanIntra
    securePrefs.extranetUrl = cleanExtra
    if (preferredUrl.isNotBlank()) {
        securePrefs.serverUrl = preferredUrl
        connectionManager.forceConnection(preferredUrl)
    }
    if (resolvedDecision != null) {
        if (securePrefs.activeServerId.isNullOrBlank()) {
            securePrefs.activeServerId = resolvedDecision.serverId
        }
        if (securePrefs.cachedAnchorServerId.isNullOrBlank()) {
            securePrefs.cachedAnchorServerId = resolvedDecision.serverId
        }
        connectionManager.registerVerifiedDecision(resolvedDecision)
        networkRouteManager?.markRouteVerified(preferredUrl, cleanIntra, cleanExtra)
    } else {
        networkRouteManager?.resetRouteCache()
    }
}

private fun buildUnverifiedOtherChannelHint(
    cleanIntra: String,
    cleanExtra: String,
    decision: DualEndpointProbeDecision.ResolvedServer
): String? {
    val intraUnreachable = cleanIntra.isNotBlank() && decision.intranetResult?.isReachable != true
    val extraUnreachable = cleanExtra.isNotBlank() && decision.extranetResult?.isReachable != true
    return when {
        intraUnreachable -> "内网地址当前暂未连通，请确认内网地址也已指向目标新服务器。"
        extraUnreachable -> "外网地址当前暂未连通，请确认外网地址也已同步指向目标新服务器（若仍指向旧服，稍后切网时将被自动拦截）。"
        else -> null
    }
}
