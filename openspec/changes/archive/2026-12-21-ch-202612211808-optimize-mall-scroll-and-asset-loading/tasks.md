# Tasks

## 1. 后端静态强缓存、选择性 GZip 与画布 Retina 缩略图服务

- [x] 1.1 新增 `backend/app/services/static_cache.py` 实现 `resolve_static_cache_control`、`CachedStaticFiles`（贴纸 `/static/uploads/stickers/` 下发 `public, max-age=2592000, immutable`；画布与合集封面下发 `public, max-age=86400`；内置图片/字体 `public, max-age=604800`；JS/CSS `public, max-age=0, must-revalidate`）与 `SelectiveGZipMiddleware`（仅对 `>= 1024` 字节的 JSON/文本白名单压缩，跳过图片与音视频流），并在 `backend/app/main.py` 完成挂载与中间件注册；通过单测校验各路径响应头及 `.webp` 跳过压缩
- [x] 1.2 新增 `backend/app/services/canvases/thumb_service.py` 并在 `backend/app/routers/canvases.py` 挂载只读接口 `GET /api/canvases/instances/{instance_id}/thumb`（`w` 默认 `540`，收敛至 `[240, 720]` 固定档位 `360/540/720`，按源图 `mtime_ns` 绑定文件并在 `uploads/canvases/.thumbs/` 下原子落盘 `JPEG quality=85`，携带 `Cache-Control: public, max-age=86400` 与 `ETag` 支持 `304`），同步更新 `backend/app/services/cleanup.py` 中 `cleanup_canvas_orphans` 保护最新有效缩略图并清扫过期/孤立缩略图与 `.tmp` 碎片；验证首次生成、二次缓存命中、源图覆盖更新失效及参数越界收敛
- [x] 1.3 更新孩子端 Web `backend/app/static/js/canvases.js`：画布列表卡片 `<img>` 优先请求 `/api/canvases/instances/{id}/thumb?w=540` 并挂载一次性 `onerror` 自动回退原始 `image_url`，点击唤起 `openLightbox` 保持加载完整原图；人工或浏览器核对网络面板卡片请求缩略图、大图预览请求原图且无破图
- [x] 1.4 新增后端自动化测试 `backend/tests/test_static_cache_and_canvas_thumbs.py`（覆盖分级 `Cache-Control`、选择性 GZip、画布缩略图生成/`mtime_ns` 更新/`If-None-Match` 304/越界档位收敛/404 与孤儿清理联动），运行 `.\venv\Scripts\python.exe -m pytest backend/tests/test_static_cache_and_canvas_thumbs.py` 验证全绿

## 2. Android Coil L2 图像缓存底座、专属 OkHttpClient 与内外网统一缓存键

