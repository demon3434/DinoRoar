# Design

## Context

动机与定量背景见 [proposal.md](./proposal.md)（`新仙剑` 13 系列约 97 MB、`仙剑二` 15 系列约 120 MB，`五灵阵术` 单张最高 2.07 MB，画布合计约 470 MB）。本设计聚焦跨 Android、Backend 与孩子端 Web 的端到端技术落地方案，当前关键阻塞链路如下：

```text
[点击左侧系列 1 → 系列 10]
  └─ LinkedCategorySplitPane 把整系列当单个 LazyColumn item + animateScrollToItem(跨度9 < 100)
       └─ 逐像素滚过 8 个巨型系列 → 同步组合 600~800 张卡 → 挤爆 OkHttp 队尾排队

[单张图片加载路径]
  ├─ StickerRepository：5 次串行 HTTP 请求（含重复 /api/collections + 同步阻塞下封面），未先读 Room
  ├─ Coil ImageLoader：默认 OkHttp 无 LanBypassProxySelector、单域并发 5、无 L2 512MB 盘缓存、缓存键绑死 IP/域名
  ├─ 外网 Nginx/WAF：漏配 .webp/.png/.jpg 与 /static/uploads/，每张图走 LuaJIT 正则扫描
  ├─ FastAPI StaticFiles：无 Cache-Control 强缓存头；全站无选择性 GZip（千条 JSON 原文传输）
  └─ 画布商城卡片：150dp 小卡片直接下载 400KB~1MB 的 1440px 原图
```

工程约束：
- 严格遵循 `AGENTS.md` 与 ADR-0004：所有新增与修改源码单文件物理行数 **≤ 500 行**；
- 严格遵循 ADR-0003 三层存储隔离与 `docs/reusable_modules_guide.md` 复用原则；
- 不涉及任何 Android 文本输入框或搜索框新增/修改，现有语音灵动岛保持原状（封面墙、专场切换下拉与选择器抽屉仍各自维持同窗 `.imePadding()` 与底栏避让）。

## Goals / Non-Goals

**Goals:**
- 保持「方向 B」连续上下滑动浏览手感，彻底消除跨系列切换的滚动滑行、主线程掉帧与中间系列无效图片请求；
- 保持贴纸列表原画质多帧动图直出（不转静态缩略图、不降分辨率）；
- 在不改动 Room 数据库 schema（保持 v19）的前提下，通过 L2 缓存、统一缓存键、并发首屏、后端强缓存/GZip、画布 Retina 缩略图与 WAF 豁免实现内外网全链路显著提速。

**Non-Goals:**
- 不改变商城交互层级（B1 封面墙 → 下钻专场 / D 双顶栏选择器）与语音灵动岛布局；
- 不新增独立图片 CDN 或转码微服务，全部在现有 FastAPI + 玩客云 ARMv7 轻量栈内闭环完成；
- 不重压或修改历史已上传贴纸文件。

## Decisions

### D1：`LinkedCategorySplitPane` 按行扁平化索引引擎与点击锁定状态机

