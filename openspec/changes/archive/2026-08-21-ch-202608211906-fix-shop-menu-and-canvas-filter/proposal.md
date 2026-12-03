# Proposal: 商城菜单页面靠顶排版精简与画布商城停用商品过滤修复

## 1. 业务背景与问题定义 (Why)

在 Android 端商城功能体验与实机测试中，发现以下问题：
1. **手账商城菜单页面布局与冗余元素问题**：
   - 商城菜单主页面（`HandcraftShopMenuScreen.kt`）当前采用纵向居中布局（`verticalArrangement = Arrangement.Center`），在主流长屏手机上导致页面内容整体偏下，顶部产生大面积无意义留白。
   - 页面顶部包含“🛍️ 欢迎光临手账商城”和“积攒写日记奖励的蛋能量，在这里兑换各种装扮吧”文本元素，占用过多垂直空间，需要精简移除，并将剩余的活动特惠 Banner、贴纸商城卡片、画布商城卡片整体向上靠拢排布。
2. **画布商城已停用画布依然出现在商城的问题**：
   - 当云端后台将某个背景画布套件标记为停用（`is_active = false`）或删除后，云端 `/api/canvases/config` 接口不再返回该画布数据。
   - Android 端的 `CanvasExchangeScreen.kt` 在拉取配置时直接使用 `insertOrUpdateAll`，缺少先清空本地旧缓存（`deleteAll`）的逻辑，导致本地 SQLite Room 数据库中原有的历史记录（`isActive = 1, isDeleted = 0`）永远无法被清除或覆盖。
   - 本地 Room 查询 `getAllActiveSetsFlow()` 依然能够读取出该已下架/停用的套件，导致画布商城中依然展示已停用的画布。
   - 此外，UI 渲染层（`visibleSeriesList` 与 `setsInSeries`）缺少对套件有效性及有效图片实例（`instances`）的防御性过滤。

---

## 2. 核心功能与变更范围 (What)

### (1) 手账商城菜单页面布局重构 (`HandcraftShopMenuScreen.kt`)
- 移除红框中的“🛍️ 欢迎光临手账商城”标题与副标题文案。
- 将根容器 `Column` 的 `verticalArrangement = Arrangement.Center` 修改为顶部靠拢排列（`Arrangement.Top`），并配置合适的顶部间距（`Spacer` 或 `padding`），使节日促销 Banner、贴纸商城卡片、画布商城卡片整体靠上自然排布。

### (2) 画布商城停用商品过滤与脏数据清理 (`CanvasExchangeScreen.kt`)
- **全量同步覆盖机制**：
  - 在 `CanvasExchangeScreen.kt` 从云端 `/api/canvases/config` 同步全量背景配置成功后，在写入 Room 之前先调用 `canvasSeriesDao.deleteAll()`、`canvasSetDao.deleteAll()`、`canvasInstanceDao.deleteAll()` 清空本地旧缓存，保证与云端最新配置 100% 最终一致，彻底杜绝历史孤儿数据残留。
- **UI 渲染层防御性过滤**：
  - `visibleSeriesList`：严格过滤并只展示包含至少一个有效且未删除画布套件（`isActive && !isDeleted`）的系列，隐藏空分类。
  - `setsInSeries`：严格校验套件的 `isActive && !isDeleted`，且确保其下属包含至少一个有效物理图片实例（`instances`）。

---

## 3. 边界条件与技术指标 (Edge Cases & Requirements)

1. **断网/离线兼容性**：
   - 若网络同步失败，捕获异常并不清空本地已有的缓存数据，保证离线状态下的基础展示可用性。
2. **多屏幕尺寸适配**：
   - 商城菜单页面在不同屏幕比例下均能靠上对齐，卡片高度与边距紧凑美观。
3. **架构与行数规范**：
   - 修改的文件严格遵守单个 Kotlin 文件不超过 500 行规范。
   - 无新增未经管理的日志输出。
