# DinoRoar 已停用贴纸与背景画布全生命周期与已购保权（策略 B）开发对接文档

> **变更编号**：`ch-202612141800-asset-disable-lifecycle-and-retention`  
> **适用客户端版本**：Android `v1.3.0`（`versionCode = 30`）起；Room Schema 升级至 `version = 18`  
> **核心原则**：**策略 B（停售不停用，老用户已购保权）**；系统内置画布 `3001`（森林家园）与内置贴纸系列 `3D恐龙` 均遵守纯正策略 B，取消所有写死赠送与无条件注入；存量日记渲染元数据与商城售卖配置彻底解耦。

---

## 一、核心业务策略定义

| 场景 | 贴纸 / 贴纸系列停用后 | 画布 / 画布系列停用后 | 系统内置 `3001`（森林家园）停用后 |
| :--- | :--- | :--- | :--- |
| **蛋能量商城 / 统一商城** | 立即下架，不可购买，自动隐藏所属空系列 | 立即下架，不可购买，无活跃实例的画布同步隐藏 | 立即从画布商城下架，新建账号或初始化不再自动赠送 |
| **日记选图器（Picker）** | 已购买且剩余数量 `> 0` 的仍可见并标记 **`已停售`**，允许继续使用；耗尽（`= 0`）或未购立即隐藏 | 已在背包解锁的（包含原本已持有 `3001` 的老用户）仍可见并标记 **`已停售`**，允许选用；未解锁隐藏 | 不再通过客户端硬编码强制注入 `3001`；老用户背包原持有则保权可见，未持有则不可见 |
| **存量日记详情 / 列表 / 编辑回显** | 通过 `/api/stickers/render-map` 全量映射渲染与回显，哪怕素材停用或软删除亦不断裂 | 客户端独立持久化 `log_canvases.canvas_image_url`，哪怕画布套/实例停用或被剔除活跃表亦永不裂图 | 同普通画布，直接依赖存量 `canvas_image_url` 或服务端关联查询渲染，禁止客户端伪造 `3001` 回填 |

---

## 二、服务端 API 契约变更

### 1. 新增全量贴纸渲染元数据接口：`GET /api/stickers/render-map`

- **用途**：专供 Android 与孩子端 Web 在日记列表、日记详情展示及日记编辑底栏加载历史贴纸图片时使用，防止调用带停用过滤的 `/config` 导致存量日记贴纸变红框/默认图。
- **鉴权**：无强鉴权（与 `/api/stickers/config` 一致）。
- **响应体**：`List<StickerRenderItemDto>`

```json
[
  {
    "id": 1001,
    "name": "开心小恐龙",
    "image_url": "/static/uploads/stickers/series_1/dino_1.webp",
    "is_active": false,
    "is_deleted": false
  }
]
```

### 2. 配置查询接口支持策略 B：`include_owned_inactive`

- `GET /api/stickers/config?for_admin=false&include_owned_inactive=false`
  - 默认（商城模式）：仅返回系列 `is_active == true` 且贴纸 `is_active == true` 且非空的系列。
  - `include_owned_inactive=true`（需携带有效用户 Bearer Token）：额外包含用户 `sticker_inventory` 中数量 `> 0` 的已停用单贴纸或其所属系列；停用系列下其余未买过的贴纸仍过滤不返回。
- `GET /api/canvases/config?for_admin=false&include_owned_inactive=false`
  - 默认（商城模式）：仅返回系列/套件/比例实例均有效启用的非空画布套与非空系列。
  - `include_owned_inactive=true`（需携带有效用户 Bearer Token）：额外包含用户 `canvas_inventory` 中已拥有且具备至少 1 个可用比例实例的已停用画布套件/所属系列。

### 3. 管理员单张贴纸启停接口（联动商城 `ShopItem`）