- **设计**：
  - 将 `LinkedCategorySplitPane.kt` 内部索引与状态联动逻辑拆解为纯函数与轻量数据结构（`LinkedSplitPaneIndex`、`buildLinkedSplitPaneIndex`、`resolveVisibleSectionIndex`），方便在不依赖 Compose 运行时的 JVM 单测中完整覆盖边界：
    - 输入每个系列的子行数量 `rowCounts`（由调用方将 `stickers.chunked(2)` 或 `sets.chunked(2)` 通过 `remember` 预切片传入）；
    - 输出扁平列表：`sectionHeaderIndices`（每个系列标题项的扁平下标）、`flatItems`（`Header(sectionIdx)` 与 `ContentRow(sectionIdx, rowIdx)` 交替序列）与 `flatIndexToSectionIndex`。
  - **组件签名演进**：将 `LinkedCategorySplitPane` 重构为支持按行渲染的泛型插槽（接收 `rowCountSelector` 与 `rowContent`，或统一 `LinkedSplitSection<T, R>` 数据模型），同步适配 `StickerExchangeActivity.kt` 与 `CanvasExchangeScreen.kt` 两个仅有的调用方，零遗留死接口。
  - **瞬切与防回弹状态机**：
    - 点击左侧目录 `index`：取消上一个 `scrollJob` → 立即置 `selectedSectionIndex = index` 且 `isLockedByClick = true` → 在协程内执行 `rightListState.scrollToItem(sectionStartIndices[index])`（0ms 瞬移，不经中间系列）。
    - 仅当 `rightListState.interactionSource` 检测到真实用户手指拖动（`DragInteraction.Start` 或 `isDragged` 变为 `true`）时，解除 `isLockedByClick = false`。
    - 当 `!isLockedByClick` 时，根据 `derivedStateOf` 观察到的 `firstVisibleItemIndex` 以及是否触底（`!rightListState.canScrollForward` 且最后一个系列标题已在可见列表中）解析当前高亮系列，更新 `selectedSectionIndex` 并滚动左侧目录居中显示。
    - 增加 `resetKey: Any?` 参数（传入 `selectedCollectionId` 等）：合集切换时重置 `selectedSectionIndex = 0`、`isLockedByClick = false` 并执行 `rightListState.scrollToItem(0)` 与 `leftListState.scrollToItem(0)`。
  - **选择器协同复用**：将 `resolveVisibleSectionIndex` 与瞬切/拖动锁定 helper 同时复用于 `StickerPickerActivity.kt` 与 `CanvasPickerActivity.kt` 的顶部系列胶囊联动（点击胶囊改用 `listState.scrollToItem(targetIdx)`），杜绝多处重复手写状态逻辑。
- **备选方案对比**：
  - *方案 A（单系列独立切换）*：虽然最简单且零中间流量，但改变连续上下滑动浏览习惯，用户已明确选择方向 B。
  - *保留整系列 Item 只把 `animateScrollToItem` 改为 `scrollToItem`*：虽跳过滑行动画，但单系列 156 张卡仍会一次性组合/发 156 个请求且末项无法部分虚拟化，因此必须按行扁平化。

### D2：`StickerExchangeActivity` 购物车 O(1) 计价与切片缓存

- **设计**：
  - 在 `StickerExchangeActivity.kt` 中使用 `remember(seriesList)` 构建 `stickerById: Map<Int, StickerConfigDto>`；
  - 使用 `remember(cart, stickerById) { derivedStateOf { cart.entries.sumOf { (id, qty) -> (stickerById[id]?.exchange_price ?: 0) * qty } } }` 计算一次总价并向下传入 `StickerExchangePairRow` 和底栏，彻底消除每行卡片重算时 `seriesList.flatMap { it.stickers }.find { ... }` 的 O(N×M) 开销。
  - 单系列分支与多系列分支的 `series.stickers.chunked(2)`（画布商城为 `sets.chunked(2)`）均提前用 `remember` 缓存，且为 `LazyColumn` 的每行与标题分配稳定 `key`。
  - *替代方案*：直接在 `StickerExchangePairRow` 中保留计算 —— 在 1,700+ 张贴纸规模下每次点 `+` 会引起主线程微卡顿，不可取。

### D3：Coil 全局 L2 磁盘缓存、专属 OkHttpClient 与内外网统一缓存键

