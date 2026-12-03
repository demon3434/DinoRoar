package com.example.dinoroar.data.local

import java.util.concurrent.atomic.AtomicInteger

/**
 * 运行时跳出与前后台防护标志管理器 (内存级隔离，严禁磁盘存盘常驻)。
 * 严格隔离两类外部跳转状态：
 * 1. 受控内部子 Activity 栈深度（由 ExternalProtectedActivity.onCreate/onDestroy 成对托管）；
 * 2. 系统外部选择器/相机/播放器（由 ActivityResult 回调或 ON_RESUME 一次性消费重置）。
 */
object ActivityStateTracker {
    @Volatile
    var isCameraActive: Boolean = false

    private val protectedSubActivityCounter = AtomicInteger(0)
    private val systemExternalCounter = AtomicInteger(0)

    @Volatile
    private var pendingOneShotSystemJump: Boolean = false

    val isSystemExternalActive: Boolean
        get() = isCameraActive || systemExternalCounter.get() > 0 || pendingOneShotSystemJump

    val isExternalActivityActive: Boolean
        get() = protectedSubActivityCounter.get() > 0 || isSystemExternalActive

    /** 进入受控子 Activity（onCreate 调用），返回当前入栈后的宿主深度 */
    fun onExternalActivityStarted(): Int {
        return protectedSubActivityCounter.incrementAndGet()
    }

    /** 销毁受控子 Activity（onDestroy 调用） */
    fun onExternalActivityDestroyed() {
        protectedSubActivityCounter.updateAndGet { current ->
            if (current > 0) current - 1 else 0
        }
    }

    /** 启动带 ActivityResult 回调的系统选择器或相机 */
    fun onSystemExternalJumpStarted() {
        systemExternalCounter.incrementAndGet()
    }

    /** 系统选择器或相机回调返回 */
    fun onSystemExternalJumpFinished() {
        systemExternalCounter.updateAndGet { current ->
            if (current > 0) current - 1 else 0
        }
    }

    /** 启动无回调的系统应用（如 ACTION_VIEW 视频播放器），将在宿主 ON_RESUME 时消费清除 */
    fun markOneShotSystemExternalJump() {
        pendingOneShotSystemJump = true
    }

    fun consumeOneShotSystemExternalJump() {
        pendingOneShotSystemJump = false
    }

    /**
     * 判断当前宿主在 ON_STOP 时是否应豁免锁屏：
     * - 正在进行系统外部选择/拍照/播视频时豁免；
     * - 或者存在比当前宿主更深层的受控子 Activity（例如 MainActivity(0) 跳转到 Picker(1)）时豁免；
     * - 若用户直接从当前最顶层页面切至桌面（counter == hostDepth），则正常触发锁屏防御。
     */
    fun shouldSkipLockOnStop(hostDepth: Int = 0): Boolean {
        return isSystemExternalActive || protectedSubActivityCounter.get() > hostDepth
    }

    fun resetSystemJumps() {
        isCameraActive = false
        systemExternalCounter.set(0)
        pendingOneShotSystemJump = false
    }

    fun reset() {
        resetSystemJumps()
        protectedSubActivityCounter.set(0)
    }
}
