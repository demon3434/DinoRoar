package com.example.dinoroar.appupdate

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.dinoroar.MainActivity
import com.example.dinoroar.R
import com.example.dinoroar.media.DiagnosticLogger
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * APK 自更新前台保活下载服务（dataSync 类型 + 静默进度通知栏）：
 * 锁屏或切至后台时保护进程与 Socket 不被系统立即冻结断开，任务终态/暂停时自动退出。
 */
@AndroidEntryPoint
class AppUpdateDownloadService : Service() {

    companion object {
        private const val TAG = "AppUpdateDownloadSvc"
        private const val CHANNEL_ID = "dinoroar_app_update_download"
        private const val CHANNEL_NAME = "应用更新下载"
        private const val NOTIFICATION_ID = 19001

        fun startSafely(context: Context) {
            runCatching {
                val intent = Intent(context, AppUpdateDownloadService::class.java)
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                DiagnosticLogger.log(TAG, "W", "启动更新保活服务失败（将回退普通协程 + 断点续传）: ${err.message}")
            }
        }

        fun stopSafely(context: Context) {
            runCatching {
                context.stopService(Intent(context, AppUpdateDownloadService::class.java))
            }
        }
    }

    @Inject
    lateinit var appUpdateManager: AppUpdateManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null
    private var lastNotifyMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val state = appUpdateManager.uiState.value
        val initialNotif = buildNotification(state)
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, initialNotif, fgType)
        }.onFailure { err ->
            DiagnosticLogger.log(TAG, "W", "startForeground 失败，自动停止服务: ${err.message}")
            stopSelfSafely()
            return START_NOT_STICKY
        }

        if (observeJob == null) {
            observeJob = serviceScope.launch {
                appUpdateManager.uiState.collectLatest { latest ->
                    when (latest.downloadState) {
                        is AppUpdateDownloadState.Downloading -> {
                            val now = System.currentTimeMillis()
                            if (now - lastNotifyMs >= 500L) {
                                lastNotifyMs = now
                                updateNotification(latest)
                            }
                        }
                        is AppUpdateDownloadState.Verifying -> {
                            updateNotification(latest)
                        }
                        is AppUpdateDownloadState.Idle,
                        is AppUpdateDownloadState.ReadyToInstall,
                        is AppUpdateDownloadState.Failed,
                        is AppUpdateDownloadState.PausedForResume -> {
                            stopSelfSafely()
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        DiagnosticLogger.log(TAG, "W", "dataSync 前台服务达到系统时长上限，安全停止并保留断点")
        stopSelfSafely()
    }

    override fun onDestroy() {
        observeJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopSelfSafely() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "应用更新下载进度提示"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(state: AppUpdateUiState) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(NOTIFICATION_ID, buildNotification(state))
        }
    }

    private fun buildNotification(state: AppUpdateUiState): Notification {
        val versionLabel = state.latestRelease?.versionName?.takeIf { it.isNotBlank() }?.let { " v$it" }.orEmpty()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("正在下载 DinoRoar$versionLabel")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)

        when (val dl = state.downloadState) {
            is AppUpdateDownloadState.Downloading -> {
                val pct = (dl.progress * 100f).toInt().coerceIn(0, 100)
                val speed = AppUpdateDownloadHelper.formatSpeed(dl.speedBytesPerSec)
                val text = if (speed.isNotEmpty()) "$pct% · $speed" else "$pct%"
                builder.setContentText(text).setProgress(100, pct, false)
            }
            is AppUpdateDownloadState.Verifying -> {
                builder.setContentText("正在校验安装包完整性…").setProgress(0, 0, true)
            }
            else -> {
                builder.setContentText("准备下载更新包…").setProgress(0, 0, true)
            }
        }
        return builder.build()
    }
}