- **设计**：
  - `StorageDirs.kt` 新增常量 `IMAGE_CACHE_ASSET_TYPE = "image_cache"` 与 `imageCacheDir(context/cacheDir)`，目录位于 `cacheDir/server_scoped/image_cache/`，天然受 `SessionResetCoordinator` 管控：
    - `USER_ONLY`（退登/同服换号）：保留 L2 缓存避免重复耗流量；
    - `FULL_SERVER_RESET`（切服/断连）：随 `clearServerScopedCache()` 与 `clearImageCache()` 完整清空。
    - 日记隐私附件（图片/视频/音频）继续走 L3 `cacheDir/user_scoped/` 本地读取，不经过 Coil 网络缓存，无跨账号隐私泄露风险。
  - `DinoApplication.newImageLoader()` 升级：
    - 构造**独立图片专属 `OkHttpClient`**（不挂 `AuthInterceptor`，避免静态图携带无用 Token 与触发 JSON 响应体 `peekBody(1MB)` 扫描，同时避免误伤鉴权拦截）：
      - `.proxySelector(LanBypassProxySelector)`（复用现有 `ServerHealthProbe.kt` 内组件）；
      - `.connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))`；
      - `.dispatcher(Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 12 })`；
      - 新增轻量网络拦截器：仅当响应 `200` 且缺少 `Cache-Control` 时按路径补充兜底头（`/static/uploads/stickers/` → `public, max-age=2592000, immutable`；`/static/uploads/canvases/`、`/static/uploads/collections/`、`/thumb` → `public, max-age=86400`）。
    - `DiskCache` 落位于 `StorageDirs.imageCacheDir(this)`，容量自适应计算：`minOf(512L * 1024 * 1024, (usableSpace * 0.05).toLong().coerceAtLeast(64L * 1024 * 1024))`。
    - `MemoryCache` 设为可用堆 `0.25` 比例；保持 `.respectCacheHeaders(true)` 正确配合服务端分级 `Cache-Control` 与 `ETag`；保留 `ImageDecoderDecoder`（API 28+）/ `GifDecoder` 原样支持高清透明 Animated WebP/GIF。
  - **新增共享模块 `ui/common/AssetImageRequests.kt`**：
    - 纯函数 `extractNormalizedRelativePath(urlOrPath: String): String`：剥离任意 `http(s)://host:port` 前缀，保留规范路径与必要查询参数（如 `?w=540`）。
    - 纯函数 `buildAssetCacheKey(serverScopeId: String?, urlOrPath: String): String?`：当为服务端相对静态/缩略图路径且 `serverScopeId` 非空时（取 `securePrefs.activeServerId` 或归一化基地址），生成 `<serverScopeId>:<relativePathAndQuery>`；本地资源/外部绝对第三方 URL 不强行覆盖。
    - 封装 `buildStickerImageRequest(...)`（原画质直出、带统一缓存键与兜底错误图）、`buildCanvasImageRequest(...)`（支持传入 `thumbUrl` 优先）与 `buildCanvasThumbUrl(serverBaseUrl, instanceId, width = 540)`。
    - 将全仓贴纸与画布的 `AsyncImage` 构建位点统一收口至 `AssetImageRequests.kt`；在 `CanvasExchangeComponents.kt` 与 `CanvasPickerComponents.kt` 中，若缩略图请求 `onError` 则自动置位 `useOriginalFallback = true` 重试加载 `imageUrl`（保证老服务端零破图）。
- **风险与权衡**：
  - 复用主 `OkHttpClient` 还是独立图片 `OkHttpClient`？主 `OkHttpClient` 挂载了 `AuthInterceptor`，虽然图片不会命中 `application/json` 的 `peekBody`，但 `AuthInterceptor` 会额外附加 `Authorization` 头且在 `IOException` 时触发容灾切线写共享状态。静态公共图片使用独立 `OkHttpClient`（仅共享 `LanBypassProxySelector`）更干净、无副作用且允许独立调优并发池。
  - 为何保持 `respectCacheHeaders(true)` 而不强设 `false`？因为后端与拦截器已提供精确的分级 `Cache-Control`（贴纸 30 天 immutable、画布 1 天 + ETag），这样既能二次零 RTT 秒开，又能保留画布同名覆盖后按日自动更新的能力。

### D4：贴纸页 Room 首屏快照秒开与并发去重同步

