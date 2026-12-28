package com.example.dinoroar.ui.common

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.dinoroar.MainActivity
import com.example.dinoroar.R
import com.example.dinoroar.network.AiNotificationItemDto
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 孩子端写作伙伴本地系统通知发送器。
 * 严格遵循去“AI”拟人化命名规范，且点击通知仅唤起 MainActivity 并走既有安全锁屏流程。
 */
@Singleton
class AiLocalNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    companion object {
        const val CHANNEL_ID = "dinoroar_companion_suggestions"
        const val CHANNEL_NAME = "写作伙伴提醒"
        const val EXTRA_COMPANION_LOG_UUID = "extra_companion_log_uuid"
        const val EXTRA_COMPANION_ATTACHMENT_UUID = "extra_companion_attachment_uuid"
        const val EXTRA_COMPANION_PLAY_MODE = "extra_companion_play_mode"
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "写完日记后提醒查看小恐龙的建议"
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /**
     * 发送单条伙伴建议提醒通知，返回是否实际已提交至系统通知栏。
     */
    fun showSuggestionNotification(item: AiNotificationItemDto): Boolean {
        if (!hasNotificationPermission()) return false
        ensureChannel()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_COMPANION_LOG_UUID, item.logUuid)
            if (item.notifType == "photo_play" && !item.attachmentUuid.isNullOrBlank()) {
                putExtra(EXTRA_COMPANION_ATTACHMENT_UUID, item.attachmentUuid)
                if (!item.playMode.isNullOrBlank()) {
                    putExtra(EXTRA_COMPANION_PLAY_MODE, item.playMode)
                }
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            item.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(item.title)
            .setContentText(item.previewText.ifBlank { "快打开日记看看新建议吧！" })
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(item.previewText.ifBlank { "快打开日记看看新建议吧！" })
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(item.id, notification)
            true
        }.getOrDefault(false)
    }

    /**
     * 会话退出或切换账号时清理通知栏中的历史提醒残留。
     */
    fun cancelAll() {
        runCatching {
            NotificationManagerCompat.from(context).cancelAll()
        }
    }
}

