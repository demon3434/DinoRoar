package com.example.dinoroar.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.LoginSessionConflictDialog
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.UnsyncedDataSummary
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.sync.SessionResetCoordinator
import com.example.dinoroar.network.ConnectionManager
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.DualEndpointProbeDecision
import com.example.dinoroar.network.LoginAnchorDecision
import com.example.dinoroar.network.NsdHelper
import com.example.dinoroar.network.evaluateLoginAnchor
import com.example.dinoroar.network.normalizeServerUrl
import com.example.dinoroar.theme.LocalAppColors
import kotlinx.coroutines.launch

private data class PendingLoginConflictState(
    val conflict: LoginAnchorDecision.ConflictRequiresReset,
    val unsyncedSummary: UnsyncedDataSummary,
    val username: String,
    val password: String,
    val cleanIntra: String,
    val cleanExtra: String,
    val connectedUrl: String,
    val targetServerId: String?,
    val resolvedDecision: DualEndpointProbeDecision.ResolvedServer?
)

@Composable
fun LoginScreen(
    nsdHelper: NsdHelper,
    connectionManager: ConnectionManager,
    apiService: DinoApiService,
    securePrefs: SecurePrefs,
    repository: DataRepository,
    sessionResetCoordinator: SessionResetCoordinator,
    onLoginSuccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val context = LocalContext.current
    val appColors = LocalAppColors.current

    // 优先回显 401 锚点保留的原用户名
    val initialUsername = remember {
        securePrefs.cachedAnchorUsername?.takeIf { it.isNotBlank() } ?: securePrefs.username
    }
    var username by remember { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf("") }

    // L1 设备级全局服务器地址回显；已有配置时保留用户清空白栏的选择，不再回填占位域名
    val hasConfiguredAnyUrl = remember {
        !securePrefs.serverUrl.isNullOrBlank() ||
            !securePrefs.intranetUrl.isNullOrBlank() ||
            !securePrefs.extranetUrl.isNullOrBlank()
    }
    var intranetUrl by remember {
        mutableStateOf(
            if (hasConfiguredAnyUrl) securePrefs.intranetUrl.orEmpty()
            else "http://192.168.1.100:8080"
        )
    }
    var extranetUrl by remember {
        mutableStateOf(
            if (hasConfiguredAnyUrl) securePrefs.extranetUrl.orEmpty()
            else "http://yourdomain.com:8080"
        )
    }

    val discoveredService by nsdHelper.discoveredService.collectAsState()
    var autoDiscoveredLabel by remember { mutableStateOf<String?>(null) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pendingConflict by remember { mutableStateOf<PendingLoginConflictState?>(null) }

    val hasAnchorHint = remember(
        securePrefs.cachedAnchorUsername,
        securePrefs.cachedAnchorServerId
    ) {
        securePrefs.hasCachedSessionAnchor()
    }

    LaunchedEffect(Unit) {
        nsdHelper.startDiscovery()
    }

    LaunchedEffect(discoveredService) {
        discoveredService?.let { service ->
            val discoveredUrl = "http://${service.hostAddress}:${service.port}"
            if (intranetUrl.isEmpty() || intranetUrl == "http://192.168.1.100:8080") {
                intranetUrl = discoveredUrl
                autoDiscoveredLabel = "（已自动发现局域网服务器）"
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            nsdHelper.stopDiscovery()
        }
    }

    val darkBg = Color(0xFF121214)
    val panelBg = Color(0xFF1E1E22)
    val neonBlue = Color(0xFF00E5FF)
    val neonGreen = Color(0xFF00FF66)
    val neonAmber = Color(0xFFFFB300)

    suspend fun performLogin(
        inputUsername: String,
        inputPassword: String,
        cleanIntra: String,
        cleanExtra: String,
        connectedUrl: String,
        targetServerId: String?,
        resolvedDecision: DualEndpointProbeDecision.ResolvedServer?
    ) {
        securePrefs.serverUrl = connectedUrl
        securePrefs.intranetUrl = cleanIntra
        securePrefs.extranetUrl = cleanExtra
        connectionManager.forceConnection(connectedUrl)
        if (resolvedDecision != null) {
            connectionManager.registerVerifiedDecision(resolvedDecision)
        }

        try {
            val tokenRes = apiService.login(inputUsername, inputPassword)
            securePrefs.token = tokenRes.access_token
            securePrefs.username = inputUsername
            securePrefs.updateSessionAnchor(targetServerId, inputUsername)

            val profile = apiService.getMe()
            securePrefs.lockPattern = profile.lock_pattern
            securePrefs.nickname = profile.nickname ?: ""

            isLoading = false
            onLoginSuccess()
        } catch (e: Exception) {
            securePrefs.clearAuthTokenOnly()
            isLoading = false
            errorMessage = "登录失败: ${e.message ?: "用户名或密码错误"}"
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(darkBg)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .verticalScroll(scrollState),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = panelBg)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "🦕 登录秘密基地 🦖",
                    color = neonAmber,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(14.dp))

                if (hasAnchorHint) {
                    Text(
                        text = "📌 本机留有账号「${securePrefs.cachedAnchorUsername}」的离线记录；" +
                            "原账号重新登录会完整保留，切换账号或服务器时会先提醒您。",
                        color = neonAmber,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    )
                }

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("孩子账号", color = Color.Gray) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = neonBlue,
                        unfocusedBorderColor = Color.Gray
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("登录密码", color = Color.Gray) },
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = neonBlue,
                        unfocusedBorderColor = Color.Gray
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = Color.DarkGray.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = intranetUrl,
                    onValueChange = {
                        intranetUrl = it
                        autoDiscoveredLabel = null
                    },
                    label = { Text("内网服务器 URL (局域网优先)", color = Color.Gray) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = neonGreen,
                        unfocusedBorderColor = Color.Gray
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (autoDiscoveredLabel != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = autoDiscoveredLabel!!,
                        color = neonGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.align(Alignment.Start)
                    )
                }

                val isScanning by nsdHelper.isScanning.collectAsState()

                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        nsdHelper.startDiscovery()
                        errorMessage = null
                        val currentDiscovered = nsdHelper.discoveredService.value
                        if (currentDiscovered != null) {
                            intranetUrl = "http://${currentDiscovered.hostAddress}:${currentDiscovered.port}"
                            autoDiscoveredLabel = "（已自动发现局域网服务器）"
                            android.widget.Toast.makeText(context, "已成功发现服务器并回填！", android.widget.Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        android.widget.Toast.makeText(context, "正在寻找局域网内秘密服务器...", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = neonGreen),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isScanning) "🔍 正在自动发现中..." else "🔍 自动发现内网服务",
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = extranetUrl,
                    onValueChange = { extranetUrl = it },
                    label = { Text("外网服务器 URL (公网直连)", color = Color.Gray) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = neonGreen,
                        unfocusedBorderColor = Color.Gray
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = errorMessage!!,
                        color = Color.Red,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                if (isLoading) {
                    CircularProgressIndicator(color = neonBlue)
                } else {
                    Button(
                        onClick = {
                            val inputUser = username.trim()
                            val cleanIntra = normalizeServerUrl(intranetUrl)
                            val cleanExtra = normalizeServerUrl(extranetUrl)
                            if (inputUser.isBlank() || password.isBlank()) {
                                errorMessage = "请输入账号和密码"
                                return@Button
                            }
                            if (cleanIntra.isBlank() && cleanExtra.isBlank()) {
                                errorMessage = "请输入至少一个服务器 URL"
                                return@Button
                            }

                            isLoading = true
                            errorMessage = null

                            coroutineScope.launch {
                                val probeDecision = connectionManager.probeDualEndpoints(cleanIntra, cleanExtra)
                                val connectedUrl: String
                                val targetServerId: String?
                                val resolvedDecision: DualEndpointProbeDecision.ResolvedServer?

                                when (probeDecision) {
                                    is DualEndpointProbeDecision.MismatchedEndpoints -> {
                                        isLoading = false
                                        errorMessage = "内网与外网地址指向的不是同一台服务器，请同步修改或清空其中一栏后再试"
                                        return@launch
                                    }

                                    is DualEndpointProbeDecision.Unreachable -> {
                                        isLoading = false
                                        errorMessage = "连接服务器失败：内外网均不可达，请检查网络设置及地址"
                                        return@launch
                                    }

                                    is DualEndpointProbeDecision.ResolvedServer -> {
                                        connectedUrl = probeDecision.preferredUrl
                                        targetServerId = probeDecision.serverId
                                        resolvedDecision = probeDecision
                                    }

                                    is DualEndpointProbeDecision.LegacyServerWithoutId -> {
                                        connectedUrl = probeDecision.preferredUrl
                                        targetServerId = null
                                        resolvedDecision = null
                                    }
                                }

                                val anchorServerId = securePrefs.cachedAnchorServerId?.takeIf { it.isNotBlank() }
                                    ?: securePrefs.activeServerId?.takeIf { it.isNotBlank() }
                                val anchorUsername = securePrefs.cachedAnchorUsername?.takeIf { it.isNotBlank() }
                                    ?: securePrefs.username.takeIf { it.isNotBlank() }
                                val knownUrls = listOfNotNull(
                                    securePrefs.serverUrl,
                                    securePrefs.intranetUrl,
                                    securePrefs.extranetUrl
                                ).map { normalizeServerUrl(it) }.filter { it.isNotEmpty() }.toSet()

                                when (
                                    val anchorDecision = evaluateLoginAnchor(
                                        anchorServerId = anchorServerId,
                                        anchorUsername = anchorUsername,
                                        targetServerId = targetServerId,
                                        inputUsername = inputUser,
                                        previousKnownUrls = knownUrls,
                                        targetUrl = connectedUrl
                                    )
                                ) {
                                    LoginAnchorDecision.CleanStart,
                                    LoginAnchorDecision.SameSessionResume -> {
                                        performLogin(
                                            inputUsername = inputUser,
                                            inputPassword = password,
                                            cleanIntra = cleanIntra,
                                            cleanExtra = cleanExtra,
                                            connectedUrl = connectedUrl,
                                            targetServerId = targetServerId,
                                            resolvedDecision = resolvedDecision
                                        )
                                    }

                                    is LoginAnchorDecision.ConflictRequiresReset -> {
                                        val unsyncedSummary = repository.getUnsyncedDataSummary()
                                        isLoading = false
                                        pendingConflict = PendingLoginConflictState(
                                            conflict = anchorDecision,
                                            unsyncedSummary = unsyncedSummary,
                                            username = inputUser,
                                            password = password,
                                            cleanIntra = cleanIntra,
                                            cleanExtra = cleanExtra,
                                            connectedUrl = connectedUrl,
                                            targetServerId = targetServerId,
                                            resolvedDecision = resolvedDecision
                                        )
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = neonBlue),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("进入秘密基地", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    pendingConflict?.let { state ->
        LoginSessionConflictDialog(
            conflict = state.conflict,
            unsyncedSummary = state.unsyncedSummary,
            appColors = appColors,
            onDismiss = {
                pendingConflict = null
            },
            onConfirmResetAndLogin = {
                pendingConflict = null
                isLoading = true
                errorMessage = null
                coroutineScope.launch {
                    sessionResetCoordinator.reset(
                        scope = state.conflict.resetScope,
                        clearActiveServerUrl = false
                    )
                    connectionManager.clearVerifiedEndpoints()
                    performLogin(
                        inputUsername = state.username,
                        inputPassword = state.password,
                        cleanIntra = state.cleanIntra,
                        cleanExtra = state.cleanExtra,
                        connectedUrl = state.connectedUrl,
                        targetServerId = state.targetServerId,
                        resolvedDecision = state.resolvedDecision
                    )
                }
            }
        )
    }
}