- **设计**：
  - `Daos.kt`：在 `StickerDao` 补充 `getAllNonDeletedStickersOnce()`，在 `StickerSeriesDao` 补充 `getAllNonDeletedSeriesOnce()`（`AssetCollectionDao.getAllNonDeletedOnce()` 已存在）。
  - `StickerRepository.kt`：注入 `DinoDatabase`、`AssetCollectionDao`、`StickerSeriesDao`、`StickerDao`、`SyncSessionGate`（保留原 `apiService`、`securePrefs`、`collectionRepository`）：
    - 新增 `suspend fun loadCachedSnapshot(includeOwnedInactive: Boolean): StickerSyncResult?`：纯本地 Room 查询拼装 `StickerSeriesDto` 与 `AssetCollectionDto` 列表（若本地非空即返回，价格与库存直接读取本地缓存值供首屏秒开；后台网络返回后无感覆盖为最新促销价与库存）。
    - 重构 `fetchStickersAndInventory(includeOwnedInactive)`：
      1. 使用 `coroutineScope` 并发发起 `async { apiService.getStickerInventory() }`、`async { apiService.getStickersConfig(...) }` 与 `async { apiService.getCollections(assetType = null, includeOwnedInactive = true) }` —— 消除此前 `getCollections` 请求两次的冗余；
      2. 获取结果并经 `syncSessionGate.ensureValid(sessionToken)` 校验后，单事务写入 `sticker_series`、`stickers` 与 `asset_collections`（同时把本次结果筛选出贴纸所需合集返回给页面）；
      3. 合集封面磁盘预取（`collectionRepository.prefetchCoversToL2Cache`）与 `getStickerRenderMap()` 更新移入独立 `bgScope.launch` 非阻塞后台执行，不再拖慢首屏同步返回。
  - `StickerExchangeActivity.kt` 与 `StickerPickerActivity.kt` 进页流程：先调用 `loadCachedSnapshot`；若命中快照则立即渲染列表并取消全屏 `isLoading` 遮罩，紧接着静默发起 `fetchStickersAndInventory` 刷新最新库存/促销/合集数据（无缓存时保留加载指示器）。
- **备选方案对比**：
  - *继续只做 `LaunchedEffect` 网络拉取*：高延迟外网下进商城必然白屏等待 3–5 个串行 RTT，体验差。

### D5：后端 `CachedStaticFiles` 与 `SelectiveGZipMiddleware`

- **设计**：
  - 新建 `backend/app/services/static_cache.py`（保持 `main.py` 精简 ≤ 200 行）：
    - `resolve_static_cache_control(mount_prefix, rel_path)` 纯函数便于单测：
      - `/static/uploads/stickers/` → `public, max-age=2592000, immutable`
      - `/static/uploads/canvases/`、`/static/uploads/collections/` → `public, max-age=86400`
      - `/static/images/`、`/static/fonts/` → `public, max-age=604800`
      - `/static/js/`、`/static/css/` → `public, max-age=0, must-revalidate`
    - `CachedStaticFiles(StaticFiles)`：覆写 `get_response`，仅对 `status_code in (200, 304)` 的响应注入对应 `Cache-Control`。
    - `SelectiveGZipMiddleware`（基于 Starlette/ASGI 标准中间件）：
      - 检查请求头含 `gzip`、跳过流式/已编码响应与 `HEAD`、检查响应 `Content-Type` 匹配白名单（`application/json`、`text/`、`application/javascript`、`application/x-javascript`、`image/svg+xml`）且非二进制图片/音视频类型；仅当响应体 `>= 1024` 字节时执行 `gzip.compress(..., compresslevel=5)` 并设置 `Content-Encoding: gzip`、`Vary: Accept-Encoding`、更新 `Content-Length`。
  - 在 `backend/app/main.py` 将 `/static/uploads` 与 `/static` 替换为 `CachedStaticFiles`，并注册 `SelectiveGZipMiddleware`（`/assets` 若存在沿用静态强缓存）。
- **备选方案对比**：
  - *直接使用 FastAPI/Starlette 内置 `GZipMiddleware`*：内置中间件不按 `Content-Type` 过滤，会对 `/static/uploads/` 的 WebP/JPG/MP4 全部尝试 gzip，既浪费玩客云 ARMv7 CPU 又可能增加传输体积并干扰 `Range` 206 响应。

