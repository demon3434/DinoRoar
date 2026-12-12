# DinoRoar Android端贴纸画布功能集成开发指导文档

本篇文档是针对 DinoRoar Android 客户端的开发指导手册。用于指导开发人员如何将云端已重构并压缩好的 **JPEG 格式背景画布（底图）** 以及相关的多比例自适应布局、贴纸越界限位截断、手账贴纸上限约束等核心业务，深度且安全地整合到 Android 端的心情日记主流程中。

---

## 一、 双端数据一致性与数据库实体 (Room)

为斩断由双端字段命名不一致导致的逻辑漏洞，移动端本地存储、数据交互接口（API Payload）与云端数据库字段值**必须 100% 保持最终一致性，做到接口数据直传直收**。

### 1. 本地四表实体声明 (`Entities.kt`)
Android 端需直接使用在 `com.example.dinoroar.data.local.Entities.kt` 中声明的四表模型进行本地底图关系持久化：
* **`CanvasSeriesEntity`** (表 `canvas_series`)：画布的系列大分类。
* **`CanvasSetEntity`** (表 `canvas_sets`)：底图套件商品元数据（兑换价格、名称等），起始 ID 从 `3001` 开始。
* **`CanvasInstanceEntity`** (表 `canvas_instances`)：具体物理底图裁剪实例（宽高比、物理大小、图片 URL 等），起始 ID 从 `4001` 开始。
* **`LogCanvasEntity`** (表 `log_canvases`)：维护单篇日记与物理底图实例的一对一关系：
  ```kotlin
  @Entity(tableName = "log_canvases")
  data class LogCanvasEntity(
      @PrimaryKey @ColumnInfo(name = "log_uuid") val logUuid: String,
      @ColumnInfo(name = "canvas_instance_id") val canvasInstanceId: Int?, // 关联的物理底图实例 ID（4001+）
      @ColumnInfo(name = "canvas_aspect_ratio") val canvasAspectRatio: String // 宽高比规格 "16:9", "4:3", "1:1", "2:1"
  )
  ```

---

## 二、 网络层与数据交互对接

### 1. API 接口调用 (`DinoApiService.kt`)
网络请求使用已有接口，无需改动：
* `getCanvasesConfig()` (`GET api/canvases/config`)：获取最新云端画布全量配置（含分类、商品套及实例列表），同步更新至 Room 数据库。
* `getCanvasInventory()` (`GET api/canvases/inventory`)：拉取已购已解锁画布。
* `syncCanvasInventory(payload)` (`POST api/canvases/inventory`)：同步/上报已购已解锁画布。
* `exchangeCanvas(payload)` (`POST api/canvases/exchange`)：自主兑换。

### 2. 日记上传、下载同步载荷
在日记的同步与上传操作中，**必须**直接映射底图实例 ID 字段：
* **上报同步时**：在日记创建 DTO (`LogCreate`) 中直接传输：
  - `canvas_instance_id: Int?` （直接传输对应的物理底图主键 ID 数字，严禁使用拼音或字符串）
  - `canvas_aspect_ratio: String` （底图宽高比规格，如 `"2:1"`）
* **下发获取时**：在日记响应 DTO (`LogResponse`) 中，除了上述两个字段，还会直接返回 `canvas_image_url: String?`，Android 客户端直接读取此字段并利用 Coil / Glide 异步加载物理 JPEG 图片即可，免去复杂的本地关系映射组装。

---

## 三、 日记编辑器与画布选择器联动

### 1. 启动与带回数据处理 (`LogCreateScreen.kt`)
在 `LogCreateScreen` 中，点击“🖼️ 背景画布”按钮后启动 `CanvasPickerActivity`，并回传底图元数据。
```kotlin
// 启动 CanvasPickerActivity 示例
val intent = Intent(context, CanvasPickerActivity::class.java).apply {
    putExtra("current_canvas_instance_id", logCanvasInstanceId)
    putExtra("current_canvas_aspect_ratio", logCanvasAspectRatio)
}
canvasPickerLauncher.launch(intent)
```
带回数据后，更新编辑器内存级状态：
```kotlin
logCanvasInstanceId = data.getIntExtra("selected_canvas_instance_id", -1).let {
    if (it == -1) null else it
}
logCanvasAspectRatio = data.getStringExtra("selected_canvas_aspect_ratio") ?: "2:1"
logCanvasImageUrl = data.getStringExtra("selected_canvas_image_url")
```

