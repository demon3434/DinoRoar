# Spec: 商城菜单页面排版与画布商城数据有效性规范

## 1. 手账商城菜单页面规范 (Handcraft Shop Menu Screen)

### 1.1 页面垂直布局与元素精简
* **R-SHOPMENU-01**：商城菜单页面根容器必须使用顶部对齐（`verticalArrangement = Arrangement.Top`），禁止使用居中布局（`Arrangement.Center`）。
* **R-SHOPMENU-02**：商城菜单页面中不得包含“🛍️ 欢迎光临手账商城”及其副标题文案元素。
* **R-SHOPMENU-03**：活动特惠 Banner（若存在）、贴纸商城卡片、画布商城卡片在页面顶部自上而下紧凑排布，保持各卡片间距协调（16dp~20dp）。

---

## 2. 画布商城数据有效性与过滤规范 (Canvas Exchange Screen)

### 2.1 云端数据同步与缓存一致性
* **R-CANVAS-01**：在从网络成功拉取最新画布配置时，必须先清空本地 SQLite Room 缓存中的 `canvas_series`、`canvas_sets` 和 `canvas_instances` 表，再全量写入最新数据，严禁产生已下架/已停用画布的孤儿缓存数据。
* **R-CANVAS-02**：若网络同步失败，必须安全捕获异常并降级读取本地现有缓存，保证离线状态下的基础展示可用性。

### 2.2 UI 渲染层防御性过滤
* **R-CANVAS-03**：画布商城中仅展示 `isActive == true` 且 `isDeleted == false` 的画布套件。
* **R-CANVAS-04**：若某画布套件下不存在任何有效（`isActive == true && isDeleted == false`）的宽高比物理图片实例，则该套件严禁展示在商城列表中。
* **R-CANVAS-05**：若某系列下不存在任何有效的画布套件，该系列在左侧分类导航栏和右侧内容区均自动隐藏，不得展示空系列。
