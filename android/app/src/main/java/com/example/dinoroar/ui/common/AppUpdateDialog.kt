package com.example.dinoroar.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.appupdate.AppUpdateDownloadHelper
import com.example.dinoroar.appupdate.AppUpdateDownloadState
import com.example.dinoroar.appupdate.AppUpdateUiState
import com.example.dinoroar.theme.AppThemeColors
import com.example.dinoroar.utils.FileUtils

/**
 * 全局应用自更新提示与下载进度弹窗（无文本输入，豁免语音灵动岛）。
 */
@Composable
fun AppUpdateDialog(
    uiState: AppUpdateUiState,
    appColors: AppThemeColors,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onMinimizeToBackground: () -> Unit,
    onInstallReady: () -> Unit,
    onDismissSession: () -> Unit
) {
    val release = uiState.latestRelease ?: return
    val downloadState = uiState.downloadState

    val titleText = when (downloadState) {
        is AppUpdateDownloadState.Downloading -> "⏬ 正在下载新版本"
        is AppUpdateDownloadState.PausedForResume -> "⏸️ 下载已暂停"
        is AppUpdateDownloadState.Verifying -> "🔍 正在校验安装包"
        is AppUpdateDownloadState.ReadyToInstall -> "✅ 新版本已就绪"
        is AppUpdateDownloadState.Failed -> "⚠️ 下载失败"
        is AppUpdateDownloadState.Idle -> "🚀 发现新版本 v${release.versionName}"
    }
    val titleColor = if (appColors.isDark) appColors.neonAmber else appColors.textPrimary

    AlertDialog(
        onDismissRequest = {
            when (downloadState) {
                is AppUpdateDownloadState.Downloading,
                is AppUpdateDownloadState.Verifying -> onMinimizeToBackground()
                else -> onDismissSession()
            }
        },
        title = {
            Text(
                text = titleText,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "v${uiState.currentVersionName}  →  v${release.versionName}（Build ${release.versionCode}）",
                    color = appColors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace
                )
                if (release.fileSize > 0L) {
                    Text(
                        text = "安装包大小：${FileUtils.formatFileSize(release.fileSize)}",
                        color = appColors.textSecondary,
                        fontSize = 12.sp
                    )
                }

                if (release.releaseNotes.isNotBlank() &&
                    downloadState !is AppUpdateDownloadState.Downloading &&
                    downloadState !is AppUpdateDownloadState.Verifying
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "更新内容：",
                            color = appColors.neonBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = release.releaseNotes,
                            color = appColors.textPrimary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }
                }

                when (downloadState) {
                    is AppUpdateDownloadState.Downloading -> {
                        Spacer(modifier = Modifier.height(2.dp))
                        LinearProgressIndicator(
                            progress = { downloadState.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = appColors.neonGreen,
                            trackColor = appColors.textSecondary.copy(alpha = 0.2f)
                        )
                        val pct = (downloadState.progress * 100f).toInt().coerceIn(0, 100)
                        val downloadedText = FileUtils.formatFileSize(downloadState.downloadedBytes)
                        val totalText = if (downloadState.totalBytes > 0L) {
                            FileUtils.formatFileSize(downloadState.totalBytes)
                        } else {
                            "未知"
                        }
                        val speedText = AppUpdateDownloadHelper.formatSpeed(downloadState.speedBytesPerSec)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$downloadedText / $totalText",
                                color = appColors.textSecondary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = if (speedText.isNotEmpty()) "$pct% · $speedText" else "$pct%",
                                color = appColors.neonGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    is AppUpdateDownloadState.Verifying -> {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = appColors.neonAmber,
                            trackColor = appColors.textSecondary.copy(alpha = 0.2f)
                        )
                        Text(
                            text = "正在校验 SHA-256 完整性，请稍候...",
                            color = appColors.textSecondary,
                            fontSize = 12.sp
                        )
                    }

                    is AppUpdateDownloadState.ReadyToInstall -> {
                        Text(
                            text = "安装包已完成校验，点击「立即安装」即可覆盖更新（本地日记与离线语音模型完整保留）。",
                            color = appColors.neonGreen,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }

                    is AppUpdateDownloadState.PausedForResume -> {
                        Spacer(modifier = Modifier.height(2.dp))
                        LinearProgressIndicator(
                            progress = { downloadState.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = appColors.neonAmber,
                            trackColor = appColors.textSecondary.copy(alpha = 0.2f)
                        )
                        val savedText = FileUtils.formatFileSize(downloadState.downloadedBytes)
                        val totalText = if (downloadState.totalBytes > 0L) {
                            FileUtils.formatFileSize(downloadState.totalBytes)
                        } else "未知"
                        Text(
                            text = "已保留断点：$savedText / $totalText",
                            color = appColors.textSecondary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = downloadState.reason,
                            color = appColors.textPrimary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                    }

                    is AppUpdateDownloadState.Failed -> {
                        Text(
                            text = downloadState.message,
                            color = appColors.neonRed,
                            fontSize = 13.sp
                        )
                        if (downloadState.downloadedBytes > 0L) {
                            Text(
                                text = "已保留 ${FileUtils.formatFileSize(downloadState.downloadedBytes)} 断点，点击「重试下载」将从断点继续。",
                                color = appColors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    is AppUpdateDownloadState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            when (downloadState) {
                is AppUpdateDownloadState.Idle -> {
                    Button(
                        onClick = onStartDownload,
                        colors = ButtonDefaults.buttonColors(containerColor = appColors.neonGreen)
                    ) {
                        Text("立即更新", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }

                is AppUpdateDownloadState.Downloading,
                is AppUpdateDownloadState.Verifying -> {
                    Button(
                        onClick = onMinimizeToBackground,
                        colors = ButtonDefaults.buttonColors(containerColor = appColors.neonBlue)
                    ) {
                        Text("后台下载", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }

                is AppUpdateDownloadState.ReadyToInstall -> {
                    Button(
                        onClick = onInstallReady,
                        colors = ButtonDefaults.buttonColors(containerColor = appColors.neonGreen)
                    ) {
                        Text("立即安装", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }

                is AppUpdateDownloadState.PausedForResume -> {
                    Button(
                        onClick = onStartDownload,
                        colors = ButtonDefaults.buttonColors(containerColor = appColors.neonGreen)
                    ) {
                        Text("继续下载", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }

                is AppUpdateDownloadState.Failed -> {
                    Button(
                        onClick = onStartDownload,
                        colors = ButtonDefaults.buttonColors(containerColor = appColors.neonAmber)
                    ) {
                        Text("重试下载", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            when (downloadState) {
                is AppUpdateDownloadState.Downloading,
                is AppUpdateDownloadState.Verifying,
                is AppUpdateDownloadState.PausedForResume -> {
                    TextButton(onClick = onCancelDownload) {
                        Text("取消下载", color = appColors.neonRed, fontWeight = FontWeight.Bold)
                    }
                }

                is AppUpdateDownloadState.ReadyToInstall -> {
                    TextButton(onClick = onDismissSession) {
                        Text("稍后安装", color = appColors.textSecondary, fontWeight = FontWeight.Bold)
                    }
                }

                else -> {
                    TextButton(onClick = onDismissSession) {
                        Text("暂不更新", color = appColors.textSecondary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        containerColor = appColors.cardBg,
        titleContentColor = appColors.textPrimary,
        textContentColor = appColors.textSecondary
    )
}

/**
 * 首次应用内安装时未授予「允许安装未知来源应用」权限的引导弹窗。
 */
@Composable
fun UnknownSourcesPermissionDialog(
    appColors: AppThemeColors,
    onGoSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "🛡️ 需要开启安装权限",
                fontWeight = FontWeight.Bold,
                color = appColors.neonAmber
            )
        },
        text = {
            Text(
                text = "为了直接覆盖安装新版本，请在接下来的系统设置页中开启「允许来自此来源的应用」。\n\n开启并返回后，系统将自动继续安装。",
                color = appColors.textPrimary,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
        },
        confirmButton = {
            Button(
                onClick = onGoSettings,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.neonBlue)
            ) {
                Text("前往开启", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = appColors.textSecondary, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = appColors.cardBg,
        titleContentColor = appColors.textPrimary,
        textContentColor = appColors.textSecondary
    )
}