### 2. 贴纸添加上限约束控制 (强制 `6` 张上限)
> [!IMPORTANT]
> **手账贴纸上限约束**：为保证日记排版美观与系统渲染性能，每篇日记最多允许添加 **`6`** 张贴纸。
> 1. 编辑器在添加新贴纸、拖拽贴纸或从贴纸库返回带回时，**必须强行进行上限数量校验**。
> 2. 若当前已添加的贴纸数量 `>= 6`，在交互点选和带回逻辑中，必须弹出 Toast 或 Dialog 提醒“每篇日记最多可添加6张贴纸哦~”，并阻断添加流程。

### 3. 底图连贯性推荐
* 新建日记时，需查询 `LogCanvasDao.getLastUsedLogCanvas()` 获取上一篇保存的底图 ID 和比例，默认作为新日记的推荐画布背景，使用户体验具有连贯性。

---

## 四、 自适应渲染与贴纸物理限位截断算法

### 1. 画布自适应布局计算
在 `StickerEditorCanvas` 与 `StickerViewerCanvas` 渲染器中，画布宽度硬性规定为 **`360f`**。高度需根据当前 `canvasAspectRatio` 动态换算：
$$\text{logicalHeight} = \frac{360.0f}{\text{aspectFloat}}$$
* `2:1` 比例对应逻辑高度 `180f`；
* `1:1` 比例对应逻辑高度 `360f`；
* `16:9` 比例对应逻辑高度 `202.5f`；
* `4:3` 比例对应逻辑高度 `270f`。

在 Compose UI 组件中，采用 `.aspectRatio(aspectFloat)` 限制容器宽高比例，使其响应式撑满宽度。

### 2. 物理底图与 Fallback 兜底加载
* 当日记配置有 `canvasImageUrl` 且网络正常时，使用 Coil 异步加载。
* 当无底图或在离线状态下，**必须使用本地内置的 fallback 底图进行兜底**：
  > [!WARNING]
  > **内置底图资源说明**：
  > 客户端内置的 fallback 图片已被全面压缩为 JPEG（quality=90）格式，物理体积缩减约 70%。
  > 旧的 `.png` 资源已被彻底移除。在加载本地兜底图时，必须引用已更新的 **`R.drawable.canvas_fallback_16_9`**、`canvas_fallback_4_3` 等，注意确保工程内不存在同名旧 png 后缀引起编译重复冲突。

### 3. 更换画布贴纸防出格截断限位公式
当更换底图（如 `1:1` 换至 `2:1`）导致高度缩水时，必须强行截断贴纸坐标（贴纸物理参考宽高大小固定为 **`56f`**）：
```kotlin
// 更换底图比例时强行对每个贴纸执行限位截断（通过 LaunchedEffect 监听 canvasAspectRatio）
LaunchedEffect(canvasAspectRatio) {
    val newHeight = 360.0f / aspectFloat
    stickersList = stickersList.map { sticker ->
        val maxX = 360f - 56f
        val maxY = newHeight - 56f
        
        sticker.copy(
            x = sticker.x.coerceIn(0f, maxX),
            y = sticker.y.coerceIn(0f, maxY)
        )
    }
}
```

---

## 五、 Android 端安全保障与内存状态防绕过约定

### 1. 安全锁屏防返回绕过根死锁
在安全锁屏或九宫格序列验证页面 (`NineGridLockScreen.kt`) 中，**必须建立组件与全局路由双重死锁防御**：
* **组件内强行接管**：安全锁屏组件内显式声明：
  ```kotlin
  BackHandler(enabled = true) {
      // 物理按键/原生手势返回一律直接强杀进程退出，坚决禁止退栈暴露后台
      activity.finish()
  }
  ```
* **全局路由兜底**：根导航的全局 `BackHandler` 监测当栈顶为锁屏验证且栈深度 `<= 1` 时，物理返回一律调用 `Activity.finish()`。

### 2. 状态内存级隔离
* 诸如系统相机调起标记 `isCameraActive`、外调 Activity 标记等所有涉及到临时跳出的标志位，**严禁写盘持久化**（禁止写入 SP/Database）。
* 必须在单例级生命周期里定义为内存态的 **`@Volatile`** 变量，在强杀重启或冷启动时能安全恢复为默认 `false`，防脏数据死锁。
