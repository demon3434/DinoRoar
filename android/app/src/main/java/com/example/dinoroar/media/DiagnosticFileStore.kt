package com.example.dinoroar.media

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * L1 设备级环形诊断黑匣子磁盘存储。
 *
 * 采用单后台写线程队列追加写入 `diag_current.log`，当体积达到 [maxFileBytes]（默认 256 KB）
 * 自动轮转覆盖至 `diag_prev.log` 并开启新文件，确保持久化上界恒定不超过 512 KB 且永不阻塞主线程。
 * 在进程崩溃时支持通过 [appendSync] 同步落盘未捕获异常栈。
 */
class DiagnosticFileStore(
    private val logsDir: File,
    private val maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES
) {
    private val fileLock = Any()

    private val currentFile: File
        get() = File(logsDir, CURRENT_LOG_FILE_NAME)

    private val previousFile: File
        get() = File(logsDir, PREVIOUS_LOG_FILE_NAME)

    private val writeExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dinoroar-diag-writer").apply {
            isDaemon = true
        }
    }

    init {
        if (!logsDir.exists()) {
            logsDir.mkdirs()
        }
    }

    /**
     * 异步排队追加一行诊断日志，不阻塞调用方线程。
     */
    fun appendAsync(line: String) {
        if (line.isBlank()) return
        runCatching {
            writeExecutor.execute {
                writeLineLocked(line)
            }
        }
    }

    /**
     * 同步落盘诊断或崩溃日志：先排空后台队列中的近期轨迹（限时 1.2 秒），再直接追写本条记录。
     */
    fun appendSync(line: String, drainTimeoutMs: Long = 1200L) {
        if (line.isBlank()) return
        flush(drainTimeoutMs)
        writeLineLocked(line)
    }

    /**
     * 等待异步写入队列中的现有任务落盘，超时或异常不抛出。
     */
    fun flush(timeoutMs: Long = 2000L): Boolean {
        val latch = CountDownLatch(1)
        val submitted = runCatching {
            writeExecutor.execute { latch.countDown() }
        }.isSuccess
        if (!submitted) return false
        return runCatching {
            latch.await(timeoutMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
        }.getOrDefault(false)
    }

    fun readCurrentLog(): String = synchronized(fileLock) {
        readFileText(currentFile)
    }

    fun readPreviousLog(): String = synchronized(fileLock) {
        readFileText(previousFile)
    }

    /**
     * 按时间顺序合并读取历史归档文件与当前持久化文件中的全部记录。
     * 用于设置页在任意重启/未满 256KB 场景下回溯上一次运行轨迹与崩溃现场。
     */
    fun readCombinedLogs(): String {
        flush(800L)
        return synchronized(fileLock) {
            val prev = readFileText(previousFile)
            val curr = readFileText(currentFile)
            when {
                prev.isNotBlank() && curr.isNotBlank() ->
                    "===== 历史轮转档案 ($PREVIOUS_LOG_FILE_NAME) =====\n$prev\n\n===== 近期持久化日志 ($CURRENT_LOG_FILE_NAME) =====\n$curr"
                curr.isNotBlank() -> curr
                prev.isNotBlank() -> prev
                else -> ""
            }
        }
    }

    /**
     * 清空磁盘上的当前日志与轮转归档日志。
     */
    fun clear() {
        flush(500L)
        synchronized(fileLock) {
            runCatching { if (currentFile.exists()) currentFile.delete() }
            runCatching { if (previousFile.exists()) previousFile.delete() }
        }
    }

    private fun writeLineLocked(line: String) {
        synchronized(fileLock) {
            runCatching {
                if (!logsDir.exists()) {
                    logsDir.mkdirs()
                }
                val bytes = (line.trimEnd('\r', '\n') + "\n").toByteArray(StandardCharsets.UTF_8)
                val target = currentFile
                if (target.exists() && target.length() + bytes.size > maxFileBytes) {
                    rotateLocked(target)
                }
                FileOutputStream(currentFile, true).use { fos ->
                    fos.write(bytes)
                    fos.fd.sync()
                }
            }
        }
    }

    private fun rotateLocked(current: File) {
        val prev = previousFile
        if (prev.exists()) {
            prev.delete()
        }
        val renamed = current.renameTo(prev)
        if (!renamed && current.exists()) {
            runCatching { current.copyTo(prev, overwrite = true) }
            runCatching { current.delete() }
        }
    }

    private fun readFileText(file: File): String {
        if (!file.exists() || !file.isFile) return ""
        return runCatching {
            file.readText(StandardCharsets.UTF_8)
        }.getOrDefault("")
    }

    companion object {
        const val CURRENT_LOG_FILE_NAME = "diag_current.log"
        const val PREVIOUS_LOG_FILE_NAME = "diag_prev.log"
        const val DEFAULT_MAX_FILE_BYTES: Long = 256L * 1024L
    }
}

