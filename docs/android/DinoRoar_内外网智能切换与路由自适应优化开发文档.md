# DinoRoar 内外网智能切换与路由自适应优化全量开发指南

> **适用版本**：同步至 **DinoRoar v1.2.6**（融合初版自适应选线、`server_id` 跨服指纹隔离，以及 `ch-202612062137` 防探测风暴、Socket 实时中断与切网下载自愈加固）。  
> **受众定位**：既作为 DinoRoar 客户端网络路由的权威维护手册，也可直接作为**家用 NAS / 内网主机 + 公网域名 / 反代**双轨架构在其他移动端项目中的跨项目复用模板。

---

## 一、 定位与核心设计目标

部署在家庭局域网（如玩客云、NAS、树莓派）并同时提供公网穿透域名的系统，客户端需要同时面对“在家高频连局域网”与“外出频繁切蜂窝/公共 Wi-Fi”的复杂网络环境。本架构围绕四大核心目标构建：

1. **低延迟自动优选内网**：只要设备回归家庭局域网，自动无感切换至内网直连通道，消除公网反代流量绕行与上传限速。
2. **离家/弱网秒级容灾切外网**：离开 Wi-Fi 或内网突发超时时，立刻通过蜂窝 0ms 快轨或业务请求层 Failover 无缝降级至外网。
3. **跨服与异服 IP 碰撞隔离**：依托独立持久化服务器指纹（`server_id`），彻底拦截连入酒店/公司同网段 `192.168.x.x` 时误切另一台服务或测试/生产串库风险。
4. **防探测风暴与防长流假死**：通过硬件拓扑签名去重、探测冷却节流、200ms 内网先发窗口、协程/Socket 联动取消及大流切网自愈，杜绝反复抖动导致的请求堆积、界面卡死或重放风暴。

---

## 二、 整体运行逻辑与状态机流转

客户端网络切换由 **主动选线层（`NetworkRouteManager`）** 与 **请求层被动容灾（`AuthInterceptor`）** 双引擎协同驱动：

### 1. 主动选线状态机与单向事件广播

```mermaid
flowchart TD
    T1["ConnectivityManager 回调 (onAvailable / onCapabilitiesChanged / onLost)"] --> S1["extractNetworkSignature 提取五元组签名"]
    S1 --> S2{"NetworkSignature 是否实质变更?"}
    S2 -- "否 (仅 RSSI / 带宽抖动)" --> D0["静默丢弃事件"]
    S2 -- "是" --> S3{"物理网络或互联网能力是否可用?"}
    S3 -- "否" --> OFF["进入离线态 (取消待执行防抖)"]
    S3 -- "是" --> S4{"是否蜂窝网络 且 无 VPN 且 内网为私网 IP?"}

    S4 -- "是" --> C1{"外网是否已命中同 server_id 缓存?"}
    C1 -- "是 (0ms 快轨)" --> APPLY["applyRoute 更新 serverUrl"]
    C1 -- "否" --> C2["probeAndSwitchExtranetOnly 单端探测 1.5s"]
    C2 --> OK_CHK{"可达且指纹一致?"}

    S4 -- "否 (Wi-Fi / 以太网 / VPN)" --> DB["取消旧任务 + 协程 delay(300ms) 等待 DHCP 就绪"]
    DB --> RACE["raceAndSwitchRoutesInternal (Mutex 互斥 + 冷却门禁)"]

    T2["MainActivity.onResume() (10s 冷却)"] --> RACE
    T3["顶栏手动测线 (豁免冷却)"] --> RACE

    RACE --> WIN["内网 0ms 先发 (1.2s) vs 外网延迟 200ms 后发 (1.5s)"]
    WIN --> WIN_CHECK{"内网胜出且指纹匹配?"}
    WIN_CHECK -- "是" --> CANCEL["extraDeferred.cancel() 同步 abort OkHttp Call"] --> APPLY
    WIN_CHECK -- "否" --> EXTRA["等待外网探针并校验指纹"] --> OK_CHK

    OK_CHK -- "是" --> APPLY
    OK_CHK -- "否" --> FAIL["保留原配置 + 更新探测失败提示"]

    APPLY --> EMIT["发射 routeReadyEvents 广播通知"]
    EMIT --> SYNC["SyncManager 订阅后统一触发自动同步"]
    EMIT --> UI["UI & SttModelManager 订阅 serverUrlFlow 动态刷新"]
```

