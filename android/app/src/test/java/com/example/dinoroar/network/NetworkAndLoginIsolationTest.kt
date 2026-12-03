package com.example.dinoroar.network

import android.content.SharedPreferences
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.sync.ResetScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Provider

/**
 * 阶段三全链路服务器指纹校验、自适应路由守卫、容灾降级拦截与登录会话锚点隔离单元测试。
 */
class NetworkAndLoginIsolationTest {

    private fun newSecurePrefs(): SecurePrefs =
        SecurePrefs.createForTest(InMemorySharedPreferences(), InMemorySharedPreferences())

    @Test
    fun healthResponseParserHandlesCurrentLegacyAndInvalidPayloads() {
        val modernJson = """
            {
              "status": "healthy",
              "app": "DinoRoar",
              "server_id": "srv-194-prod",
              "mdns_active": true,
              "advertised_address": "192.168.7.194:8081"
            }
        """.trimIndent()
        val parsedModern = HealthResponseParser.parseResponse(modernJson)
        assertNotNull(parsedModern)
        assertEquals("srv-194-prod", parsedModern?.server_id)
        assertEquals("srv-194-prod", HealthResponseParser.parseServerId(modernJson))

        val legacyJson = """{"status":"healthy","app":"DinoRoar"}"""
        val parsedLegacy = HealthResponseParser.parseResponse(legacyJson)
        assertNotNull(parsedLegacy)
        assertNull(parsedLegacy?.server_id)
        assertNull(HealthResponseParser.parseServerId(legacyJson))

        val blankIdJson = """{"status":"healthy","server_id":"   "}"""
        assertNull(HealthResponseParser.parseServerId(blankIdJson))

        assertNull(HealthResponseParser.parseResponse("<html>502 Bad Gateway</html>"))
        assertNull(HealthResponseParser.parseServerId(null))
    }

    @Test
    fun evaluateDualEndpointProbeCoversAllSixScenarios() {
        val intra194 = HealthProbeResult("http://192.168.7.194:8081", isReachable = true, serverId = "srv-194")
        val extra194 = HealthProbeResult("https://prod.example.com", isReachable = true, serverId = "srv-194")
        val extra186 = HealthProbeResult("https://test.example.com", isReachable = true, serverId = "srv-186")
        val intraLegacy = HealthProbeResult("http://192.168.7.100:8081", isReachable = true, serverId = null)
        val extraDown = HealthProbeResult("https://offline.example.com", isReachable = false)
        val intraDown = HealthProbeResult("http://192.168.7.100:8081", isReachable = false)

        // 1. 同服双通，优先内网
        val sameServer = evaluateDualEndpointProbe(intra194, extra194)
        assertTrue(sameServer is DualEndpointProbeDecision.ResolvedServer)
        sameServer as DualEndpointProbeDecision.ResolvedServer
        assertEquals("http://192.168.7.194:8081", sameServer.preferredUrl)
        assertEquals("srv-194", sameServer.serverId)

        // 2. 异服双通，强拦截
        val mismatched = evaluateDualEndpointProbe(intra194, extra186)
        assertTrue(mismatched is DualEndpointProbeDecision.MismatchedEndpoints)

        // 3. 新旧混配双通（一端有 server_id，另一端为 null），强拦截
        val mixedModernAndLegacy = evaluateDualEndpointProbe(intraLegacy, extra186)
        assertTrue(mixedModernAndLegacy is DualEndpointProbeDecision.MismatchedEndpoints)

        // 4. 仅内网可达且带 server_id
        val singleIntra = evaluateDualEndpointProbe(intra194, extraDown)
        assertTrue(singleIntra is DualEndpointProbeDecision.ResolvedServer)
        assertEquals("srv-194", (singleIntra as DualEndpointProbeDecision.ResolvedServer).serverId)

        // 5. 老版无指纹服务端连通
        val legacyOnly = evaluateDualEndpointProbe(intraLegacy, extraDown)
        assertTrue(legacyOnly is DualEndpointProbeDecision.LegacyServerWithoutId)
        assertEquals("http://192.168.7.100:8081", (legacyOnly as DualEndpointProbeDecision.LegacyServerWithoutId).preferredUrl)

        // 6. 全离线不可达
        val allDown = evaluateDualEndpointProbe(intraDown, extraDown)
        assertTrue(allDown is DualEndpointProbeDecision.Unreachable)
    }

