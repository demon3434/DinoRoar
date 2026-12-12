# 贴纸 UI 修复与拖拽/加载事件冲突说明

> 适用版本：DinoRoar-Android（ch-202607172331-expand-sticker-gameplay）  
> 最后更新：2026-07-18  
> 编写目的：供 Android 开发人员直接参考，记录本次手势冲突与图片加载的最终代码优化细节。

---

## 一、 贴纸全部显示三角龙与图片加载纠偏

### 1.1 贴纸分类与大网格本地资源分流

服务端数据库中的 `image_url` 字段对于自带恐龙存储的是文件名格式（如 `"mood_pterodactyl_happy.png"`）。如果客户端直接把这串纯文件名交给 Coil 网络加载，由于格式非完整 URL 会触发加载失败，并回退到 `.error(R.drawable.mood_triceratops)`。

**解决方案**：在图片请求前，调用 `getStickerLocalResource` 校验是否命中本地 Drawable。若命中则直接加载本地资源；若未命中且为 `/static/` 格式则拼接服务器 Base URL 进行网络加载，否则采用自愈路径。
此机制同步覆盖以下页面：
- `StickerExchangeActivity.kt`（贴纸商店）
- `StickerPickerActivity.kt`（我的贴纸）
- `LogDetailScreen.kt`（日记详情）

### 1.2 日记编辑页 (`LogCreateScreen.kt`) 自愈配置缓存

在编辑页面，贴纸仅能获取到 `dinoId` (如 `"1002"`)。为兼顾网络自定义贴纸和自带贴纸的图片显示，引入 `stickerCacheMap` 状态并通过 `LaunchedEffect` 在启动时自愈：
1. **本地 Prefs 读取**：优先解析 `securePrefs.stickerConfigCache` 缓存的 `id:image_url` 键值。
2. **网络 API 刷新**：异步请求 `/api/stickers/config` 并更新缓存，覆盖未来新增的自定义贴纸。

```kotlin
val serverBaseUrl = remember { securePrefs.serverUrl?.removeSuffix("/") ?: "" }
var stickerCacheMap by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }

LaunchedEffect(Unit) {
    // 1. 读取本地 Prefs
    val cacheStr = securePrefs.stickerConfigCache ?: ""
    val initialMap = mutableMapOf<Int, String>()
    cacheStr.split(",").filter { it.isNotBlank() }.forEach { pair ->
        val parts = pair.split(":")
        if (parts.size == 2) {
            parts[0].toIntOrNull()?.let { initialMap[it] = parts[1] }
        }
    }
    stickerCacheMap = initialMap

    // 2. 异步拉取刷新
    try {
        val list = apiService.getStickersConfig()
        val newMap = mutableMapOf<Int, String>()
        list.flatMap { it.stickers }.forEach { st -> newMap[st.id] = st.image_url }
        stickerCacheMap = newMap
        securePrefs.stickerConfigCache = list.flatMap { it.stickers }.joinToString(",") { "${it.id}:${it.image_url}" }
    } catch (e: Exception) {
        android.util.Log.e("LogCreateScreen", "Failed to refresh sticker configs: ${e.message}")
    }
}
```

在画布上渲染贴纸时：
```kotlin
val stickerId = sticker.dinoId.toIntOrNull() ?: 1
val imgUrl = stickerCacheMap[stickerId]

if (imgUrl != null) {
    val localRes = getStickerLocalResource(imgUrl)
    val modelData: Any = if (localRes != null) {
        localRes
    } else if (imgUrl.startsWith("/static/") || imgUrl.startsWith("http")) {
        if (imgUrl.startsWith("/static/")) serverBaseUrl + imgUrl else imgUrl
    } else {
        "$serverBaseUrl/static/images/dinosaurs/$imgUrl"
    }

    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(modelData)
            .crossfade(true)
            .error(getDinoResource(if (stickerId >= 1000) stickerId - 1000 else stickerId))
            .build(),
        contentDescription = sticker.dinoId,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize()
    )
}
```

---

## 二、 库存胶囊角标定位外浮与高度紧凑优化

### 2.1 胶囊角标移至最右上角

原角标位于 `Card` 内部的图片 `Box(52.dp)` 容器的右上角，由于图片容器尺寸小，导致角标非常靠内并遮挡图案人物的头部。

**解决方案**：采用外层 `Box` 容器包裹 `Card` 卡片，并将角标挂载在外层 `Box` 容器上，定位对齐 `Alignment.TopEnd` 并使用偏移量，把角标彻底平移到卡片的最右上角：

```kotlin
Box(
    modifier = Modifier
        .weight(1f)
        .padding(top = 6.dp, end = 6.dp)
) {
    Card(
        modifier = Modifier.fillMaxWidth().border(...)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), // 竖向间距收缩，实现变矮
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 图片与文字内容...
        }
    }
    // 角标悬挂在外层 Box 的右上角
    if (ownedCount > 0) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 4.dp, y = (-4).dp)
                .clip(RoundedCornerShape(50))
                .background(neonRed)
                .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
            Text(text = ownedCount.toString(), ...)
        }
    }
}
```

---

