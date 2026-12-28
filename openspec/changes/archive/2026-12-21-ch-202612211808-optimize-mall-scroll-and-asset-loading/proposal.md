# Proposal

## Why

随着《新仙剑奇侠传》《仙剑奇侠传二》全家桶素材包扩充（合计 1,700+ 张贴纸约 220 MB、含大量 300 KB–2 MB 多帧动图，以及约 470 MB 高清背景画布），手机端商城与选择器在体验上暴露出两个相互放大的核心瓶颈：一方面，双栏组件 `LinkedCategorySplitPane` 将整系列所有卡片塞入单个 `LazyColumn` Item 导致虚拟化彻底失效，且 `animateScrollToItem` 跨度小于 Compose 瞬移阈值，从系列 1 切换至系列 10 时会逐像素滑过中间 8 个巨型系列、同步实例化 600–800 张卡片并塞爆图片下载队列；另一方面，图片加载链路存在多重放大器——Coil 默认 `ImageLoader` 未接入 `LanBypassProxySelector` 且单域名并发仅 5、默认磁盘缓存偏小且未落入 ADR-0003 L2、内外网自动切线时缓存键绑死主机地址导致 100% 缓存穿透重下，后端 `StaticFiles` 缺少 `Cache-Control` 强缓存头且全站缺少选择性 GZip，外网宝塔云 WAF 漏掉 `.webp/.png/.jpg` 与 `/static/uploads/` 导致每张图片都经 Lua 响应体扫描，贴纸页进场 5 个串行 HTTP 请求且未优先读取本地 Room 缓存，画布商城卡片直接拉取 400 KB–1 MB 的 1440px 原图。

当前用户已拍板三项原则：① 商城右侧系列切换采用「方向 B」（保留连续上下滑动浏览，底层按行扁平化虚拟化并支持点击 0ms 瞬切）；② 贴纸列表直接播放原画质动图，严禁降级为静态缩略图或压损清晰度；③ 画布商城与画布选择器一并纳入优化（画布列表卡片额外启用 Retina 级 `540px` 懒生成缩略图，全屏预览与日记编辑底图仍加载完整原图）。

## What Changes

- **方向 B：双栏商城与选择器按行扁平化虚拟化 + 瞬切 + 滚动锁**：
  - 重构 `LinkedCategorySplitPane`，将每个系列拆分为独立标题项与按行子项（每行 2 张贴纸或 2 套画布），恢复真正的 `LazyColumn` 逐行虚拟化；点击左侧目录或选择器顶部系列胶囊改为无中间滑行的 `scrollToItem` 瞬切，并引入程序滚动/手动拖动守卫，修复末项短系列点击高亮回弹与左右栏互扯问题，切换主题合集时自动重置滚动位置至顶部。
  - 同步覆盖贴纸商城（`StickerExchangeActivity`）、画布商城（`CanvasExchangeScreen`）、贴纸选择器（`StickerPickerActivity`）与画布选择器（`CanvasPickerActivity`），并消除贴纸商城每行 `flatMap` 重复计算购物车总价及单系列分支重复 `chunked(2)` 的主线程开销。
- **Android Coil 图像底座升级与内外网统一缓存键（贴纸保持原画质动图直出）**：
  - 在 ADR-0003 L2 服务器公共缓存区新增 `cacheDir/server_scoped/image_cache/`，为全局 Coil `ImageLoader` 配置可用空间自适应（64 MB–512 MB）磁盘缓存、0.25 堆比例内存缓存及专属图片 `OkHttpClient`（挂载 `LanBypassProxySelector`、`Dispatcher` 调优至总并发 64 / 单域名 12、连接池复用及缺省 `Cache-Control` 兜底网络拦截器）。
  - 新增公共请求构建器 `AssetImageRequests.kt`，将贴纸、画布（含缩略图）与合集封面的 `memoryCacheKey` / `diskCacheKey` 规范化为与主机域名/IP 无关的 `<serverScopeId>:<relativePathAndQuery>`，确保同一服务器在局域网与外网自动切线时 100% 复用缓存；保持 `ImageDecoderDecoder` / `GifDecoder` 不变，贴纸列表直接播放原画质动图。
- **贴纸页首屏 Room 快照秒开与并发去重同步**：
  - 扩展 `StickerDao` / `StickerSeriesDao` 一次性非删除读取查询；进入贴纸商城或贴纸选择器时先读取本地 Room 快照与 `SecurePrefs` 秒开首屏，后台并发拉取库存、配置与合集列表（消除重复请求 `/api/collections` 及同步阻塞下载封面，`render-map` 与封面预取下沉后台协程）并在单事务内回写 Room 无感刷新。