    @Test
    fun routeManagerBlocksMismatchedServerAndFallsBackToMatchingExtranet() = runBlocking {
        val securePrefs = newSecurePrefs().apply {
            intranetUrl = "http://192.168.7.186:8081"
            extranetUrl = "https://prod194.example.com"
            serverUrl = "https://prod194.example.com"
            username = "alice"
            token = "jwt-194"
            updateSessionAnchor("srv-194", "alice")
        }

        // 场景 A：内网 IP 发生异服碰撞（srv-186），外网匹配 srv-194 -> 拒绝内网并选中外网
        val cmCollide = ConnectionManager.createForTest { url, _ ->
            when (url) {
                "http://192.168.7.186:8081" -> HealthProbeResult(url, isReachable = true, serverId = "srv-186")
                "https://prod194.example.com" -> HealthProbeResult(url, isReachable = true, serverId = "srv-194")
                else -> HealthProbeResult(url, isReachable = false)
            }
        }
        val routeCollide = NetworkRouteManager.createForTest(securePrefs, cmCollide)
        val pickedCollide = routeCollide.raceAndSwitchRoutes()
        assertEquals("https://prod194.example.com", pickedCollide)
        assertEquals("https://prod194.example.com", securePrefs.serverUrl)
        assertTrue(routeCollide.probeMessage.value.orEmpty().contains("已拦截异服内网"))

        // 场景 B：两端均匹配 srv-194 -> 内网胜出
        securePrefs.intranetUrl = "http://192.168.7.194:8081"
        val cmMatch = ConnectionManager.createForTest { url, _ ->
            HealthProbeResult(url, isReachable = true, serverId = "srv-194")
        }
        val routeMatch = NetworkRouteManager.createForTest(securePrefs, cmMatch)
        val pickedMatch = routeMatch.raceAndSwitchRoutes()
        assertEquals("http://192.168.7.194:8081", pickedMatch)
        assertEquals("http://192.168.7.194:8081", securePrefs.serverUrl)

        // 场景 C：双端均返回异服或缺失 server_id -> 均被拦截，保持原地址并输出安全拦截文案
        securePrefs.serverUrl = "https://prod194.example.com"
        val cmAllMismatch = ConnectionManager.createForTest { url, _ ->
            when (url) {
                "http://192.168.7.194:8081" -> HealthProbeResult(url, isReachable = true, serverId = "srv-186")
                else -> HealthProbeResult(url, isReachable = true, serverId = null)
            }
        }
        val routeAllMismatch = NetworkRouteManager.createForTest(securePrefs, cmAllMismatch)
        val pickedNone = routeAllMismatch.raceAndSwitchRoutes()
        assertNull(pickedNone)
        assertEquals("https://prod194.example.com", securePrefs.serverUrl)
        assertTrue(routeAllMismatch.probeMessage.value.orEmpty().contains("安全拦截"))

        // 场景 D：蜂窝切外网校验拦截与放行
        val cellularBlocked = routeAllMismatch.probeAndSwitchExtranetOnly("https://prod194.example.com", "srv-194")
        assertFalse(cellularBlocked)
        assertTrue(routeAllMismatch.probeMessage.value.orEmpty().contains("安全拦截"))

        val cellularAllowed = routeMatch.probeAndSwitchExtranetOnly("https://prod194.example.com", "srv-194")
        assertTrue(cellularAllowed)
        assertEquals("https://prod194.example.com", securePrefs.serverUrl)
    }