- `POST /api/stickers/admin/stickers/{sticker_id}/toggle-active`（兼容 `/api/stickers/admin/{sticker_id}/toggle-active` 与 `/api/stickers/{sticker_id}/toggle-active`）
- 鉴权：管理员 JWT（`Depends(get_current_admin)`）。
- 请求体（可选）：`{ "is_active": false }`，省略或传 `null` 则按当前状态自动取反。
- 副作用：按 `compute_effective_asset_active(series, sticker)` 重算对应 `ShopItem.is_active`；系列重新启用时按每个子项自身 `is_active` 分别还原，绝不误复活先前提级单停的子贴纸。

### 4. 购买与日记同步接口防护

- `POST /api/stickers/exchange`、`POST /api/canvases/exchange`、`POST /api/shop/exchange`：运行时强校验父系列、子资产启用态（画布另校验存在至少 1 个未删启用实例），停用时返回 **HTTP 400**。
- `POST /api/logs/sync`：服务端入库 `LogCanvas` 前自动将 `canvas_instance_id <= 0` 的哨兵值（如 `-1`/`0`）规范化为 `NULL`。

---

## 三、Android 端实现与数据结构要点

### 1. Room 数据库升级（`version = 17` → `version = 18`）

- `LogCanvasEntity` 新增列 `@ColumnInfo(name = "canvas_image_url") val canvasImageUrl: String? = null`。
- `DinoDatabase.MIGRATION_17_18` 执行：
  ```sql
  ALTER TABLE `log_canvases` ADD COLUMN `canvas_image_url` TEXT
  ```
- `LogCanvasDao.getCanvasImageUrlFlow(logUuid)` 优先读取本地直存快照并左联实例兜底：
  ```sql
  SELECT COALESCE(NULLIF(lc.canvas_image_url, ''), ci.imageUrl)
  FROM log_canvases lc
  LEFT JOIN canvas_instances ci ON lc.canvas_instance_id = ci.id
  WHERE lc.log_uuid = :logUuid LIMIT 1
  ```
- `CanvasSeriesDao`、`CanvasSetDao`、`CanvasInstanceDao` 新增 `getAllNonDeleted*Flow()` 查询供策略 B 选图使用；商城页面继续订阅 `getAllActive*Flow()` 实现端内视图隔离。

### 2. 同步与本地缓存改造

- **`DiaryLogSyncer.kt`**：移除伪造插入 `canvasSetId = 3001` 的 `resolveCanvasInstanceUpsert()` 逻辑；下行持久化直接写入 `serverLog.canvas_image_url` 到 `LogCanvasEntity.canvasImageUrl`；上行若 `canvasInstanceId <= 0` 一律传 `null`。
- **`StickerAssetSyncer.kt` / `StickerRepository.kt` / `LogCreateViewModel.kt` / `LogDetailViewModel.kt`**：
  - `StickerAssetSyncer` 与策略 B 选图调用 `getStickersConfig(includeOwnedInactive = true)`；商城调用 `getStickersConfig(includeOwnedInactive = null)`。
  - 所有更新 `StickerConfigCache` 与 `SecurePrefs.stickerConfigCache` 的入口统一改用 `getStickerRenderMap()` 返回的全量列表刷新，禁止被仅含在售款式的 `/config` 结果覆盖抹除历史贴纸图片路径。
- **`CanvasRepository.kt`**：同步拉取 `getCanvasesConfig(includeOwnedInactive = true)` 原子写入 Room，同时对 UI 暴露商城流（`active*Flow`）与选图器全量非删流（`all*Flow`）。

### 3. 纯正策略 B 与防误清保护（`AssetRetentionFilter.kt`）

- 所有商城列表统一调用 `AssetRetentionFilter.filterMallStickerSeries` / `filterMallCanvasSeries`。
- 所有日记选图器统一调用 `AssetRetentionFilter.filterPickerStickerSeries` / `filterPickerCanvasSeries`，严禁对 `3001` 使用 `includeDefaultBuiltin = true`。
- `CanvasPickerActivity` 记录 `userExplicitlyRemoved` 标记：用户点击取消或物理返回键时直接 `onCancel()`，绝不误清空存量日记已配置的停用画布；仅明确点击「🚫 移除背景」时回传 `-1`，编辑页统一经 `if (returnedInstanceId <= 0) null` 归一。

