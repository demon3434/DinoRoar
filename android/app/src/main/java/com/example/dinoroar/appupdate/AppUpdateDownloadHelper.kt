package com.example.dinoroar.appupdate

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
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
 * Android 自更新纯工具与流式下载引擎（零 Android Context 依赖，便于纯 JVM 单测）。
 */
internal object AppUpdateDownloadHelper {

    private val VERSION_CODE_REGEX = Regex("""-(\d+)\.apk$""")
    private val UNSAFE_VER_CHARS = Regex("""[^A-Za-z0-9._-]+""")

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

    /** 从本地缓存 APK 文件名中解析 versionCode。 */
    fun extractVersionCodeFromFileName(fileName: String): Long? {
        return VERSION_CODE_REGEX.find(fileName)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    /**
     * 清理 L2 自更新目录中的临时残片（.tmp/.part）及 versionCode <= currentVersionCode 的历史旧 APK。
     * 返回本次释放的字节数。
     */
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

    /**
     * 查找本地 L2 缓存中已完整下载且 SHA-256 校验一致的目标 APK；若存在损坏文件则顺手删除。
     */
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

    /**
     * 执行可取消的 APK 流式下载、边下边算 SHA-256 与原子落盘。
     */
    suspend fun executeApkStreamDownload(
        httpClient: OkHttpClient,
        release: RemoteAppRelease,
        targetDir: File,
        requestUrl: String = "http://localhost${if (release.downloadUrl.startsWith("/")) release.downloadUrl else "/${release.downloadUrl}"}",
        isCancelledFlag: () -> Boolean,
        onBindCall: (Call?) -> Unit,
        onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit,
        onVerifying: () -> Unit
    ): File {
        if (!targetDir.exists()) targetDir.mkdirs()

        val targetFile = File(targetDir, buildTargetApkFileName(release.versionName, release.versionCode))
        val tempFile = File(targetDir, "${targetFile.name}.download.tmp")

        fun ensureNotCancelled() {
            if (isCancelledFlag()) {
                throw CancellationException("用户已取消安装包下载")
            }
        }

        try {
            tempFile.delete()
            var expectedSha = release.sha256.trim().lowercase()
            val digest = MessageDigest.getInstance("SHA-256")

            val req = Request.Builder().url(requestUrl).get().build()
            val call = httpClient.newCall(req)
            onBindCall(call)
            if (isCancelledFlag()) {
                call.cancel()
                ensureNotCancelled()
            }

            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errText = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                    throw IOException("服务器响应异常 (${resp.code}): ${errText.take(100)}")
                }
                val headerSha = resp.header("X-Apk-Sha256")?.trim()?.lowercase().orEmpty()
                if (headerSha.isNotEmpty()) {
                    expectedSha = headerSha
                }

                val body = resp.body ?: throw IOException("服务器返回空的安装包数据流")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.fileSize

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(32 * 1024)
                        var downloaded = 0L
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
                            digest.update(buf, 0, read)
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

            onVerifying()
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha.isNotEmpty() && actualSha != expectedSha) {
                throw SecurityException("安装包 SHA-256 校验不一致，已自动丢弃损坏文件")
            }

            // 清理其它旧版本 APK 后原子重命名新安装包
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
        } catch (e: IOException) {
            tempFile.delete()
            if (isCancelledFlag()) {
                throw CancellationException("用户已取消安装包下载")
            }
            throw e
        } catch (e: Throwable) {
            tempFile.delete()
            throw e
        } finally {
            onBindCall(null)
        }
    }
}

