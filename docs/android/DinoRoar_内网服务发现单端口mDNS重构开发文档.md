# DinoRoar 内网服务发现单端口 mDNS 重构开发文档

## 1. 概述与优化背景

在之前的版本中，为了实现 Android 客户端在局域网内自动发现 DinoRoar 后端服务，服务端额外开放了 `8090 UDP` 端口，并在后台运行私有 Socket 监听线程；Android 客户端则通过 `DatagramSocket` 往 `255.255.255.255:8090` 和子网广播私有探测报文。

为规范网络协议并收敛外部暴露端口，现已将服务端全面升级为**标准 mDNS / DNS-SD 零配置网络发现**（服务类型：`_dinoroar._tcp`）：
1. **单端口统一**：服务端仅开放单一 HTTP 业务端口（默认 `8080`），Web 页面与 `/api/*` 数据接口共用此端口。
2. **废除 8090 端口**：彻底下线服务端 UDP 8090 监听与映射。
3. **Android 原生发现**：Android 端使用系统自带的 `android.net.nsd.NsdManager` 进行局域网服务发现与解析。

---

## 2. 服务端通告协议规范

- **Service Type (服务类型)**：`_dinoroar._tcp`
- **Service Name (服务名称)**：`DinoRoar`（如存在同名会自动追加序号）
- **Port (服务端口)**：HTTP 业务端口（默认为 `8080` 或宿主机映射的 `WEB_PORT`）
- **TXT 属性字典 (Attributes/Properties)**：
  - `host`: 宿主机局域网 IP（例如 `"192.168.7.186"`）
  - `mappedPort`: 宿主机对外映射的业务端口（例如 `"8080"`）
  - `url`: 完整的基础服务地址（例如 `"http://192.168.7.186:8080"`）
  - `version`: 服务版本（例如 `"1.0"`）
  - `path`: API 根路径（例如 `"/api"`）

---

## 3. Android 客户端代码改造指南

### 3.1 清理旧代码
- 移除 `NsdHelper.kt` 中所有基于 `DatagramSocket` 往 8090 发送 UDP 广播包与解析 `DISCOVER_DINOROAR_REQUEST` 的逻辑。
- 移除自定义的 UDP 端口常量 `8090`。

### 3.2 重构 `NsdHelper.kt`
将 `app/src/main/java/com/example/dinoroar/network/NsdHelper.kt` 替换为标准 `NsdManager` 实现：