- [x] 2.1 扩展 `android/app/src/main/java/com/example/dinoroar/data/local/StorageDirs.kt`，新增 `IMAGE_CACHE_ASSET_TYPE = "image_cache"` 与 `imageCacheDir(context/cacheDir)`（位于 `cacheDir/server_scoped/image_cache/`），验证 `clearUserScopedMedia` 不误删且 `clearServerScopedCache` 完整清空
- [x] 2.2 新增共享模块 `android/app/src/main/java/com/example/dinoroar/ui/common/AssetImageRequests.kt`，封装纯函数 `extractNormalizedRelativePath`、`buildAssetCacheKey`（`<serverScopeId>:<relativePathAndQuery>`）、`buildCanvasThumbUrl` 及 `buildStickerImageRequest`（原画质动图直出）/ `buildCanvasImageRequest` 构建器；确保不降低贴纸清晰度也不改变现有动图解码策略
- [x] 2.3 升级 `android/app/src/main/java/com/example/dinoroar/DinoApplication.kt` 的 `newImageLoader()`：配置独立图片专属 `OkHttpClient`（挂载 `LanBypassProxySelector`、`ConnectionPool(16, 5, MINUTES)`、`Dispatcher` `maxRequests=64` / `maxRequestsPerHost=12` 及缺省 `Cache-Control` 兜底网络拦截器），`DiskCache` 指向 `StorageDirs.imageCacheDir(this)` 并按可用空间 5% 动态封顶 `[64 MB, 512 MB]`，`MemoryCache` 设为 0.25 堆比例，保留 `respectCacheHeaders(true)` 与 `ImageDecoderDecoder` / `GifDecoder`；确认切服经 `SessionResetCoordinator` 清理且不混入 L3 隐私附件
- [x] 2.4 将全仓贴纸与画布 `AsyncImage` 加载位点统一接入 `AssetImageRequests.kt`（涵盖 `StickerExchangeCardComponents.kt`、`StickerExchangeComponents.kt`、`StickerPickerComponents.kt`、`CanvasBackgroundLayer.kt`、`CanvasExchangeComponents.kt`、`CanvasPickerComponents.kt`、`CanvasPreviewDialog.kt`、`DiaryLogCard.kt`、`EnergyHistorySheet.kt`、`EnergyTransactionCard.kt`、`EnergyReceiptDialog.kt`），其中画布列表卡片（`CanvasExchangeComponents.kt`、`CanvasPickerComponents.kt`）优先请求 `w=540` 缩略图并在 `onError` 时自动回退加载原 `imageUrl`，全屏预览与日记底图（`CanvasPreviewDialog.kt`、`CanvasBackgroundLayer.kt`）保持原图；全仓核对无遗漏直连拼接 `serverBaseUrl + image_url` 的贴纸/画布商城位点
- [x] 2.5 新增并运行 Android JVM 单元测试（`AssetImageRequestsTest.kt` 校验内外网域名切换产生完全一致的 `cacheKey`、`buildCanvasThumbUrl` 及回退逻辑，并验证 `StorageDirs` L2 隔离边界），执行 `cd android; .\gradlew.bat testDebugUnitTest` 通过

## 3. Android 双栏商城与选择器按行扁平化虚拟化及跨系列瞬切（方向 B）

- [x] 3.1 重构 `android/app/src/main/java/com/example/dinoroar/ui/common/LinkedCategorySplitPane.kt`：拆出纯索引结构与纯函数（`LinkedSplitPaneIndex`、`buildLinkedSplitPaneIndex`、`resolveVisibleSectionIndex`），将每个系列拆为独立标题项与按行子项逐行虚拟化；点击左侧目录取消旧滚动协程并立即执行 `scrollToItem` 0ms 瞬切、启用 `isLockedByClick` 锁定高亮直至用户手动拖动右侧列表才解锁，支持 `resetKey` 切合集归零
- [x] 3.2 适配 `android/app/src/main/java/com/example/dinoroar/ui/sticker/StickerExchangeActivity.kt`：接入扁平化 `LinkedCategorySplitPane`（`resetKey = selectedCollectionId`），用 `remember` 预切片每行 2 张贴纸并分配稳定 `key`，建立 `stickerById` 映射与 `derivedStateOf` 将购物车总价计算优化为 O(1)，消除 `StickerExchangePairRow` 内重复 `flatMap` 扫描与单系列分支重复 `chunked(2)`
- [x] 3.3 适配 `android/app/src/main/java/com/example/dinoroar/ui/diary/CanvasExchangeScreen.kt`：接入扁平化 `LinkedCategorySplitPane`（`resetKey = selectedCollectionId`），预切片每行 2 套画布并分配稳定 `key`，确保系列切换零滑行与零中间画布加载
- [x] 3.4 优化 `android/app/src/main/java/com/example/dinoroar/ui/sticker/StickerPickerActivity.kt` 与 `android/app/src/main/java/com/example/dinoroar/ui/diary/CanvasPickerActivity.kt`：点击顶部系列胶囊改为 `listState.scrollToItem(targetIdx)` 瞬切并复用 `resolveVisibleSectionIndex` 与拖动解锁联动逻辑，实现手动上下滑动列表实时反向高亮顶部系列胶囊（同时保持现有语音灵动岛行为不变）
- [x] 3.5 新增并运行 `LinkedSplitPaneIndexTest.kt` JVM 单元测试（覆盖多系列扁平下标映射、空系列边界、末项短系列触底高亮与拖动解锁规则），执行 `cd android; .\gradlew.bat testDebugUnitTest` 验证通过

