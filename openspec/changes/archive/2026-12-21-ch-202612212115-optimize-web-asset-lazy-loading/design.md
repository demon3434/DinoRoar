# Design

## Context

现状与根因详见 [proposal.md](./proposal.md)。关键现状约束：

- 管理端 `StickerListView.vue`（415 行）、`CanvasListView.vue`（451 行）在 `onMounted` 里 `Promise.all([合集列表, /config?for_admin=true])`，持有全量 `seriesList`，并被 `useCollectionDrilldown`、`CollectionFolderGrid`、`SeriesEditModal`、`StickerAddSeriesModal`、`CanvasSeriesModal`、`useZipExportImport` 共同消费（用途：过滤有系列的合集、穿透搜索、整合集导出展开、计算顺位默认值）。
- `GET /api/admin/collections` 已带 4 个计数字段，足以渲染合集墙。
- 后端为单进程 uvicorn + SQLite(WAL)，部署于玩客云等弱主机；Python 3.11 内置 SQLite ≥ 3.37，支持窗口函数（仍以单测实测）。
- 临界文件行数（需拆分，否则违反 500 行规范）：`services/system_init.py` 498、`routers/admin_stickers.py` 479、`services/collections/crud.py` 467、`CanvasSetDetailCard.vue` 477、`CanvasListView.vue` 451。

## Goals / Non-Goals

**Goals:**
- 管理端两页与孩子端两页的首屏时间与资产总量解耦（合集墙 < 数百毫秒出卡）。
- 写操作只做局部刷新；跨路由切换命中短缓存。
- 所有新增接口与参数向后兼容，旧版 Android 不受影响。

**Non-Goals:**
- 不引入外部缓存 / 数据库迁移工具；不改 Android；不改业务语义（三层启用态、策略 B、计价）。
- 不把 `/config` 拆成分页协议（保留原接口供 Android 与促销页兜底）。

## Decisions

### D1：三层按需加载（而非“后台静默预拉全量”）

```
改造前：                                   改造后：
进页面 → loading 全屏                       进页面
  ├ GET collections (慢，全表ORM)             └ GET admin/collections (SQL聚合, ms级) → 立即渲染第1层
  └ GET config?for_admin (全量JSON)         点进合集
  等两者 → 才渲染合集卡片                     └ GET series-summary?collection_id=X (<=几十系列+Top4预览)
                                            点开系列弹窗
                                              └ GET series/{id}/detail (单系列)
```

备选“先出合集、后台静默预拉全量”：实现简单，但资产继续增长时全量包仍越来越重，且每次写操作仍要重拉，故不采用。

### D2：合集计数改纯 SQL 聚合，拆分到 `services/collections/query.py`

- admin 分支：对 `sticker_series`/`canvas_series` 按 `collection_id` `COUNT`，对 `sticker_configs`/`canvas_sets` 经系列 `JOIN` 后按 `collection_id` `COUNT`（均过滤 `is_deleted=0`），合并为字典后与合集行拼装；不再查询 `canvas_instances`。
- C 端分支：保留“三层有效启用 + 画布须有启用实例”语义，改为带条件的聚合查询（`asset_type` 指定时跳过无关品类的查询）；`include_owned_inactive` 与持有库存逻辑保持原语义。已登录时计算 `owned_*_count`：以用户库存 ID 集合与“当前有效在售”资产集合求交，按合集计数。
- `crud.py` 通过 `from .query import list_collections` 重导出，`collections/__init__.py` 导出不变，调用方零改动。
- 促销命中 `has_active_promo` 仅 C 端且存在生效促销时才取 `ShopItem`，维持原逻辑（可后续优化，不在本次必需范围）。

### D3：管理端只读查询独立成文件，避免撑爆既有路由

