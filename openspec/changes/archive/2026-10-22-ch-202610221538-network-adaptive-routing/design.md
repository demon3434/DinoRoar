## Context

当前 DinoRoar Android 客户端的网络选线逻辑分散在 `MainActivity.kt`、`ConnectionManager.kt` 与 `AuthInterceptor.kt` 中。参见 `proposal.md` 中的问题背景。
由于缺少 DHCP 防抖、缺少并发竞速模型、缺少完整的网络状态机，客户端在连入家庭 WiFi 时常错过内网时机。本设计借鉴 NutHollow 的自适应路由架构，在 DinoRoar 中重构出一套高响应、全自治的网络自适应路由中枢。

## Goals / Non-Goals

**Goals:**
- **零误判（Zero False-Negative）**：通过 300ms DHCP 协程防抖，彻底消除刚连入家庭 WiFi 瞬间因操作系统路由未就绪而误报离线的系统缺陷。
- **毫秒级极速切入（< 350ms）**：双轨并发竞速（Racing Probe）结合局域网优先偏置，在家庭内网下 20~50ms 即胜出并切入内网通道。
- **零卡顿蜂窝快轨（0ms Fast-Path）**：移动数据网络且无 VPN 场景下，私网 IP 物理不可达，0ms 秒定外网，杜绝无意义超时等待。
- **可感知交互**：顶栏图标支持探测原位旋转加载动效（Spinner），且支持点击图标直接触发内网优先并发重测（点击即测）。
- **统一自治中枢**：抽离 `NetworkRouteManager` 单例，统一管理生命周期、网络事件流与响应式状态流。

**Non-Goals:**
- 不重构服务端的探活端点（继续沿用现有的 `/api/health`）。
- 不引入外部第三方复杂的 VPN 隧道或代理穿透工具。
- 不影响手账贴纸或日记离线保存的核心业务逻辑。

## Decisions

### 1. 抽离自治单例 `NetworkRouteManager`
- **方案**：在 `com.example.dinoroar.network` 下创建单例 `NetworkRouteManager`，由 Hilt 注入，生命周期使用 `SupervisorJob() + Dispatchers.IO`。
- **理由**：解除 `MainActivity` 与网络判断的深度耦合，对外暴露响应式 `StateFlow`（`isProbing` 与 `probeMessage`），供全 App 消费。
- **替代方案**：保留在 `ConnectionManager` 中扩展。但 `ConnectionManager` 原先主要承担 WebSocket/连接状态广播，职责混杂；独立出路由中枢符合单一职责原则。

### 2. 独立探针 OkHttpClient 与业务 Client 隔离
- **方案**：在 `NetworkRouteManager` 内部构建专用的探针 `probeClient`：
  ```kotlin
  private val probeClient = OkHttpClient.Builder()
      .connectTimeout(1200, TimeUnit.MILLISECONDS)
      .readTimeout(1200, TimeUnit.MILLISECONDS)
      .writeTimeout(1200, TimeUnit.MILLISECONDS)
      .build()
  ```
- **理由**：业务请求 OkHttpClient 配备了长超时（支持图片/音视频上传）与 `AuthInterceptor`；若探针复用业务 Client，不仅超时时间过长（3秒以上），还会因拦截器逻辑产生循环依赖与死锁。独立 1.2s Client 能够快速失败、极速返回。

### 3. 双轨并发竞速模型（Racing Probe）与内网偏置
- **方案**：使用 Kotlin 协程 `async` 并行打出内网和外网探测请求：
  ```kotlin
  val bestUrl = coroutineScope {
      val intraDeferred = async { checkHealth(intranetUrl, 1200L) }
      val extraDeferred = async { checkHealth(extranetUrl, 1500L) }

      if (intraDeferred.await()) {
          extraDeferred.cancel()
          intranetUrl
      } else if (extraDeferred.await()) {
          extranetUrl
      } else {
          null
      }
  }
  ```
- **理由**：在家庭内网 WiFi 环境下，局域网 RTT 通常在 10~40ms，内网探针极快返回并立刻取消外网请求，大幅降低整体切换延迟；在非家庭 WiFi 下，内网探针 1.2s 超时后外网探针继续兜底，平滑安全。

### 4. 蜂窝网络 0ms 拓扑快轨
- **方案**：解析 `intranetUrl` 的 Host 是否属于 RFC 1918 私网网段（`192.168.0.0/16`、`10.0.0.0/8`、`172.16.0.0/12` 或 `127.0.0.1`/`localhost`）。当底层网络为 `TRANSPORT_CELLULAR` 且无 `TRANSPORT_VPN` 时，直接判定内网物理不可达，0ms 切外网。
- **理由**：消除了在户外移动网络下尝试连接家庭私有 IP 的无意义等待，启动与前台唤醒 0ms 秒开。

### 5. 顶栏 `MainTopBar` 动效与交互升级
- **方案**：
  1. 订阅 `networkRouteManager.isProbing`，当为 true 时在顶栏原位渲染 18dp `CircularProgressIndicator`（高亮青/绿 Neon 风格）；
  2. 点击网络图标不仅展开 `DropdownMenu`，同时回调触发 `networkRouteManager.raceAndSwitchRoutes()`；
  3. 下拉菜单内提供“强制重新探测”与“通道状态明细”。

## Risks / Trade-offs

- **[Risk] 极少数慢速路由器 DHCP 超过 300ms**
  → **Mitigation**: 客户端提供三重防护机制：① 300ms 防抖后的首次竞速；② `MainActivity.onResume` 前台唤醒兜底；③ 顶栏用户点击网络图标可一键即刻重新竞速探测。
- **[Risk] 双轨并发探测是否增加服务器或网络负担**
  → **Mitigation**: 探针仅对 `/api/health` 发起轻量 GET 请求，且内网返回后立刻 `cancel()` 外网请求，网络包小于 1KB，资源消耗可忽略不计。
- **[Risk] 业务请求在切换瞬间失败**
  → **Mitigation**: 保留并增强 `AuthInterceptor` 的容灾降级（Failover）逻辑，内网请求失败时自动切外网重试该请求，保证用户写日记与上传体验无缝。
