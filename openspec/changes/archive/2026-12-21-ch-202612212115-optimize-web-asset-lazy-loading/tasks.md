# Tasks

## 1. 数据库索引与同步路由解阻塞

- [x] 1.1 `system_init.py` 将既有索引语句收敛为模块常量 `INDEX_DDL_STATEMENTS` 循环执行，并新增 4 条资产域索引；`models.py` 同步声明对应 `Index`。验证：`test_asset_indexes_idempotent_and_used` 通过；`system_init.py` 行数 497 ≤ 498。
- [x] 1.2 将 `stickers.py`、`canvases.py`、`admin_stickers.py`、`admin_canvases.py`、`admin_collections.py`、`collections.py` 及导出路由中内部无 `await` 的路由由 `async def` 改为 `def`（含 `await file.read()` 的上传路由保持不变）。验证：既有相关 `pytest` 全部通过，并发请求冒烟测试通过。

## 2. 主题合集 SQL 聚合与 C 端已拥有数量

- [x] 2.1 新建 `services/collections/query.py`，迁入并重写 `list_collections`：admin 分支纯 SQL 聚合（不实例化资产 ORM、不查 `canvas_instances`），C 端分支按 `asset_type` 剪枝；`crud.py` 与 `collections/__init__.py` 重导出保持调用方零改动。验证：`test_admin_collections_sql_aggregation_matches_exact_counts` 与 `test_asset_collections.py` 全部通过；`crud.py` 降至 228 行。
- [x] 2.2 `AssetCollectionResponse` 新增 `owned_sticker_count`、`owned_canvas_set_count`（默认 `0`），C 端已登录时计算“当前有效在售且已持有”数量。验证：`test_client_collections_pruning_and_owned_counts` 通过。
- [x] 2.3 同步更新 `docs/reusable_modules_guide.md` 登记 `collections/query.py`。验证：已登记相对路径与导出符号。

## 3. 管理端三层按需查询接口与整合集导出

- [x] 3.1 在 `schemas/assets.py` 新增摘要 / 详情响应模型，`StickerExportPayload`、`CanvasExportPayload` 新增 `collection_ids`，并经 `schemas/__init__.py` 导出。验证：`pytest` 校验通过。
- [x] 3.2 新建 `services/admin_asset_query.py` 与 `services/admin_canvas_query.py`（贴纸与画布摘要：窗口函数 Top-4 预览、`collection_id` 与 `q` 搜索含 `LIKE` 转义与 200 条上限、`has_builtin_set`、单系列详情）。验证：`test_admin_series_summary_search_and_detail_endpoints` 通过。
- [x] 3.3 新建 `routers/admin_asset_queries.py` 并在 `main.py` 注册（置于既有动态路由之前），全部使用 `Depends(get_current_admin)`。验证：鉴权 403、路径无冲突及旧接口兼容全部通过。
- [x] 3.4 导出路由支持 `collection_ids` 展开（与 `series_ids` 并集，皆无则全量保持原行为）；`/api/stickers/config` 与 `/api/canvases/config` 新增可选 `collection_id`。验证：`test_export_collection_ids_and_config_collection_filter` 通过。
- [x] 3.5 全仓 500 行扫描新增 / 改动后端文件并同步登记 `docs/reusable_modules_guide.md`（`admin_asset_query.py`、`admin_canvas_query.py`、`admin_asset_queries.py`）。验证：全部 ≤ 500 行。

## 4. Vue 3 管理端三层懒加载、缓存与缩略图