## 4. Android 贴纸页首屏 Room 快照秒开与并发去重同步

- [x] 4.1 扩展 `android/app/src/main/java/com/example/dinoroar/data/local/Daos.kt`，在 `StickerDao` 与 `StickerSeriesDao` 分别补充 `getAllNonDeletedStickersOnce()` 与 `getAllNonDeletedSeriesOnce()` 一次性查询方法，确保不改动数据库表结构与 Room 版本号（维持 v19）
- [x] 4.2 重构 `android/app/src/main/java/com/example/dinoroar/data/repository/StickerRepository.kt`：新增 `loadCachedSnapshot(includeOwnedInactive)` 从 Room 秒读快照；将 `fetchStickersAndInventory` 改为 `coroutineScope` 并发拉取库存、贴纸配置与全量合集（消除重复 `/api/collections` 请求），经 `SyncSessionGate` 校验后单事务回写 Room，并将合集封面预取与 `/api/stickers/render-map` 拉取移至后台非阻塞协程执行
- [x] 4.3 适配 `StickerExchangeActivity.kt` 与 `StickerPickerActivity.kt` 进页流程：先调用 `loadCachedSnapshot` 若命中立即渲染首屏并消除全屏转圈，再后台静默调用 `fetchStickersAndInventory` 无感更新价格、促销与库存（同时保留无缓存首次进页的加载态）并验证编译与单测通过

## 5. 运维反代规范、全栈文档同步与集成验收

- [x] 5.1 更新 `docs/nginx_waf_media_optimization.md`：补充 `/static/uploads/`、静态图片后缀（`webp|png|jpg|jpeg|gif`）与 `/api/canvases/instances/\d+/thumb` 的宝塔云 WAF 豁免规则（仅声明空 `header_filter_by_lua_block { }` 与 `body_filter_by_lua_block { }`，严禁 `access_by_lua_block`）、`gzip off`、HTTP/1.1 长连接复用、透传后端 `Cache-Control` 与 `curl -I` 核验步骤
- [x] 5.2 新增中文对接文档 `docs/android/DinoRoar_商城双栏瞬切与图片加载全链路优化开发对接文档.md`，并同步更新 `docs/reusable_modules_guide.md` 登记 `AssetImageRequests.kt`、`LinkedCategorySplitPane.kt` 扁平化 API、`StorageDirs.imageCacheDir`、`static_cache.py` 与 `thumb_service.py`
- [x] 5.3 检查全部新增与修改源码文件（`backend/app/`、`android/app/src/main/java/`）物理行数严格 `≤ 500` 行，运行全量后端相关 `pytest`、Android JVM 单元测试（`.\gradlew.bat testDebugUnitTest`）及 `scripts/build_apk.bat release` 确认构建零错误
- [x] 5.4 通过 `.\venv\Scripts\python.exe deploy_186.py` 部署至 186 测试服，实测校验：① 贴纸 `.webp` 返回 `immutable` 强缓存头且无 `gzip`；② `/api/stickers/config` 返回 `gzip`；③ 画布缩略图 `/thumb?w=540` 命中磁盘缓存且远小于原图（以上服务端项已实测通过）；④ Android 真机安装 v1.4.2 Release APK 验证通过，且已同步完成玩客云正式服部署与验收

## Workflow follow-up

- 待全部任务验收通过且经用户确认后，如需要更新玩客云正式服或宝塔云 WAF 网关配置，再单独执行生产发布与网关重载核验。
- 实施与验收完成后执行 `/opsx-archive` 将本变更归档并同步更新 `openspec/specs/` 主规格文档。
