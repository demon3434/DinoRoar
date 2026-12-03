# 设计方案：流媒体边下边播缓存与 UI 防双击优化

本方案详细阐述 Android 客户端的 ExoPlayer `CacheDataSource` 流媒体缓存方案，以及 Compose 下的大文件下载按钮防重复点击状态机的设计。

---

## 1. 整体架构设计

在 Android 端引入 AndroidX Media3 (ExoPlayer) 核心依赖，通过全局单例的 `SimpleCache` 管理器，构建支持分片拦截与持久化的数据源工厂类。

```
[Android UI (Compose)]
       │ 1. 播放请求
       ▼
[ExoPlayer / MediaSource]
       │ 2. 请求分片数据
       ▼
[CacheDataSource] ◀─── 拦截分片
       │
       ├───────► [命中缓存] ───► 读取 SimpleCache (本地 cache 文件夹)
       │
       └───────► [未命中缓存] ──► HttpDataSource (外网拉取 206)
                                      │
                                      ├───► 返回给播放器解码播放
                                      │
                                      └───► 同步写入 SimpleCache 进行持久化
```

---

## 2. 核心技术设计

### 2.1 ExoPlayer 缓存管理设计
我们将在 Android APP 初始化或网络层构建单例的 `SimpleCache` 和 `CacheDataSource.Factory`：

```kotlin
// 全局单例管理器
object MediaCacheManager {
    private const val CACHE_DIR_NAME = "dino_media_cache"
    private const val MAX_CACHE_SIZE = 500 * 1024 * 1024L // 最大保留 500MB
    
    private var simpleCache: SimpleCache? = null
    
    @Synchronized
    fun getCache(context: Context): SimpleCache {
        if (simpleCache == null) {
            val cacheDir = File(context.cacheDir, CACHE_DIR_NAME)
            val databaseProvider = StandaloneDatabaseProvider(context)
            // 采用 LRU 淘汰机制，当缓存超过 500MB 时自动删减不常用的旧分片
            val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_SIZE)
            simpleCache = SimpleCache(cacheDir, evictor, databaseProvider)
        }
        return simpleCache!!
    }

    // 构造带缓存拦截功能的数据源工厂
    fun createCacheDataSourceFactory(context: Context, token: String): CacheDataSource.Factory {
        val cache = getCache(context)
        val httpFactory = DefaultHttpDataSource.Factory().apply {
            // 支持附带 Token Header 等
            setDefaultRequestProperties(mapOf(
                "Authorization" to "Bearer $token"
            ))
        }
        
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(httpFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }
}
```

在播放视频的 Compose 组件中，配合 `AndroidView` 绑定 `PlayerView`：
```kotlin
val mediaUri = Uri.parse("https://dinoroar.example.com:56034/api/attachments/download/${att.uuid}?token=${token}")
val mediaItem = MediaItem.fromUri(mediaUri)
val cacheFactory = MediaCacheManager.createCacheDataSourceFactory(context, token)
val mediaSource = ProgressiveMediaSource.Factory(cacheFactory)
    .createMediaSource(mediaItem)

val player = remember {
    ExoPlayer.Builder(context).build().apply {
        setMediaSource(mediaSource)
        prepare()
    }
}
```

### 2.2 UI 状态机与并发拦截
对于未完全缓存的附件（无论是视频、音频还是原图），在点击后可能会由于网络延迟导致加载过程变慢。必须设计并发屏蔽状态。

在 `LogDetailScreen.kt` 中设计三种状态指示器：
1. **已缓存 (LOCAL_EXISTS)**：直接读取 `localFilePath` 或触发播放，无网络交互。
2. **下载中/正在拉取 (DOWNLOADING)**：按钮锁定（置灰且无法点击），并且 UI 播放图标更换为旋转的进度圈（`CircularProgressIndicator`）。
3. **未下载 (REMOTE_ONLY)**：显示带有下载/播放状态的常规图标。

#### 💡 UI 阻断与防抖流程：
```
[用户点击播放按钮]
       │
       ├─────► [本地文件已存在 / localFilePath != null] ──► 直接本地秒开播放 (无拦截)
       │
       └─────► [本地文件不存在]
                   │
                   ├─► [isDownloading == true (拦截)] ──► 抛弃该次点击操作，不响应
                   │
                   └─► [isDownloading == false]
                           │ 
                           ├─► 1. 设 isDownloading = true
                           ├─► 2. 显示 Loading 旋转圆圈，并将 Clickable 设为 disabled
                           ├─► 3. 开启协程执行 downloadAttachmentFile
                           ├─► 4. 下载成功/失败 ─────┐
                                                      ▼
                                           5. 设 isDownloading = false
                                           6. 恢复 Clickable 并进入本地播放/刷新
```
通过在 `Compose` 的 `Box` 或者 `Button` 的 `clickable` 中判定 `enabled = !isDownloading`，可以在底层完全杜绝重复点击向后端发送叠加连接的恶性行为。
