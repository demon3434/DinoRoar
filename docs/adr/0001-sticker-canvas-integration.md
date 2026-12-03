# 0001-手账贴纸背景画布设计与实现计划

本设计方案与架构决策文档旨在为 DinoRoar 手账系统新增多种比例的“背景画布”功能，定义其在双端（Android / Web）的数据库模型设计、数据传输契约、交互动作、自适应渲染算法及坐标越界限制。

---

## 1. 架构决策

### 决策点 1：极致规范化四表关系模型
* **决策结论**：为维持核心日志表 `logs` 的纯粹性并达到工业级实体模型标准，放弃简单的单字段存储方案，采用高度规范化的四表级联结构，明确剥离“系列”、“套件（商品）”与“图片物理实例”的层级关联。
* **物理表定义**：
  * **`canvas_series`（画布系列表）**：管理大类分类。
  * **`canvas_sets`（画布套件表）**：兑换/解锁的商品单元。
  * **`canvas_instances`（画布图片物理实例表）**：记录具体比例图片的实际信息（aspect_ratio, image_url, width, height）。
  * **`log_canvases`（日记画布实例关联表）**：存储 `log_uuid`、`canvas_instance_id`（外键，SET NULL）与 `canvas_aspect_ratio`（非空，默认 `"2:1"`）。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户提出：“我从一开发就觉得每套画布中的不同长宽比的图片，都是一个实例；日记与画布关系表，记录了日记ID与画布实例ID的关系。这可能会引入多个表：画布系列、画布套、画布实例、日记ID与画布实例ID，4张表，更符合工业化标准。”
  > * 字段主键必须是纯独立的、自增的标准整数 ID，**严禁使用拼音或英文等描述性字符串作为主键**。`canvas_sets` 的自增主键 ID 必须以 **`3001`** 起步，`canvas_instances` 的自增主键 ID 必须以 **`4001`** 起步。

---

### 决策点 2：双端数据零转换直传与最终一致性契约
* **决策结论**：API 传输结构（Payload 与 DTO）保持扁平封装，直接提供 `canvas_instance_id` 与 `canvas_aspect_ratio` 两个字段，由两端的底层仓储层（Repository / Service）自适应拼装与写入。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户提出：“移动端本地存储、数据交互接口（API Payload）以及云端数据库字段值，在数据类型 and 序列化内容上**必须 100% 保持最终一致性**。严禁在客户端或服务端接口编写脆弱的‘双向 ID 转换映射转换器’来对冲两端命名差异，必须做到接口数据直传直收。”

---

### 决策点 3：更换画布与删除画布时的贴纸坐标重新计算算法
* **决策结论**：更换画布尺寸时，对超出视野高度的贴纸执行防溢出裁剪，将其坐标强行锁定在新画布的安全可视范围内。
* **核心限位公式**：
  $$\text{logicalHeight} = \frac{360.0f}{\text{aspectRatio}}$$
  $$x_{\text{new}} = \text{coerceIn}(x_{\text{old}}, 0f, 360f - 56f) = \text{coerceIn}(x_{\text{old}}, 0f, 304f)$$
  $$y_{\text{new}} = \text{coerceIn}(y_{\text{old}}, 0f, \text{logicalHeight} - 56f)$$
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户提出：“更换画布，贴纸的坐标重新计算。如果是切换到高度缩水（如 `1:1` 到 `2:1`，逻辑高度由 360 缩减至 180）的画布，贴纸坐标必须向内夹逼截断在 Y 轴的安全边缘，贴纸尺寸固定为 $56 \times 56$，贴纸在 Y 轴的任何像素都绝不能出格。如果是切换到高度更长的画布，原贴纸的物理位置必须保持绝对不变（画面下方允许出现新空白）。”
  > * “如果删除背景，则 `canvas_instance_id` 设为 `NULL`，但保留当前长宽比 `canvas_aspect_ratio` 参数不变，且此时贴纸的坐标不进行任何位移重新计算，容器物理大小维持原样，仅背景换为对应的兜底底图。”

---

