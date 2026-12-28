package com.example.dinoroar.appupdate

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/**
 * Android 自更新纯工具与流式下载引擎单元测试。
 */
class AppUpdateDownloadHelperTest {

    private val tempDirs = mutableListOf<File>()

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
        tempDirs.clear()
    }

    private fun newTempDir(): File =
        Files.createTempDirectory("dinoroar_appupdate_").toFile().also { tempDirs.add(it) }

    private fun sha256Of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun sampleRelease(versionCode: Long, versionName: String, bytes: ByteArray): RemoteAppRelease =
        RemoteAppRelease(
            versionCode = versionCode,
            versionName = versionName,
            packageName = "com.example.dinoroar",
            abiList = listOf("arm64-v8a"),
            fileName = "DinoRoar-v$versionName.apk",
            fileSize = bytes.size.toLong(),
            sha256 = sha256Of(bytes),
            releaseNotes = "测试版本",
            uploadedAt = "2026-12-19T13:00:00",
            downloadUrl = "/api/app-update/download"
        )

    private fun fakeClient(bytes: ByteArray, headerSha: String = sha256Of(bytes), statusCode: Int = 200): OkHttpClient {
        val interceptor = Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(statusCode)
                .message(if (statusCode == 200) "OK" else "Error")
                .header("X-Apk-Sha256", headerSha)
                .body(bytes.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                .build()
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    @Test
    fun versionComparisonAndFileNameParsing() {
        assertTrue(AppUpdateDownloadHelper.isRemoteNewer(32L, 33L))
        assertFalse(AppUpdateDownloadHelper.isRemoteNewer(32L, 32L))
        assertFalse(AppUpdateDownloadHelper.isRemoteNewer(32L, 31L))
        assertFalse(AppUpdateDownloadHelper.isRemoteNewer(0L, 0L))

        val name = AppUpdateDownloadHelper.buildTargetApkFileName("1.5.0-rc 1", 35L)
        assertEquals("dinoroar-v1.5.0-rc_1-35.apk", name)
        assertEquals(35L, AppUpdateDownloadHelper.extractVersionCodeFromFileName(name))
        assertNull(AppUpdateDownloadHelper.extractVersionCodeFromFileName("random.apk"))
    }

    @Test
    fun cleanupStaleApksRemovesTempAndOutdatedOnly() {
        val dir = newTempDir()
        val oldApk = File(dir, "dinoroar-v1.4.0-31.apk").apply { writeText("old") }
        val sameApk = File(dir, "dinoroar-v1.4.1-32.apk").apply { writeText("same") }
        val tempPart = File(dir, "dinoroar-v1.5.0-33.apk.download.tmp").apply { writeText("tmp") }
        val newerApk = File(dir, "dinoroar-v1.5.0-33.apk").apply { writeText("newer") }

        val freed = AppUpdateDownloadHelper.cleanupStaleApks(dir, currentVersionCode = 32L)
        assertTrue(freed > 0L)
        assertFalse(oldApk.exists())
        assertFalse(sameApk.exists())
        assertFalse(tempPart.exists())
        assertTrue(newerApk.exists())
    }

    @Test
    fun findVerifiedCachedApkHandlesMatchAndCorruption() {
        val dir = newTempDir()
        val payload = "valid-apk-payload-data".toByteArray()
        val release = sampleRelease(33L, "1.5.0", payload)
        val target = File(dir, AppUpdateDownloadHelper.buildTargetApkFileName("1.5.0", 33L))

        target.writeBytes(payload)
        assertNotNull(AppUpdateDownloadHelper.findVerifiedCachedApk(dir, release))

        target.writeBytes("corrupted-data".toByteArray())
        assertNull(AppUpdateDownloadHelper.findVerifiedCachedApk(dir, release))
        assertFalse(target.exists())
    }

    @Test
    fun executeApkStreamDownloadSucceedsAndRejectsShaMismatchOrCancel() = runBlocking {
        val dir = newTempDir()
        val payload = ByteArray(1024) { (it % 127).toByte() }
        val release = sampleRelease(33L, "1.5.0", payload)
        val oldApk = File(dir, "dinoroar-v1.4.0-31.apk").apply { writeText("old") }
        var verifyingCalled = false
        var lastDownloaded = 0L

        val result = AppUpdateDownloadHelper.executeApkStreamDownload(
            httpClient = fakeClient(payload),
            release = release,
            targetDir = dir,
            isCancelledFlag = { false },
            onBindCall = {},
            onProgress = { d, _, _ -> lastDownloaded = d },
            onVerifying = { verifyingCalled = true }
        )

        assertTrue(verifyingCalled)
        assertEquals(payload.size.toLong(), lastDownloaded)
        assertTrue(result.isFile)
        assertEquals(payload.toList(), result.readBytes().toList())
        assertFalse(oldApk.exists())

        // SHA-256 不匹配时拒绝落盘且清理临时文件
        try {
            AppUpdateDownloadHelper.executeApkStreamDownload(
                httpClient = fakeClient(payload, headerSha = "0".repeat(64)),
                release = release,
                targetDir = dir,
                isCancelledFlag = { false },
                onBindCall = {},
                onProgress = { _, _, _ -> },
                onVerifying = {}
            )
            fail("预期 SHA-256 校验失败抛出 SecurityException")
        } catch (_: SecurityException) {
            // 预期
        }
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

        // 取消标志立即中止并清理
        try {
            AppUpdateDownloadHelper.executeApkStreamDownload(
                httpClient = fakeClient(payload),
                release = release,
                targetDir = dir,
                isCancelledFlag = { true },
                onBindCall = {},
                onProgress = { _, _, _ -> },
                onVerifying = {}
            )
            fail("预期取消抛出 CancellationException")
        } catch (_: CancellationException) {
            // 预期
        }
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun executeApkStreamDownloadResumesWithRange206AfterDisconnect() = runBlocking {
        val dir = newTempDir()
        val payload = ByteArray(2048) { (it % 121).toByte() }
        val release = sampleRelease(42L, "1.4.11", payload)
        val tempFile = AppUpdateDownloadHelper.buildTempApkFile(dir, release)
        val firstChunk = payload.copyOfRange(0, 700)
        tempFile.writeBytes(firstChunk)

        var seenRangeHeader: String? = null
        val resumeClient = OkHttpClient.Builder().addInterceptor { chain ->
            seenRangeHeader = chain.request().header("Range")
            val rest = payload.copyOfRange(700, payload.size)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(206)
                .message("Partial Content")
                .header("Content-Range", "bytes 700-${payload.size - 1}/${payload.size}")
                .header("X-Apk-Sha256", release.sha256)
                .body(rest.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                .build()
        }.build()

        val result = AppUpdateDownloadHelper.executeApkStreamDownload(
            httpClient = resumeClient,
            release = release,
            targetDir = dir,
            isCancelledFlag = { false },
            onBindCall = {},
            onProgress = { _, _, _ -> },
            onVerifying = {},
            delayFn = {}
        )
        assertEquals("bytes=700-", seenRangeHeader)
        assertEquals(payload.toList(), result.readBytes().toList())
    }

    @Test
    fun executeApkStreamDownloadRetriesTruncatedStreamAutomatically() = runBlocking {
        val dir = newTempDir()
        val payload = ByteArray(1500) { ((it * 3) % 113).toByte() }
        val release = sampleRelease(42L, "1.4.11", payload)
        var callCount = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            callCount++
            if (callCount == 1) {
                // 声明完整长度但仅返回前 500 字节，模拟锁屏中途断流
                val partial = payload.copyOfRange(0, 500)
                val body = object : okhttp3.ResponseBody() {
                    override fun contentType() = "application/vnd.android.package-archive".toMediaType()
                    override fun contentLength() = payload.size.toLong()
                    override fun source() = okio.Buffer().write(partial)
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("X-Apk-Sha256", release.sha256)
                    .body(body)
                    .build()
            } else {
                val rangeHeader = chain.request().header("Range")
                assertEquals("bytes=500-", rangeHeader)
                val rest = payload.copyOfRange(500, payload.size)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes 500-${payload.size - 1}/${payload.size}")
                    .header("X-Apk-Sha256", release.sha256)
                    .body(rest.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            }
        }.build()

        val result = AppUpdateDownloadHelper.executeApkStreamDownload(
            httpClient = client,
            release = release,
            targetDir = dir,
            isCancelledFlag = { false },
            onBindCall = {},
            onProgress = { _, _, _ -> },
            onVerifying = {},
            maxAutoRetries = 2,
            delayFn = {}
        )
        assertEquals(2, callCount)
        assertEquals(payload.toList(), result.readBytes().toList())
    }

    @Test
    fun executeApkStreamDownloadHandles200IgnoreRangeAnd416Reset() = runBlocking {
        val dir = newTempDir()
        val payload = ByteArray(1024) { (it % 97).toByte() }
        val release = sampleRelease(42L, "1.4.11", payload)
        val tempFile = AppUpdateDownloadHelper.buildTempApkFile(dir, release)

        // 1) 已有 300B 断点但服务端忽略 Range 返回 200 全量流，应安全覆盖写
        tempFile.writeBytes(ByteArray(300) { 0x01 })
        val full200 = AppUpdateDownloadHelper.executeApkStreamDownload(
            httpClient = fakeClient(payload, statusCode = 200),
            release = release,
            targetDir = dir,
            isCancelledFlag = { false },
            onBindCall = {},
            onProgress = { _, _, _ -> },
            onVerifying = {},
            delayFn = {}
        )
        assertEquals(payload.toList(), full200.readBytes().toList())
        full200.delete()

        // 2) 收到 416 范围异常时应清零临时文件并重下成功
        tempFile.writeBytes(ByteArray(400) { 0x02 })
        var attempts = 0
        val reset416Client = OkHttpClient.Builder().addInterceptor { chain ->
            attempts++
            if (attempts == 1) {
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(416)
                    .message("Range Not Satisfiable")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            } else {
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("X-Apk-Sha256", release.sha256)
                    .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            }
        }.build()

        val recovered = AppUpdateDownloadHelper.executeApkStreamDownload(
            httpClient = reset416Client,
            release = release,
            targetDir = dir,
            isCancelledFlag = { false },
            onBindCall = {},
            onProgress = { _, _, _ -> },
            onVerifying = {},
            maxAutoRetries = 2,
            delayFn = {}
        )
        assertEquals(2, attempts)
        assertEquals(payload.toList(), recovered.readBytes().toList())
    }
}

