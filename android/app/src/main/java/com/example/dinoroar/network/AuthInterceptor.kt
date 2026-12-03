package com.example.dinoroar.network

import android.util.Log
import com.example.dinoroar.data.local.SecurePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
class AuthInterceptor @Inject constructor(
    private val securePrefs: SecurePrefs,
    private val connectionManager: ConnectionManager,
    private val sessionManager: SessionManager,
    // 使用 Provider 避免 OkHttpClient 与拦截器之间的循环依赖
    private val okHttpClientProvider: Provider<okhttp3.OkHttpClient>
) : Interceptor {

    private val TAG = "AuthInterceptor"
    private val coroutineScope = CoroutineScope(Dispatchers.IO)

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val requestBuilder = originalRequest.newBuilder()

        // 1. 注入 Bearer Token
        securePrefs.token?.let { token ->
            requestBuilder.header("Authorization", "Bearer $token")
        }

        var request = requestBuilder.build()

        // 动态替换生效服务器基地址
        securePrefs.serverUrl?.let { serverUrl ->
            request = applyRedirect(request, serverUrl)
        }

        var response: Response
        try {
            response = chain.proceed(request)
        } catch (e: java.io.IOException) {
            val intranetUrl = normalizeServerUrl(securePrefs.intranetUrl)
            val extranetUrl = normalizeServerUrl(securePrefs.extranetUrl)
            val currentServerUrl = normalizeServerUrl(securePrefs.serverUrl)

            val isCurrentIntranet = (intranetUrl.isNotBlank() && currentServerUrl == intranetUrl) ||
                isPrivateNetwork(currentServerUrl)

            if (isCurrentIntranet && extranetUrl.isNotBlank() && currentServerUrl != extranetUrl) {
                // 容灾降级前校验外网端点与当前会话 server_id 一致，严禁向异服重放带鉴权业务请求
                val activeServerId = securePrefs.activeServerId?.trim()?.takeIf { it.isNotEmpty() }
                val isSameServer = connectionManager.verifyEndpointMatchesServerBlocking(
                    baseUrl = extranetUrl,
                    expectedServerId = activeServerId
                )
                if (!isSameServer) {
                    Log.w(
                        TAG,
                        "拒绝容灾降级至外网 $extranetUrl：外网指纹与当前活跃会话 activeServerId=$activeServerId 不匹配或不可达"
                    )
                    throw e
                }

                Log.w(TAG, "内网请求异常 (${e.message})，外网指纹校验一致，降级重试外网: $extranetUrl")
                securePrefs.serverUrl = extranetUrl
                connectionManager.forceConnection(extranetUrl)

                val fallbackRequest = applyRedirect(request, extranetUrl)
                response = chain.proceed(fallbackRequest)
            } else {
                throw e
            }
        }

        // 2. 捕获服务端 401 Unauthorized：仅清除失效令牌并保留 (cachedServerId, cachedUsername) 会话锚点
        if (response.code == 401) {
            val urlPath = request.url.encodedPath
            if (!urlPath.endsWith("/api/auth/login") && !urlPath.endsWith("/api/auth/token")) {
                Log.w(TAG, "AuthInterceptor 捕获 $urlPath 返回 401，仅清令牌并保留会话锚点")
                if (securePrefs.cachedAnchorUsername.isNullOrBlank() && securePrefs.username.isNotBlank()) {
                    securePrefs.cachedAnchorUsername = securePrefs.username
                }
                if (securePrefs.cachedAnchorServerId.isNullOrBlank() && !securePrefs.activeServerId.isNullOrBlank()) {
                    securePrefs.cachedAnchorServerId = securePrefs.activeServerId
                }
                securePrefs.clearAuthTokenOnly()
                sessionManager.notifySessionExpired()
            }
        }

        // 3. 扫描响应体中的锁屏图案远程变更与重置标记
        val contentType = response.body?.contentType()
        if (response.isSuccessful && contentType != null && contentType.toString().contains("application/json")) {
            try {
                val responseBody = response.peekBody(1024 * 1024)
                val bodyString = responseBody.string()

                if (bodyString.contains("lock_pattern")) {
                    val patternMatcher = java.util.regex.Pattern.compile("\"lock_pattern\"\\s*:\\s*\"([^\"]+)\"")
                    val matcher = patternMatcher.matcher(bodyString)
                    if (matcher.find()) {
                        val remotePattern = matcher.group(1)
                        if (!remotePattern.isNullOrBlank() && remotePattern != securePrefs.lockPattern) {
                            Log.i(TAG, "AuthInterceptor 检测到远程锁屏序列更新: $remotePattern")
                            securePrefs.lockPattern = remotePattern
                            securePrefs.lockVersion = securePrefs.lockVersion + 1
                        }
                    }
                }

                if (bodyString.contains("lock_reset_flag") && bodyString.contains("default_requested")) {
                    Log.w(TAG, "检测到服务端下发 lock_reset_flag = default_requested")
                    val serverUrl = securePrefs.serverUrl
                    val token = securePrefs.token
                    val currentPattern = securePrefs.lockPattern
                    if (serverUrl != null && token != null) {
                        coroutineScope.launch {
                            confirmLockReset(serverUrl, token, currentPattern)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "检查 lock_reset_flag 异常: ${e.message}")
            }
        }

        return response
    }

    private fun confirmLockReset(serverUrl: String, token: String, currentPattern: String) {
        val client = okHttpClientProvider.get()
        val jsonPayload = "{\"lock_pattern\":\"$currentPattern\"}"
        val requestBody = jsonPayload.toRequestBody("application/json; charset=utf-8".toMediaType())

        val url = "${serverUrl.removeSuffix("/")}/api/auth/lock"
        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .header("Authorization", "Bearer $token")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Log.i(TAG, "已向服务端确认锁屏序列重置")
                } else {
                    Log.e(TAG, "确认锁屏重置失败，状态码: ${response.code}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "确认锁屏重置请求异常: ${e.message}")
        }
    }

    private fun applyRedirect(request: Request, baseUrl: String): Request {
        try {
            val parsedUrl = baseUrl.toHttpUrlOrNull()
            if (parsedUrl != null) {
                val newUrl = request.url.newBuilder()
                    .scheme(parsedUrl.scheme)
                    .host(parsedUrl.host)
                    .port(parsedUrl.port)
                    .build()
                return request.newBuilder().url(newUrl).build()
            }
        } catch (e: Exception) {
            Log.e(TAG, "重定向请求地址到 $baseUrl 失败: ${e.message}")
        }
        return request
    }

    private fun isPrivateNetwork(url: String): Boolean {
        if (url.isBlank()) return false
        val host = url.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
            .substringBefore(":")
            .lowercase()

        if (host == "localhost" || host == "127.0.0.1") return true
        if (host.startsWith("192.168.") || host.startsWith("10.")) return true
        if (host.startsWith("172.")) {
            val parts = host.split(".")
            if (parts.size >= 2) {
                val second = parts[1].toIntOrNull() ?: 0
                if (second in 16..31) return true
            }
        }
        return false
    }
}
