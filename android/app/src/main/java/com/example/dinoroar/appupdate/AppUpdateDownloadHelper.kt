package com.example.dinoroar.appupdate

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Android 自更新纯工具与支持 HTTP Range 断点续传的流式下载引擎（零 Android Context 依赖，便于纯 JVM 单测）。
 */
internal object AppUpdateDownloadHelper {

    private val VERSION_CODE_REGEX = Regex("""-(\d+)\.apk$""")
    private val UNSAFE_VER_CHARS = Regex("""[^A-Za-z0-9._-]+""")
    private val CONTENT_RANGE_REGEX = Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE)

    private class NonRetryableHttpException(message: String) : IOException(message)

    /** 判断远端版本号是否严格大于当前已安装版本号。 */
    fun isRemoteNewer(currentVersionCode: Long, remoteVersionCode: Long): Boolean {
        return remoteVersionCode > currentVersionCode && remoteVersionCode > 0L
    }

    /** 构造本地 L2 缓存 APK 文件名（含 versionCode 便于冷启动自动回收旧包）。 */
    fun buildTargetApkFileName(versionName: String, versionCode: Long): String {
        val safeVer = versionName.trim()
            .replace(UNSAFE_VER_CHARS, "_")
            .trim('.', '_', '-')
            .ifBlank { "latest" }
            .take(32)
        return "dinoroar-v${safeVer}-${versionCode}.apk"
    }

    /** 构造绑定版本与 SHA 前缀的断点临时文件，避免同版本换包拼错字节且可被冷启动清理。 */
    fun buildTempApkFile(targetDir: File, release: RemoteAppRelease): File {
        val targetName = buildTargetApkFileName(release.versionName, release.versionCode)
        val shaPrefix = release.sha256.trim().lowercase().take(12).ifBlank { "nosha" }
        return File(targetDir, "$targetName.$shaPrefix.download.tmp")
    }

    /** 清理非当前目标的临时残片（传 null 表示全清）。 */
    fun cleanupOtherTempFiles(targetDir: File, keepTempName: String?) {
        if (!targetDir.exists() || !targetDir.isDirectory) return
        targetDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val isTemp = file.name.endsWith(".tmp") || file.name.endsWith(".part")
            if (isTemp && file.name != keepTempName) {
                runCatching { file.delete() }
            }
        }
    }

    /** 解析 HTTP 206 Content-Range 响应头并校验起始偏移是否匹配，返回总字节数（`*` 返回 null）。 */
    fun parseContentRangeTotal(contentRange: String?, expectedStart: Long): Long? {
        val match = CONTENT_RANGE_REGEX.matchEntire(contentRange?.trim().orEmpty()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        if (start != expectedStart) return null
        val totalToken = match.groupValues[3]
        return if (totalToken == "*") null else totalToken.toLongOrNull()
    }

    /** 从本地缓存 APK 文件名中解析 versionCode。 */
    fun extractVersionCodeFromFileName(fileName: String): Long? {
        return VERSION_CODE_REGEX.find(fileName)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    /** 清理 L2 自更新目录中的临时残片（.tmp/.part）及 versionCode <= currentVersionCode 的历史旧 APK。 */
    fun cleanupStaleApks(dir: File, currentVersionCode: Long): Long {
        if (!dir.exists() || !dir.isDirectory) return 0L
        val entries = dir.listFiles() ?: return 0L
        var freedBytes = 0L

        for (file in entries) {
            if (!file.isFile) continue
            val name = file.name
            val isTemp = name.endsWith(".tmp") || name.endsWith(".part")
            val apkVersionCode = if (name.endsWith(".apk")) extractVersionCodeFromFileName(name) else null
            val isStaleApk = apkVersionCode != null && apkVersionCode <= currentVersionCode

            if (isTemp || isStaleApk) {
                val size = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    freedBytes += size
                }
            }
        }
        return freedBytes
    }

    /** 计算文件 SHA-256 小写十六进制摘要。 */
    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 查找本地 L2 缓存中已完整下载且 SHA-256 校验一致的目标 APK；若存在损坏文件则顺手删除。 */
    fun findVerifiedCachedApk(dir: File, release: RemoteAppRelease): File? {
        val target = File(dir, buildTargetApkFileName(release.versionName, release.versionCode))
        if (!target.isFile || target.length() <= 0L) return null
        val expectedSha = release.sha256.trim().lowercase()
        if (expectedSha.isEmpty()) return target

        val actualSha = runCatching { computeFileSha256(target) }.getOrDefault("")
        return if (actualSha == expectedSha) {
            target
        } else {
            runCatching { target.delete() }
            null
        }
    }

    /** 格式化下载速率文本。 */
    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return ""
        val kb = bytesPerSec / 1024.0
        return if (kb >= 1024.0) {
            "%.1f MB/s".format(kb / 1024.0)
        } else {
            "${kb.toInt().coerceAtLeast(1)} KB/s"
        }
    }

    private fun finalizeVerifiedTempFile(tempFile: File, targetFile: File, targetDir: File): File {
        targetDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".apk") && file.name != targetFile.name) {
                runCatching { file.delete() }
            }
        }
        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
        return targetFile
    }

    /**
     * 执行可取消、支持 HTTP Range 断点续传与自动退避重试的 APK 流式下载。
     * 网络中断（非用户主动取消）时保留 `.tmp` 断点文件供下次无缝续传。
     */
    suspend fun executeApkStreamDownload(
        httpClient: OkHttpClient,
        release: RemoteAppRelease,
        targetDir: File,
        requestUrl: String = "http://localhost${if (release.downloadUrl.startsWith("/")) release.downloadUrl else "/${release.downloadUrl}"}",
        isCancelledFlag: () -> Boolean,
        onBindCall: (Call?) -> Unit,
        onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit,
        onVerifying: () -> Unit,
        maxAutoRetries: Int = 2,
        retryDelayMs: Long = 1500L,
        delayFn: suspend (Long) -> Unit = { delay(it) }
    ): File {
        if (!targetDir.exists()) targetDir.mkdirs()

        val targetFile = File(targetDir, buildTargetApkFileName(release.versionName, release.versionCode))
        val tempFile = buildTempApkFile(targetDir, release)
        cleanupOtherTempFiles(targetDir, keepTempName = tempFile.name)

        fun ensureNotCancelled() {
            if (isCancelledFlag()) {
                throw CancellationException("用户已取消安装包下载")
            }
        }

        val releaseExpectedSha = release.sha256.trim().lowercase()
        var lastError: IOException? = null

        for (attempt in 0..maxAutoRetries.coerceAtLeast(0)) {
            try {
                currentCoroutineContext().ensureActive()
                ensureNotCancelled()

                var expectedSha = releaseExpectedSha
                var existingBytes = if (tempFile.isFile) tempFile.length() else 0L
                if (release.fileSize > 0L && existingBytes > release.fileSize) {
                    tempFile.delete()
                    existingBytes = 0L
                }
                if (release.fileSize > 0L && existingBytes == release.fileSize) {
                    onVerifying()
                    val shaOk = expectedSha.isEmpty() || computeFileSha256(tempFile) == expectedSha
                    if (shaOk) return finalizeVerifiedTempFile(tempFile, targetFile, targetDir)
                    tempFile.delete()
                    existingBytes = 0L
                }

                val reqBuilder = Request.Builder().url(requestUrl).get()
                if (existingBytes > 0L) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                    onProgress(existingBytes, release.fileSize, 0L)
                }

                val call = httpClient.newCall(reqBuilder.build())
                onBindCall(call)
                if (isCancelledFlag()) {
                    call.cancel()
                    ensureNotCancelled()
                }

                var totalBytes = release.fileSize
                var downloaded = existingBytes

                call.execute().use { resp ->
                    if (resp.code == 416) {
                        if (existingBytes > 0L && expectedSha.isNotEmpty() && computeFileSha256(tempFile) == expectedSha) {
                            onVerifying()
                            return finalizeVerifiedTempFile(tempFile, targetFile, targetDir)
                        }
                        tempFile.delete()
                        throw IOException("断点范围已失效，正在重新下载")
                    }

                    if (!resp.isSuccessful) {
                        val errText = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                        val msg = "服务器响应异常 (${resp.code}): ${errText.take(100)}"
                        val retryable = resp.code >= 500 || resp.code == 408 || resp.code == 429
                        if (retryable) throw IOException(msg) else throw NonRetryableHttpException(msg)
                    }

                    val headerSha = resp.header("X-Apk-Sha256")?.trim()?.lowercase().orEmpty()
                    if (headerSha.isNotEmpty()) {
                        if (existingBytes > 0L && expectedSha.isNotEmpty() && headerSha != expectedSha) {
                            tempFile.delete()
                            throw IOException("服务端安装包已更新，正在从头下载")
                        }
                        expectedSha = headerSha
                    }

                    val isPartial = resp.code == 206 && existingBytes > 0L
                    val body = resp.body ?: throw IOException("服务器返回空的安装包数据流")
                    if (isPartial) {
                        val crHeader = resp.header("Content-Range")
                        if (!crHeader.isNullOrBlank()) {
                            val parsedTotal = parseContentRangeTotal(crHeader, existingBytes)
                            if (parsedTotal == null && !CONTENT_RANGE_REGEX.matches(crHeader.trim())) {
                                tempFile.delete()
                                throw IOException("断点响应头格式异常，正在重新下载")
                            }
                            if (parsedTotal != null && parsedTotal > 0L) {
                                totalBytes = parsedTotal
                            } else if (body.contentLength() > 0L) {
                                totalBytes = existingBytes + body.contentLength()
                            }
                        } else if (body.contentLength() > 0L) {
                            totalBytes = existingBytes + body.contentLength()
                        }
                        downloaded = existingBytes
                    } else {
                        // 服务端返回 200（忽略 Range），安全从头覆盖写入
                        downloaded = 0L
                        totalBytes = body.contentLength().takeIf { it > 0L } ?: release.fileSize
                    }

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile, isPartial).use { output ->
                            val buf = ByteArray(32 * 1024)
                            var lastEmitMs = System.currentTimeMillis()
                            var speedWindowStartMs = lastEmitMs
                            var speedWindowBytes = 0L
                            var currentSpeed = 0L

                            while (true) {
                                currentCoroutineContext().ensureActive()
                                ensureNotCancelled()

                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                downloaded += read
                                speedWindowBytes += read

                                val now = System.currentTimeMillis()
                                val elapsed = now - speedWindowStartMs
                                if (elapsed >= 500L) {
                                    currentSpeed = (speedWindowBytes * 1000L) / elapsed
                                    speedWindowStartMs = now
                                    speedWindowBytes = 0L
                                }

                                if (now - lastEmitMs >= 120L) {
                                    lastEmitMs = now
                                    onProgress(downloaded, totalBytes, currentSpeed)
                                }
                            }
                            onProgress(downloaded, if (totalBytes > 0L) totalBytes else downloaded, currentSpeed)
                        }
                    }
                }
                onBindCall(null)

                currentCoroutineContext().ensureActive()
                ensureNotCancelled()

                if (totalBytes > 0L && downloaded < totalBytes) {
                    throw IOException("连接提前中断（已下载 $downloaded / $totalBytes 字节）")
                }

                onVerifying()
                val actualSha = computeFileSha256(tempFile)
                if (expectedSha.isNotEmpty() && actualSha != expectedSha) {
                    tempFile.delete()
                    throw SecurityException("安装包 SHA-256 校验不一致，已自动丢弃损坏文件")
                }

                return finalizeVerifiedTempFile(tempFile, targetFile, targetDir)
            } catch (e: CancellationException) {
                tempFile.delete()
                throw e
            } catch (e: NonRetryableHttpException) {
                throw e
            } catch (e: SecurityException) {
                tempFile.delete()
                throw e
            } catch (e: IOException) {
                if (isCancelledFlag()) {
                    tempFile.delete()
                    throw CancellationException("用户已取消安装包下载")
                }
                lastError = e
                if (attempt < maxAutoRetries) {
                    delayFn(retryDelayMs * (attempt + 1))
                    continue
                }
                throw e
            } finally {
                onBindCall(null)
            }
        }
        throw lastError ?: IOException("下载失败，请稍后重试")
    }
}
