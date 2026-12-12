package com.example.dinoroar.media

import android.content.Context
import android.os.Process
import com.example.dinoroar.data.local.StorageDirs
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object DiagnosticLogger {
    private const val MAX_LOGS = 1000
    private const val ENABLE_DEBUG_LOGS = false // 正式环境已关闭测试日志输出
    private val logs = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val dateFormatHolder = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
    }
    private val crashHandlerInstalled = AtomicBoolean(false)

    @Volatile
    private var fileStore: DiagnosticFileStore? = null

    /**
     * 初始化 L1 磁盘环形黑匣子（`filesDir/logs/`），支持重复安全调用。
     */
    fun initDiskPersistence(context: Context) {
        if (fileStore != null) return
        synchronized(this) {
            if (fileStore == null) {
                val appContext = context.applicationContext ?: context
                val dir = StorageDirs.logsDir(appContext)
                fileStore = DiagnosticFileStore(dir)
                trace("AppLifecycle", "=== 会话启动 pid=${Process.myPid()} ===")
            }
        }
    }

    /**
     * 安装全局未捕获异常钩子，崩溃瞬间将完整堆栈同步落盘后再交还系统默认处理。
     */
    fun installCrashHandler() {
        if (!crashHandlerInstalled.compareAndSet(false, true)) return
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            recordFatalCrash(thread, throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    /**
     * 单元测试专用的磁盘黑匣子注入入口。
     */
    internal fun attachFileStoreForTest(store: DiagnosticFileStore?) {
        fileStore = store
    }

    internal fun recordFatalCrash(thread: Thread, throwable: Throwable) {
        val timestamp = formatTimestamp()
        val stack = formatThrowable(throwable)
        val formattedMsg = "[$timestamp] [E/CrashGuard] FATAL CRASH thread=${thread.name}\n$stack"
        synchronized(logs) {
            if (logs.size >= MAX_LOGS) {
                logs.removeAt(0)
            }
            logs.add(formattedMsg)
        }
        runCatching { android.util.Log.e("CrashGuard", "FATAL CRASH thread=${thread.name}", throwable) }
        fileStore?.appendSync(formattedMsg)
    }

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

        val timestamp = formatTimestamp()
        val exceptionStr = throwable?.let { "\n" + formatThrowable(it) } ?: ""
        val formattedMsg = "[$timestamp] [$level/$tag] $message$exceptionStr"

        runCatching {
            when (level) {
                "D" -> android.util.Log.d(tag, message, throwable)
                "I" -> android.util.Log.i(tag, message, throwable)
                "W" -> android.util.Log.w(tag, message, throwable)
                "E" -> android.util.Log.e(tag, message, throwable)
                else -> android.util.Log.i(tag, message, throwable)
            }
        }

        synchronized(logs) {
            if (logs.size >= MAX_LOGS) {
                logs.removeAt(0)
            }
            logs.add(formattedMsg)
        }
        fileStore?.appendAsync(formattedMsg)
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

    /**
     * 返回当前进程运行期间内存中的诊断日志（本次运行日志）。
     */
    fun getLogs(): String {
        return synchronized(logs) {
            logs.joinToString("\n")
        }
    }

    /**
     * 返回磁盘黑匣子中持久化留存的日志（包含上次崩溃/强杀前轨迹与近期历史档案）。
     */
    fun getPersistedLogs(): String {
        return fileStore?.readCombinedLogs().orEmpty()
    }

    /**
     * 清空内存日志及磁盘黑匣子双文件。
     */
    fun clear() {
        logs.clear()
        fileStore?.clear()
    }

    private fun formatTimestamp(): String {
        return dateFormatHolder.get()?.format(Date()) ?: Date().toString()
    }

    private fun formatThrowable(throwable: Throwable): String {
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        throwable.printStackTrace(pw)
        pw.flush()
        return sw.toString().trimEnd()
    }
}