- **后端静态分级强缓存、选择性 GZip 与画布 Retina 级缩略图**：
  - 新增 `CachedStaticFiles` 与 `SelectiveGZipMiddleware`（`backend/app/services/static_cache.py`）并接入 `main.py`：对贴纸 UUID 路径下发 30 天 `immutable` 强缓存，画布/合集封面下发 1 天强缓存配合 `ETag`，内置图片/字体 7 天强缓存，JS/CSS 协商校验；仅对 `>= 1024` 字节的 JSON/文本类响应启用 GZip，跳过图片与音视频二进制流。
  - 新增画布缩略图懒生成服务（`backend/app/services/canvases/thumb_service.py`）与只读接口 `GET /api/canvases/instances/{instance_id}/thumb`（默认 `w=540`，按档位收敛至 `[240, 720]`，按源图 `mtime_ns` 自动失效重生成并纳入 `cleanup_canvas_orphans` 孤儿清理）；Android 画布商城/选择器卡片与孩子端 Web 画布商城卡片优先请求缩略图并在 404/异常时平滑回退原 `image_url`，点击全屏预览（`CanvasPreviewDialog` / Lightbox）与手账编辑器/查看器底图（`CanvasBackgroundLayer`）仍加载完整 `1440px` 原图。
- **运维反代规范与全栈文档同步**：
  - 更新 `docs/nginx_waf_media_optimization.md`，补充 `/static/uploads/`、静态图片后缀（`webp|png|jpg|jpeg|gif`）与画布缩略图接口的宝塔云 WAF Lua 响应过滤豁免配置（严禁添加 `access_by_lua_block` 防 TLS 重协商）、`gzip off` 与强缓存透传。
  - 新增 `docs/android/` 中文对接文档并同步更新 `docs/reusable_modules_guide.md`。

### Non-Goals

- 不将贴纸列表动图改为静态缩略图，不对贴纸执行有损降分辨率压缩（保留孩子在列表直接看清高清动图的体验）。
- 不改动 Android Room 数据库表结构与版本号（维持 `v19`，零数据库迁移）。
- 不新增或修改任何文本输入框或搜索框，现有语音灵动岛（封面墙搜索、专场切换下拉、选择器合集索引抽屉）接入位置、动态显隐策略与防 IME 遮挡逻辑均保持原样不变。
- 不修改商城定价、节日促销、兑换交易校验逻辑及三层启用态策略 B 语义。

## Capabilities

### New Capabilities

<!-- 无新增独立能力域，全部归入既有 4 个核心规格域 -->

### Modified Capabilities

- `sticker-exchange-and-management`: 补充贴纸商城与选择器按行扁平化虚拟化、方向 B 跨系列 0ms 瞬切与高亮锁定、购物车 O(1) 计价、贴纸列表原画质动图直出以及 Room 首屏快照并发同步要求。
- `sticker-background-canvas`: 补充画布商城与选择器按行扁平化虚拟化及跨系列瞬切要求，以及后端画布列表 Retina 级 `540px` 懒生成缩略图接口、孤儿清理联动与列表/全屏原图分流要求。
- `android-storage-layer-isolation`: 补充 Coil 全局公共图片 L2 磁盘缓存（`cacheDir/server_scoped/image_cache/`，自适应 64 MB–512 MB）、专属并发 `OkHttpClient`（挂载 `LanBypassProxySelector`）及内外网主机无关统一缓存键规范。
- `media-streaming-and-caching`: 补充后端静态资源分级 `Cache-Control` 强缓存响应头、选择性 JSON/文本 GZip 压缩中间件，以及宝塔云 WAF / Nginx 静态图片与缩略图响应过滤豁免规范。

## Impact

- **Backend**：`backend/app/services/static_cache.py`（新增）、`backend/app/services/canvases/thumb_service.py`（新增）、`backend/app/main.py`、`backend/app/routers/canvases.py`、`backend/app/services/cleanup.py` 及对应 `pytest` 单元测试。
- **孩子端 Web**：`backend/app/static/js/canvases.js`（列表卡片优先加载画布缩略图并支持 `onerror` 回退原图，Lightbox 保持原图）。
- **Android**：`DinoApplication.kt`、`data/local/StorageDirs.kt`、`data/local/Daos.kt`、`data/repository/StickerRepository.kt`、`ui/common/AssetImageRequests.kt`（新增）、`ui/common/LinkedCategorySplitPane.kt`、`ui/sticker/{StickerExchangeActivity,StickerExchangeComponents,StickerExchangeCardComponents,StickerPickerActivity,StickerPickerComponents}.kt`、`ui/diary/{CanvasExchangeScreen,CanvasPickerActivity,CanvasBackgroundLayer}.kt`、`ui/diary/components/{CanvasExchangeComponents,CanvasPickerComponents,CanvasPreviewDialog}.kt`、`ui/main/components/{DiaryLogCard,EnergyHistorySheet,EnergyTransactionCard,EnergyReceiptDialog}.kt` 及对应 JVM 单元测试。
- **文档与运维**：`docs/nginx_waf_media_optimization.md`、`docs/android/DinoRoar_商城双栏瞬切与图片加载全链路优化开发对接文档.md`（新增）、`docs/reusable_modules_guide.md`。
- **API 兼容**：新增只读接口 `GET /api/canvases/instances/{instance_id}/thumb`，无破坏性变更；旧版服务端下客户端自动回退原画布 URL。