- 新增 `routers/admin_asset_queries.py`（4 个只读路由 + 参数校验 + `get_current_admin`）与 `services/admin_asset_query.py`（摘要 / 详情 / 搜索）。`admin_stickers.py`（479 行）、`admin_canvases.py`（327 行）仅做 `async def → def` 的就地修改，不新增逻辑。
- 路由注册注意：`/admin/series-summary` 为固定路径，须注册在含 `/{series_id}` 的动态路由之前或使用不冲突的前缀；`/admin/series/{series_id}/detail` 为三段路径，与既有 `/admin/series/{series_id}` 无冲突，但仍在 `main.py` 中于旧路由之前 `include_router`，并以单测覆盖路径冲突。
- Top-4 预览：`ROW_NUMBER() OVER (PARTITION BY series_id ORDER BY sort_order, id)` 取 `rn<=4`；画布预览再按 `16:9→4:3→1:1→2:1` 优先序在应用层从该套件已取的实例中择一（仅对 4 个套件的实例做一次 `IN` 查询）。
- 穿透搜索：`q` 以 `LIKE`（转义 `%`/`_`）匹配合集名、系列名、子项名，去重后返回命中系列，并限制最多 200 条防极端输入。

### D4：导出与 C 端过滤向后兼容

- `StickerExportPayload` / `CanvasExportPayload` 新增 `collection_ids: Optional[List[int]]`；路由层优先级：`series_ids`（并集）`collection_ids`（展开）→ 皆无则全量（保持原行为）。展开逻辑放服务层以便单测。
- `/config` 新增可选 `collection_id`，仅在 SQL 查询 `series_query.filter(collection_id==X)` 层面过滤，其余可见性逻辑不变。

### D5：同步路由 `def` 化

仅对内部无 `await` 的路由改为 `def`（FastAPI 自动线程池）。含 `await file.read()` 的上传路由保持 `async def`。`get_current_admin` / `get_optional_current_user` 依赖保持原样。SQLite 为 WAL + `check_same_thread=False`，线程池并发安全；`get_db` 每请求独立 Session。

### D6：索引补齐

在 `system_init.run_database_migrations_and_indexes` 中新增 4 条 `CREATE INDEX IF NOT EXISTS`。因 `system_init.py` 已 498 行，同时将既有 8 条重复 `db.execute(text(...))` 改为模块常量 `INDEX_DDL_STATEMENTS` 列表循环执行，行数不升反降；`models.py` 同步在 `__table_args__` 声明对应 `Index`，保证新库建表一致。

### D7：管理端缓存与失效（`stores/assetAdminCache.ts`）

- 使用 `shallowRef`/`Map` 分桶：`collections`、`seriesByCollection[assetKind][collectionId]`、`detailBySeries[assetKind][seriesId]`、`searchResult`（不缓存）。TTL 60 秒 + 路由回访“先显示缓存、静默校准”。
- 失效矩阵：

| 操作 | 失效键 |
| --- | --- |
| 新建 / 删除 / 编辑（含改名、调序）系列 | 所属合集系列摘要、`collections` 计数（跨合集迁移则源 + 目标合集） |
| 系列启停 | 所属合集系列摘要 + 该系列详情 |
| 单品（贴纸 / 画布套件）增删改、启停、排序、上传实例 | 该系列详情、所属合集系列摘要预览、`collections` 计数 |
| ZIP 导入 | 全部缓存 |
| 合集管理页增删改 / 启停 / 排序 | `collections`（及整个桶，因停用影响展示） |

- 请求序号 `requestSeq`：每类请求（合集系列、详情、搜索）递增序号，响应落地前比对，丢弃过期响应。

### D8：前端改造边界与行数预算

