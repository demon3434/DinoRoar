package com.example.dinoroar.ui.common

import android.app.Activity
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.NavKey
import com.example.dinoroar.CamouflageGame
import com.example.dinoroar.NineGridLock
import com.example.dinoroar.appupdate.AppUpdateDownloadState
import com.example.dinoroar.appupdate.AppUpdateInstaller
import com.example.dinoroar.appupdate.AppUpdateManager
import com.example.dinoroar.appupdate.AppUpdateUiEvent
import com.example.dinoroar.data.local.ActivityStateTracker
import com.example.dinoroar.theme.AppThemeColors
import java.io.File

/**
 * 全局应用自更新宿主组件。
 *
 * 职责：
 * 1. 仅在栈顶为非伪装/非锁屏安全页时展示更新弹窗，保护隐私；
 * 2. 托管未知来源安装权限申请回调与 [ActivityStateTracker] 防误锁屏豁免；
 * 3. 统一处理 Toast 反馈与 FileProvider 安装器唤起。
 */
@Composable
fun AppUpdateHost(
    appUpdateManager: AppUpdateManager,
    currentTopKey: NavKey?,
    appColors: AppThemeColors
) {
    val context = LocalContext.current
    val uiState by appUpdateManager.uiState.collectAsState()
    val isSafeOverlayScreen = currentTopKey != CamouflageGame && currentTopKey != NineGridLock
    val latestIsSafeOverlay by rememberUpdatedState(isSafeOverlayScreen)

    LaunchedEffect(isSafeOverlayScreen) {
        appUpdateManager.onSafeOverlayChanged(isSafeOverlayScreen)
    }

    val keepScreenOn = uiState.showDialog && isSafeOverlayScreen &&
        (uiState.downloadState is AppUpdateDownloadState.Downloading ||
            uiState.downloadState is AppUpdateDownloadState.Verifying)
    DisposableEffect(keepScreenOn, context) {
        val window = (context as? Activity)?.window
        if (keepScreenOn && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (keepScreenOn && window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    var pendingInstallFile by remember { mutableStateOf<File?>(null) }
    var showPermissionGuideDialog by remember { mutableStateOf(false) }

    fun launchInstaller(apkFile: File) {
        val result = AppUpdateInstaller.launchApkInstaller(context, apkFile)
        result.onFailure { err ->
            Toast.makeText(
                context,
                "无法打开系统安装器：${err.message ?: "请检查文件权限"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        ActivityStateTracker.onSystemExternalJumpFinished()
        val file = pendingInstallFile
        pendingInstallFile = null
        if (file != null && file.isFile && AppUpdateInstaller.canRequestPackageInstalls(context)) {
            launchInstaller(file)
        } else if (file != null) {
            Toast.makeText(context, "未授予安装权限，可再次点击「立即安装」开启", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestInstallWithPermissionGuard(apkFile: File) {
        if (!AppUpdateInstaller.canRequestPackageInstalls(context)) {
            pendingInstallFile = apkFile
            showPermissionGuideDialog = true
            return
        }
        launchInstaller(apkFile)
    }

    LaunchedEffect(appUpdateManager) {
        appUpdateManager.events.collect { event ->
            when (event) {
                is AppUpdateUiEvent.ShowToast -> {
                    if (latestIsSafeOverlay) {
                        Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                    }
                }
                is AppUpdateUiEvent.TriggerInstall -> {
                    if (latestIsSafeOverlay) {
                        requestInstallWithPermissionGuard(event.apkFile)
                    } else {
                        // 当前恰好位于伪装游戏或锁屏页，等待用户解锁进入主页后通过弹窗提醒安装
                        appUpdateManager.reopenDialog()
                    }
                }
            }
        }
    }

    if (uiState.showDialog && isSafeOverlayScreen) {
        AppUpdateDialog(
            uiState = uiState,
            appColors = appColors,
            onStartDownload = { appUpdateManager.startDownload() },
            onCancelDownload = { appUpdateManager.cancelDownload() },
            onMinimizeToBackground = { appUpdateManager.minimizeDownloadToBackground() },
            onInstallReady = {
                val ready = uiState.downloadState as? AppUpdateDownloadState.ReadyToInstall
                if (ready != null) {
                    requestInstallWithPermissionGuard(ready.apkFile)
                }
            },
            onDismissSession = { appUpdateManager.dismissForCurrentSession() }
        )
    }

    if (showPermissionGuideDialog && isSafeOverlayScreen) {
        UnknownSourcesPermissionDialog(
            appColors = appColors,
            onGoSettings = {
                showPermissionGuideDialog = false
                val intent = AppUpdateInstaller.createUnknownSourcesIntent(context)
                ActivityStateTracker.onSystemExternalJumpStarted()
                runCatching {
                    unknownSourcesLauncher.launch(intent)
                }.onFailure {
                    ActivityStateTracker.onSystemExternalJumpFinished()
                    Toast.makeText(context, "无法打开系统安装权限设置页", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = {
                showPermissionGuideDialog = false
                pendingInstallFile = null
            }
        )
    }
}