    @Test
    fun authInterceptorAllowsSameServerFallbackAndBlocksCrossServerFallback() {
        val client = OkHttpClient()

        // 场景 1：外网与当前活跃会话指纹一致（未缓存 -> 实时探活通过）允许降级重试
        val prefsSameServer = newSecurePrefs().apply {
            intranetUrl = "http://192.168.7.194:8081"
            extranetUrl = "https://prod194.example.com"
            serverUrl = "http://192.168.7.194:8081"
            username = "alice"
            token = "jwt-194"
            updateSessionAnchor("srv-194", "alice")
        }
        val cmSame = ConnectionManager.createForTest { url, _ ->
            if (url == "https://prod194.example.com") {
                HealthProbeResult(url, isReachable = true, serverId = "srv-194")
            } else {
                HealthProbeResult(url, isReachable = false)
            }
        }
        val interceptorSame = AuthInterceptor(
            securePrefs = prefsSameServer,
            connectionManager = cmSame,
            sessionManager = SessionManager(),
            okHttpClientProvider = Provider { client }
        )
        val seenHostsSame = mutableListOf<String>()
        val chainSame = FakeInterceptorChain(
            initialRequest = Request.Builder().url("http://localhost/api/logs/sync").build(),
            client = client
        ) { req ->
            seenHostsSame.add("${req.url.scheme}://${req.url.host}:${req.url.port}")
            if (req.url.host == "192.168.7.194") {
                throw IOException("intranet timeout")
            }
            jsonResponse(req, 200, "[]")
        }
        val respSame = interceptorSame.intercept(chainSame)
        assertEquals(200, respSame.code)
        assertEquals(2, seenHostsSame.size)
        assertEquals("https://prod194.example.com", prefsSameServer.serverUrl)

        // 场景 2：外网已缓存同指纹 -> 0 次额外探活直接降级
        prefsSameServer.serverUrl = "http://192.168.7.194:8081"
        var probeCallCount = 0
        val cmCached = ConnectionManager.createForTest { url, _ ->
            probeCallCount++
            HealthProbeResult(url, isReachable = false)
        }.apply {
            recordEndpointServerId("https://prod194.example.com", "srv-194")
        }
        val interceptorCached = AuthInterceptor(
            securePrefs = prefsSameServer,
            connectionManager = cmCached,
            sessionManager = SessionManager(),
            okHttpClientProvider = Provider { client }
        )
        val respCached = interceptorCached.intercept(
            FakeInterceptorChain(
                initialRequest = Request.Builder().url("http://localhost/api/logs/sync").build(),
                client = client
            ) { req ->
                if (req.url.host == "192.168.7.194") throw IOException("wifi lost")
                jsonResponse(req, 200, "[]")
            }
        )
        assertEquals(200, respCached.code)
        assertEquals(0, probeCallCount)

        // 场景 3：外网指向异服（srv-186 != srv-194）-> 严禁重试且不改 serverUrl
        val prefsMismatch = newSecurePrefs().apply {
            intranetUrl = "http://192.168.7.194:8081"
            extranetUrl = "https://test186.example.com"
            serverUrl = "http://192.168.7.194:8081"
            username = "alice"
            token = "jwt-194"
            updateSessionAnchor("srv-194", "alice")
        }
        val cmMismatch = ConnectionManager.createForTest { url, _ ->
            HealthProbeResult(url, isReachable = true, serverId = "srv-186")
        }
        val interceptorMismatch = AuthInterceptor(
            securePrefs = prefsMismatch,
            connectionManager = cmMismatch,
            sessionManager = SessionManager(),
            okHttpClientProvider = Provider { client }
        )
        val seenHostsMismatch = mutableListOf<String>()
        try {
            interceptorMismatch.intercept(
                FakeInterceptorChain(
                    initialRequest = Request.Builder().url("http://localhost/api/logs/sync").build(),
                    client = client
                ) { req ->
                    seenHostsMismatch.add(req.url.host)
                    throw IOException("intranet unreachable")
                }
            )
            fail("期望阻断异服降级并原样抛出 IOException")
        } catch (_: IOException) {
            // 预期行为
        }
        assertEquals(listOf("192.168.7.194"), seenHostsMismatch)
        assertEquals("http://192.168.7.194:8081", prefsMismatch.serverUrl)

        // 场景 4：activeServerId != null 且外网无 server_id -> 拒绝降级
        val cmNoId = ConnectionManager.createForTest { url, _ ->
            HealthProbeResult(url, isReachable = true, serverId = null)
        }
        val interceptorNoId = AuthInterceptor(
            securePrefs = prefsMismatch,
            connectionManager = cmNoId,
            sessionManager = SessionManager(),
            okHttpClientProvider = Provider { client }
        )
        try {
            interceptorNoId.intercept(
                FakeInterceptorChain(
                    initialRequest = Request.Builder().url("http://localhost/api/logs/sync").build(),
                    client = client
                ) { _ -> throw IOException("intranet unreachable") }
            )
            fail("存在 activeServerId 时缺失 server_id 的外网不应允许降级")
        } catch (_: IOException) {
            // 预期行为
        }
    }

