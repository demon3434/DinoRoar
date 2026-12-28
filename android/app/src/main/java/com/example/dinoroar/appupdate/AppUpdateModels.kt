package com.example.dinoroar.appupdate

import java.io.File

/**
 * 服务端发布的最新 Android 安装包信息模型。
 */
data class RemoteAppRelease(
    val versionCode: Long,
    val versionName: String,
    val packageName: String,
    val abiList: List<String>,
    val fileName: String,
    val fileSize: Long,
    val sha256: String,
    val releaseNotes: String,
    val uploadedAt: String?,
    val downloadUrl: String
)

/**
 * 应用自更新下载状态机。
 */
sealed interface AppUpdateDownloadState {
    data object Idle : AppUpdateDownloadState

    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : AppUpdateDownloadState

    data class PausedForResume(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val reason: String
    ) : AppUpdateDownloadState

    data object Verifying : AppUpdateDownloadState

    data class ReadyToInstall(val apkFile: File) : AppUpdateDownloadState

    data class Failed(
        val message: String,
        val downloadedBytes: Long = 0L
    ) : AppUpdateDownloadState
}

/**
 * 应用自更新 UI 综合状态快照。
 */
data class AppUpdateUiState(
    val currentVersionCode: Long = 0L,
    val currentVersionName: String = "",
    val isChecking: Boolean = false,
    val latestRelease: RemoteAppRelease? = null,
    val hasUpdate: Boolean = false,
    val downloadState: AppUpdateDownloadState = AppUpdateDownloadState.Idle,
    val showDialog: Boolean = false,
    val isMinimizedToBackground: Boolean = false,
    val pendingInstallPrompt: Boolean = false
)

/**
 * 由 [AppUpdateManager] 发往全局宿主的一次性 UI 事件。
 */
sealed interface AppUpdateUiEvent {
    data class ShowToast(val message: String) : AppUpdateUiEvent
    data class TriggerInstall(val apkFile: File) : AppUpdateUiEvent
}
