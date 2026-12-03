package com.example.dinoroar.data.sync

import com.example.dinoroar.data.local.SecurePrefs
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * 同步会话代际或归属校验失败异常（继承 [CancellationException] 以便协程优雅中断而不污染错误态）。
 */
class SessionInvalidatedException(message: String) : CancellationException(message)

/**
 * 单次同步任务在发起网络请求前捕获的会话快照与代际令牌。
 */
data class SyncSessionToken(
    val generation: Long,
    val userId: String,
    val serverId: String?
)

/**
 * 同步会话快照快照读取结果，供生产态注入 [SecurePrefs] 与纯 JVM 单测解耦使用。
 */
data class SyncSessionSnapshot(
    val userId: String,
    val serverId: String?,
    val hasToken: Boolean = true
)

/**
 * 同步防并发清库错乱闸门。
 *
 * 通过单调递增的 [AtomicLong] 代际号及 `(userId, serverId)` 会话快照，确保任何在退登、
 * 换号或切服重置期间才姗姗来迟的 HTTP 响应在落库前即被识别并直接丢弃。
 */
@Singleton
class SyncSessionGate private constructor(
    private val snapshotProvider: () -> SyncSessionSnapshot
) {
    @Inject
    constructor(securePrefs: SecurePrefs) : this(
        snapshotProvider = {
            SyncSessionSnapshot(
                userId = securePrefs.currentUserId,
                serverId = securePrefs.activeServerId,
                hasToken = !securePrefs.token.isNullOrBlank()
            )
        }
    )

    companion object {
        internal fun createForTest(snapshotProvider: () -> SyncSessionSnapshot): SyncSessionGate =
            SyncSessionGate(snapshotProvider)
    }

    private val generation = AtomicLong(1L)

    fun currentGeneration(): Long = generation.get()

    /**
     * 递增代际版本号，使此前所有已捕获或飞行中的同步任务立刻失效。
     */
    fun advanceGeneration(): Long = generation.incrementAndGet()

    /**
     * 在发起网络请求前捕获当前会话代际与归属快照。
     */
    fun captureToken(): SyncSessionToken {
        val currentGen = generation.get()
        val snapshot = snapshotProvider()
        return SyncSessionToken(
            generation = currentGen,
            userId = snapshot.userId,
            serverId = snapshot.serverId
        )
    }

    /**
     * 校验令牌是否仍匹配当前有效代际、当前账号与当前服务器实例。
     */
    fun isValid(token: SyncSessionToken): Boolean {
        if (generation.get() != token.generation) return false
        val current = snapshotProvider()
        if (current.userId != token.userId) return false
        if (current.serverId != token.serverId) return false
        if (token.userId.isNotBlank() && !current.hasToken) return false
        return true
    }

    /**
     * 在任意写 Room 或写首选项前调用；若会话已被重置则抛出 [SessionInvalidatedException]。
     */
    fun ensureValid(token: SyncSessionToken) {
        if (!isValid(token)) {
            throw SessionInvalidatedException(
                "同步会话已变更或重置，丢弃过期响应 (capturedGen=${token.generation}, currentGen=${generation.get()})"
            )
        }
    }
}