    @Test
    fun authInterceptor401ClearsTokenOnlyAndPreservesSessionAnchor() = runBlocking {
        val client = OkHttpClient()
        val securePrefs = newSecurePrefs().apply {
            serverUrl = "http://192.168.7.194:8081"
            username = "alice"
            token = "expired-jwt"
            updateSessionAnchor("srv-194", "alice")
            eggEnergy = 260
        }
        val sessionManager = SessionManager()
        val interceptor = AuthInterceptor(
            securePrefs = securePrefs,
            connectionManager = ConnectionManager.createForTest { url, _ -> HealthProbeResult(url, false) },
            sessionManager = sessionManager,
            okHttpClientProvider = Provider { client }
        )

        val collectedEvents = mutableListOf<Unit>()
        val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
            sessionManager.sessionExpiredEvent.collect { collectedEvents.add(it) }
        }

        // 1. /api/auth/login 返回 401 时不触发全局会话过期事件
        val loginResp = interceptor.intercept(
            FakeInterceptorChain(Request.Builder().url("http://localhost/api/auth/login").build(), client) { req ->
                jsonResponse(req, 401, """{"detail":"wrong password"}""")
            }
        )
        assertEquals(401, loginResp.code)
        assertEquals("expired-jwt", securePrefs.token)
        assertEquals(0, collectedEvents.size)