### 决策点 4：背景兜底卡通大图的 4 比例自适应渲染
* **决策结论**：在网络同步失败或用户未设置任何背景画布时，加载本地或云端内置预设的 4 张卡通风格兜底背景图。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户提出：“我从一开始就要求做 4 张图，用于 `16:9`、`4:3`、`1:1`、`2:1` 的兜底画布展示。”
  > * “图必须去除所有的恐龙，只保留恐龙生活的环境、山川、湖泊、河流、火山、森林、草地，4张图只要包含这些元素中的某几样即可，不要求4张图完全一样的场景。用以避免和编辑器中动态点选贴好的动态贴纸相重叠。”
  > * 本地及网络兜底图文件存储路径：
  >   * **Android**：[drawable/canvas_fallback_16_9.jpg](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/res/drawable/canvas_fallback_16_9.jpg)、[canvas_fallback_4_3.jpg](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/res/drawable/canvas_fallback_4_3.jpg)、[canvas_fallback_1_1.jpg](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/res/drawable/canvas_fallback_1_1.jpg)、[canvas_fallback_2_1.jpg](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/res/drawable/canvas_fallback_2_1.jpg)
  >   * **Web**：[static/images/canvas_fallback_16_9.jpg](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/images/canvas_fallback_16_9.jpg)、[canvas_fallback_4_3.jpg](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/images/canvas_fallback_4_3.jpg)、[canvas_fallback_1_1.jpg](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/images/canvas_fallback_1_1.jpg)、[canvas_fallback_2_1.jpg](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/images/canvas_fallback_2_1.jpg)
  >   * 并通过 `ContentScale.Crop` / `background-size: cover` 确保无变形缩放。

---

### 决策点 5：双端 UI 交互重构与商城无缝连贯集成
* **决策结论**：重构导航栏，将原有“贴纸商店”拓宽为“手账商城”，分别提供背景画布与贴纸的购买和点选操作。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户提出：“原本的‘装饰手账贴纸’按钮拆分为两个等宽按钮：🖼️ 背景画布 和 🎨 装饰贴纸。”
  > * “从编辑器跳转到已购画布选择器时，右上角必须提供‘主题商城’入口；当用户使用蛋能量兑换解锁新背景画布后，通过物理返回键或关闭按钮退回编辑器时，已购画布列表必须即时更新，无需手动刷新。”
  > * Android 端利用 `Lifecycle.Event.ON_RESUME` 自动发起请求重新拉取以确保最新数据，并支持 Token 免密跳转 Web 商城页。
  > * 数据库物理及 API 顺序：在任何选择、商城预览、已购列表中，各宽高比实例的排列顺序**必须严格遵循：16:9、4:3、1:1、2:1** 进行排序呈现。
  > * 支持首选项连贯性记忆：新创建日记时，通过查询 Room 中上一次保存关联的画布 ID 与比例直接推荐给当前日记，使用户无需每次都重新点选背景。

---

## 2. 验证记录

### 2.1 数据库结构与初始化自适应自愈校验
* **数据库索引与字段热迁移**：
  * 在云端 PostgreSQL / SQLite 数据库升级时，新增的 `ALTER TABLE users ADD COLUMN canvas_inventory` 迁移块已安全放置于 `main.py` 启动逻辑的最前端（`seed_initial_dino_configs` 之前）。
  * 补全了 SQLAlchemy 捕获异常后的 `db.rollback()` 回滚调用，解决多工作进程或热更新时发生的 `sqlite3.OperationalError` 及未决回滚错误。
* **自增 ID 验证**：
  * 新建套件自动分配 ID `3001`，实例物理图片分配 ID `4001`，均符合主键数字自增规范。

### 2.2 物理越界截断测试
* 在 `1:1` 比例画布的逻辑底部（`y = 280f`）贴放一个贴纸，切换至更矮的 `2:1` 画布（逻辑高度 180f），贴纸 Y 坐标瞬间通过 `coerceIn` 夹逼限位截断在 `124f`，绝无任何像素溢出底边。

### 2.3 双端编译与运行结果
* **Android 客户端**：通过 `.\gradlew.bat assembleRelease` 顺利完成代码混淆与打包，在搭载 4 张专属兜底 Jpeg 资源后完美编译成功，输出：[app-release.apk](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/build/outputs/apk/release/app-release.apk)。
* **194 服务端**：完成最新 backend 代码更新，重启完毕，本地容器全部正常存活启动，已上线支持 4 画布比例。
