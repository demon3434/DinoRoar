## Why

目前 DinoRoar Android 客户端在接入局域网（家庭 WiFi）时，存在无法第一时间切入内网、甚至偶发性误判内网不可达而永远滞留在外网的问题。经代码与网络时序排查，核心根因在于：
1. **缺少 DHCP 建立防抖**：网卡刚连上 WiFi 瞬间即触发检测，此时底层网络路由与 IP 租约尚未完全就绪，极易抛出 `ENETUNREACH` 并误判内网失败；
2. **状态机监听残缺**：未处理 `onLost` 与 `onCapabilitiesChanged`，断开或能力跳变时感知迟钝；
3. **缺乏蜂窝快轨与并发竞速**：在移动网络下无意义尝试私网 IP 超时，在内网下使用 3 秒长超时单通道串行探测，选线极其迟缓；
4. **顶栏缺乏探测中动效与即测反馈**：用户无法直观获知选线状态。

参考业界标杆项目 NutHollow 的成熟实践，需要为 DinoRoar 建立一套高可靠的自适应路由中枢，确保“但凡接入内网 WiFi，都能在 350ms 内第一时间无感秒切内网线路”。

## What Changes

- **新增网络自适应路由中枢（NetworkRouteManager）**：解耦并收拢分散在 Activity、Preferences 与拦截器中的选线逻辑，对外暴露响应式 `StateFlow`。
- **引入 WiFi 接入 300ms 智能防抖（DHCP Debounce）**：在系统广播物理网络连通后平滑等待 300ms，避开 DHCP 租约与路由表建立窗口，从物理时序上彻底杜绝误判离线。
- **双轨并发竞速选线（Racing Probe）**：构建独立 1.2s 超轻量探针 Client，同时向内网和外网发起健康探测，内网局域网（20~50ms 极速响应）优先胜出并即刻取消外网请求，将选线时间从 3000ms 压缩至 30~80ms。
- **蜂窝网络 0ms 拓扑快轨（Cellular Fast-Path）**：检测到当前为移动蜂窝网且无 VPN 时，基于 RFC 1918 私网拓扑判定内网物理不可达，0ms 秒切外网通道，消除户外冷启动与唤醒迟滞。
- **全生命周期网络状态监听**：健全 `NetworkCallback`，同时处理 `onAvailable`、`onCapabilitiesChanged` 与 `onLost`，支持有线、WiFi、移动网络与离线无感流转。
- **顶栏交互与动效增强**：在 `MainTopBar` 中，探测时图标原位展示 `CircularProgressIndicator` 转圈动效；点击网络图标即可直接触发内网优先并发重测（点击即测），下拉详情中提供手动通道切换能力。
- **业务请求容灾降级（Failover）**：在 `AuthInterceptor` 中保持内网异常自动降级外网的兜底能力，并与路由中枢状态协同。

## Capabilities

### New Capabilities
- `android-network-adaptive-routing`: 涵盖 Android 客户端自适应路由中枢、DHCP 300ms 防抖、双轨并发竞速选线、蜂窝网络 0ms 拓扑快轨、全状态监听以及顶栏即测动效。

### Modified Capabilities
（无需求级行为修改的现有能力，均为新能力涵盖）

## Impact

- **Android 客户端网络层**：新增 `NetworkRouteManager.kt`；改造 `ConnectionManager.kt`；精简 `MainActivity.kt` 生命周期与网络回调；调整 `AuthInterceptor.kt`。
- **UI 表现层**：改造 `MainTopBar.kt`，增加探测中 Loading 动效与点击即测触发逻辑。
- **后端/服务端**：无需改动（复用现有的 `/api/health` 探活端点）。
