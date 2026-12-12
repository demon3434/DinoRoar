# DinoRoar 手账画布贴纸双端等比自适应渲染技术规范

在手账类日记编辑与展示应用中，如何让贴纸装饰在不同屏幕尺寸的 Android 终端（小屏手机、宽屏折叠屏、平板）以及 Web 端完美对齐并保持比例一致，是多端协同的工程难点。

本规范详述了基于 **方案 A+ (归一化视口自适应系统 - Normalized Viewport Adaptive System)** 的双端一致性设计与实现细节，供未来类似项目直接参考与复用。

---

## 一、 核心痛点与设计背景

### 1. 传统硬编码方案的局限性
在传统手账渲染中，常将贴纸物理大小固定（例如 `56.dp` 或 `56px`），将位置记录为在逻辑视口下的比例值。这在多端环境中会导致两个灾难性缺陷：
- **比例严重失调**：由于背景画布宽度会随着设备屏幕宽度自动拉伸铺满，在平板或宽屏 Web 端，画布变得极其庞大，而贴纸尺寸保持不变，导致贴纸在视觉上显得特别小。
- **越界截断风险**：拖拽移动的最大逻辑边界如果依赖物理缩放比例（例如 `maxLogicX = 360 - 56 / scaleX`），会导致在小屏设备上保存的贴纸坐标，在换到大屏设备打开时超出大屏的边界而遭到强行截断，发生永久性移位。

### 2. 核心突破前提
若底图大图在上传时，在后端就已经被裁剪成了与前端展示容器比例（如 16:9, 4:3, 1:1, 2:1）完全一致的文件，那么背景大图在 Box 中渲染时，就没有发生实质性的二次 Crop 裁剪（裁剪产生的绝对偏移量 $dx = 0, dy = 0$）。
在这种业务模型下，**基于容器的比例坐标在视觉效果上，就直接等价于基于底图物理像素的绝对粘滞定位**。

---

## 二、 归一化视口自适应系统（方案 A+）核心思想

方案 A+ 的基本思想是：在 Android 和 Web 端，统一把画布容器虚拟成一个**逻辑坐标系面板**，贴纸的位置与尺寸在逻辑坐标系中以比例（归一化）定义，在屏幕渲染时则将尺寸和坐标与容器当前的物理宽度挂钩，实施等比缩放。

```
                     【 逻辑视口坐标系 】
 0,0 ───────────────────────────────────────────────► X
    │                                              │
    │   ┌───────────┐                              │
    │   │  Sticker  │ ◄─── 逻辑边长 S_logical = 56  │
    │   │           │                              │
    │   └───────────┘                              │
    │  (x_logical, y_logical)                      │
    │                                              │
    ▼                                              │
    Y ─────────────────────────────────────────────┘ 360, logicalHeight
```

- **逻辑基准宽度**：$W_{logical} = 360f$
- **逻辑基准高度**：$H_{logical} = 360f / aspectFloat$（$aspectFloat$ 为当前画布比例，如 16:9 对应 1.778）
- **贴纸逻辑边长**：$S_{logical} = 56f$（贴纸在逻辑视口中占比恒定为 $56 / 360 \approx 15.56\%$）

---

## 三、 数据存储设计

贴纸的位置数据通过日记正文富文本标签形式在后端数据库进行纯文本流式保存：

$$[sticker:stickerId:x_{logical},y_{logical}]$$

- **存储实例**：`"今天去恐龙公园大冒险！[sticker:1001:120.5,85.2]真的太开心了。"`
- **属性定义**：
  - `stickerId`: 贴纸资源的唯一数字 ID，用于在本地 Room / 服务器配置表查询对应的 PNG 图像。
  - `x_logical`: 贴纸左上角在 $360f$ 逻辑宽度坐标系下的 X 轴浮点数坐标，范围为 $[0f, 304f]$。
  - `y_logical`: 贴纸左上角在逻辑高度坐标系下的 Y 轴浮点数坐标，范围为 $[0f, H_{logical} - 56f]$。

该设计无需改动数据库结构，对历史存量日记天然具有极佳的向下兼容性。

---

## 四、 核心数学计算与转换公式

