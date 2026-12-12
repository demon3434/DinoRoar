# DinoRoar 手账背景画布双端同步与自适应渲染开发文档

为提升手账日记排版美观度与趣味性，本项目新增了“手账背景画布”功能。该功能在云端（SQLAlchemy）与 Android 客户端（Room & Compose）均实现了全套物理数据隔离、API 扁平传输与数据自适应渲染限位。本文档用于指导后续开发与维护工作。

---

## 一、 云端数据库与接口规范

云端在保持 `logs` 主表绝对纯粹的基础上，新增了四表模型：
1. `canvas_series`：背景系列分类。
2. `canvas_sets`：背景套件商品，起始主键 ID 自 `3001` 起步。
3. `canvas_instances`：裁剪后的不同宽高比物理画布图片实例，起始主键 ID 自 `4001` 起步。
4. `log_canvases`：日记与画布实例的关系表（一对一关联）。

### API 接口汇总
* **获取全量画布配置 (商场)**
  * **GET** `/api/canvases/config`
  * 响应结构：返回层级分类 `List[CanvasSeriesDto]`，每个系列下包含商品套，商品套下包含多比例物理图片实例。
* **同步/获取已购已解锁画布库**
  * **GET** `/api/canvases/inventory`
  * 响应结构：`CanvasSyncPayload(canvas_inventory: String, egg_energy: Int)`。`canvas_inventory` 为已解锁套 ID 列表（如 `"3001,3002"`）。
* **消耗蛋能量兑换解锁画布套**
  * **POST** `/api/canvases/exchange`
  * 参数：`CanvasExchangeRequest(canvas_set_id: Int)`
  * 响应结构：更新后的 `CanvasSyncPayload`

---

## 二、 Android 本地数据存储与表结构 (Room)

在 Android 本地 SQLite (Room) 中，同样定义了对应的实体类（`Entities.kt`）及对应的 Migration（从 13 升级到 14），保证两端数据模型 100% 对齐：

* `CanvasSeriesEntity` -> 表 `canvas_series`
* `CanvasSetEntity` -> 表 `canvas_sets`
* `CanvasInstanceEntity` -> 表 `canvas_instances`
* `LogCanvasEntity` -> 表 `log_canvases`（主键 `log_uuid`，关联字段 `canvas_instance_id` 和 `canvas_aspect_ratio`）

各表由新增的 `CanvasSeriesDao`、`CanvasSetDao`、`CanvasInstanceDao` 和 `LogCanvasDao` 进行访问，并已注册到 Hilt 中。

---

## 三、 Android 端核心功能模块设计

### 1. 编辑器按钮拆分与跳转 (`LogCreateScreen` & `LogCreateContent`)
* 将原本底部宽按钮“装饰我的手账贴纸”拆分为两个横向等宽按钮：
  * **🖼️ 背景画布**：点击后拉起 `CanvasPickerActivity` 选择背景。
  * **🎨 装饰贴纸**：点击后拉起 `StickerPickerActivity` 选择贴纸。
* 状态定义：
  ```kotlin
  var canvasInstanceId by remember { mutableStateOf<Int?>(null) }
  var canvasAspectRatio by remember { mutableStateOf("2:1") }
  var canvasImageUrl by remember { mutableStateOf<String?>(null) }
  ```

### 2. 画布选择与商场无缝免密跳转 (`CanvasPickerActivity`)
* 显示已购买解锁的画布列表。
* 提供“🚫 移除背景画布”的快捷选项，传回 ID 为 `-1`，保持现有长宽比不变。
* **免密登录跳转**：右上角增加“主题商城”入口，通过 URL 带上当前用户的 JWT Token：
  ```kotlin
  val webUrl = "$serverBaseUrl/canvases?token=$token"
  ```
  Web 端在 `base.html` 中加入了自动捕获 URL 中 `token` 并注入 `localStorage` 的逻辑，实现了 Android 免密无缝拉起 Web 兑换商场。
* **返回自动刷新**：利用 `Lifecycle.Event.ON_RESUME` 自动从网络拉取最新的已购画布列表和蛋能量，保证兑换后返回无需手动刷新。

### 3. 长宽比自适应渲染与贴纸越界限位截断算法 (`StickerEditorCanvas` & `StickerViewerCanvas`)
* **逻辑宽高换算**：
  画布逻辑参考宽度硬性规定为 `360f`。根据当前画布的比例 `w:h`，动态换算出画布当前的逻辑高度：
  $$\text{logicalHeight} = \frac{360.0f}{\text{aspectRatio}}$$
  * 例如：`2:1` 比例对应逻辑高度 `180f`；`1:1` 比例对应逻辑高度 `360f`。
  * 在 Compose 中，画布容器不再使用固定 `180.dp` 高度，而是通过 `Modifier.aspectRatio(aspectFloat)` 自适应绘制。
* **底图渲染**：
  若 `canvasImageUrl` 不为空，则用 Coil 异步拉取并裁剪渲染为背景；若为空，则加载本地 `fallback_dino.png` Cartoon 卡通图进行兜底。
* **越界物理截断限位公式**：
  当用户把贴纸在 `1:1` 等长画布拉到最底下时，一旦切换到 `2:1` 等短画布，由于高度缩水，贴纸坐标必须进行物理截断，防止发生越界：
  $$x_{\text{new}} = \text{coerceIn}(x_{\text{old}}, 0f, 360f - 56f)$$
  $$y_{\text{new}} = \text{coerceIn}(y_{\text{old}}, 0f, \text{logicalHeight} - 56f)$$
  通过 `LaunchedEffect(canvasAspectRatio)` 在比例变化时自动对所有贴纸位置强制执行截断限位。

### 4. 画布记忆连续性
* 在新建日记时，通过 `LogCanvasDao.getLastUsedLogCanvas()` 智能查询上一次保存的画布 ID 与比例，直接推荐作为新日记的默认画布，提升交互连贯性。
* 在编辑已有日记时，读取对应的 `LogCanvasEntity` 关系，无缝恢复编辑。