## 三、 贴纸拖拽事件流意外中断冲突根因及修复

### 3.1 自动“松手”的原理根因

日记画布中的每个贴纸是循环渲染的：
```kotlin
stickers.forEachIndexed { index, sticker ->
    var offsetX by remember(sticker) { mutableStateOf(sticker.x) } // <-- 错误：key 是整个 sticker 对象
    
    Box(
        modifier = Modifier
            .pointerInput(sticker) { // <-- 错误：key 是整个 sticker 对象
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        // 更新了状态中的 stickers 数组
                        stickers[index] = stickers[index].copy(x = newX, y = newY)
                    }
                )
            }
    )
}
```

当拖动开始发生位移时，代码更新 `stickers[index]` 的 `x` / `y`，触发 Compose 的 recomposition。
由于重组发生，`sticker` 的属性发生改变，`remember(sticker)` 和 `pointerInput(sticker)` 对应的 Key 改变，使得原本的拖拽手势协程被**立即取消并重新启动**。这就导致拖拽被瞬间松手释放，事件由父容器 `verticalScroll` 拦截从而触发页面上下滚动。

### 3.2 最终修复方案

手势 Key 必须是稳定不随坐标改变的。将 `remember` 和 `pointerInput` 的 key 改为稳定性高且不随坐标改变的 `sticker.id` (UUID 字符串)：

```kotlin
stickers.forEachIndexed { index, sticker ->
    // Key 改为绝对稳定的 id 字段，而非 sticker 可变对象本身
    var offsetX by remember(sticker.id) { mutableStateOf(sticker.x) }
    var offsetY by remember(sticker.id) { mutableStateOf(sticker.y) }

    Box(
        modifier = Modifier
            .offset(offsetX.dp, offsetY.dp)
            .size(56.dp)
            .pointerInput(sticker.id) { // <-- 绑定稳定 ID
                detectDragGestures(
                    onDragStart = { /* 开始拖拽 */ },
                    onDragEnd = { /* 结束 */ },
                    onDragCancel = { /* 取消 */ },
                    onDrag = { change, dragAmount ->
                        change.consume() // 消耗事件，拦截传递给父滚动容器
                        val newX = (offsetX + dragAmount.x / density).coerceIn(0f, 280f)
                        val newY = (offsetY + dragAmount.y / density).coerceIn(0f, 120f)
                        offsetX = newX
                        offsetY = newY
                        stickers[index] = stickers[index].copy(x = newX, y = newY)
                    }
                )
            }
    ) {
        // 渲染 AsyncImage...
    }
}
```

由于 `sticker.id` 不随拖动改变，拖动体验现在极其流畅，配合外层 `nestedScroll` 的拦截器可 100% 解决拖动跳跃和引发垂直滑动的 bug。

---

## 四、 贴纸商店主面板嵌套 Scaffold 遮挡规避

### 4.1 问题根因
当贴纸商店页面被作为主应用主屏幕（`MainScreen.kt`）的其中一个 Tab 页面（`MainTab.STICKER_SHOP`）嵌入时，参数 `showTopAppBar` 被设置为 `false`。
由于商店内部使用独立 `Scaffold`，当其不绘制顶栏（`topBar`）时，`Scaffold` 返回的 `innerPadding.calculateTopPadding()` 为 `0.dp`。
而此时，外层的 `MainScreen` 带有总体的 TopAppBar（显示标题 “贴纸商店”）。主页面将商店面板直接绘制在 `MainScreen` 的 Scaffold 槽位中，如果没有将外层 `Scaffold` 的 `innerPadding` 传递给商店面板，商店面板的顶端内容（包括分类标题与第一行卡片）就会绘制在屏幕绝对坐标的最顶部，从而**被外层 TopAppBar 完全遮挡/裁剪**。

### 4.2 解决方案
1. 在 `StickerExchangeScreen` 方法签名中增加 `modifier: Modifier = Modifier` 参数，并应用于其内部的 `Scaffold`：
   ```kotlin
   @Composable
   fun StickerExchangeScreen(
       apiService: DinoApiService,
       securePrefs: SecurePrefs,
       onBack: () -> Unit,
       showTopAppBar: Boolean = true,
       modifier: Modifier = Modifier // <-- 新增
   ) {
       Scaffold(
           modifier = modifier, // <-- 将修饰符透传给 Scaffold
           topBar = { ... }
       ) { innerPadding ->
           // 列表与商品排版内容...
       }
   }
   ```
2. 在 `MainScreen.kt` 中嵌入商店时，将外层 Scaffold 产生的 `innerPadding` 转化为 Padding 修饰符传递给商店：
   ```kotlin
   MainTab.STICKER_SHOP -> {
       StickerExchangeScreen(
           apiService = apiService,
           securePrefs = securePrefs,
           onBack = { currentTab = MainTab.DASHBOARD },
           showTopAppBar = false,
           modifier = Modifier.padding(innerPadding) // <-- 规避外层 TopAppBar 的空间
       )
   }
   ```
3. 这样做既能保证商店在作为独立 Activity 单独打开时布局正常，也能保证作为 Tab 页嵌入时正确向下偏移，完美规避遮挡裁剪。