        // 2. 业务接口返回 401 时仅清 token，完整保留锚点、username 与业务状态，并广播事件
        val firstEventDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(500L) { sessionManager.sessionExpiredEvent.first() }
        }
        val bizResp = interceptor.intercept(
            FakeInterceptorChain(Request.Builder().url("http://localhost/api/logs/sync").build(), client) { req ->
                jsonResponse(req, 401, """{"detail":"Could not validate credentials"}""")
            }
        )
        assertEquals(401, bizResp.code)
        assertNull(securePrefs.token)
        assertEquals("alice", securePrefs.username)
        assertEquals("alice", securePrefs.cachedAnchorUsername)
        assertEquals("srv-194", securePrefs.cachedAnchorServerId)
        assertEquals("srv-194", securePrefs.activeServerId)
        assertEquals(260, securePrefs.eggEnergy)

        assertNotNull(firstEventDeferred.await())
        assertEquals(1, collectedEvents.size)
        collectJob.cancel()
    }

    @Test
    fun evaluateLoginAnchorCoversCleanResumeUserSwitchAndServerSwitch() {
        // 1. 全新无锚点
        assertEquals(
            LoginAnchorDecision.CleanStart,
            evaluateLoginAnchor(null, null, "srv-194", "alice")
        )

        // 2. 同服同号重登 -> 零清理
        assertEquals(
            LoginAnchorDecision.SameSessionResume,
            evaluateLoginAnchor("srv-194", "alice", "srv-194", "alice")
        )

        // 3. 同服换号 -> USER_ONLY
        val userSwitch = evaluateLoginAnchor("srv-194", "alice", "srv-194", "bob")
        assertTrue(userSwitch is LoginAnchorDecision.ConflictRequiresReset)
        userSwitch as LoginAnchorDecision.ConflictRequiresReset
        assertEquals(ResetScope.USER_ONLY, userSwitch.resetScope)
        assertFalse(userSwitch.isServerChanged)
        assertTrue(userSwitch.isUserChanged)

        // 4. 换服同号 -> FULL_SERVER_RESET
        val serverSwitchSameUser = evaluateLoginAnchor("srv-194", "alice", "srv-186", "alice")
        assertTrue(serverSwitchSameUser is LoginAnchorDecision.ConflictRequiresReset)
        serverSwitchSameUser as LoginAnchorDecision.ConflictRequiresReset
        assertEquals(ResetScope.FULL_SERVER_RESET, serverSwitchSameUser.resetScope)
        assertTrue(serverSwitchSameUser.isServerChanged)
        assertFalse(serverSwitchSameUser.isUserChanged)

        // 5. 换服换号 -> FULL_SERVER_RESET
        val bothSwitch = evaluateLoginAnchor("srv-194", "alice", "srv-186", "bob")
        assertTrue(bothSwitch is LoginAnchorDecision.ConflictRequiresReset)
        assertEquals(ResetScope.FULL_SERVER_RESET, (bothSwitch as LoginAnchorDecision.ConflictRequiresReset).resetScope)

        // 6. 老版本升级后无 server_id 锚点，但同地址同号 -> SameSessionResume
        assertEquals(
            LoginAnchorDecision.SameSessionResume,
            evaluateLoginAnchor(
                anchorServerId = null,
                anchorUsername = "alice",
                targetServerId = "srv-194",
                inputUsername = "alice",
                previousKnownUrls = setOf("http://192.168.7.194:8081"),
                targetUrl = "http://192.168.7.194:8081/"
            )
        )

        // 7. 老版本升级后无 server_id 锚点，但目标 URL 与旧已知 URL 不同 -> FULL_SERVER_RESET
        val legacyUrlChanged = evaluateLoginAnchor(
            anchorServerId = null,
            anchorUsername = "alice",
            targetServerId = "srv-186",
            inputUsername = "alice",
            previousKnownUrls = setOf("http://192.168.7.194:8081"),
            targetUrl = "http://192.168.7.186:8081"
        )
        assertTrue(legacyUrlChanged is LoginAnchorDecision.ConflictRequiresReset)
        assertEquals(ResetScope.FULL_SERVER_RESET, (legacyUrlChanged as LoginAnchorDecision.ConflictRequiresReset).resetScope)
    }

    private fun jsonResponse(request: Request, code: Int, jsonBody: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(jsonBody.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    private class FakeInterceptorChain(
        private val initialRequest: Request,
        private val client: OkHttpClient,
        private val onProceed: (Request) -> Response
    ) : Interceptor.Chain {
        override fun request(): Request = initialRequest
        override fun proceed(request: Request): Response = onProceed(request)
        override fun connection(): Connection? = null
        override fun call(): Call = client.newCall(initialRequest)
        override fun connectTimeoutMillis(): Int = 1500
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun readTimeoutMillis(): Int = 1500
        override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun writeTimeoutMillis(): Int = 1500
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val backing = linkedMapOf<String, Any>()

        override fun getAll(): MutableMap<String, *> = synchronized(backing) { LinkedHashMap(backing) }
        override fun getString(key: String?, defValue: String?): String? = synchronized(backing) {
            if (key == null || !backing.containsKey(key)) defValue else backing[key] as? String
        }
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            synchronized(backing) { (key?.let { backing[it] } as? Set<String>)?.toMutableSet() ?: defValues }
        override fun getInt(key: String?, defValue: Int): Int = synchronized(backing) { (key?.let { backing[it] } as? Int) ?: defValue }
        override fun getLong(key: String?, defValue: Long): Long = synchronized(backing) { (key?.let { backing[it] } as? Long) ?: defValue }
        override fun getFloat(key: String?, defValue: Float): Float = synchronized(backing) { (key?.let { backing[it] } as? Float) ?: defValue }
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = synchronized(backing) { (key?.let { backing[it] } as? Boolean) ?: defValue }
        override fun contains(key: String?): Boolean = synchronized(backing) { key != null && backing.containsKey(key) }
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val tombstone = Any()
            private var clearRequested = false
            private val staged = linkedMapOf<String, Any>()

            override fun putString(key: String?, value: String?) = apply { if (key != null) staged[key] = value ?: tombstone }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) staged[key] = values?.toSet() ?: tombstone }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) staged[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) staged[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) staged[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) staged[key] = value }
            override fun remove(key: String?) = apply { if (key != null) staged[key] = tombstone }
            override fun clear() = apply { clearRequested = true; staged.clear() }
            override fun commit(): Boolean {
                synchronized(backing) {
                    if (clearRequested) backing.clear()
                    staged.forEach { (k, v) -> if (v === tombstone) backing.remove(k) else backing[k] = v }
                }
                return true
            }
            override fun apply() { commit() }
        }
    }
}

