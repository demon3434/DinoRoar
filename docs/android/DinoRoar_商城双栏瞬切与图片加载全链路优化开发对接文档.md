# DinoRoar 商城双栏瞬切与图片加载全链路优化开发对接文档

> 对应 OpenSpec 变更：`ch-202612211808-optimize-mall-scroll-and-asset-loading`  
> 适用范围：Backend（FastAPI）、孩子端 Web、Android 客户端（Kotlin / Jetpack Compose）

---

## 一、背景与三项已拍板原则

随着《新仙剑》《仙剑二》贴纸与画布包扩充（1,700+ 张贴纸约 220 MB、画布约 470 MB），手机端出现了「切系列不停滚动」和「图片加载慢」两个问题。本次改造严格遵循以下拍板原则：

1. **方向 B（保留连续滑动）**：商城双栏按行扁平化虚拟化，点击左侧目录 / 顶部系列胶囊 **0ms 瞬切**（`scrollToItem`），同时保留连续上下滑动浏览手感并引入点击锁定 / 手动拖动解锁守卫。
2. **贴纸列表原画质动图直出**：严禁将贴纸列表降级为静态缩略图或压损画质；所有贴纸提速全部通过底层缓存、并发、零中间请求、强缓存头与 WAF 豁免无损达成。
3. **画布商城协同优化**：画布商城与画布选择器同步接入瞬切；画布列表卡片额外优先使用 Retina 级 `540px` 懒生成缩略图（旧服务端自动回退原图），全屏预览与日记底图仍加载完整 `1440px` 原图。

---

## 二、服务端接口与响应头变更

### 1. 新增只读画布缩略图接口

- **路径**：`GET /api/canvases/instances/{instance_id}/thumb`
- **查询参数**：
  - `w`（可选，默认 `540`）：宽度先钳制至 `[240, 720]`，再收敛至固定档位 `360 / 540 / 720`，避免恶意尺寸打爆磁盘。
- **鉴权**：公开只读（与 `/static/uploads/canvases/...` 静态图片策略一致）。
- **响应行为**：
  - 成功：`200 OK`，`Content-Type: image/jpeg`（`quality=85, optimize=True, progressive=True`），携带：
    - `Cache-Control: public, max-age=86400`
    - `ETag: "canvas-thumb-{instance_id}-w{bucket_w}-{mtime_ns}"`
  - 协商命中：`If-None-Match` 匹配当前 `ETag` 时返回 `304 Not Modified`。
  - 缺失/已软删除：`404 Not Found`。
- **存储与失效**：落盘 `{upload_dir}/canvases/.thumbs/inst_{instance_id}_w{bucket_w}_{mtime_ns}.jpg`，临时文件 `os.replace` 原子写入；源图覆盖导致 `mtime_ns` 变更时自动重生成并删除同档位旧缩略图；`cleanup_canvas_orphans` 保护最新有效缩略图并清扫过期/孤立文件与 `.tmp` 碎片。

### 2. 静态资源分级强缓存（`backend/app/services/static_cache.py`）

| 路径前缀 | `Cache-Control` | 说明 |
| :--- | :--- | :--- |
| `/static/uploads/stickers/` | `public, max-age=2592000, immutable` | UUID 文件名内容不可变，30 天强缓存 |
| `/static/uploads/canvases/`、`/static/uploads/collections/` | `public, max-age=86400` | 支持后台同名覆盖，1 天强缓存 + ETag |
| `/static/images/`、`/static/fonts/`、`/assets/` | `public, max-age=604800` | 内置静态素材与哈希构建产物，7 天强缓存 |
| `/static/js/`、`/static/css/` | `public, max-age=0, must-revalidate` | 手写脚本与样式，协商校验确保发布即生效 |

### 3. 选择性 GZip 压缩（`SelectiveGZipMiddleware`）

- 仅当请求带 `Accept-Encoding: gzip`、状态码 `2xx`（不含 `204/206`）、未编码且 `Content-Type` 命中白名单（`application/json`、`text/*`、`application/javascript`、`image/svg+xml`）且响应体 `>= 1024` 字节时执行 gzip 压缩；
- 图片（`.webp`/`.jpg`/`.png`/`.gif`）与音视频二进制流**零拷贝透传**，不浪费轻量主机 CPU。