### D6：画布 Retina 级缩略图懒生成服务与孤儿清理联动

- **设计**：
  - 新建 `backend/app/services/canvases/thumb_service.py`：
    - 允许档位常量 `ALLOWED_THUMB_WIDTHS = (360, 540, 720)`，将入参 `w` clamp 至 `[240, 720]` 后映射至最近档位（默认 `540`，若原图宽度 `<= target_w` 则直接回源或等比无放大输出）。
    - 存储路径：`{settings.upload_dir}/canvases/.thumbs/inst_{instance_id}_w{bucket_w}_{mtime_ns}.jpg`（兼容内置 `/static/` 路径，按 `resolve_static_url_to_path` 解析源文件）。
    - 使用 Pillow `ImageOps.exif_transpose` + `thumbnail((bucket_w, bucket_w * 4), LANCZOS)` + `.convert("RGB")` + `JPEG quality=85, optimize=True, progressive=True`；先写入同目录 `.tmp` 临时文件再 `os.replace` 原子切换，防止并发读取读到半截文件；生成后顺带清理同 `inst_{instance_id}_w{bucket_w}_*` 的历史旧 `mtime` 文件。
    - 响应返回 `FileResponse(..., media_type="image/jpeg")` 并携带 `Cache-Control: public, max-age=86400` 与确定性 `ETag`（支持 `If-None-Match` 命中 `304 Not Modified`）。
  - `backend/app/routers/canvases.py` 新增 `GET /api/canvases/instances/{instance_id}/thumb`（无需登录或保持与静态图一致的只读访问策略，返回 404 当实例不存在/已软删除/源文件缺失）。
  - `backend/app/services/cleanup.py` 更新 `cleanup_canvas_orphans(db)`：构造有效缩略图白名单（扫描有效 `CanvasInstance` 的源文件 `mtime_ns` 计算匹配文件名集合），遍历 `uploads/canvases/` 时跳过保护该集合，其余过期 `mtime` 文件与已删实例缩略图及 `.tmp` 碎片一并自动清理。
  - **孩子端 Web 协同**：`backend/app/static/js/canvases.js` 卡片 `<img>` 优先 `src="/api/canvases/instances/${inst.id}/thumb?w=540"` 并挂一次性 `onerror` 回退至 `inst.image_url`；点击唤起 `openLightbox` 仍传完整原图 `inst.image_url`。
  - *替代方案*：为画布上传和导入时预生成缩略图 —— 存量数百张画布仍需额外迁移脚本，且增加 ZIP 导入耗时；按需懒生成 + `mtime_ns` 自动失效对存量与新增画布零侵入、即刻生效。

### D7：宝塔云 WAF / Nginx 静态图片与缩略图豁免规范

- 在 `docs/nginx_waf_media_optimization.md` 新增专门章节：
  - `location ^~ /static/uploads/` 与 `location ~* \.(webp|png|jpg|jpeg|gif)$` 与 `location ~ ^/api/canvases/instances/\d+/thumb$`；
  - 仅声明空的 `header_filter_by_lua_block { }` 与 `body_filter_by_lua_block { }`（**严禁 `access_by_lua_block`**，已有实测会引发两次 TLS 重协商）；
  - 设置 `gzip off;`、`proxy_http_version 1.1;`、`proxy_set_header Connection "";`；
  - 不使用硬编码 `expires`/`add_header` 覆盖后端已经区分好的分级 `Cache-Control` 与 `ETag`（让后端单一事实源控制 `immutable` 与 `86400`）。

### D8：文件物理行数（≤ 500 行）与模块化评估

