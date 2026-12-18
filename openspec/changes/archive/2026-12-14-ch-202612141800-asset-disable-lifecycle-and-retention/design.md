# Design

## Context

本次变更面向全栈（Backend FastAPI + Vue 3 管理端 + 孩子端 Web + Android 客户端）治理已停用贴纸与背景画布的生命周期边界（问题背景详见 [proposal.md](proposal.md)）。
核心矛盾在于现有代码将「商城在售目录」、「个人背包可用目录」和「存量日记历史只读渲染字典」耦合在同一套查询和本地缓存表中，导致停用系列/单品时在购买拦截、新日记选用保权（策略 B）、存量编辑防覆盖及存量详情渲染上相互冲突。

## Goals / Non-Goals

**Goals:**
- 全栈确立并落地**策略 B（停售不停用 / 老用户已购保权）**，包括对内置默认画布 `3001（森林家园）` 消除一切无条件硬编码发放。
- 彻底拆分「在售配置读取」、「选择器已购保权读取」与「历史日记只读渲染」三条通道，根除 Android 存量画布蒸发与 `3001` 污染问题。
- 补齐管理端单张贴纸启停接口与交互，统一将 Web 管理端画布套件与贴纸的停用按钮图标替换为禁止符号 `🚫` + 绿色恢复启用图标。
- 保证 Room v17 → v18 无损平滑迁移，升级 Android 客户端至 `v1.3.0`（`versionCode = 30`）并构建签名 Release APK。

**Non-Goals:**
- 不为未升级的旧版 Android APK 保留未过滤停用项的 `/api/stickers/config` 兼容漏洞（客户端与服务端同步升级）。
- 不新增独立后台“单比例画布实例启停”UI 入口（服务端及本地筛选继续兼容实例级 `is_active`）。
- 不修改或推送 `stt` 微服务及阿里云远端镜像（仅按需本地部署至 186 测试服）。

## Decisions

### Decision 1：资产有效在售态公式与 `ShopItem` 双向联动
- **公式**：任何贴纸或画布套的商城有效在售态定义为：
  - `effective_active = series.is_active and (not series.is_deleted) and asset.is_active and (not asset.is_deleted)`
- **联动机制**：
  - 在 `services/shop/items.py` 提供 `compute_effective_asset_active`、`sync_series_shop_items_active`、`is_sticker_purchasable`、`is_canvas_set_purchasable`。
  - 管理员启停系列时，逐项重算该系列下未删除资产的 `ShopItem.is_active = bool(series.is_active and asset.is_active)`，确保重新启用系列时原先单独停用的子项保持停用态。
  - 编辑或 ZIP 合并导入已有贴纸/画布套时，均显式按上述联合布尔值同步 `ShopItem.is_active`，禁止默认置 `True`。
  - 在 `migrate_shop_items()` 启动迁移中同步校准已有商品的 `is_active`，自愈历史偏差。
- **结算运行时校验**：`/api/shop/exchange`、`/api/stickers/exchange`、`/api/canvases/exchange` 均实时调用 `is_sticker_purchasable` / `is_canvas_set_purchasable`，在服务端彻底封死任何停用资产的新购绕过路径。

### Decision 2：后端配置读取的三层职责分离
1. **商城在售配置**（默认行为）：
   - `GET /api/stickers/config`（`for_admin=false, include_owned_inactive=false`）仅返回 `StickerSeries.is_active == True` 且 `StickerConfig.is_active == True` 的非空系列与贴纸。
   - `GET /api/canvases/config`（`for_admin=false, include_owned_inactive=false`）维持三层 `is_active == True` 过滤。
   - `GET /api/shop/items`（`admin_view=false`）严格校验父系列及子资产均启用，且画布套存在至少 1 个启用实例。
2. **选择器已购保权配置（策略 B）**：
   - `GET /api/stickers/config?include_owned_inactive=true` 与 `GET /api/canvases/config?include_owned_inactive=true` 在用户登录态下，返回 `(在售资产) ∪ (用户背包中真实拥有的已停用资产)`；响应保留真实的 `is_active` 标志（停用系列或其下停用子项），供 Android 选择器精确区分展示「已停售」标签并禁止商城展示。
3. **存量日记历史只读渲染字典**：
   - **画布**：继续由 `LogResponse.canvas_image_url`（`populate_log_canvas_details` 不滤 `is_active`）随日志内联下发。
   - **贴纸**：新增 `GET /api/stickers/render-map`，按 `id` 升序返回全部贴纸的轻量字典 `[{id, name, image_url, is_active, is_deleted}]`（含已停用与已软删除记录，专供三端日记列表/详情与编辑托盘回显查询图片 URL）。