### 1. 物理缩放因子（Scale）
设设备实际测得的画布容器 dp 宽度（Web 端为 px）为 $W_{box}$，实际高度为 $H_{box}$。缩放因子计算如下：
$$scaleX = \frac{W_{box}}{360f}$$
$$scaleY = \frac{H_{box}}{H_{logical}}$$
*(由于容器设定了 aspectRatio 约束，理论上 $scaleX = scaleY$)*

### 2. 贴纸物理渲染大小（Sticker Physical Size）
贴纸的物理渲染尺寸与当前容器宽度等比联动：
$$S_{physical} = 56f \times scaleX$$

### 3. 贴纸屏幕物理渲染偏移（Sticker Physical Offset）
根据逻辑坐标与缩放因子，计算贴纸的实际物理偏移：
$$OffsetX_{physical} = x_{logical} \times scaleX$$
$$OffsetY_{physical} = y_{logical} \times scaleY$$

### 4. 绝对恒定逻辑可移动边界（Constant Logic Bounds）
为了确保多设备间坐标不越界且拖动区间恒定，最大可拖动逻辑坐标在任何分辨率下完全锁死：
$$maxLogicX = 360f - 56f = 304f$$
$$maxLogicY = H_{logical} - 56f$$

---

## 五、 双端关键实现细则

### 1. Android 端实现 (Kotlin + Jetpack Compose)

#### 编辑态画布 (StickerEditorCanvas)
在 Android 客户端拖拽编辑时，实时将手势的物理像素位移逆向换算为逻辑增量并存入本地：

```kotlin
@Composable
fun StickerEditorCanvas(
    stickers: MutableList<StickerInfo>,
    canvasAspectRatio: String, // 形如 "16:9", "1:1"
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current.density
    var canvasSizePx by remember { mutableStateOf(IntSize.Zero) }

    val aspectFloat = parseAspectRatio(canvasAspectRatio)
    val logicalHeight = 360f / aspectFloat

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectFloat)
            .onSizeChanged { canvasSizePx = it }
    ) {
        val canvasW = if (canvasSizePx.width > 0) canvasSizePx.width / density else 360f
        val canvasH = if (canvasSizePx.height > 0) canvasSizePx.height / density else logicalHeight
        
        val scaleX = canvasW / 360f
        val scaleY = canvasH / logicalHeight
        
        // 核心：绝对恒定的可拖拽边界与自适应物理尺寸
        val maxLogicX = 360f - 56f
        val maxLogicY = logicalHeight - 56f
        val stickerPhysicalSizeDp = 56f * scaleX

        stickers.forEachIndexed { index, sticker ->
            var offsetX by remember(sticker.id, sticker.x) { mutableStateOf(sticker.x) }
            var offsetY by remember(sticker.id, sticker.y) { mutableStateOf(sticker.y) }

            Box(
                modifier = Modifier
                    .offset((offsetX * scaleX).dp, (offsetY * scaleY).dp)
                    .size(stickerPhysicalSizeDp.dp)
                    .pointerInput(sticker.id) {
                        detectDragGestures(
                            onDrag = { change, dragAmount ->
                                change.consume()
                                // 物理位移除以 scale 与 density，逆向转换为逻辑增量
                                val newX = (offsetX + dragAmount.x / density / scaleX).coerceIn(0f, maxLogicX)
                                val newY = (offsetY + dragAmount.y / density / scaleY).coerceIn(0f, maxLogicY)
                                offsetX = newX
                                offsetY = newY
                                stickers[index] = stickers[index].copy(x = newX, y = newY)
                            }
                        )
                    }
            ) {
                // 渲染贴纸图像...
            }
        }
    }
}
```

#### 展示态画布 (StickerViewerCanvas)
只读模式下，增加了 `.coerceIn(0f, maxLogicX)` 容错保障，确保历史遗留的越界数据平滑截断：

```kotlin
@Composable
fun StickerViewerCanvas(
    stickers: List<StickerInfo>,
    canvasAspectRatio: String,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current.density
    var canvasSizePx by remember { mutableStateOf(IntSize.Zero) }

    val aspectFloat = parseAspectRatio(canvasAspectRatio)
    val logicalHeight = 360f / aspectFloat

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectFloat)
            .onSizeChanged { canvasSizePx = it }
    ) {
        val canvasW = if (canvasSizePx.width > 0) canvasSizePx.width / density else 360f
        val canvasH = if (canvasSizePx.height > 0) canvasSizePx.height / density else logicalHeight
        
        val scaleX = canvasW / 360f
        val scaleY = canvasH / logicalHeight
        val maxLogicX = 360f - 56f
        val maxLogicY = logicalHeight - 56f
        val stickerPhysicalSizeDp = 56f * scaleX

        stickers.forEach { sticker ->
            Box(
                modifier = Modifier
                    .offset(
                        x = (sticker.x.coerceIn(0f, maxLogicX) * scaleX).dp,
                        y = (sticker.y.coerceIn(0f, maxLogicY) * scaleY).dp
                    )
                    .size(stickerPhysicalSizeDp.dp)
            ) {
                // 渲染只读贴纸图像...
            }
        }
    }
}
```

