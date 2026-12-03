## 1. 建立自适应路由中枢核心 (NetworkRouteManager)

- [x] 1.1 在 `com.example.dinoroar.network` 包下创建 `NetworkRouteManager` 单例类，配置独立的 1.2s 超时探针 Client、`isProbing` 与 `probeMessage` 响应式 StateFlow，并实现 RFC 1918 私网网段判定函数 `isPrivateNetwork(url)`，确保代码编译通过。
- [x] 1.2 在 `NetworkRouteManager` 中实现双轨并发竞速探测函数 `raceAndSwitchRoutes(intranetUrl, extranetUrl)`，利用协程 `async`/`await` 实现内网 1.2s 优先响应并即刻取消外网请求，验证竞速流转逻辑。
- [x] 1.3 健全 `ConnectivityManager.NetworkCallback` 状态机，同时处理 `onAvailable`、`onCapabilitiesChanged` 与 `onLost` 事件，并在接入 WiFi 时引入 300ms 智能防抖（`delay(300)`），蜂窝网络下执行 0ms 拓扑快轨直选外网，验证监听机制。

## 2. 改造 MainActivity 与生命周期绑定

- [x] 2.1 在 `MainActivity.kt` 中注入 `NetworkRouteManager`，在 `onCreate` 调用 `startMonitoring()`，在 `onDestroy` 调用 `stopMonitoring()`，在 `onResume` 中触发前台快照兜底探测，移除冗余的老旧检测代码，验证生命周期衔接无缝。

## 3. 拦截器与连接管理器协同

- [x] 3.1 改造 `AuthInterceptor.kt` 与 `ConnectionManager.kt`，保持内网业务请求抛出网络异常时自动降级重试外网的容灾机制，并与 `NetworkRouteManager` 同步状态，验证请求容灾重定向正常。

## 4. 顶栏 UI 动效与交互增强

- [x] 4.1 改造 `MainTopBar.kt`，收集 `NetworkRouteManager.isProbing` 状态；当处于探测中时，顶栏网络图标原位展示轻量 `CircularProgressIndicator` 转圈动效；点击网络图标时回调触发 `raceAndSwitchRoutes()` 实现“点击即测”，验证动效展示正常。
- [x] 4.2 在 `MainTopBar.kt` 的下拉详情菜单中更新通道展示文案与手动探测触发项，验证菜单内操作响应。

## 5. 本地构建与规范文档同步

- [x] 5.1 执行根目录构建脚本 `scripts/build_apk.bat`（或 `android/gradlew.bat assembleRelease`），验证 Android 客户端编译无报错且成功输出 Release APK。
- [x] 5.2 按照项目规范在 `docs/android/` 目录下编写《内外网智能切换与路由自适应优化开发文档.md》，确保与代码仓库单一事实中心保持一致。