---

## 三、Android 端改造要点

1. **Coil L2 磁盘缓存与专属 OkHttpClient（`DinoApplication.kt`、`StorageDirs.kt`）**
   - 磁盘缓存目录显式落入 `cacheDir/server_scoped/image_cache/`（`StorageDirs.imageCacheDir`），容量按可用空间 `5%` 动态钳制于 `[64 MB, 512 MB]`；
   - 同服换号保留 L2 缓存，切服或断连随 `SessionResetCoordinator` 完整清空；
   - 独立图片专属 `OkHttpClient` 挂载 `LanBypassProxySelector`（绕过代理直连内网）、连接池复用（16 连接/5 分钟）、并发调优（总 `64` / 单主机 `12`）及缺省 `Cache-Control` 兜底拦截器；
   - 保留 `ImageDecoderDecoder` / `GifDecoder` 原样硬解高清 Animated WebP / GIF。

2. **内外网主机无关统一缓存键（`ui/common/AssetImageRequests.kt`）**
   - 公共静态路径与 `/api/canvases/instances/{id}/thumb` 统一使用 `<serverScopeId>:<normalizedRelativePathAndQuery>` 作为 `memoryCacheKey` 与 `diskCacheKey`；
   - 同一服务器在内网 IP 与外网域名间切换时 100% 命中同一份本地缓存；
   - 全局注册 `AssetCacheKeyInterceptor` 兜底覆盖未显式传 Key 的公共静态 URL 请求；
   - 画布列表卡片（`CanvasExchangeComponents.kt`、`CanvasPickerComponents.kt`）优先请求 `w=540` 缩略图并在 `onError` 时一次性回退原 `imageUrl`；全屏预览（`CanvasPreviewDialog.kt`）主图与日记底图（`CanvasBackgroundLayer.kt`）保持加载完整原图。

3. **双栏扁平化虚拟化与 0ms 瞬切（`ui/common/LinkedCategorySplitPane.kt`）**
   - 抽离纯索引结构 `LinkedSplitPaneIndex`、`buildLinkedSplitPaneIndex` 与 `resolveVisibleSectionIndex`；
   - 贴纸商城与画布商城按每行 2 卡扁平化渲染，取消整系列单 Item；
   - 点击左侧目录或选择器顶部系列胶囊直接 `scrollToItem(targetFlatIdx)`，并通过 `DragInteraction.Start` 区分程序滚动与手动拖动，修复末项短系列高亮回弹；
   - `StickerExchangeActivity` 建立 `stickerById` 索引与 `derivedStateOf` 将购物车总价计算优化为 O(1)。

4. **贴纸页首屏 Room 快照秒开与并发去重同步（`Daos.kt`、`StickerRepository.kt`、`CollectionRepository.kt`）**
   - 新增 `getAllNonDeletedStickersOnce()` / `getAllNonDeletedSeriesOnce()`（零 Room Schema 变更，保持 v19）；
   - 进入贴纸商城或选择器时先通过 `loadCachedSnapshot` 零白屏秒开，后台 `coroutineScope` 并发拉取库存、配置与全量合集（消除重复 `/api/collections` 请求）；
   - 商城同步仅增量 `insertOrUpdateAll` 贴纸表，不误删选择器策略 B 已购停用贴纸；封面预取与 `render-map` 刷新全部下沉后台非阻塞执行。

---

## 四、兼容性与运维注意

- 无数据库表结构或 Room 版本迁移，Android 与服务端可独立升级；
- 连接老版本无 `/thumb` 接口的服务端时，Android 与 Web 画布卡片均自动回退原 `image_url`，零破图；
- 外网生产环境须同步按 [`docs/nginx_waf_media_optimization.md`](../nginx_waf_media_optimization.md) 第 `2.4` 节更新宝塔云 WAF / Nginx 规则，确保 `.webp` 与缩略图绕过 Lua 响应扫描且保留后端 `Cache-Control` 头部。

