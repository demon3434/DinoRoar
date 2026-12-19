package com.example.dinoroar.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.appupdate.AppUpdateDownloadHelper
import com.example.dinoroar.appupdate.AppUpdateDownloadState
import com.example.dinoroar.appupdate.AppUpdateManager

/**
 * 设置主菜单中的「检查应用更新」入口行组件（独立拆分避免 SettingsScreen 超过 500 行）。
 */
@Composable
fun SettingsAppUpdateRow(
    appUpdateManager: AppUpdateManager,
    textPrimary: Color,
    textSecondary: Color,
    neonAmber: Color,
    neonGreen: Color
) {
    val state by appUpdateManager.uiState.collectAsStateWithLifecycle()
    val dl = state.downloadState

    val subtitle = when {
        state.isChecking -> "正在检查服务端最新版本..."
        dl is AppUpdateDownloadState.Downloading -> {
            val pct = (dl.progress * 100f).toInt().coerceIn(0, 100)
            val speed = AppUpdateDownloadHelper.formatSpeed(dl.speedBytesPerSec)
            if (speed.isNotEmpty()) "后台下载中 $pct% · $speed（点击查看）" else "后台下载中 $pct%（点击查看）"
        }
        dl is AppUpdateDownloadState.Verifying -> "正在校验安装包完整性（点击查看）"
        dl is AppUpdateDownloadState.ReadyToInstall && state.hasUpdate ->
            "新版本 v${state.latestRelease?.versionName} 已就绪，点击立即安装"
        state.hasUpdate && state.latestRelease != null ->
            "当前 v${state.currentVersionName} · 发现新版本 v${state.latestRelease?.versionName}"
        else -> "当前版本: v${state.currentVersionName} (Build ${state.currentVersionCode})"
    }

    val subtitleColor = when {
        dl is AppUpdateDownloadState.ReadyToInstall && state.hasUpdate -> neonGreen
        state.hasUpdate -> neonAmber
        else -> textSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { appUpdateManager.checkManually() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "🚀 检查应用更新",
                color = textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = subtitleColor,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        if (state.isChecking) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = neonAmber
            )
        } else {
            if (state.hasUpdate) {
                Box(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (dl is AppUpdateDownloadState.ReadyToInstall) neonGreen else neonAmber)
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = textSecondary
            )
        }
    }
}

