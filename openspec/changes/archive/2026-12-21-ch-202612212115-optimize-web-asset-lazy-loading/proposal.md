# Proposal

## Why

随着《新仙剑奇侠传》《仙剑奇侠传二》素材包扩充（1,700+ 贴纸、数百套多比例画布），Web 管理端「贴纸管理」「画布管理」进入页面后需转圈等待数秒才能看到「主题合集」卡片；孩子端 Web 贴纸商城 / 画布商城的封面墙同样存在首屏阻塞。经代码审查，根因为 4 个相互放大的瓶颈：

1. **前端首屏强阻塞全量数据**：`StickerListView.vue` / `CanvasListView.vue` 在 `onMounted` 中 `Promise.all([合集列表, /config?for_admin=true 全量资产树])`，并用单一 `loading` 遮挡合集卡片；而合集卡片所需的系列数与资产数在 `GET /api/admin/collections` 中已自带。每次单条增删改、排序还会触发全量重拉 + 全屏转圈，且切换路由无任何缓存。
2. **合集统计接口全表 ORM 实例化**：`list_collections(for_admin=True)` 把 `sticker_series`、`canvas_series`、`sticker_configs`、`canvas_sets` 整表加载为 ORM 对象仅做 `len()`，并多扫一次 admin 分支根本用不到的 `canvas_instances DISTINCT`。
3. **同步 ORM 阻塞事件循环且缺索引**：只读热路径路由声明为 `async def` 却直接调用同步 SQLAlchemy，单进程 uvicorn 下并发请求被迫串行；`sticker_configs.series_id`、`canvas_sets.series_id`、`canvas_instances.canvas_set_id`、`shop_items(item_type, target_id)` 缺少索引。
4. **图片与促销页加载冗余**：管理端画布卡片直接拉取 1440px 原图（后端已具备 `/api/canvases/instances/{id}/thumb` 缩略图能力但管理端未接入），列表 `<img>` 无 `loading="lazy"`；促销页同样全量拉取完整资产树。孩子端 Web `/stickers` 与 `/canvases` 首屏亦被全量 `/config` 阻塞。

## What Changes

- **后端 SQL 聚合、索引补齐与路由解阻塞**：
  - `list_collections` 拆分为独立 `services/collections/query.py`；`for_admin=True` 改为纯 SQL `GROUP BY` 聚合，零全表 ORM 实例化，移除无用 `canvas_instances` 扫描；C 端模式按 `asset_type` 剪枝无关品类，并在登录态下直接返回 `owned_sticker_count` / `owned_canvas_set_count`（向后兼容，默认 `0`）。
  - 启动迁移幂等补齐 4 条索引；贴纸 / 画布 / 合集的只读与 CRUD 路由由 `async def` 改为 `def`，由 FastAPI 投递线程池，释放事件循环。
- **管理端三层按需查询接口**（均 `Depends(get_current_admin)`，新增路由文件 `routers/admin_asset_queries.py`）：
  - `GET /api/stickers/admin/series-summary`、`GET /api/canvases/admin/series-summary`：支持 `collection_id` 单合集与 `q` 跨合集穿透搜索，返回系列基础信息、子项数量与前 4 个预览（画布返回首选比例缩略图所需字段与 `has_builtin_set`），预览由 SQL 窗口函数限量获取。
  - `GET /api/stickers/admin/series/{series_id}/detail`、`GET /api/canvases/admin/series/{series_id}/detail`：仅加载单个系列的完整贴纸 / 画布套件。
  - 导出接口 `StickerExportPayload` / `CanvasExportPayload` 向后兼容新增 `collection_ids`，由服务端展开为系列 ID，消除整合集导出对前端全量列表的依赖。
  - C 端 `/api/stickers/config`、`/api/canvases/config` 向后兼容新增可选 `collection_id` 过滤。