### 2. 请求层被动容灾（`AuthInterceptor` Failover）

当内网通道上已有业务 HTTP 请求正在发起，而手机刚好走出家门或路由器瞬断：
1. `AuthInterceptor` 动态读取 `securePrefs.serverUrl` 改写当前请求基地址并调用 `chain.proceed(request)`。
2. 若捕获到 `java.io.IOException` 且**当前通道确认为内网**（匹配 `intranetUrl` 或满足 `isPrivateNetwork(...)`），同时配置了不同的 `extranetUrl`：
   - 调用 `connectionManager.verifyEndpointMatchesServerBlocking(extranetUrl, activeServerId)`（优先命中内存缓存 `verifiedEndpointServerIds`，未命中时执行 1500ms 同步 `/api/health` 核验）。
   - **仅当外网与当前活跃会话 `activeServerId` 完全一致时**，才将 `securePrefs.serverUrl` 降级为 `extranetUrl`、通知 `connectionManager.forceConnection(extranetUrl)` 并用外网 URL 重试请求。
   - 若指纹不匹配或外网同样不可达，直接抛出原始 `IOException`，**严禁向异服重放携带 `Authorization` 令牌的业务写请求**。
3. **非阻塞预热前提**：登录态与基地址在 `DinoApplication.onCreate()` 后台异步预热（无 Keystore 主线程卡顿），`MainActivity`、同步管线与模型下载均以 `isReadyFlow` / `awaitReady()` 确保路由读写拿到完整配置。

---

## 三、 自动切换触发条件与全量调优参数表

### 1. 触发入口、判定条件与冷却豁免策略

| 触发入口 | 判定前置条件 | 冷却窗口 | 豁免冷却的条件 | 是否触发 `routeReadyEvents` |
| :--- | :--- | :--- | :--- | :--- |
| **硬件网络回调**<br>(`startMonitoring`) | `NetworkSignature` 与上次相比发生实质变化（句柄/传输类型/VPN/`isValidated`/`hasInternet`） | 拓扑变更直通（Wi-Fi 经过 `300ms` 防抖） | 拓扑签名实质变化即放行 | 地址实际变更，或从离线态恢复并确认通道可用时发射 |
| **定时/被动自动探测**<br>(`raceAndSwitchRoutes`) | 无显式用户点触的内部路由重算 | **15,000 ms** (`AUTO_PROBE_COOLDOWN_MS`) | `isManualTrigger = true` 或内外网 URL 配置变更 | 仅当 `current != target` 发生实际切换时发射 |
| **应用返回前台**<br>(`raceAndSwitchRoutesOnResume`) | `MainActivity.onResume()` 等待 `securePrefs.awaitReady()` 后触发 | **10,000 ms** (`RESUME_PROBE_COOLDOWN_MS`) | 距离上次探测超过 10 秒，或配置发生变更 | 仅当 `current != target` 发生实际切换时发射 |
| **顶栏手动重测**<br>(`isManualTrigger = true`) | 用户主动点击顶栏网络状态图标/重测按钮 | **0 ms** | **永久豁免** | 仅当 `current != target` 发生实际切换时发射 |

### 2. 全量关键工程调优参数清单