### Decision 3：Android 端 Room v17 → v18 快照与 `3001` 去污染
- **消除 `canvas_instances` 双重职责冲突**：
  - `LogCanvasEntity` 新增 `canvas_image_url: String?` 列（Room `version = 18` + `MIGRATION_17_18` 回填旧库已有匹配 URL）。
  - `DiaryLogSyncer.persistServerLog()` 直接将 `serverLog.canvas_image_url` 写入 `LogCanvasEntity.canvasImageUrl`，**彻底删除** `resolveCanvasInstanceUpsert()` 及向 `canvas_instances` 伪造 `canvasSetId = 3001` 的补丁代码。
  - `LogCanvasDao.getCanvasImageUrlFlow(logUuid)` 优先返回 `NULLIF(lc.canvas_image_url, '')`，其次才 `LEFT JOIN canvas_instances`。
  - `DiarySaveUseCase` 与 `LogCreateViewModel` 保存/加载画布同步携带并优先读取 `canvasImageUrl`。
- **CanvasRepository 双流拆分**：
  - `syncCanvasesAndInventory()` 拉取 `getCanvasesConfig(includeOwnedInactive = true)` 原子写入 Room，保留真实的 `isActive`。
  - 商城 `CanvasExchangeScreen` 继续消费 `activeSeriesFlow / activeSetsFlow / activeInstancesFlow`（全部 `isActive = 1`）。
  - 选择器 `CanvasPickerActivity` 改消费 `allNonDeletedSeriesFlow / allNonDeletedSetsFlow / allNonDeletedInstancesFlow`，结合纯函数 `filterPickerCanvasData()` 执行策略 B 筛选并展示「已停售」徽标。
- **修复选择器编辑存量停用画布写入 `0` 脏值**：
  - 「🚫 移除背景」与空确认区分使用 `userExplicitlyRemoved` 标记；移除传 `-1`；若进入选择器时自带有效旧画布 `currentSelectedInstanceId > 0` 且用户未主动移除、也未选新画布直接点「确定 ✔」，调用 `onCancel()` 保留原画布；`LogCreateUiContracts` 与后端 `sync_logs_service` 统一将 `<= 0` 的 `canvasInstanceId` 规范化为 `null / None`。

### Decision 4：内置画布 `3001` 与默认恐龙贴纸的纯正策略 B
- 移除所有“无条件塞入 `3001`”的硬编码：
  - Android `StickerInventoryCodec.parseCanvasInventory(..., includeDefaultBuiltin = false)` 在选择器中传 `false`；
  - Web `canvases.js` 与管理看板 `admin_dashboard_service.py` 移除默认强塞 `"3001"`；
  - 后端 `admin_users.py` 新建用户按 `is_builtin_canvas_3001_active(db)` 决定是否赋予 `"3001"`；
  - `system_init.py` 仅在 `恐龙世界` 系列与 `3001` 套件均启用时向现有用户补齐 `"3001"`；
  - `services/stickers/inventory.py` 发放基础系列默认贴纸时联表校验 `StickerSeries.is_active == True`。

### Decision 5：管理端单贴纸启停与禁止符号交互
- 新增 `POST /api/stickers/admin/stickers/{sticker_id}/toggle-active`（及兼容路径 `/{sticker_id}/toggle-active`）。
- Vue 3 `CanvasSetDetailCard.vue` 与 `StickerDetailModal.vue` 统一启用态停用按钮为 `🚫`、停用态恢复按钮为绿色环形再生 SVG（`stroke="#10b981"`，参考 `persons-board.js`），并在停用卡片叠加置灰滤镜与 `🚫` 角标；同时锁定内置 `3D恐龙` 贴纸的删除与批量删除复选框。

## Risks / Trade-offs

- **旧版 App 兼容性** → 用户已确认仅孩子单人使用且随本次构建升级至 `v1.3.0`，不存在旧版本长期并行问题。
- **Room 升级覆盖安装安全** → `DinoDatabase` 已在 `DatabaseModule.kt` 注册全链 Migration，新增 `MIGRATION_17_18` 先 `ALTER TABLE` 再 SQL 回填 `canvas_image_url`，确保离线未同步日记与历史画布零丢失。
- **历史全量贴纸渲染字典体积** → `StickerRenderItemResponse` 仅返回 5 个轻量字段（无 description/价格/嵌套结构），即使数百枚贴纸也仅数 KB，可安全全量同步缓存。

## Migration Plan

1. 服务端先升级迁移 `migrate_shop_items()`，冷启动自动校准 `shop_items.is_active`。
2. `deploy_186.py` 部署更新 186 测试服后端与 Vue 3 静态产物。
3. 构建并向测试设备安装 Android `v1.3.0`（`versionCode = 30`）Release APK；Room 自动执行 `MIGRATION_17_18` 并通过下次同步补齐历史 `LogCanvasEntity.canvasImageUrl`。

