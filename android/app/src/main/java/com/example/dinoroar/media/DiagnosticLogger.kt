package com.example.dinoroar.media

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DiagnosticLogger {
    private const val MAX_LOGS = 1000
    private const val ENABLE_DEBUG_LOGS = false // 正式环境已关闭测试日志输出
    private val logs = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val dateFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    fun log(
        tag: String,
        level: String,
        message: String,
        throwable: Throwable? = null,
        alwaysRecord: Boolean = false
    ) {
        // 调试阶段日志在生产环境自动丢弃，仅在出现严重 Error/Exception 或显式要求落盘（如同步/切服诊断）时记录
        if (!ENABLE_DEBUG_LOGS && level != "E" && !alwaysRecord) {
            return
        }

        val timestamp = dateFormat.format(Date())
        val exceptionStr = throwable?.let {
            "\n" + android.util.Log.getStackTraceString(it)
        } ?: ""
        val formattedMsg = "[$timestamp] [$level/$tag] $message$exceptionStr"
        
        when (level) {
            "D" -> android.util.Log.d(tag, message, throwable)
            "I" -> android.util.Log.i(tag, message, throwable)
            "W" -> android.util.Log.w(tag, message, throwable)
            "E" -> android.util.Log.e(tag, message, throwable)
            else -> android.util.Log.i(tag, message, throwable)
        }

        synchronized(logs) {
            if (logs.size >= MAX_LOGS) {
                logs.removeAt(0)
            }
            logs.add(formattedMsg)
        }
    }

    fun trace(tag: String, message: String) {
        log(tag = tag, level = "I", message = message, alwaysRecord = true)
    }

    /**
     * 记录单个异步阶段的耗时并落盘，便于在设置页诊断日志中排查卡顿瓶颈。
     */
    suspend inline fun <T> traceStage(tag: String, stageName: String, block: () -> T): T {
        val t0 = System.currentTimeMillis()
        val res = block()
        trace(tag, "$stageName 耗时 ${System.currentTimeMillis() - t0}ms")
        return res
    }

    fun getLogs(): String {
        return synchronized(logs) {
            logs.joinToString("\n")
        }
    }

    fun clear() {
        logs.clear()
    }
}