| 所属模块 | 常量 / 配置项 | 现网参数值 | 工程意义 |
| :--- | :--- | :--- | :--- |
| `NetworkRouteManager` | `handleNetworkChange` 防抖延迟 | **`300 ms`** | 等待系统 Wi-Fi DHCP 租约与局域网 ARP/路由表下发完成 |
| `NetworkRouteManager` | `INTRANET_HEAD_START_MS` | **`200 ms`** | 双轨竞速中让内网先发 200ms；内网正常响应（20~60ms）时外网探针根本不会被启动 |
| `NetworkRouteManager` | `AUTO_PROBE_COOLDOWN_MS` | **`15,000 ms`** | 抑制非拓扑变更场景下的密集 `/api/health` 探测 |
| `NetworkRouteManager` | `RESUME_PROBE_COOLDOWN_MS` | **`10,000 ms`** | 防止在主页/设置/恐龙锁屏解锁/拍照回返之间高频 `onResume` 反复测线 |
| `ConnectionManager` | 内网探测超时 | **`1,200 ms`** | 局域网不可达时快速判负切换外网 |
| `ConnectionManager` | 外网与默认 `DEFAULT_TIMEOUT_MS` | **`1,500 ms`** | 适配公网反代与蜂窝 TLS 握手耗时 |
| `ConnectionManager` | `callTimeout` 整调用超时上限 | **`timeoutMs + 500 ms`** | 对 DNS 解析或 TLS 阻塞设置硬天花板，防止仅配置读写超时失效 |
| `SttModelManager` | `downloadHttpClient.readTimeout` | **`30 SECONDS`** | 大流停滞 30s 即感知半开断连（禁止设 10 分钟长超时） |
| `SttModelManager` | 切回内网自动重启次数上限 | **`1 次`** | 外网下载途中检测到切换内网，中止外网流清理碎片后自动以内网重下一次 |

---

## 四、 服务端协同契约（`server_id` 指纹防碰撞）

客户端自动切换要绝对安全，必须依赖后端提供**独立于业务数据库**的身份标识（详参 [服务器指纹与会话隔离对接文档](./服务器指纹与会话隔离对接文档.md)）：

1. **`GET /api/health` 返回稳定 `server_id`**：
   - 服务端优先读取环境变量 `SERVER_INSTANCE_ID`；未配置时在持久化目录写入 `.server_instance_id`（UUIDv4）。
   - **严禁写入业务数据库（如 SQLite/MySQL 表）**，避免将生产库备份恢复到测试机后两套环境撞指纹。
2. **双轨配置保存即校验**：
   - 在设置页保存内外网地址时调用 `ConnectionManager.probeDualEndpoints()`，若两端均连通但 `normalizedServerId` 不一致（含新老混配），`evaluateDualEndpointProbe()` 返回 `MismatchedEndpoints` 并直接阻断保存。
3. **兼容老版本无指纹后端**：
   - 只有两端都没返回 `server_id`（`LegacyServerWithoutId`）且无活跃会话时才允许老版本降级兼容；只要当前会话已绑定 `activeServerId`，任何异服或无指纹节点一律拦截。

---

## 五、 9 大实战细节踩坑与规避方案（跨项目必读）

> 以下均为 DinoRoar 实际排查线上停服/卡死事故后沉淀的实战经验，移植到其他双轨项目时建议逐条对照。

### 踩坑 1：连上 Wi-Fi 瞬间立即测线必报 `ENETUNREACH`
- **现象**：刚切到家庭 Wi-Fi 立刻调探测，局域网探针抛出网络不可达错误，客户端错误地锁死在外网或误判离线。
- **根因**：`onAvailable` 触发时二层链路刚关联，系统 DHCP 与局域网路由尚未就绪。
- **解法**：对 Wi-Fi / 以太网 / VPN 的回调先做 **300ms 协程防抖**（`delay(300)`），在防抖前 `debounceJob?.cancel()` 合并抖动后再探测；而对**纯蜂窝且无 VPN**，只要内网是 RFC 1918 私网（`192.168.x.x`、`10.x.x.x`、`172.16~31.x.x`）直接跳过内网 0ms 切外网。

### 踩坑 2：`onCapabilitiesChanged` 高频信号格/带宽抖动风暴
- **现象**：手机在客厅/阳台/电梯移动时，Wi-Fi RSSI 信号强度或估算上下行带宽变化，系统每几秒甚至一秒多次触发 `onCapabilitiesChanged`，引发连续不断的测线风暴。
- **根因**：监听回调未做能力摘要比对，将信号格抖动当成切网事件处理。
- **解法**：抽离轻量不可变签名 `NetworkSignature(networkHandle, transport, isVpn, isValidated, hasInternet)`（详见 `ServerHealthProbe.kt`），在进入任何防抖或探测前做相等性对比，签名一致直接 `return`。