| 文件 | 现状 | 方案 | 预期 |
| --- | --- | --- | --- |
| `api/assetAdmin.ts`（新） | — | 摘要 / 详情 / 导出 API 封装与类型 | ≤ 140 |
| `stores/assetAdminCache.ts`（新） | — | 缓存、失效、`requestSeq` | ≤ 260 |
| `composables/useCollectionDrilldown.ts` | 177 | 数据源改为缓存 store；搜索改防抖服务端穿透 | ≤ 260 |
| `StickerListView.vue` | 415 | 去全量 `seriesList`，按层加载 | < 400 |
| `CanvasListView.vue` | 451 | 同上 | < 440 |
| `CollectionFolderGrid.vue` | 114 | 去 `allSeries`，直接用合集计数；导出整合集发 `collection_ids` | ≤ 110 |
| `SeriesEditModal.vue` / `StickerAddSeriesModal.vue` / `CanvasSeriesModal.vue` | 192/122/135 | 去 `allSeries` 依赖，顺位默认取“合集系列数 + 1”，服务端兜底 | 各略降 |
| `CanvasSeriesCard.vue` / `CanvasSetDetailCard.vue` | 161/477 | 接入 `buildCanvasThumbUrl`（`utils/canvasRatios.ts` 扩展）与 `loading="lazy"`、一次性回退；Detail 卡片仅最小增量 | ≤ 495 |
| `PromotionListView.vue` / `PromotionFormModal.vue` / `PromotionTargetPicker.vue` / `PromotionTable.vue` | — | 改用 `series-summary`（无 `q`/合集即全量摘要）获取系列名与封面预览 | 不增 |

注意 `CanvasSetDetailCard.vue` 临界：仅新增缩略图 URL 计算与回退，优先把回退逻辑放入 `utils/canvasRatios.ts`，如仍超限则把 `<style scoped>` 中的比例按钮样式迁入独立样式文件。

### D9：孩子端 Web

- `collection_mall.js`（310 行）：`setData` 拆为 `setCollections`（封面墙）与 `setSeriesForCollection`；新增 `options.loadCollectionSeries(collectionId)` 钩子与 `requestSeq` 竞态守卫；封面墙进度改读 `owned_*_count` 与合集 `*_count`。
- `stickers.js` / `canvases.js`：首屏 `Promise.all([inventory, collections])`；下钻时 `fetch(/config?collection_id=X)` 并缓存于 `Map`；兑换成功后更新 `inventoryMap` / 库存并刷新当前专场与对应合集 `owned_*_count`。
- 模板 `stickers.html` / `canvases.html` 静态资源版本号升至 `20261221` 以破缓存。

## Risks / Trade-offs

- [SQL 聚合与原逐项统计口径不一致] → 为 admin/C 端各写“聚合结果 = 旧逐项统计结果”的对照单测（含软删除、停用、无实例画布、策略 B 场景）。
- [窗口函数在老 SQLite 上不可用] → 启动自检 `sqlite_version`；单测实测；不可用时降级为按系列循环 `LIMIT 4`（仅 admin 摘要路径，系列数有限）。
- [路由 `def` 化后线程池并发写冲突] → 仅改只读与已有短事务路由；`busy_timeout=5000` 与 WAL 已兜底。
- [缓存导致管理端短暂读到旧数据] → 写操作精准失效 + 60 秒 TTL + 回访静默校准；ZIP 导入、合集管理变更全量失效。
- [孩子端 `owned_*_count` 与专场内实际拥有不一致（如已购停用资产）] → 口径仅统计“当前有效在售且已拥有”，与封面墙“收集进度 X / Y”分母（在售总数）一致；单测覆盖。
- [临界文件超 500 行] → 见 D6、D8 拆分边界，任务清单含全仓 500 行扫描。

## Migration Plan

1. 先部署后端（新增接口与参数全部可选，旧前端 / 旧 Android 无感）；启动时自动补索引。
2. 再部署前端构建产物与孩子端静态资源（模板版本号变更自动破缓存）。
3. 回滚：回退镜像即可，无数据结构变更（仅新增索引，保留无害）。
4. 按规范先部署 186 测试服验证，用户明确指示后才发布玩客云。