- **Vue 3 管理端三层懒加载、短缓存与画布缩略图**：
  - 新增 `api/assetAdmin.ts` 与 Pinia `stores/assetAdminCache.ts`（`shallowRef` 分桶缓存合集、各合集系列摘要、单系列详情，写操作精准失效）；`StickerListView` / `CanvasListView` 首屏仅拉合集即渲染卡片，进入合集才加载该合集系列，开系列弹窗才加载详情，搜索 250ms 防抖并以递增序号防竞态；单条增删改只局部刷新，不再全屏转圈。
  - 管理端画布 `CanvasSeriesCard`（`w=360`）与 `CanvasSetDetailCard`（`w=540`）接入既有缩略图接口并一次性 `@error` 回退原图，Lightbox 仍使用 1440px 原图；所有资产列表 `<img>` 补齐 `loading="lazy" decoding="async"`。
  - 新建系列 / 编辑系列弹窗不再依赖全量系列列表预填顺位；「主题合集管理」与「商城优惠活动」页联动缓存失效 / 切换轻量接口。
- **孩子端 Web 商城封面墙秒开**：`/stickers` 与 `/canvases` 首屏仅请求 `/api/collections?asset_type=...` 与库存接口，借助 `owned_*_count` 秒绘封面墙（含进度条、搜索、「未拥有」过滤）；点击合集下钻时按 `collection_id` 懒加载并页内缓存，兑换成功后本地同步更新拥有状态与封面墙进度。

### Non-Goals

- 不修改 Android 客户端与 Room 版本；现有 `/api/collections`、`/api/stickers/config`、`/api/canvases/config` 保持 100% 向后兼容。本变更不新增或改动任何 Android 文本输入框，无需接入语音灵动岛。
- 不改变贴纸原画质动图直出策略，不引入 Redis 等外部缓存，不改动三层有效启用态、策略 B 保权、促销计价与蛋能量结算语义。

## Capabilities

### New Capabilities

<!-- 无新增独立能力域，全部归入既有规格域 -->

### Modified Capabilities

- `asset-collections`: 合集统计改纯 SQL 聚合；C 端合集查询按品类剪枝并返回用户已拥有数量。
- `sticker-exchange-and-management`: 贴纸管理端三层按需加载接口、整合集导出、C 端 `collection_id` 过滤，以及管理端首屏秒开 / 短缓存 / 局部刷新要求。
- `sticker-background-canvas`: 画布管理端三层按需加载接口、整合集导出、C 端 `collection_id` 过滤，管理端缩略图接入与局部刷新要求。
- `child-web-portal`: 孩子端 Web 贴纸 / 画布商城封面墙首屏零全量阻塞与合集按需懒加载。
- `database-performance-and-migration`: 资产域补齐索引与同步只读路由免阻塞事件循环。

## Impact

- **Backend**：`services/collections/{query.py(新增),crud.py,__init__.py}`、`services/admin_asset_query.py`（新增）、`routers/admin_asset_queries.py`（新增）、`routers/{stickers,canvases,admin_stickers,admin_canvases,admin_collections,collections,admin_stickers_io,admin_canvases_io}.py`、`services/{system_init.py,stickers/crud.py,canvases_service.py}`、`schemas/assets.py`、`main.py` 及对应 `pytest`。
- **Vue 3 管理端**：`api/assetAdmin.ts`、`stores/assetAdminCache.ts`（新增）、`views/{stickers,canvases,collections,promotions}/**`、`composables/useCollectionDrilldown.ts`、`components/common/{CollectionFolderGrid,SeriesEditModal}.vue`、`utils/canvasRatios.ts`。
- **孩子端 Web**：`static/js/{stickers,canvases}.js`、`static/js/shared/collection_mall.js`、`templates/{stickers,canvases}.html`（缓存版本号）。
- **文档**：`docs/reusable_modules_guide.md` 同步登记新增模块；本变更不涉及 Android，无需新增 `docs/android/` 文档。
- **API 兼容**：全部为新增接口与可选参数 / 新增响应字段，无破坏性变更。