### 踩坑 3：协程取消根本打不断同步 `OkHttp Call.execute()`
- **现象**：双轨并发探测时，内网 20ms 返回，业务代码调用了 `extraDeferred.cancel()`，但外网那条线程依然卡在 DNS/TCP/TLS 握手里占用线程池与 Socket 直到超时。
- **根因**：`withContext(Dispatchers.IO) { client.newCall(req).execute() }` 是同步阻塞 I/O，不响应 Kotlin 协程取消信号。
- **解法**：
  1. 用 `suspendCancellableCoroutine` + `call.enqueue()` 重写挂起探针，并在 `cont.invokeOnCancellation { runCatching { call.cancel() } }` 里第一时间关闭底层 Socket；
  2. 为 `OkHttpClient` 同时设置 `callTimeout(timeoutMs + 500L)` 覆盖 DNS/TLS 阶段；
  3. 配合 **200ms 内网先发窗口**：在家连 Wi-Fi 时内网 20~60ms 已完成竞速并取消 `extraDeferred`，外网 Socket 压根不创建。

### 踩坑 4：锁屏解锁/子页返回导致的 `onResume` 反复冲刷测线
- **现象**：每次退后台切微信、系统拍照返回、或触发应用内伪装锁屏解锁回到页面，`onResume` 就打一轮并发竞速请求，叠加 `NetworkCallback` 形成锁竞争。
- **解法**：所有探测共用一把 `switchMutex` 互斥锁防止并发覆写 `serverUrl`；`onResume()` 强制走带 **10 秒冷却** 的 `raceAndSwitchRoutesOnResume()`，自动探测走 **15 秒冷却**；仅当拓扑实质变化或用户点击顶栏按钮才放行。

### 踩坑 5：多个模块各自注册 `NetworkCallback` 抢跑撞车
- **现象**：路由管理器等待 300ms 防抖准备把地址从外网切回内网，而业务同步管理器（`SyncManager`）也单独注册了 `ConnectivityManager.NetworkCallback`，在 `t = 0ms` 就拿着旧外网地址抢先发起同步请求，撞死在内外网切换边缘。
- **解法**：**全应用只允许 `NetworkRouteManager` 唯一注册网络拓扑回调**。选线稳定且 `serverUrl` 落位后，通过 `routeReadyEvents: SharedFlow<String>` 对外广播；`SyncManager` 等业务模块仅订阅 `routeReadyEvents`，并在未退出登录/非重置态时统一启动同步。

### 踩坑 6：连上酒店/公司同网段 `192.168.x.x` 误命中异服
- **现象**：家里内网和公司局域网同为 `192.168.1.100:8080`，外出连上公司 Wi-Fi 恰好有个同端口服务返回 200 OK，导致切错后端并泄露或覆盖本地数据。
- **解法**：所有探测（`raceDualEndpoints`、`probeSingleEndpoint`、`probeAndSwitchExtranetOnly`、`AuthInterceptor` 容灾重试）必须比对响应内的 `server_id == activeServerId`；不匹配时拦截并标记为 `blockedMismatchIntranet`，强制保留外网通道。

### 踩坑 7：下载大文件遇到半开断连（超长 `readTimeout` 假死）
- **现象**：在外网下载百兆级语音模型时走进家门切入 Wi-Fi，底层 TCP 未收到 FIN 包成为半开连接；原客户端设置 `readTimeout = 10 MINUTES`，导致进度条在原地死等 10 分钟；此时外网接口再切网触发重试极易雪上加霜。
- **解法**：
  1. 将大文件流式 `readTimeout` 收紧至 **`30 SECONDS`**；
  2. 下载期间启动协程监听 `securePrefs.serverUrlFlow`，一旦发现当前已从外网切换至 `networkRouteManager.isCurrentIntranet()`，立刻置位切换标志、执行 `activeDownloadCall?.cancel()` 清理临时半截 `.download.tmp` 文件，并自动用新内网 URL 重下一次（不依赖服务端 HTTP `Range`）；
  3. 用户在非内网环境下主动触发大文件下载/更新前，UI 层先弹出体积与流量消耗确认 `AlertDialog`。