```kotlin
package com.example.dinoroar.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

data class DiscoveredServerInfo(
    val hostAddress: String,
    val port: Int,
    val serviceName: String = "DinoRoar",
    val baseUrl: String = "http://$hostAddress:$port"
)

@Singleton
class NsdHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val TAG = "NsdHelper"
    private val SERVICE_TYPE = "_dinoroar._tcp."

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var scanTimeoutJob: Job? = null

    private val _discoveredService = MutableStateFlow<DiscoveredServerInfo?>(null)
    val discoveredService: StateFlow<DiscoveredServerInfo?> = _discoveredService.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    /**
     * 开始扫描局域网内的 DinoRoar 服务 (mDNS)
     */
    fun startDiscovery(timeoutMs: Long = 8000L) {
        if (_isScanning.value) {
            Log.d(TAG, "mDNS discovery already running.")
            return
        }

        stopDiscovery() // 确保之前的监听已安全关闭
        _isScanning.value = true
        _discoveredService.value = null

        acquireMulticastLock()

        discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                Log.d(TAG, "mDNS Service discovery started: $regType")
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                Log.d(TAG, "mDNS Service found: ${service.serviceName}, type: ${service.serviceType}")
                if (service.serviceType.contains("_dinoroar._tcp")) {
                    resolveService(service)
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                Log.d(TAG, "mDNS Service lost: ${service.serviceName}")
            }

            override fun onDiscoveryStopped(serviceType: String) {
                Log.d(TAG, "mDNS Discovery stopped: $serviceType")
                _isScanning.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.e(TAG, "mDNS Discovery start failed: Error code $errorCode")
                stopDiscovery()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.e(TAG, "mDNS Discovery stop failed: Error code $errorCode")
                stopDiscovery()
            }
        }

        try {
            nsdManager.discoverServices(
                SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                discoveryListener
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error invoking discoverServices", e)
            stopDiscovery()
        }

        // 超时自动停止扫描
        scanTimeoutJob = CoroutineScope(Dispatchers.IO).launch {
            delay(timeoutMs)
            if (_isScanning.value) {
                Log.d(TAG, "Discovery scan timeout reached.")
                stopDiscovery()
            }
        }
    }

    /**
     * 解析发现到的服务节点信息
     */
    private fun resolveService(serviceInfo: NsdServiceInfo) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { // API 34+
                nsdManager.registerServiceInfoCallback(
                    serviceInfo,
                    context.mainExecutor,
                    object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                            Log.e(TAG, "ServiceInfo callback registration failed: $errorCode")
                        }

                        override fun onServiceUpdated(info: NsdServiceInfo) {
                            handleResolvedService(info)
                            try {
                                nsdManager.unregisterServiceInfoCallback(this)
                            } catch (_: Exception) {}
                        }

                        override fun onServiceLost() {}

                        override fun onServiceInfoCallbackUnregistered() {}
                    }
                )
            } else {
                nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(service: NsdServiceInfo, errorCode: Int) {
                        Log.w(TAG, "Resolve failed for ${service.serviceName}: error $errorCode")
                    }

                    override fun onServiceResolved(resolvedInfo: NsdServiceInfo) {
                        handleResolvedService(resolvedInfo)
                    }
                })
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to resolve service", e)
        }
    }

    /**
     * 提取解析出的 IP、端口与 TXT 属性
     */
    private fun handleResolvedService(resolvedInfo: NsdServiceInfo) {
        val host: InetAddress? = resolvedInfo.host
        val hostAddress = host?.hostAddress ?: return
        val port = resolvedInfo.port

        if (port <= 0) return

        // 优先从 TXT 记录提取 host/mappedPort 属性（针对容器 NAT 映射场景）
        var finalHost = hostAddress
        var finalPort = port

        val attributes = resolvedInfo.attributes
        if (attributes != null && attributes.isNotEmpty()) {
            attributes["host"]?.let { bytes ->
                val txtHost = String(bytes, Charsets.UTF_8).trim()
                if (txtHost.isNotEmpty()) {
                    finalHost = txtHost
                }
            }
            attributes["mappedPort"]?.let { bytes ->
                val txtPort = String(bytes, Charsets.UTF_8).trim().toIntOrNull()
                if (txtPort != null && txtPort > 0) {
                    finalPort = txtPort
                }
            }
        }

        Log.i(TAG, "Successfully resolved DinoRoar server at: $finalHost:$finalPort")
        _discoveredService.value = DiscoveredServerInfo(
            hostAddress = finalHost,
            port = finalPort,
            serviceName = resolvedInfo.serviceName
        )
        // 发现后停止扫描并释放锁
        stopDiscovery()
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                multicastLock = wifiManager.createMulticastLock("DinoRoarMdnsLock").apply {
                    setReferenceCounted(true)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to acquire MulticastLock", e)
        }
    }

    private fun releaseMulticastLock() {
        try {
            multicastLock?.let {
                if (it.isHeld) {
                    it.release()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to release MulticastLock", e)
        } finally {
            multicastLock = null
        }
    }

    /**
     * 停止扫描
     */
    fun stopDiscovery() {
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null

        discoveryListener?.let { listener ->
            try {
                nsdManager.stopServiceDiscovery(listener)
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping service discovery: ${e.message}")
            }
            discoveryListener = null
        }

        _isScanning.value = false
        releaseMulticastLock()
    }
}
```

---

## 4. 权限与网络环境要求

在 `AndroidManifest.xml` 中确保已包含以下网络权限：
```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />
<uses-permission android:name="android.permission.CHANGE_WIFI_MULTICAST_STATE" />
```

---

## 5. 测试与联调验证步骤

1. **宿主机端验证**：
   - 宿主机运行 `sudo bash scripts/setup_avahi_dinoroar.sh`
   - 宿主机执行 `avahi-browse -atr | grep -i dinoroar` 观察是否出现 `_dinoroar._tcp` 广播。
2. **手机端验证**：
   - 手机连接与服务端处于同一 WiFi 局域网。
   - 打开 DinoRoar 客户端“网络/服务器发现”界面，触发扫描。
   - 观察 Logcat 标签 `NsdHelper`，确认收到 `_dinoroar._tcp` 并成功解析出 `hostAddress` 和 `port: 8080`。
   - 确认整个过程中无任何 8090 端口网络通信，业务 HTTP 请求全部正常。
