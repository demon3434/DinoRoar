package com.example.dinoroar.ui.settings

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.network.ConnectionManager
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.DualEndpointProbeDecision
import com.example.dinoroar.network.NetworkRouteManager
import com.example.dinoroar.network.NsdHelper
import com.example.dinoroar.appupdate.AppUpdateManager
import com.example.dinoroar.stt.SttModelManager
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.theme.ThemeList

enum class SettingMenuState {
    MAIN,                 // 一级菜单
    DINO_LOCK,            // 恐龙解锁设置 (二级)
    THEME_SELECT,         // 选择主题配色 (二级)
    SERVER_ADDRESS,       // 修改服务器地址 (二级)
    MEDIA_SETTINGS,       // 多媒体附件设置 (二级)
    VIDEO_QUALITY,        // 视频压缩档位 (三级)
    VOICE_STT,            // 语音识别与离线模型设置 (二级)
    DIAGNOSTIC_LOG,       // 诊断日志页面 (二级)
    CHANGE_PASSWORD       // 修改登录密码 (二级)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    nsdHelper: NsdHelper,
    connectionManager: ConnectionManager,
    networkRouteManager: NetworkRouteManager,
    securePrefs: SecurePrefs,
    repository: DataRepository,
    apiService: DinoApiService,
    sttModelManager: SttModelManager,
    appUpdateManager: AppUpdateManager,
    onThemeChanged: (Int) -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToEditPattern: () -> Unit,
    onLogout: () -> Unit,
    onDisconnect: () -> Unit,
    onConfirmServerSwitchReset: suspend (
        intranetUrl: String,
        extranetUrl: String,
        preferredUrl: String,
        probeDecision: DualEndpointProbeDecision?
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    var menuState by rememberSaveable { mutableStateOf(SettingMenuState.MAIN) }
    val sttUiState by sttModelManager.uiState.collectAsStateWithLifecycle()

    val appColors = LocalAppColors.current
    val darkBg = appColors.darkBg
    val cardBg = appColors.cardBg
    val neonBlue = appColors.neonBlue
    val neonAmber = appColors.neonAmber
    val neonRed = appColors.neonRed
    val neonGreen = appColors.neonGreen
    val textPrimary = appColors.textPrimary
    val textSecondary = appColors.textSecondary

    // 页面级联返回键处理
    val handleBackClick = {
        when (menuState) {
            SettingMenuState.MAIN -> onNavigateBack()
            SettingMenuState.VIDEO_QUALITY -> menuState = SettingMenuState.MEDIA_SETTINGS
            else -> menuState = SettingMenuState.MAIN
        }
    }

    // 始终保持 enabled = true，逐层回退二级/三级设置菜单或退回主页
    BackHandler(enabled = true) {
        if (menuState != SettingMenuState.MAIN) {
            handleBackClick()
        } else {
            onNavigateBack()
        }
    }

    AnimatedContent(
        targetState = menuState,
        transitionSpec = {
            val isPop = when {
                initialState != SettingMenuState.MAIN && targetState == SettingMenuState.MAIN -> true
                initialState == SettingMenuState.VIDEO_QUALITY && targetState == SettingMenuState.MEDIA_SETTINGS -> true
                else -> false
            }
            if (isPop) {
                slideInHorizontally(tween(300)) { -it } togetherWith slideOutHorizontally(tween(300)) { it }
            } else {
                slideInHorizontally(tween(300)) { it } togetherWith slideOutHorizontally(tween(300)) { -it }
            }
        },
        label = "MenuTransition",
        modifier = modifier.fillMaxSize()
    ) { targetState ->
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (targetState) {
                                SettingMenuState.MAIN -> "设置"
                                SettingMenuState.DINO_LOCK -> "恐龙序列解锁设置"
                                SettingMenuState.THEME_SELECT -> "主题颜色设置"
                                SettingMenuState.SERVER_ADDRESS -> "服务器地址配置"
                                SettingMenuState.MEDIA_SETTINGS -> "多媒体附件管理"
                                SettingMenuState.VIDEO_QUALITY -> "视频压缩质量"
                                SettingMenuState.VOICE_STT -> "语音识别设置"
                                SettingMenuState.DIAGNOSTIC_LOG -> "诊断与调试日志"
                                SettingMenuState.CHANGE_PASSWORD -> "修改登录密码"
                            },
                            color = neonAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { handleBackClick() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = neonAmber)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = darkBg)
                )
            },
            containerColor = darkBg
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (targetState) {
                    SettingMenuState.MAIN -> {
                        var isCamouflageEnabled by remember { mutableStateOf(securePrefs.isCamouflageEnabled) }
                        val currentThemeName = ThemeList.find { it.id == securePrefs.currentThemeId }?.name ?: "默认暗色"
                        val sttSubtitle = remember(sttUiState) {
                            "当前状态: ${sttModelManager.getCurrentEngineDisplayName()}"
                        }

                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = cardBg),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "🎮 开启游戏伪装",
                                            color = textPrimary,
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "未开启时，启动应用直接进行九宫格解锁",
                                            color = textSecondary,
                                            fontSize = 13.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    Switch(
                                        checked = isCamouflageEnabled,
                                        onCheckedChange = {
                                            isCamouflageEnabled = it
                                            securePrefs.isCamouflageEnabled = it
                                            Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = neonAmber,
                                            checkedTrackColor = neonAmber.copy(alpha = 0.5f)
                                        )
                                    )
                                }

                                SettingDivider(textSecondary)
                                SettingNavRow(
                                    title = "🔑 修改登录密码",
                                    subtitle = "定期修改密码以保障账户安全",
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { menuState = SettingMenuState.CHANGE_PASSWORD }
                                )

                                SettingDivider(textSecondary)
                                SettingNavRow(
                                    title = "🔒 恐龙解锁设置",
                                    subtitle = "显示与修改恐龙绘制解锁序列",
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { menuState = SettingMenuState.DINO_LOCK }
                                )

                                SettingDivider(textSecondary)
                                SettingNavRow(
                                    title = "🎨 主题颜色",
                                    subtitle = "当前主题: $currentThemeName",
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { menuState = SettingMenuState.THEME_SELECT }
                                )

                                SettingDivider(textSecondary)
                                SettingNavRow(
                                    title = "🌐 秘密基地服务器配置",
                                    subtitle = "修改内网与外网数据同步服务器地址",
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { menuState = SettingMenuState.SERVER_ADDRESS }
                                )

                                SettingDivider(textSecondary)
                                SettingNavRow(
                                    title = "📂 多媒体附件管理",
                                    subtitle = "设置同步网络与视频压缩质量",
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { menuState = SettingMenuState.MEDIA_SETTINGS }
                                )

                                SettingDivider(textSecondary)
                                SettingNavRow(
                                    title = "🎙️ 语音识别设置",
                                    subtitle = sttSubtitle,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { menuState = SettingMenuState.VOICE_STT }
                                )

                                SettingDivider(textSecondary)
                                SettingNavRow(
                                    title = "📋 诊断与调试日志",
                                    subtitle = "查看与复制多媒体视频压缩的调试日志",
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { menuState = SettingMenuState.DIAGNOSTIC_LOG }
                                )

                                SettingDivider(textSecondary)
                                SettingsAppUpdateRow(
                                    appUpdateManager = appUpdateManager,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    neonAmber = neonAmber,
                                    neonGreen = neonGreen
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Button(
                            onClick = { onLogout() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("退出账户登录", color = Color.White, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = { onDisconnect() },
                            colors = ButtonDefaults.buttonColors(containerColor = neonRed),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("断开服务器连接", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }

                    SettingMenuState.DINO_LOCK -> {
                        DinoLockSettingsSection(
                            securePrefs = securePrefs,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            neonBlue = neonBlue,
                            cardBg = cardBg,
                            onNavigateToEditPattern = onNavigateToEditPattern
                        )
                    }

                    SettingMenuState.THEME_SELECT -> {
                        ThemeSelectSettingsSection(
                            securePrefs = securePrefs,
                            textPrimary = textPrimary,
                            neonBlue = neonBlue,
                            neonGreen = neonGreen,
                            neonAmber = neonAmber,
                            cardBg = cardBg,
                            onThemeChanged = onThemeChanged
                        )
                    }

                    SettingMenuState.SERVER_ADDRESS -> {
                        ServerAddressSettingsSection(
                            securePrefs = securePrefs,
                            nsdHelper = nsdHelper,
                            connectionManager = connectionManager,
                            networkRouteManager = networkRouteManager,
                            repository = repository,
                            coroutineScope = coroutineScope,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            neonBlue = neonBlue,
                            neonGreen = neonGreen,
                            neonAmber = neonAmber,
                            neonRed = neonRed,
                            cardBg = cardBg,
                            onSaveComplete = { menuState = SettingMenuState.MAIN },
                            onConfirmServerSwitchReset = onConfirmServerSwitchReset
                        )
                    }

                    SettingMenuState.MEDIA_SETTINGS -> {
                        MediaSettingsSection(
                            securePrefs = securePrefs,
                            repository = repository,
                            coroutineScope = coroutineScope,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            neonAmber = neonAmber,
                            cardBg = cardBg,
                            onNavigateToVideoQuality = { menuState = SettingMenuState.VIDEO_QUALITY }
                        )
                    }

                    SettingMenuState.VIDEO_QUALITY -> {
                        VideoQualitySettingsSection(
                            securePrefs = securePrefs,
                            textPrimary = textPrimary,
                            neonBlue = neonBlue,
                            cardBg = cardBg,
                            onQualitySelected = { menuState = SettingMenuState.MEDIA_SETTINGS }
                        )
                    }

                    SettingMenuState.VOICE_STT -> {
                        VoiceSttSettingsSection(
                            sttModelManager = sttModelManager,
                            networkRouteManager = networkRouteManager,
                            coroutineScope = coroutineScope,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            neonBlue = neonBlue,
                            neonGreen = neonGreen,
                            neonAmber = neonAmber,
                            neonRed = neonRed,
                            cardBg = cardBg
                        )
                    }

                    SettingMenuState.DIAGNOSTIC_LOG -> {
                        DiagnosticLogSettingsSection(
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            neonBlue = neonBlue,
                            neonRed = neonRed,
                            neonAmber = neonAmber,
                            cardBg = cardBg
                        )
                    }

                    SettingMenuState.CHANGE_PASSWORD -> {
                        ChangePasswordSettingsSection(
                            apiService = apiService,
                            coroutineScope = coroutineScope,
                            onLogout = onLogout,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            neonAmber = neonAmber,
                            cardBg = cardBg
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingDivider(textSecondary: Color) {
    HorizontalDivider(
        color = textSecondary.copy(alpha = 0.12f),
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun SettingNavRow(
    title: String,
    subtitle: String,
    textPrimary: Color,
    textSecondary: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = textSecondary,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = textSecondary
        )
    }
}