---

### 2. Web 端实现 (HTML5 + CSS3 + Vanilla JavaScript)

在 Web 端，贴纸的尺寸与位置可以通过**百分比布局**直接写在 CSS 中。这种写法比 JS 动态计算更轻量，且完美消除了网络图片延迟加载时所产生的定位跳变。

#### 核心渲染算法
```javascript
// 1. 获取长宽比并计算逻辑高度
const aspectStr = log.canvas_aspect_ratio || "2:1";
const parts = aspectStr.split(":");
const wPart = parseFloat(parts[0]) || 2;
const hPart = parseFloat(parts[1]) || 1;
const ratioVal = wPart / hPart;
const logicalHeight = 360 / ratioVal;

// 2. 遍历贴纸列表拼装 HTML
let stickersHtml = '';
stickersList.forEach(st => {
    // 3. 安全防错校验（镜像边界限制）
    const maxLogicX = 360 - 56;
    const maxLogicY = logicalHeight - 56;
    const safeX = Math.max(0, Math.min(st.x, maxLogicX));
    const safeY = Math.max(0, Math.min(st.y, maxLogicY));

    // 4. 计算百分比位置（left 距离和 top 距离）
    const leftPercent = (safeX / 360) * 100;
    const topPercent = (safeY / logicalHeight) * 100;

    // 5. 核心样式设计：宽度 15.5556%，高宽比 1:1 自适应
    stickersHtml += `
        <div style="
            position: absolute; 
            left: ${leftPercent}%; 
            top: ${topPercent}%; 
            width: 15.5556%; 
            aspect-ratio: 1 / 1; 
            filter: drop-shadow(0 4px 6px rgba(0,0,0,0.3));">
            <img src="${srcUrl}" style="width: 100%; height: 100%; object-fit: contain;" />
        </div>
    `;
});
```

- **`width: 15.5556%`**：即 $56 / 360 \times 100\%$。这样，不论 Web 端日记的物理显示宽度是 300px 还是 800px，贴纸尺寸永远完美跟随容器等比缩放。
- **`aspect-ratio: 1 / 1`**：现代 CSS 属性，强制贴纸高度与当前的自适应宽度相等，保持完美的正方形。

---

## 六、 方案对比与复用建议

在未来的协同开发项目中，针对“画布+图层贴纸”的还原问题， we 有两套标准落地方案：

| 评估维度 | 方案 A+ (归一化视口自适应 - 本规范) | 方案 B (背景原图像素绑定) |
| :--- | :--- | :--- |
| **首选场景** | 背景图比例在上传时被裁剪与容器一致，或者以填充拉伸（不发生裁剪偏移）渲染的场景。 | 底图大图的比例与容器不一致且强制以 `Crop(cover)` 渲染，且贴纸必须绝对粘滞在图片特定景物像素上的场景。 |
| **预占位表现** | **完美**。首帧立即可知容器宽度，渲染零延迟，离线弱网无跳变。 | **较差**。必须异步网络加载完底图并获取其物理尺寸后才能定位，容易闪烁。 |
| **历史兼容性**| **完美**。逻辑范围一致，无需迁移存量日记的存储数据。 | **一般**。坐标参考系改变，旧有数据需要写复杂的转换映射。 |
| **双端复杂度**| **极低**。Android 仅修改几行乘积计算；Web 端可用纯 CSS 优雅实现。 | **极高**。Android 和 Web 都必须深度改造图片组件生命周期和数据流传递。 |

### 复用结论：
在绝大多数手账、照片贴纸装饰、海报生成项目中，**方案 A+ (归一化视口自适应系统)** 是工程性价比、运行稳定度和代码解耦性的第一选择，建议优先复用此架构模型。
