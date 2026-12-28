package com.example.dinoroar.data.worker

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.ui.common.AiLocalNotifier
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/**
 * 常态段周期拉取 Worker：适配家庭内网 AI 主机数小时后才开机完成分析的场景。
 */
class AiNotificationWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface AiNotificationWorkerEntryPoint {
        fun getSecurePrefs(): SecurePrefs
        fun getAiRepository(): AiRepository
        fun getAiLocalNotifier(): AiLocalNotifier
    }

    override suspend fun doWork(): Result {
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            AiNotificationWorkerEntryPoint::class.java
        )
        val securePrefs = entryPoint.getSecurePrefs()
        if (securePrefs.token.isNullOrBlank() || securePrefs.serverUrl.isNullOrBlank()) {
            return Result.success()
        }
        val repo = entryPoint.getAiRepository()
        val notifier = entryPoint.getAiLocalNotifier()

        return try {
            val status = repo.refreshStatus() ?: return Result.success()
            if (!status.enabled) return Result.success()

            val unpushed = repo.pullUnpushedNotifications()
            if (unpushed.isNotEmpty()) {
                val pushedIds = mutableListOf<Int>()
                for (item in unpushed) {
                    if (notifier.showSuggestionNotification(item)) {
                        pushedIds.add(item.id)
                    }
                }
                if (pushedIds.isNotEmpty()) {
                    repo.ackNotificationsPushed(pushedIds)
                }
                repo.syncFeedbacksQuietly()
            }
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "常态段周期拉取写作伙伴提醒失败: ${e.message}")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "AiNotificationWorker"
        const val WORK_NAME = "DinoRoarCompanionNotificationWork"

        fun schedulePeriodic(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = PeriodicWorkRequestBuilder<AiNotificationWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    req
                )
            }.onFailure {
                Log.w(TAG, "注册周期提醒任务失败: ${it.message}")
            }
        }

        fun cancelPeriodic(context: Context) {
            runCatching {
                WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            }
        }
    }
}