- [x] 4.1 新建 `api/assetAdmin.ts` 与 `stores/assetAdminCache.ts`（分桶缓存、TTL 60s、`requestSeq`、按失效矩阵精准失效），并抽离共用 `composables/useAssetAdminLoader.ts`。验证：`npm run build` 零错误；文件均 ≤ 500 行。
- [x] 4.2 改造 `useCollectionDrilldown.ts`、`CollectionFolderGrid.vue`、`useZipExportImport.ts`：去除对全量 `seriesList` 的依赖，搜索改 250ms 防抖服务端穿透，整合集导出发送 `collection_ids`。验证：`npm run build` 通过；`allSeries` 引用为零。
- [x] 4.3 改造 `StickerListView.vue`、`StickerSeriesCard.vue`、`StickerDetailModal.vue`、`StickerAddSeriesModal.vue`、`SeriesEditModal.vue`：首屏仅拉合集，进入合集加载系列摘要，弹窗加载单系列详情，写操作局部刷新无全屏遮罩。验证：`StickerListView.vue` 413 行且 `npm run build` 通过。
- [x] 4.4 改造 `CanvasListView.vue`、`CanvasSeriesModal.vue`、`CanvasDetailModal.vue`、`CanvasSetModal.vue`、`CanvasUploadCropModal.vue`，上传覆盖图片后精准失效缓存并保留局部破缓存版本号。验证：`CanvasListView.vue` 434 行且 `npm run build` 通过。
- [x] 4.5 `utils/canvasRatios.ts` 新增 `buildCanvasThumbUrl` 与 `handleCanvasThumbError`；`CanvasSeriesCard.vue`（`w=360`）、`CanvasSetDetailCard.vue`（`w=540`，含毛玻璃衬底图）接入缩略图；资产列表 `<img>` 补 `loading="lazy" decoding="async"`；Lightbox 保持原图。验证：`CanvasSetDetailCard.vue` 495 行且构建通过。
- [x] 4.6 「主题合集管理」写操作联动缓存失效；「商城优惠活动」页（`PromotionListView`、`PromotionFormModal`、`PromotionTargetPicker`）改用 `series-summary` 获取系列名与封面。验证：`frontend/src` 内无 `for_admin=true` 残留。
- [x] 4.7 同步更新 `docs/reusable_modules_guide.md`；运行 `npm run build` 并做前端 500 行扫描。验证：构建零错误且无超限文件。

## 5. 孩子端 Web 商城封面墙秒开

- [x] 5.1 改造 `static/js/shared/collection_mall.js`：封面墙使用合集聚合与 `owned_*_count`，新增按合集懒加载钩子与 `requestSeq` 竞态守卫，失败不写空缓存，兑换后本地更新进度。验证：`node --check` 通过；378 行。
- [x] 5.2 改造 `stickers.js`、`canvases.js`：首屏仅请求合集与库存，下钻时请求 `/config?collection_id=X` 并页内缓存，兑换成功后同步拥有状态；`stickers.html`、`canvases.html` 资源版本号升至 `20261221`。验证：`node --check` 通过；`stickers.js` 190 行、`canvases.js` 299 行。
- [x] 5.3 更新 `docs/reusable_modules_guide.md` 中 `collection_mall.js` 说明。验证：文档与代码导出一致。

## 6. 全链路验证与收尾

- [x] 6.1 运行后端全量 `pytest`，83 passed、0 failed。
- [x] 6.2 构造 1,700+ 贴纸与 300+ 画布套测试数据实测：`collections=1343B (42.8ms)` | `sticker_summary=12622B (34.5ms)` | `sticker_full_config=489678B (128.0ms)`，首屏体积下降 99.7%（约 365 倍）。
- [x] 6.3 全仓三端 500 行扫描与零死代码检索（`allSeries` / `for_admin=true` 残留为零，所有改动文件 ≤ 500 行）。
- [x] 6.4 部署 186 测试服、多架构镜像双标签推送阿里云并部署玩客云验收；顺带修复 2 处管理端 UI 瑕疵（贴纸详情弹窗亮色主题滚动条自适应与视口高度、主题合集卡片数量徽章统一占两行等宽对齐）并放宽玩客云健康检查轮询至 60s。验证：新产物 `index-DZUNSY5b.js` / `index-BYQIFLKq.css`，多架构双标签 digest `sha256:2c9d344daea5e0ca3b685520fd3e0a22ab36b20cccfc3609e50f2a9c904a3661`，186（`192.168.7.186:8081`）与玩客云（`192.168.7.52:8080`）均 healthy 且接口/资源哈希/`?v=20261221` 验收通过，玩客云 `/` 54%（3.2G 可用）、`/mnt/usb` 1%（207G 可用）。

## Workflow follow-up

- 验收通过后执行变更归档（`/opsx:archive`）。