### 踩坑 8：服务器 URL 存放在主线程同步加密库 + UI 初始化固化旧地址
- **现象**：冷启动时主线程等待 `EncryptedSharedPreferences` / Keystore 解锁，网络状态与界面同时卡白屏；或者界面 `remember { baseUrl }` 在初始化时写死外网域名，后续切回内网依然往外网发图片/视频请求。
- **解法**：
  1. 严格实施 **方案 A 存储分级**：服务器 URL 属于非敏感的设备级共享配置，放入普通 `MODE_PRIVATE` 文件（`dinoroar_device_plain_prefs`）+ 内存镜像 + `serverUrlFlow`，冷启动 **0ms** 无锁无 Keystore 读取（仅将 `jwt_token` 与锁屏密码保留在异步预热的加密 Vault 中）；
  2. 全端图片、视频、封面拼接均响应订阅 `securePrefs.serverUrlFlow`（配合 Retrofit 请求由 `AuthInterceptor.applyRedirect()` 在发包瞬间动态覆写 Host）。

### 踩坑 9：正式包开启 `HttpLoggingInterceptor.Level.BODY`
- **现象**：弱网切换时重放或并发请求期间，上传照片/视频附件被拦截器整包读入内存日志，诱发 OOM 卡顿且明文泄露 JWT Token 与正文隐私。
- **解法**：生产环境固定设置为 `HttpLoggingInterceptor.Level.NONE`；关键排障轨迹改用轻量级异步脱敏环形磁盘黑匣子（`DiagnosticLogger` + `DiagnosticFileStore`，严格控制上限且只记录状态/耗时摘要）。

---

## 六、 跨项目落地核心代码范式与自检 Checklist

### 1. 可直接复用的 3 段核心 Kotlin 范式

#### 范式 A：可随协程秒级取消的 OkHttp `suspendCancellableCoroutine` 探针
```kotlin
suspend fun probeHealth(baseUrl: String, timeoutMs: Long = 1500L): HealthProbeResult {
    val cleanUrl = baseUrl.trim().removeSuffix("/")
    val client = baseOkHttpClient.newBuilder()
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMs + 500L, TimeUnit.MILLISECONDS)
        .build()

    val request = Request.Builder().url("$cleanUrl/api/health").get().build()
    return suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCompleted) {
                    cont.resume(HealthProbeResult(url = cleanUrl, isReachable = false, errorMessage = e.message))
                }
            }
            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    if (cont.isCompleted) return
                    val serverId = if (res.isSuccessful) parseServerId(res.body?.string()) else null
                    cont.resume(HealthProbeResult(cleanUrl, res.isSuccessful, serverId, res.code))
                }
            }
        })
    }
}
```

#### 范式 B：五元组拓扑去重（屏蔽 RSSI/带宽抖动）
```kotlin
data class NetworkSignature(
    val networkHandle: Long,
    val transport: NetworkTransportKind,
    val isVpn: Boolean,
    val isValidated: Boolean,
    val hasInternet: Boolean
)

fun extractNetworkSignature(network: Network, caps: NetworkCapabilities?): NetworkSignature {
    if (caps == null) return NetworkSignature(0L, NetworkTransportKind.NONE, false, false, false)
    val transport = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransportKind.WIFI
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransportKind.CELLULAR
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransportKind.ETHERNET
        else -> NetworkTransportKind.OTHER
    }
    return NetworkSignature(
        networkHandle = network.networkHandle,
        transport = transport,
        isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
        isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    )
}
```