| 文件 | 操作 | 预估行数 | 备注 |
| :--- | :---: | :---: | :--- |
| `backend/app/services/static_cache.py` | 新增 | ~130 | 静态强缓存与选择性 GZip 中间件 |
| `backend/app/services/canvases/thumb_service.py` | 新增 | ~140 | 画布缩略图档位收敛、原子生成与清理辅助 |
| `backend/app/routers/canvases.py` / `main.py` / `cleanup.py` | 修改 | 各 +15~30 | 均远低于 500 行 |
| `backend/app/static/js/canvases.js` | 修改 | +15 | 保持远低于 500 行 |
| `android/.../ui/common/AssetImageRequests.kt` | 新增 | ~160 | 公共缓存键与贴纸/画布请求构建器 |
| `android/.../ui/common/LinkedCategorySplitPane.kt` | 重构 | ~260 | 扁平化索引 + 点击锁状态机 + 双栏 UI |
| `android/.../data/local/StorageDirs.kt` | 修改 | ~200 | 新增 `imageCacheDir` |
| `android/.../data/local/Daos.kt` | 修改 | ~385 | 新增 2 个一次性非删除查询 |
| `android/.../data/repository/StickerRepository.kt` | 重构 | ~180 | 本地快照秒开 + 并发去重同步 |
| `android/.../DinoApplication.kt` | 修改 | ~100 | 专属图片 OkHttpClient + L2 DiskCache |
| `android/.../ui/sticker/StickerExchangeActivity.kt` | 修改 | ~420 | 扁平化适配 + O(1) 购物车计价 + 快照首屏 |
| `android/.../ui/diary/CanvasExchangeScreen.kt` | 修改 | ~360 | 扁平化适配 |
| `android/.../ui/sticker/StickerPickerActivity.kt` | 修改 | ~370 | 瞬切 + 拖动联动 + 快照首屏 |
| `android/.../ui/diary/CanvasPickerActivity.kt` | 修改 | ~395 | 瞬切 + 拖动联动 |

全部文件均严格控制在 500 行上限以内。

## Risks / Trade-offs

- **[Risk] 512 MB L2 图片缓存可能占用老旧低存储手机空间** → 使用可用空间 5% 百分比动态封顶并限制区间 `[64 MB, 512 MB]`，避免低存储设备告急。
- **[Risk] 同屏播放 10–20 个高清多帧动图仍存在一定解码内存/CPU 开销** → 扁平化逐行虚拟化已将活跃 `AsyncImage` 从单系列 150+ 个严格收敛到可见视口内 8–24 个，且瞬切彻底杜绝了中间系列动图解码堆积，这是严守“列表直接动且不降画质”原则下的最优平衡。
- **[Risk] 画布同名覆盖后，客户端 24 小时缓存期内可能暂见旧图** → 画布覆盖属低频管理操作，后端下发 `max-age=86400` + `ETag`（且缩略图按 `mtime_ns` 立即重生成）；次日或手动重同步/清缓存即可刷新。
- **[Risk] 旧版服务端尚未部署画布缩略图接口** → Android 与 Web 画布卡片均内置 404/失败自动回退原 `image_url`，确保零破图无缝兼容。
- **[Risk] 玩客云 ARMv7 主机首次集中生成大量画布缩略图可能短暂升高 CPU** → 懒生成仅针对当前滚动进入视口的画布触发，且 `540px` JPEG 缩放仅需数十毫秒、一次生成永久磁盘缓存。

## Migration Plan

1. 无数据库表结构或 Room 版本迁移（维持 Room v19）。
2. 后端变更先通过 `.\venv\Scripts\python.exe deploy_186.py` 部署至 186 测试服验证静态缓存头、选择性 GZip 与画布缩略图；Android 端通过 `scripts/build_apk.bat` 编译 Debug APK 在真机验证内/外网切线缓存命中、系列 1→10 瞬切与动图清晰度。
3. 宝塔云 WAF / Nginx 规则更新为运维配置变更，按 `docs/nginx_waf_media_optimization.md` 在网关侧重载并用 `curl -I` 验收；生产服玩客云更新仅在用户明确指示后执行。
4. 回滚策略：后端可直接回退镜像并删除 `.thumbs/` 目录（对原图零侵入）；Android 可直接回退安装包，L2 缓存目录可安全清除不影响 L1 模型与 L3 日记数据。

