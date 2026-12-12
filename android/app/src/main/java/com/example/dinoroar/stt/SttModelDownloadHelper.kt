package com.example.dinoroar.stt

import com.example.dinoroar.media.DiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * 外网下载途中检测到切回高速内网时的自愈中断信号。
 */
internal class RouteSwitchedDownloadAbortException(
    message: String = "检测到网络切回内网，准备重启高速下载"
) : CancellationException(message)

/**
 * 负责离线语音模型的可取消流式下载、实时传输速率计算与孤儿临时残留清理
 */
internal object SttModelDownloadHelper {
    private const val TAG = "SttModelDownload"

    /**
     * 格式化实时下载网速（KB/s 或 MB/s）
     */
    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return ""
        val kb = bytesPerSec / 1024.0
        return if (kb >= 1024.0) {
            "%.1f MB/s".format(kb / 1024.0)
        } else {
            "${kb.toInt().coerceAtLeast(1)} KB/s"
        }
    }

    /**
     * 格式化字节数为人类可读大小
     */
    fun formatStorageSize(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 10.0) {
            "${mb.toInt()} MB"
        } else if (mb >= 0.1) {
            "%.1f MB".format(mb)
        } else {
            "${(bytes / 1024L).coerceAtLeast(1)} KB"
        }
    }

    /**
     * 扫描并清除 stt_models 根目录下因进程强杀、锁屏断网或闪退遗留的所有半截临时文件与残缺目录。
     * 仅在当前无活跃下载任务时调用，返回本次释放的字节数。
     */
    fun cleanupOrphanResiduals(
        modelsRootDir: File,
        isValidModelDir: (File) -> Boolean
    ): Long {
        if (!modelsRootDir.exists()) return 0L
        var freedBytes = 0L
        val children = modelsRootDir.listFiles() ?: return 0L

        for (entry in children) {
            val name = entry.name
            val isTempArtifact = name.endsWith(".tmp") ||
                name.endsWith(".part") ||
                name.contains(".download.") ||
                name.contains(".extract.")

            if (isTempArtifact) {
                val size = computePathSize(entry)
                val deleted = entry.deleteRecursively()
                if (deleted) {
                    freedBytes += size
                    DiagnosticLogger.log(TAG, "I", "已自动清理残留模型临时文件: $name (${formatStorageSize(size)})")
                }
            } else if (entry.isDirectory && !isValidModelDir(entry)) {
                // 解压中断留下的不完整目录（缺少核心 .onnx 或 tokens.txt）
                val size = computePathSize(entry)
                val deleted = entry.deleteRecursively()
                if (deleted) {
                    freedBytes += size
                    DiagnosticLogger.log(TAG, "I", "已自动清理不完整的残缺模型目录: $name (${formatStorageSize(size)})")
                }
            }
        }
        return freedBytes
    }

    fun computePathSize(path: File?): Long {
        if (path == null || !path.exists()) return 0L
        if (path.isFile) return path.length()
        return path.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * 执行支持毫秒级 Call.cancel() 中断的流式模型下载与解压校验
     */
    suspend fun executeStreamDownload(
        httpClient: OkHttpClient,
        model: SttModelItemUi,
        rootDir: File,
        isCancelledFlag: () -> Boolean,
        isRouteSwitchRestartFlag: () -> Boolean = { false },
        onBindCall: (Call?) -> Unit,
        onProgress: (Float, String) -> Unit,
        onBeforeReplaceFinalDir: suspend () -> Unit
    ) {
        val tempZip = File(rootDir, "${model.id}.download.tmp")
        val stagingExtractDir = File(rootDir, "${model.id}.extract.tmp")
        val finalDir = File(rootDir, model.id)

        fun ensureNotAborted() {
            if (isRouteSwitchRestartFlag()) {
                throw RouteSwitchedDownloadAbortException()
            }
            if (isCancelledFlag()) {
                throw CancellationException("用户已取消模型下载")
            }
        }

        try {
            onProgress(0.01f, "正在连接服务器请求模型...")
            tempZip.delete()
            stagingExtractDir.deleteRecursively()

            val relPath = if (model.downloadPath.startsWith("/")) model.downloadPath else "/${model.downloadPath}"
            val req = Request.Builder().url("http://localhost$relPath").get().build()

            var expectedSha256 = model.sha256.trim().lowercase()
            val digest = MessageDigest.getInstance("SHA-256")

            val call = httpClient.newCall(req)
            onBindCall(call)
            if (isCancelledFlag() || isRouteSwitchRestartFlag()) {
                call.cancel()
                ensureNotAborted()
            }

            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = try { resp.body?.string().orEmpty() } catch (_: Throwable) { "" }
                    throw RuntimeException("服务器响应异常 (${resp.code}): ${errBody.take(120)}")
                }
                val headerSha = resp.header("X-Model-Sha256")?.trim()?.lowercase().orEmpty()
                if (headerSha.isNotEmpty()) expectedSha256 = headerSha

                val body = resp.body ?: throw RuntimeException("服务器返回空数据流")
                val totalBytes = body.contentLength().takeIf { it > 0 } ?: model.serverSizeBytes

                body.byteStream().use { input ->
                    FileOutputStream(tempZip).use { output ->
                        val buf = ByteArray(32 * 1024)
                        var downloaded = 0L
                        var lastEmitTime = System.currentTimeMillis()
                        var speedWindowStartMs = lastEmitTime
                        var speedWindowBytes = 0L
                        var currentBytesPerSec = 0L

                        while (true) {
                            currentCoroutineContext().ensureActive()
                            ensureNotAborted()

                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            digest.update(buf, 0, read)
                            downloaded += read
                            speedWindowBytes += read

                            val now = System.currentTimeMillis()
                            val windowElapsed = now - speedWindowStartMs
                            if (windowElapsed >= 500L) {
                                currentBytesPerSec = (speedWindowBytes * 1000L) / windowElapsed
                                speedWindowStartMs = now
                                speedWindowBytes = 0L
                            }

                            if (now - lastEmitTime >= 120L) {
                                lastEmitTime = now
                                val mbDone = downloaded / (1024.0 * 1024.0)
                                val speedText = formatSpeed(currentBytesPerSec)
                                val speedSuffix = if (speedText.isNotEmpty()) " · $speedText" else ""

                                if (totalBytes > 0) {
                                    val progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0.01f, 0.90f)
                                    val mbTotal = totalBytes / (1024 * 1024)
                                    onProgress(
                                        progress,
                                        "正在下载 %.1f / %d MB%s".format(mbDone, mbTotal, speedSuffix)
                                    )
                                } else {
                                    onProgress(
                                        0.45f,
                                        "已下载 %.1f MB%s".format(mbDone, speedSuffix)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            onBindCall(null)

            currentCoroutineContext().ensureActive()
            ensureNotAborted()

            onProgress(0.92f, "正在校验 SHA256 完整性...")
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha256.isNotEmpty() && actualSha256 != expectedSha256) {
                throw SecurityException("模型文件 SHA256 校验不一致，已丢弃损坏文件")
            }

            onProgress(0.95f, "正在解压安装语音模型...")
            SttArchiveHelper.extractZipSafely(
                zipFile = tempZip,
                targetDir = stagingExtractDir,
                checkCancelled = { ensureNotAborted() }
            )
            tempZip.delete()

            val checkTokens = File(stagingExtractDir, "tokens.txt")
            val checkOnnx = stagingExtractDir.listFiles()?.any { it.isFile && it.name.endsWith(".onnx") } == true
            if (!checkTokens.isFile || !checkOnnx) {
                throw IllegalStateException("解压后的模型缺少核心权重或词表文件")
            }

            try {
                File(stagingExtractDir, ".sha256").writeText(actualSha256)
            } catch (_: Throwable) {}

            onBeforeReplaceFinalDir()
            if (finalDir.exists()) finalDir.deleteRecursively()
            if (!stagingExtractDir.renameTo(finalDir)) {
                stagingExtractDir.copyRecursively(finalDir, overwrite = true)
                stagingExtractDir.deleteRecursively()
            }
        } catch (e: IOException) {
            tempZip.delete()
            stagingExtractDir.deleteRecursively()
            if (isRouteSwitchRestartFlag()) {
                throw RouteSwitchedDownloadAbortException()
            }
            if (isCancelledFlag()) {
                throw CancellationException("用户已取消模型下载")
            }
            throw e
        } catch (e: Throwable) {
            tempZip.delete()
            stagingExtractDir.deleteRecursively()
            throw e
        } finally {
            onBindCall(null)
        }
    }
}