#### 范式 C：200ms 内网先发窗口双轨竞速
```kotlin
val bestUrl = coroutineScope {
    val intraDeferred = async { connectionManager.probeHealth(cleanIntra, 1200L) }
    val extraDeferred = async {
        delay(200L) // 给家庭局域网 200ms 先发机会，胜出则外网 Socket 压根不建连
        connectionManager.probeHealth(cleanExtra, 1500L)
    }
    val intraProbe = intraDeferred.await()
    if (isProbeAcceptable(intraProbe, expectedServerId)) {
        extraDeferred.cancel()
        cleanIntra
    } else {
        val extraProbe = extraDeferred.await()
        if (isProbeAcceptable(extraProbe, expectedServerId)) cleanExtra else null
    }
}
```

### 2. 跨项目迁移上线前自检清单（Checklist）

- [ ] **唯一监听点**：全工程仅有一个路由中枢注册 `NetworkCallback`，业务同步模块订阅其 `routeReadyEvents`。
- [ ] **拓扑去重**：`onCapabilitiesChanged` 是否已通过 `NetworkSignature` 过滤信号格和带宽浮动？
- [ ] **DHCP 防抖**：接入 Wi-Fi 后是否至少等待 `300 ms` 再探内网？
- [ ] **先发窗口与中断**：外网探针是否延后 `200 ms` 发射，且探针被 `cancel()` 时底层 `OkHttp Call` 立即关闭 TCP？
- [ ] **双冷却节流**：自动探测（15s）与 `onResume`（10s）是否具备冷却保护，且用户手动点击支持强制豁免？
- [ ] **指纹隔离**：所有内/外网切换及 `AuthInterceptor` Failover 重试前是否校验 `server_id`？
- [ ] **蜂窝快轨**：蜂窝无 VPN 时是否识别 RFC 1918 私网直接跳过内网探针？
- [ ] **动态底座**：静态 URL/图片/视频拼接是否响应订阅 `serverUrlFlow`（非初始化固化）？
- [ ] **大文件保护**：下载 `readTimeout <= 30s`、支持切回内网自愈重启，并在外网下载前弹窗确认？
- [ ] **非阻塞与日志**：URL 存储不阻塞在主线程 Keystore；生产环境 OkHttp 日志级别设为 `Level.NONE`？

---

## 七、 DinoRoar 仓内核心源码与测试索引

| 文件路径 | 职责说明 |
| :--- | :--- |
| [NetworkRouteManager.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/network/NetworkRouteManager.kt) | 路由监听去重、双周期冷却节流、300ms DHCP 防抖、200ms 先发竞速、蜂窝快轨与 `routeReadyEvents` 广播 |
| [ServerHealthProbe.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/network/ServerHealthProbe.kt) | `NetworkSignature` 提取/去重、`shouldAllowRouteProbe`、RFC 1918 私网识别、`server_id` 双轨评估纯函数 |
| [ConnectionManager.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/network/ConnectionManager.kt) | `suspendCancellableCoroutine` 可取消 OkHttp 探针、`callTimeout`、端点指纹缓存与同步验证 |
| [AuthInterceptor.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/network/AuthInterceptor.kt) | 动态基地址重写、同指纹校验被动外网 Failover 重放与 401 锚点保留 |
| [SyncManager.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/data/sync/SyncManager.kt) | 订阅 `routeReadyEvents` 统一触发同步（与防抖/竞速完全解耦） |
| [SttModelManager.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/stt/SttModelManager.kt) | `30s` 流超时下载、监听 `serverUrlFlow` 切回内网自愈重下 |
| [NetworkModule.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/di/NetworkModule.kt) | 生产级 `HttpLoggingInterceptor.Level.NONE` 配置 |
| [SecurePrefs.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/data/local/SecurePrefs.kt) | 设备级无锁 URL 分区（`dinoroar_device_plain_prefs`）与 `serverUrlFlow` 响应式发布 |
| [NetworkAndLoginIsolationTest.kt](file:///e:/code/DinoRoar/android/app/src/test/java/com/example/dinoroar/network/NetworkAndLoginIsolationTest.kt) | 覆盖签名去重、冷却与手动豁免、200ms 先发窗口、真实 TCP `Call.cancel()`、异服拦截与容灾测试 |
