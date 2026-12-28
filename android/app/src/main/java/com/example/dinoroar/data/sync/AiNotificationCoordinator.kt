package com.example.dinoroar.data.sync

import android.content.Context
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.data.worker.AiNotificationWorker
import com.example.dinoroar.ui.common.AiLocalNotifier
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 通知深链目标（纯内存隔离，经安全锁屏消费后精准打开日记或大图对应花样）。
 */
data class PendingNotificationTarget(
    val logUuid: String,
    val attachmentUuid: String? = null,
    val playMode: String? = null
)

/**
 * 写作伙伴双通道通知协调器（两级拉取策略 + 锁屏安全的内存 DeepLink 暂存）。
 *
 * 1. 即时段：写完日记同步成功、手动补跑或看图互动入队后按渐进退避轮询；
 * 2. 常态段：注册 15 分钟周期 WorkManager 并在 APP 切回前台时拉取一次；
 * 3. 会话隔离：pendingNotificationTarget 与 activeViewingPhotoUuid 仅驻留内存，绝不写入 SharedPreferences。
 */
@Singleton
class AiNotificationCoordinator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val syncManager: SyncManager,
    private val aiRepository: AiRepository,
    private val securePrefs: SecurePrefs,
    private val aiLocalNotifier: AiLocalNotifier
) {
    companion object {
        // 即时段渐进退避延迟序列（合计约 6 分钟，覆盖单篇快速分析窗口）
        internal val IMMEDIATE_POLL_DELAYS_MS = longArrayOf(
            5_000L, 10_000L, 15_000L, 20_000L, 30_000L,
            45_000L, 60_000L, 60_000L, 60_000L, 60_000L
        )
        // 看图互动紧凑前段退避（贴合 6~10s 实测完成窗口）
        internal val PHOTO_PLAY_POLL_DELAYS_MS = longArrayOf(
            3_000L, 4_000L, 5_000L, 8_000L, 12_000L,
            18_000L, 25_000L, 35_000L, 45_000L, 60_000L
        )

        /**
         * 纯协程轮询状态机（便于 JVM 单测完整覆盖命中中止、超时结束与提前取消）。
         * pollOnce 返回 true 表示已命中新通知并应立即停止轮询；返回 false 表示继续等待下一轮。
         */
        internal suspend fun runImmediatePollingLoop(
            delaysMs: LongArray = IMMEDIATE_POLL_DELAYS_MS,
            delayFn: suspend (Long) -> Unit = { delay(it) },
            shouldContinue: () -> Boolean = { true },
            pollOnce: suspend () -> Boolean
        ): Int {
            var attempts = 0
            for (waitMs in delaysMs) {
                if (!shouldContinue()) break
                delayFn(waitMs)
                if (!shouldContinue()) break
                attempts++
                if (pollOnce()) break
            }
            return attempts
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watchJob: Job? = null
    private var immediatePollJob: Job? = null

    @Volatile
    private var activeViewingPhotoUuid: String? = null

    private val _pendingNotificationTarget = MutableStateFlow<PendingNotificationTarget?>(null)
    val pendingNotificationTarget: StateFlow<PendingNotificationTarget?> = _pendingNotificationTarget.asStateFlow()

    fun setActiveViewingPhoto(attachmentUuid: String?) {
        activeViewingPhotoUuid = attachmentUuid?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun onNotificationIntent(
        logUuid: String?,
        attachmentUuid: String? = null,
        playMode: String? = null
    ) {
        val cleaned = logUuid?.trim()?.takeIf { it.isNotEmpty() } ?: return
        _pendingNotificationTarget.value = PendingNotificationTarget(
            logUuid = cleaned,
            attachmentUuid = attachmentUuid?.trim()?.takeIf { it.isNotEmpty() },
            playMode = playMode?.trim()?.takeIf { it.isNotEmpty() }
        )
    }

    fun consumePendingNotificationTarget(): PendingNotificationTarget? {
        val current = _pendingNotificationTarget.value
        _pendingNotificationTarget.value = null
        return current
    }

    fun startWatching() {
        if (watchJob != null) return
        watchJob = scope.launch {
            syncManager.syncState.collect { state ->
                if (state is SyncState.Success && !securePrefs.token.isNullOrBlank()) {
                    onDiarySyncSucceeded()
                }
            }
        }
    }

    fun onAppForeground() {
        if (securePrefs.token.isNullOrBlank()) return
        scope.launch {
            refreshAndNotifyOnce()
        }
    }

    fun onManualRerunTriggered() {
        if (securePrefs.token.isNullOrBlank()) return
        startImmediatePolling(IMMEDIATE_POLL_DELAYS_MS)
    }

    fun onPhotoPlayTriggered() {
        if (securePrefs.token.isNullOrBlank()) return
        startImmediatePolling(PHOTO_PLAY_POLL_DELAYS_MS)
    }

    private suspend fun onDiarySyncSucceeded() {
        val status = aiRepository.refreshStatus() ?: return
        if (!status.enabled) {
            immediatePollJob?.cancel()
            immediatePollJob = null
            AiNotificationWorker.cancelPeriodic(context)
            // 停用新分析后，若该账号存在历史数据，仍静默只读同步以便换机/清缓存后查阅
            if (status.hasHistoryData) {
                aiRepository.syncFeedbacksQuietly()
                aiRepository.syncGoldenPhrases()
                if (status.unreadNotificationCount > 0) {
                    aiRepository.pullUnpushedNotifications()
                }
            }
            return
        }
        AiNotificationWorker.schedulePeriodic(context)
        val hasNew = pullAndNotify()
        aiRepository.syncFeedbacksQuietly()
        if (!hasNew) {
            startImmediatePolling()
        }
    }

    private fun startImmediatePolling(delaysMs: LongArray = IMMEDIATE_POLL_DELAYS_MS) {
        immediatePollJob?.cancel()
        immediatePollJob = scope.launch {
            runImmediatePollingLoop(
                delaysMs = delaysMs,
                shouldContinue = { !securePrefs.token.isNullOrBlank() },
                pollOnce = {
                    val found = pullAndNotify()
                    if (found) {
                        aiRepository.syncFeedbacksQuietly()
                        aiRepository.syncPhotoPlaysQuietly()
                    }
                    found
                }
            )
        }
    }

    private suspend fun refreshAndNotifyOnce() {
        val status = aiRepository.refreshStatus() ?: return
        if (!status.enabled) {
            AiNotificationWorker.cancelPeriodic(context)
            // 停用前若仍有未读历史提醒，仅静默拉取列表不弹系统推送
            if (status.unreadNotificationCount > 0) {
                aiRepository.pullUnpushedNotifications()
            }
            return
        }
        AiNotificationWorker.schedulePeriodic(context)
        val found = pullAndNotify()
        if (found) {
            aiRepository.syncFeedbacksQuietly()
        }
    }

    private suspend fun pullAndNotify(): Boolean {
        val unpushed = aiRepository.pullUnpushedNotifications()
        if (unpushed.isEmpty()) return false
        val hasPhotoPlay = unpushed.any { it.notifType == "photo_play" }
        if (hasPhotoPlay) {
            aiRepository.syncPhotoPlaysQuietly()
        }
        val viewingAtt = activeViewingPhotoUuid
        val pushedIds = mutableListOf<Int>()
        for (item in unpushed) {
            // 若孩子正停留在该张大图预览内，交由前台轮询原地展卡并静默已读，不重复弹系统通知打扰
            if (item.notifType == "photo_play" && !viewingAtt.isNullOrBlank() && item.attachmentUuid == viewingAtt) {
                continue
            }
            if (aiLocalNotifier.showSuggestionNotification(item)) {
                pushedIds.add(item.id)
            }
        }
        if (pushedIds.isNotEmpty()) {
            aiRepository.ackNotificationsPushed(pushedIds)
        }
        return true
    }

    fun resetForSessionChange() {
        immediatePollJob?.cancel()
        immediatePollJob = null
        activeViewingPhotoUuid = null
        _pendingNotificationTarget.value = null
        AiNotificationWorker.cancelPeriodic(context)
        aiRepository.clearMemoryState()
        aiLocalNotifier.cancelAll()
    }
}

