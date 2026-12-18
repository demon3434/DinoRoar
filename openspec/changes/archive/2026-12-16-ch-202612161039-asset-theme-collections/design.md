## Context

当前系统中贴纸与背景画布采用扁平的「系列 → 单品/套件」两层结构，具体业务与技术背景详见 [proposal.md](./proposal.md)。核心现状约束包括：
- **窄屏空间限制**：Android 端 4 个核心浏览/选购页均共用 `LinkedCategorySplitPane.kt`（左栏 `90~100dp` + 右侧 2~3 列网格）；若在左侧再并排二级栏目，360dp 屏幕下右侧展示区将被挤压至无法容下双列卡片。
- **单文件 500 行上限（ADR-0004）**：仓库内手写代码文件（`.py` / `.vue` / `.ts` / `.js` / `.css` / `.html` / `.kt`）严格不超过 500 行。其中 `backend/app/services/system_init.py` 当前已达 `462` 行，`backend/app/routers/admin_stickers.py` 已达 `480` 行，`backend/app/services/canvases_service.py` 已达 `474` 行，`android/.../DinoApiService.kt` 已达 `490` 行，本变更必须通过独立拆分子模块避免越线。
- **存储与生命周期规范**：Android 端需遵循 ADR-0003 三层存储隔离规范（合集封面落入 L2 服务器公共缓存 `cacheDir/server_scoped/collections/`，合集表落 Room 单事务全量替换）；全栈资产停用遵循策略 B（停售不停用 / 老用户已购保权）；Web 全端禁用原生弹窗与单事件遮罩关闭。

## Goals / Non-Goals

**Goals:**
- 建立跨贴纸、画布（及未来字体/装饰/BGM）共享的一级 **主题合集（`AssetCollection`，`8001` 起步）** 数据模型与强制归属外键，支持三层联合启用态（`collection && series && asset`）。
- 为手机端提供不牺牲图片展示宽度的分层交互：**手账商城采用 B1（分馆 4:3 封面墙 → 下钻专场）**，**写日记选择器采用 D（去左栏双层顶栏 + `☰` 全部合集网格抽屉 + 100% 全宽网格）**。
- 同步升级孩子端 Web 商城（B1）、Vue 3 管理端（独立「主题合集管理」+ 贴纸/画布二级文件夹下钻/穿透搜索/跨合集迁移）、促销体系（`COLLECTION` 维度）、ZIP 2.0 导入导出规范与离线打包工具。
- 设计并预置 4 张统一风格 `4:3` AI 定制主题合集封面，通过启动幂等迁移自动升级运行中的 186 数据库与后续生产库。
- 实施完成后部署至 186 测试服验收，并构建 Android `v1.4.0`（`versionCode = 31`）签名 Release APK。

**Non-Goals:**
- 本次不将手账商城合并为单一 B2 混合商品列表（继续保留 `HandcraftShopMenuScreen` 与 `mall.html` 下的贴纸商城、画布商城双入口）。
- 不在本阶段引入跨合集一键购买“合集大礼包”或购物车内跨品类（贴纸+画布混合）单笔混结（保留各自独立购物车/单品兑换）。
- 不重命名底层既有业务表字段或变更日记正文 `[sticker:...]` 序列化协议。

---

## Decisions

### 1. 共享一级「主题合集（`AssetCollection`）」数据模型与强约束

1. **数据库 Schema 扩展（`backend/app/models.py`）**：
   - 新增 `AssetCollection`（表名 `asset_collections`，自增主键从 **`8001`** 起步，与其他业务表数段彻底隔离）：
     - `id`: `Integer, primary_key=True, index=True`（8001+）
     - `name`: `String, nullable=False, unique=True`（全局合集名称唯一）
     - `description`: `String, nullable=True`
     - `cover_image_url`: `String, nullable=True`（标准 `4:3` 封面访问路径，如 `/static/uploads/collections/col_8001.webp` 或 `/static/images/default_collections/...`）
     - `sort_order`: `Integer, nullable=False, default=0`
     - `is_active`: `Boolean, nullable=False, default=True`
     - `is_deleted`: `Boolean, nullable=False, default=False`
     - `created_at`: `DateTime, default=datetime.datetime.utcnow, nullable=False`
   - `StickerSeries` 与 `CanvasSeries` 各自新增：
     - `collection_id`: `Integer, ForeignKey("asset_collections.id", ondelete="RESTRICT"), nullable=False, index=True`（SQLite 老库 `ALTER TABLE` 先允许 `NULL` 加列并立即由幂等迁移回填全部存量行，应用层 CRUD/Schema 强制校验非空外键）。
   - **唯一性策略**：系列同名校验（`resolve_series_conflict`、新建/编辑/重命名/跨合集移动校验）收口至 `(collection_id, is_deleted=False, name)` 内部唯一。
   - **排序联动策略**：
     - 主题合集按全局 `AssetCollection.sort_order ASC, id ASC` 排序；`services/sort_utils.py` 新增 `compact_global_sort_order` 与 `reorder_global_item`——新建合集指定顺位、编辑修改任意合集的排序权重（`sort_order`）或删除空合集时，**自动将其余全部未删除合集联动重排为连续 `1..N`**，避免同分撞号或空洞序号；
     - 贴纸系列与画布系列按各自 `collection_id` 分组内 `sort_order ASC, id ASC` 排序；`services/sort_utils.py` 同时新增 `reorder_series_in_collection` 与既有 `compact_collection_series_sort_order`、`get_next_collection_series_sort_order`，支撑新建插位、编辑改顺位与跨合集迁移双边连续 `1..N` 联动。

2. **三层有效启用态与删除防孤儿**：
   - 商城在售/可兑换校验函数 `is_sticker_purchasable`、`is_canvas_set_purchasable` 与 `compute_effective_asset_active` 统一升级为：
     `effective_active = bool(collection.is_active and not collection.is_deleted and series.is_active and not series.is_deleted and asset.is_active and not asset.is_deleted)`。
   - 新增 `sync_collection_shop_items_active(db, collection_id, collection_is_active)`：遍历该合集下所有贴纸系列与画布系列，按 `collection_is_active && series.is_active && asset.is_active` 精确重算关联 `ShopItem.is_active`，**绝不改写下属 `series.is_active` 或 `asset.is_active` 原值**，确保重启合集后原已停用系列或单品保持停用。
   - 删除主题合集（软删除）前强制校验：统计未删除的 `StickerSeries` 与 `CanvasSeries` 数量，若总数 `> 0` 返回 HTTP 400 并明细告知剩余贴纸系列数与画布系列数，禁止删除。

3. **500 行防膨胀拆分**：
   - 将合集核心业务拆分至新建包 `backend/app/services/collections/`：
     - `crud.py`（合集 CRUD、统计聚合、全局排序、启停联动、安全删除校验）
     - `storage.py`（`4:3` 封面上传验证/规范裁剪缩放至 `800×600` WebP、默认封面兜底拷贝）
     - `migration.py`（启动建表补列与存量 4 合集幂等迁移）
   - 将原 `admin_stickers.py`（480 行）中的系列移动/重排逻辑或系列路由拆分为子路由或调用 `collections/crud.py`，保证所有 Python 文件严格低于 500 行；`system_init.py` 仅增加 4 行调用 `ensure_collections_migrated(db)`，不直接内联迁移大段代码。

### 2. 后端接口契约与向后兼容设计

1. **新增 C 端合集聚合接口（`routers/collections.py`）**：
   - `GET /api/collections`：支持可选 Query 参数 `asset_type: Optional[str] = None`（`STICKER` | `CANVAS_SET`）与 `include_owned_inactive: bool = False`。
   - 返回列表（按 `sort_order` 升序），每项包含：
     `id, name, description, cover_image_url, sort_order, is_active, is_deleted, created_at, sticker_series_count, sticker_count, canvas_series_count, canvas_set_count, has_active_promo`。
   - **过滤语义**：
     - 商城模式（`include_owned_inactive=False`）：仅返回 `is_active=True && is_deleted=False` 的合集；当传入 `asset_type="STICKER"` 时仅返回至少含 1 个有效在售贴纸的合集；传入 `asset_type="CANVAS_SET"` 时仅返回至少含 1 个有效在售画布套件（且≥1启用实例）的合集（自动隐藏 `8004` 等 0 画布合集）。
     - 选择器策略 B 模式（`include_owned_inactive=True`）：返还在售合集 + 用户拥有可用库存/已解锁资产的停用合集。

2. **新增 Admin 合集管理接口（`routers/admin_collections.py`，全量 `Depends(get_current_admin)`）**：
   - `GET /api/admin/collections`：返回全量未删除合集及各自贴纸/画布系列数、单品/套件数（含 `0` 系列空合集，供管理端新建/导入）。
   - `POST /api/admin/collections` & `PUT /api/admin/collections/{collection_id}`：支持 `multipart/form-data`（含可选封面图上传）与 JSON 基础信息保存；封面图统一缩放校验为 `800×600`（`4:3`）WebP 存入 `uploads/collections/col_{id}_{uuid8}.webp`。
   - `POST /api/admin/collections/{collection_id}/cover`：独立上传/更换 `4:3` 封面图并清理旧上传文件（或留交 `cleanup.py`）。
   - `POST /api/admin/collections/reorder`（兼容 `PUT/POST /sort`）：全局排序。
   - `POST /api/admin/collections/{collection_id}/toggle-active`：切换总启停并调用 `sync_collection_shop_items_active`。
   - `DELETE /api/admin/collections/{collection_id}`：非空拒绝并返回详细数量提示，空合集执行软删除。
   - **排序与单系列原子编辑接口增补**：
     - `POST /api/admin/collections`、`PUT /api/admin/collections/{collection_id}` 与 `DELETE /api/admin/collections/{collection_id}` 统一调用 `reorder_global_item` / `compact_global_sort_order`，使全局合集排序字段始终与其余合集联动维持连续 `1..N`；
     - `POST /api/stickers/admin/series` 与 `POST /api/canvases/admin/series` 新增必填 `collection_id`；
     - 扩展 `PUT /api/stickers/admin/series/{series_id}`（`StickerSeriesRenameRequest` 新增可选 `collection_id: Optional[int]`、`sort_order: Optional[int]`，向后兼容旧版仅传 `{ name }`）与 `PUT /api/canvases/admin/series/{series_id}`（`CanvasSeriesUpdate` 扩展可选 `collection_id: Optional[int]` 与 `sort_order: Optional[int]`），在单事务内原子完成：**校验最终目标合集存在且未删 → 在最终目标合集内校验名称唯一（支持与目标合集现有系列重名时同弹窗改名并迁入）→ 若发生跨合集迁移则紧凑重排源合集、按指定顺位或目标末尾插入并调用 `sync_series_shop_items_active` 依 `target_col.is_active && series.is_active` 重算 `ShopItem.is_active` → 若留在本合集且修改 `sort_order` 则调用 `reorder_series_in_collection` 联动重排合集内其余系列**；
     - `PUT /api/stickers/admin/series/{series_id}/move-collection`（及画布版 `/api/canvases/admin/series/{series_id}/move-collection`）与批量迁移 `POST /api/stickers/admin/series/batch-move-collection`、`POST /api/canvases/admin/series/batch-move-collection` 接收 `{ target_collection_id }` 执行跨合集原子迁移与双边排序紧凑重排。

3. **兼容扩展既有 `/api/stickers/config` 与 `/api/canvases/config`**：
   - 在 `StickerSeriesResponse` 与 `CanvasSeriesResponse` 透传：`collection_id`、`collection_name`、`collection_sort_order`、`collection_is_active`、`collection_cover_image_url`。
   - 非 `for_admin` 模式下，新增合集级过滤：若 `include_owned_inactive=False`，父合集停用或删除时整系列直接剔除；若 `include_owned_inactive=True`，父合集停用与系列停用等效，仍为背包持有该贴纸/画布的用户保留策略 B 可见性（`effective_active = collection.is_active && series.is_active && asset.is_active`）。
   - 磁盘孤儿清扫（`services/cleanup.py`）：将 `uploads/collections/` 纳入磁盘清理范围，比对 `AssetCollection.cover_image_url`（未软删记录）安全删除孤儿封面文件。

### 3. 促销活动升级：支持「主题合集（`COLLECTION`）」维度

- **数据语义与 Schema（`schemas/shop_energy.py`）**：
  - `PromotionTarget.target_scope` 枚举扩展为：`"ALL" | "ITEM_TYPE" | "COLLECTION" | "SERIES" | "SHOP_ITEM"`。
  - 当 `target_scope == "COLLECTION"` 时：
    - `target_id` = `asset_collections.id`；
    - `target_type` = `"ALL"`（或 `None`，表示该合集下所有贴纸+画布）| `"STICKER"`（仅该合集内贴纸）| `"CANVAS_SET"`（仅该合集内画布）。
- **计价引擎升级（`services/shop/pricing.py`）**：
  - `calculate_item_price(..., collection_id: Optional[int] = None)` 新增 `collection_id` 入参（保持默认值为 `None` 向后兼容旧调用）；
  - 匹配规则新增：
    `target.target_scope == "COLLECTION" and collection_id is not None and target.target_id == collection_id and (target.target_type in (None, "ALL") or target.target_type == item_type)`。
  - `services/shop/items.py`、`services/stickers/crud.py`、`services/canvases_service.py`、`services/collections/crud.py` 批量预取系列所属 `collection_id` 并传入 `calculate_item_price`；任意层级重叠折扣均执行最低实付价 + `math.floor` + 保底 `1` 蛋能量。
- **活动横幅与前端联动（`services/shop/promotions.py` & `PromotionFormModal.vue` & `PromotionRuleRow.vue`）**：
  - `get_active_promotions_summary` 解析 `COLLECTION` 规则时查询 `AssetCollection`，若合集已停用或已软删除则跳过该规则（全部规则失效则跳过整条活动横幅）；有效时输出可读描述如 `新仙剑奇侠传全合集 8 折`、`新仙剑奇侠传贴纸 8 折`、`新仙剑奇侠传画布 一口价 30 蛋能量`。
  - `PromotionRuleRow.vue` 中优惠规则作用范围 `<select>` 选项顺序**固定为**：`ALL`（🌟 全场通用，第 1 位）→ `COLLECTION`（📚 指定主题合集，**排第 2 位**）→ `ITEM_TYPE`（📦 按商品大类，第 3 位）→ `SERIES`（📁 指定系列，第 4 位）。
  - `PromotionFormModal.vue` 支持选择适用类型（全合集 / 仅贴纸 / 仅画布）并通过 `PromotionTargetPicker.vue`（扩展支持 `COLLECTION` 模式及在 `SERIES` 模式下顶部增加合集筛选胶囊条）点选目标合集或系列。

### 4. ZIP 导入导出升级（规范 `2.0`，向下兼容 `1.0`）

- **导出结构（`pack_info.json` `spec_version: "2.0"`）**：
  ```json
  {
    "spec_version": "2.0",
    "app": "DinoRoar",
    "type": "canvases", // 或贴纸包省略/标明
    "exported_at": "...",
    "collections": [
      {
        "name": "新仙剑奇侠传",
        "description": "...",
        "sort_order": 2,
        "cover_file": "collections/col_new_pal1.webp"
      }
    ],
    "series_count": 2,
    "series_list": [
      {
        "series_name": "新仙剑·卷一·余杭苏州",
        "dir_name": "series_8_新仙剑_卷一_余杭苏州",
        "sort_order": 1,
        "collection_name": "新仙剑奇侠传"
      }
    ]
  }
  ```
  - 对应 `series.json` 内同步写入 `"collection_name"`。
  - 若合集有有效本地封面文件（包含内置 `default_collections` 或上传文件），打包进 ZIP 的 `collections/` 目录下，实现换服完整恢复。
- **导入预检与确认落库**：
  - **预检响应** 新增 `spec_version`、`collections`（含包内合集信息与是否已在当前库存在同名合集及封面预览 `cover_b64`）、每个系列的 `source_collection_name` 及 `conflict_by_collection`（前端切换目标合集时也可实时检测同合集内是否重名）。
  - **确认请求（`StickerImportConfirmRequest` / `CanvasImportConfirmRequest`）**：新增可选字段 `target_collection_id: Optional[int] = None`、`new_collection_name: Optional[str] = None`、`new_collection_description: Optional[str] = None` 与 `use_pack_collections: bool = True`。
  - **判定规则**：
    - `spec_version == "2.0"` 且 `use_pack_collections == True`：按系列所属 `source_collection_name` 优先匹配已有合集（大小写/去空格精确匹配），未命中则事务内自动创建新 `AssetCollection`（同步复制包内封面到 `uploads/collections/` 并生成新 `8001+` ID）；管理员亦可在弹窗中选择统一改导入至某个指定合集或新建合集。
    - `spec_version == "1.0"`（无合集字段）：必须提供有效 `target_collection_id` 或 `new_collection_name`（且禁止静默落盘无合集系列），否则返回 HTTP 400。
  - **同合集重名冲突**：`resolve_series_conflict` 的 `existing_series_map` 严格仅加载目标合集内的未删除系列，避免跨合集同系列名误判重名。
- **离线工具链**：`scripts/animated_sticker_toolkit/zip_packager.py` 扩展 `build_pack_info(..., collections=None)` 与 `write_zip_bundle(..., collections=None)`，传入合集元数据时自动写出 `spec_version: "2.0"` 及 `collections/` 目录，不传时维持 `1.0` 默认行为以兼容存量脚本。

### 5. 存量 4 大主题合集定制 `4:3` 封面素材与冷启动幂等迁移

根据 186 测试服实库结构与存量系列合并规划，预设 4 个冷启动与存量迁移主题合集，优先采用 AI 统一绘制 `4:3`（`800×600` WebP）封面图；针对《新仙剑奇侠传》与《仙剑奇侠传二》，若 AI 生图在角色神韵或氛围还原上不如游戏官方封面，则优先选用对应游戏官方封面/高清标题画面按 `4:3` 居中高质裁切至 `800×600` WebP，所有内置封面统一存放于 `backend/app/static/images/default_collections/`：

| 固定种子 ID | 合集名称 | 封面文件（`4:3`, `800×600`） | 封面视觉设计与选型规则 | 存量自动归类映射规则 |
|---|---|---|---|---|
| `8001` | **恐龙乐园** | `col_8001_dino_park.webp` | AI 绘本风格温暖阳光草地与远古湖泊手账插画，萌系小恐龙家族环绕，明快治愈 | 贴纸：`3D恐龙`；画布：`恐龙世界`；及任何未匹配到以下专属规则的孤立/兜底系列 |
| `8002` | **新仙剑奇侠传** | `col_8002_pal1.webp` | AI 国风仙侠手绘或游戏官方高清标题封面（如 `新仙剑标题画面_竹简长剑` / `莲花女娲`）`4:3` 精裁，经目视择优定稿 | 贴纸：所有 `新仙剑` 开头系列（4 套）；画布：早期存量 `新仙剑` 及分卷/战斗/水墨等全量 `新仙剑` 系列（6 套合并） |
| `8003` | **仙剑奇侠传二** | `col_8003_pal2.webp` | AI 国风仙侠手绘（杭州竹林、双刀少侠与虎煞御灵）或游戏官方封面图 `4:3` 精裁，经目视择优定稿 | 贴纸：所有 `仙剑2` 开头系列（7 套）；画布：所有 `仙剑2` 开头系列（4 套） |
| `8004` | **泡泡马特** | `col_8004_popmart.webp` | AI 潮玩盲盒风格 Q 版仙侠节日灯笼与国风乐器萌偶礼盒插画（仅贴纸、0 画布） | 贴纸：合并归类泡泡马特仙剑盲盒节日系列与乐器系列（匹配 `泡泡马特`/`泡泡玛特` 或含 `仙剑` 且带 `节日`/`乐器`/`盲盒`） |

> **幂等迁移原则**：启动时仅在 `asset_collections` 中对应 ID/名称不存在时播种创建，并拷贝默认封面到 `uploads/collections/`（若磁盘缺失）；**仅对 `collection_id IS NULL` 的系列执行归属赋值**，已由管理员手动迁移或修改封面/名称的记录绝不覆写。

### 6. Vue 3 管理端三视图与共享下钻底座拆分（全文件 <500 行）

- **导航与路由**：`constants/navMenu.ts` 在 `stickers` 分组（「🎨 手账资产管理」）新增 `{ to: '/admin/collections', label: '📚 主题合集管理' }` 置于首位，同步 `matchPrefixes` 加入 `'/admin/collections'`；`router/index.ts` 注册 `Collections` 子路由。
- **独立主控台（`views/collections/` — 主题合集全局排序唯一入口）**：
  - `CollectionListView.vue`：顶部搜索、全局拖拽排序、新建/编辑触发、统计概览；
  - `components/CollectionCard.vue`：`4:3` 封面展示、停用灰度 + `🚫` 角标、贴纸/画布数量双徽标、快捷跳转至贴纸/画布该合集第 2 层（带 `?collectionId=` Query 参数直接打开下钻；**若该品类系列数为 `0`，禁用跳转按钮并展示提示，防止跳入空下钻视图**）、底部启停/编辑/删除按钮（非空锁定）；
  - `components/CollectionFormModal.vue`：采用 `BaseModal.vue` 内置**三段式 Flex 锁定布局**（固定顶部 `.modal-header` + 中间独立 `overflow-y: auto` 表单内容体 + 固定底部操作栏，确保标题栏与关闭/保存按钮绝不随垂直滚动条滚出视口），弹窗宽度收窄至 `max-width: 600px`；扩展共享 `CropperDropzone.vue` 新增可选 Prop `stageMaxWidth?: string`（默认 `100%` 保持旧页面零变动），此处传 `stageMaxWidth="360px"` 配合 `dropzoneHeight="240px"` 将 `4:3` 裁剪舞台居中收紧，彻底消除图 1 中过宽灰色棋盘背景；排序权重输入框明确提示“与其余合集顺位联动”，保存或删除后均调用 `loadData()` 重新拉取全量合集列表刷新所有合集卡片上的最新联动排序值。
- **共享二级下钻与系列编辑底座（消除贴纸与画布重复代码）**：
  - `composables/useCollectionDrilldown.ts`：接收页面派生后的 `visibleCollections`（仅包含当前品类下至少 1 个系列的非空合集）与全量 `seriesList`，统一管理当前下钻 `activeCollectionId`（支持 URL `?collectionId=` 初始化进入；当当前合集下最后 1 个系列被删除或迁走变成空合集时自动回退至第 1 层）、穿透搜索（关键词匹配合集名 / 系列名 / 子项名时自动切入跨合集搜索态展示匹配的系列卡片）、整合集导出拼装、`⇄ 移动合集` 提交与刷新，以及**仅保留合集内部第 2 层 `seriesDrag` 排序**；**移除 `collectionDrag` 逻辑**，禁止在贴纸/画布管理页调整主题合集排序。
  - `components/common/CollectionFolderGrid.vue`：第 1 层仅展示当前品类非空合集文件夹网格（`4:3` 封面图 + 该品类系列/单品统计徽标、导出模式多选整合集）；**移除 `draggable` 与拖拽事件透传**，避免给管理员产生可在此排序合集的误解。
  - `components/common/CollectionBreadcrumbBar.vue`：第 2 层面包屑返顶按钮、`visibleCollections` 合集快速切换下拉（仅列有对应品类系列的合集）、批量移动合集按钮；若需新建至其他尚无本品类系列的合集，直接点击顶部 `+ 新建系列` 在弹窗中搜索定位即可。
  - `components/common/CollectionSearchSelect.vue`（**新增公共组件**）：接收全量未删除合集列表（含本品类 0 系列的空合集，如 `8004 泡泡马特` 在画布管理新建时仍可选中）、支持关键字实时搜索定位目标合集、标注已停用标记与当前品类下已有系列数，并在点击选择时自动回填默认末尾顺位。
  - `components/common/SeriesEditModal.vue`（**新增公共组件**）：替代原 `StickerSeriesCard.vue` / `CanvasSeriesCard.vue` 单纯卡片内改名的 `✏️` 行内输入框，同时清理 `useAssetSeriesList.ts` 及卡片内废弃行内重命名状态，保持零死代码：
    - 点击卡片操作栏 `✏️` 铅笔按钮弹出固定头尾弹窗，一站式编辑：**① 系列名称**（支持校验非空与同合集重名；跨合集若遇到目标合集重名可同弹窗一并改名保存）、**② 归属主题合集**（内嵌 `CollectionSearchSelect.vue` 支持搜索定位全量含 0 系列合集；若所选目标合集当前已停用，弹窗内实时显示橙红警示“该合集已停用，迁入后该系列及商品将同步下架，原已购用户仍可用”）、**③ 合集内排序顺位**（默认保持当前顺位，切换至其他合集时自动预填目标合集末尾顺位，也允许手动指定 1..N 顺位）；
    - 提交后服务端单事务落库；前端刷新列表，若在第 2 层下钻视图把该合集最后一个系列移走导致当前合集空置，自动切换至新合集第 2 层或退出至第 1 层；若处于穿透搜索态，卡片所属合集徽标即时更新。
  - `components/common/MoveToCollectionModal.vue` & `ImportCollectionSelector.vue`：复用 `CollectionSearchSelect.vue`（或同步展示全量合集搜索过滤）以定位任意目标合集。
  - `AssetSeriesActionBar.vue` 扩展可选 Prop `showMoveCollection?: boolean` 与 Emit `move-collection`，将 `✏️` 铅笔按钮标题明确为“编辑系列（名称/合集/排序）”，保留操作栏 `⇄` 迁移按钮与批量移动配合使用。
  - `StickerListView.vue` 与 `CanvasListView.vue` 通过计算属性从全量 `collections` 过滤出 `visibleCollections` 传给 `CollectionFolderGrid` 与 `useCollectionDrilldown`（使第 1 层自动隐藏空合集），同时将**全量 `collections`**（含 0 系列合集）传给 `StickerAddSeriesModal.vue` / `CanvasSeriesModal.vue`、`SeriesEditModal.vue`（各自内置 `CollectionSearchSelect`）及导入、移动弹窗；新建系列提交后若目标合集与当前下钻不一致则自动进入目标合集；两主视图均保持在 280~450 行以内。

### 7. 孩子端 Web B1 改造（复用公共模块防冗余）

- 抽离 `backend/app/static/js/shared/collection_mall.js` 与 `static/css/mall_common.css` 新增 `.collection-wall-grid`（响应式 `4:3` 卡片、收集进度条、促销火苗标签、单系列时 `.series-sidebar.hidden` 全宽样式与顶部下钻切合集 bar）。
- `templates/stickers.html` 与 `templates/canvases.html` 增加两态视图容器（`#collectionWallView` 与 `#collectionDetailView`），`stickers.js` 与 `canvases.js` 各自仅保留品类特有的单品渲染与结算/Lightbox 绑定逻辑，共同委托 `collection_mall.js` 驱动 B1 封面墙筛选（`onlyUnowned` 实时重算合集可用数）、搜索与下钻专场切换。

### 8. Android 客户端 B1 + D 改造、Room v19 与 ADR-0003 缓存

1. **数据层升级（Room v18 → v19）**：
   - `Entities.kt`：新增 `AssetCollectionEntity`（`asset_collections` 表），`StickerSeriesEntity` 与 `CanvasSeriesEntity` 新增 `@ColumnInfo(name = "collection_id") val collectionId: Int = 0`。
   - `Daos.kt` & `DinoDatabase.kt`：新增 `AssetCollectionDao`、`MIGRATION_18_19`（`CREATE TABLE asset_collections` + 为 `sticker_series`、`canvas_series` `ADD COLUMN collection_id INTEGER NOT NULL DEFAULT 0`），保留全部历史用户日记/附件/人物数据。
   - `DinoApiService.kt`：拆分或控制在 500 行内——将新增 DTO（`AssetCollectionDto`）或按模块拆出 `network/AssetDtos.kt`（避免 `DinoApiService.kt` 当前 490 行超 500 行上限！），`DinoApiService` 增加 `getCollections(assetType, includeOwnedInactive)`；`StickerSeriesDto` 与 `CanvasSeriesDto` 增加 `collection_id` 等字段；新增 `CollectionRepository.kt` 单事务刷新 `asset_collections`，并将 `StickerRepository` 同步顺带刷入本地 `sticker_series` 与合集。
   - `StorageDirs.kt`：定义 `COLLECTION_COVERS_ASSET_TYPE = "collections"`，通过 `StorageDirs.serverAssetSubDir(context, "collections")` 缓存 L2 封面文件；随 `SessionResetCoordinator` 切换服务器时自动清理。

2. **公共 UI 底座组件（均抽离至 `ui/common/`，严格 <500 行）**：
   - `CollectionCoverGrid.kt`（B1 封面墙共享组件）：泛型接收合集卡片模型（4:3 异步加载封面图 + L2 缓存、合集名、进度、促销角标 `🔥 特惠`），内置搜索框、空态与 2 列网格，并挂载底部语音搜索灵动岛（预留底部安全留白）。
   - `CollectionSwitchHeader.kt`（B1 专场顶栏）：复用 `AssetTopAppBar` 样式，右侧为可点击 `合集名 ▾`，点击后在同窗根级展开带关键字搜索文本框的可滚动合集切换下拉列表（详见 Decision 9.3）；不展开时不展示语音灵动岛，展开时动态浮现语音灵动岛。
   - `DualTopCollectionBar.kt`（D 方案选择器双层顶栏）：
     - 第 1 行：合集横向 `LazyRow` 胶囊 + 固定右端 `☰` 按钮（点击在同窗根级展开 `VoiceEnabledBottomSheetOverlay` 展示全部合集 2 列封面小卡网格 + 实时搜索框，展开时动态浮现语音灵动岛且抽屉与灵动岛均自动避让 IME）；
     - 第 2 行：仅当 `seriesList.size > 1` 时渲染，展示二级系列胶囊；单系列时自动折叠隐藏。
   - **四端落地**：
     - `StickerExchangeActivity.kt`（B1）：首屏 `CollectionCoverGrid`（仅含有效贴纸的合集 + 搜索语音灵动岛）→ 点击进入专场（`series.size > 1` 走 `LinkedCategorySplitPane`，`series.size == 1` 自动全宽 2 列网格），顶栏切换合集下拉支持搜索并在展开时动态浮现语音灵动岛，切换后保持购物车 `cart` 状态。
     - `CanvasExchangeScreen.kt`（B1）：首屏 `CollectionCoverGrid`（自动排除 0 画布合集如 `8004` + 搜索语音灵动岛）→ 下钻专场顶栏下拉搜索与动态语音灵动岛、单系列隐藏左栏全宽 2 列。
     - `StickerPickerActivity.kt`（D）：去 `LinkedCategorySplitPane`，顶部 `DualTopCollectionBar`（平时不显示语音灵动岛，点击 `☰` 唤出同窗合集抽屉时动态浮现语音灵动岛且抽屉/灵动岛均防 IME 遮挡）+ 下方 100% 全宽 **4 列**贴纸网格；新增接收 `Intent` 参数 `current_canvas_instance_id`（或 `current_canvas_collection_id`），在 `LogCreateLaunchers.kt` 打开贴纸选择器时传入当前画布所属合集 ID，优先自动定位该合集。
     - `CanvasPickerActivity.kt`（D）：去 `LinkedCategorySplitPane`，顶部 `DualTopCollectionBar`（同上在 `☰` 抽屉展开时动态浮现语音灵动岛并防 IME 遮挡）+ 下方 100% 全宽宽幅 `CanvasSetFoodItemCard` 列表。
   - `AssetRetentionFilter.kt` & `CollectionRetentionFilter.kt`：按合集分组、实时计算收集进度、`onlyUnowned` 合集过滤与促销命中态汇总的纯函数，搭配 `AssetCollectionFilterTest.kt` JUnit 单测验证。

### 9. Android 通用语音灵动岛底座、同窗 IME 防遮挡架构与全端接入矩阵

针对既有语音灵动岛紧耦合 `LogCreateVoiceFormController`、Material 3 `DropdownMenu` 与 `ModalBottomSheet` 在独立 Android 窗口中无法共享全宽语音岛且易被软键盘（IME）遮挡的问题，新增跨模块通用语音输入底座（置于 `ui/common/voice/`，严格控制单文件 `< 500` 行）：

1. **全局依赖供给（`LocalSttCoordinator`）**：
   - 在 `ui/common/voice/VoiceIslandModels.kt` 定义 `val LocalSttCoordinator = staticCompositionLocalOf<SttCoordinator?> { null }`。
   - 在 `MainActivity.kt` 根 `CompositionLocalProvider(LocalSttCoordinator provides sttCoordinator)` 向下透传；在 `ExternalProtectedActivity.kt` 通过 Hilt `@EntryPoint` 自动注入 `SttCoordinator` 并在 `DinoRoarTheme` 内层统一提供 `LocalSttCoordinator`，无需逐层修改大量 Activity/Composable 构造函数签名。

2. **通用语音灵动岛组件拆解（`ui/common/voice/`）**：
   - `VoiceIslandModels.kt`：定义 `VoiceTargetSpec(key, shortLabel, hintLabel)`、`VoiceInputController`（支持 `isSingleField` 单字段搜索模式与多字段切换模式、焦点自动绑定与 `smartAppendVoiceText` 通用智能拼接/搜索词去尾部 `。？！.,?!`）、`VoiceIslandMode` 与 `VoiceHoverTarget`。
   - `VoiceIslandPanels.kt`：抽离并泛化主题适配调色盘 `buildVoiceIslandPalette`、波形 `DinoLiveWaveform`、空间双靶心 `VoiceSpatialTargetsRow` 与底部展开岛 `ExpandedVoiceIslandBar`。
   - `VoiceIslandOverlay.kt`：提供通用 `@Composable fun BoxScope.DinoVoiceIslandOverlay(visible: Boolean = true, controller: VoiceInputController, ...)`：
     - 支持 `visible = false` 时直接隐身（同时在 `LaunchedEffect(visible)` 变为 `false` 或 `DisposableEffect` 销毁时自动 `cancelSession()` 终止未完成录音）；
     - 单字段模式不渲染左侧目标切换触发区与上浮目标气泡（直接显示 `🎙️ 说话` 紧凑宝石胶囊，识别结果自动去除尾部 `。？！.,?!` 方便即时关键字搜索）；多字段模式完整呈现目标切换胶囊与上浮选择器；
     - 支持显式传入 `idleBottomPadding` / `idleEndPadding` 避让页面已有右下角按钮（如 `DiaryListTab` 右下角 `+` 新增日记 FAB 或 `PersonSelectScreen` 底部已选人员确认条），内部挂载 `.navigationBarsPadding().imePadding()` 确保软键盘弹出时胶囊自动上浮于输入法正上方，且按下触发即瞬时收起输入法释放视野。
   - 重构 `LogCreateSttComponents.kt` / `LogCreateVoiceIslandViews.kt` / `LogCreateVoiceIslandPanels.kt` 薄委托至 `ui/common/voice/`（严禁复制双份手势与音频状态机逻辑），保障写日记页 0 回归。

3. **同窗浮层架构（根治 Dropdown / BottomSheet / Dialog 的 IME 与灵动岛遮挡）**：
   - **商城专场动态切换下拉（图 2 — `CollectionSwitchHeader.kt` + `VoiceOverlayContainers.kt`）**：
     - 摒弃 Material 3 独立窗口 `DropdownMenu`（避免在另一弹窗内无法共享全宽语音岛及展开软键盘后与主窗错位）；
     - 改为挂载在商城根 `Box` 的全屏同窗浮层 `CollectionSwitcherDropdownOverlay`：半透明点击遮罩（支持 `BackHandler`）+ 顶部「合集名 ▾」对齐落位卡片（顶部集成 `OutlinedTextField` 搜索框实时过滤 `collections` 与收集进度）+ 根据 IME 状态弹性缩放高度的滚动列表；
     - 在下拉展开态（`expanded == true`）才以 `visible = dropdownExpanded` 动态渲染兄弟节点 `DinoVoiceIslandOverlay`，收起下拉时灵动岛即时隐藏；整个浮层包裹 `.navigationBarsPadding().imePadding()`，确保搜索键盘与语音灵动岛均不被彼此或输入法遮挡。
   - **选择器 `☰` 抽屉与日记筛选抽屉（图 3 — `DualTopCollectionBar.kt`、`FilterBottomSheet.kt` + `VoiceOverlayContainers.kt`）**：
     - 摒弃独立 `DialogWindow` 的 `ModalBottomSheet`（避免 IME 遮挡抽屉底部或上滑关闭手势冲突，也避免跨窗无法叠加灵动岛）；
     - 新增同窗可避让软键盘的 `VoiceEnabledBottomSheetOverlay`：半透明背景点击收起 + `BackHandler` 优先关闭抽屉 + `Surface` 上行滑入卡片（应用 `.navigationBarsPadding().imePadding()`，高度随 IME 动态缩放，内部滚动容器底部预留 `84.dp` 内容安全内边距防止末尾条目被右下悬浮语音胶囊遮挡）+ 同容器底端右下角对齐 `.navigationBarsPadding().imePadding()` 渲染 `DinoVoiceIslandOverlay(visible = showDrawer)`；
     - `DualTopCollectionBar` 中**平时选择贴纸/画布时不展示语音灵动岛**，点击右上角 `☰` 展开抽屉瞬间动态浮现，关闭抽屉立即隐藏。
   - **Dialog 级文本输入容器（`VoiceEnabledDialogContainer`）**：
     - 对使用 `AlertDialog` 的场景（如分类命名、快速新建关系人、写日记页快捷新增人物），统一通过 `Dialog(properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false))` 构建全宽同窗弹窗壳，在容器底部同步叠加 `.navigationBarsPadding().imePadding()` 的 `DinoVoiceIslandOverlay`，保证输入法弹出时对话框本体居中自适应缩放且灵动岛贴于键盘上方不被遮挡。

4. **Android 全端文本输入接入矩阵与技术字段豁免清单**：

| 页面 / 浮层 | 输入字段与语音目标模式 | 动态显隐规则与位置避让设计 |
|---|---|---|
| `StickerExchangeActivity` / `CanvasExchangeScreen` 封面墙 | `searchQuery`（单字段搜索） | 常驻展示 `DinoVoiceIslandOverlay`；底层网格预留底部安全留白，贴纸商城避让购物车结算底栏 |
| `StickerExchangeActivity` / `CanvasExchangeScreen` 下钻专场 `CollectionSwitchHeader` | `dropdownSearchQuery`（单字段搜索） | **默认隐藏**；点击顶部 `合集名 ▾` 展开同窗下拉列表时动态浮现，收起即隐；展开态全窗响应 `imePadding()` |
| `StickerPickerActivity` / `CanvasPickerActivity` `DualTopCollectionBar` `☰` 抽屉 | `drawerSearchQuery`（单字段搜索） | **默认隐藏**；点击右端 `☰` 唤出 `VoiceEnabledBottomSheetOverlay` 时动态浮现，关闭即隐；抽屉与灵动岛双避 IME |
| `MainScreen` → `DiaryListTab`（我的日记） | `searchQuery`（单字段搜索） | 仅在 `currentTab == MainTab.DIARY_LIST && !showFilterBottomSheet` 展示，设置 `idleBottomPadding = 78.dp` 避让右下角 `+` 新建日记 FAB 并联动 `.imePadding()` |
| `FilterBottomSheet`（日记筛选抽屉） | `personSearchQuery`（单字段搜索） | 改为同窗 `VoiceEnabledBottomSheetOverlay`，打开筛选抽屉动态浮现、关闭隐藏，抽屉内预留底部 `84.dp` 并避让 IME |
| `PersonEditScreen`（关系人新增/编辑） | 双字段切换：`NAME`（姓名，语音写入时自动联动 `PinyinUtils.getAbbreviation`） / `RELATION`（关系） | 右下角双拼灵动胶囊，底部操作按钮区预留 `76.dp` 防遮挡，响应 `.imePadding()` |
| `PersonSelectScreen`（关联关系人选择） | `searchQuery`（单字段搜索） | `idleBottomPadding` 根据底部「已选关系人确认条」是否展示动态切换（`72.dp` / `14.dp`），避免遮挡「确定」按钮 |
| `QuickCreateFormalPersonDialog` / `LogCreatePersonDialog` | 多字段切换：`NAME` / `RELATION` | 升级为全宽同窗 `VoiceEnabledDialogContainer` 内置灵动岛 |
| `CategorySelectScreen` & `PersonCategoryManageScreen` 分类弹窗 | 列表搜索 / 分类名称单字段 | 页面顶部搜索 + 同窗弹窗底部灵动岛（避让 IME） |
| 豁免页面（`LoginScreen`、`SetupConnectionScreen`、`SettingsServerSection`、`SettingsSecuritySection`） | 账号密码、内网/外网 IP 端口 URL、手势提示/旧密码 | **明确豁免**：纯技术串、URL 与密码输入不强行挂载语音灵动岛 |

### 10. 全局语音输入规范持久化沉淀（`AGENTS.md` & `openspec/config.yaml`）

- 在仓库根目录 `AGENTS.md` 新增 **「Android 文本输入语音灵动岛全端规范」** 硬性约束：所有新增/改造的 Android 用户可编辑文本页（搜索、表单、抽屉、弹窗）默认要求接入通用语音灵动岛底座，非固定表单（如下拉搜索、按需搜索抽屉）必须遵循「展开即现、收起即隐」的按需动态显隐策略，并强制校验同窗 `.navigationBarsPadding().imePadding()` 防输入法与底层控件互遮，纯技术 URL/账号密码字段除外；`docs/reusable_modules_guide.md` 同步登记 `ui/common/voice/`。
- 在 `openspec/config.yaml` 中完善 `context` 与 `rules`（`proposal`、`specs`、`design`、`tasks`），将上述架构规范（含 500 行上限、ADR-0003/0004、Web 禁用原生弹窗、**Android 文本输入语音灵动岛评估与 IME 防遮挡审查清单**）写入 OpenSpec 自动注入规则，确保今后每次创建新变更草案时自动涵盖该维度设计。

---

## Risks / Trade-offs

- **文件行数超 500 行风险** → 目前 `system_init.py`(462)、`admin_stickers.py`(480)、`canvases_service.py`(474)、`DinoApiService.kt`(490) 均逼近上限；新增通用语音底座同样须严格拆分为 `VoiceIslandModels.kt`、`VoiceIslandOverlay.kt`、`VoiceIslandPanels.kt`、`VoiceOverlayContainers.kt`，且 `CollectionSearchSelect.vue` 独立抽离为共用组件，确保全仓三端所有非豁免手写源文件 `<= 500` 行。
- **旧版未升级 Android 客户端兼容** → 旧 App 仍可能直接调用 `GET /api/stickers/config` 与 `GET /api/canvases/config` 并只读系列数组。在后端保持这两个接口响应仍以平铺系列数组返回（仅在系列对象追加可选合集字段），同时把三层启用态与排序（优先按合集序 + 系列序）直接反映在服务端返回顺序中，确保旧版 App 不断裂。
- **1.0 老 ZIP 包导入无合集字段** → 通过预览接口显式标明 `spec_version: "1.0"` 与缺失合集，在管理端预览弹窗强制阻塞确认按钮直到管理员搜索选定或现场新建目标合集，服务端 confirm 接口双重兜底校验拒绝空合集落库。
- **单系列合集留白与多合集找图效率平衡** → 商城专场与选择器第 2 行均设置 `count <= 1` 自动折叠规则消除“一层套一层”的繁琐；管理端贴纸/画布第 1 层隐藏 0 系列合集并用新建弹窗关键字搜索兜底定位；移动端下拉与选择器 `☰` 抽屉通过展开动态灵动岛快速语音定位目标合集。
- **同窗浮层与软键盘动画协同风险** → 将独立窗口型 `DropdownMenu` 与 `ModalBottomSheet` 升级为同窗浮层后，须确保根容器正确应用 `consumeWindowInsets` / `.imePadding()` 且宿主 Activity 开启 `windowSoftInputMode="adjustResize"`（已在 `AndroidManifest.xml` 全局配置），同时抽屉内部点击事件需消费穿透并挂载 `BackHandler` 保持系统返回优先级。

---

## Migration Plan

1. **冷启动库表与存量合集自动化迁移**：
   - `models.py` 定义新表与外键，SQLite 在 `run_database_migrations_and_indexes` 为存量 `sticker_series` / `canvas_series` 补充 `collection_id` 列；
   - `services/collections/migration.py` 幂等播种 `8001~8004` 四个合集并落地 4 张内置 `4:3` 封面图至 `uploads/collections/`，按表映射规则回填所有 `collection_id IS NULL` 的系列，并执行 `0` 空值断言与 `sort_order` 初始化。
2. **Android 客户端平滑升级与二期验收精修**：
   - `DinoDatabase` 执行 `MIGRATION_18_19` 后，一期发布 `v1.4.0`（`versionCode = 31`）；二期完成通用语音灵动岛与同窗 IME 避让全端接入后升级至 `v1.4.1`（`versionCode = 32`），复用相同 `MIGRATION_18_19` 无损保留本地日记与合集缓存。
3. **测试服增量部署与 Release 构建**：
   - 完成全部二期代码改造、Web `npm.cmd run build`、Gradle 单测与编译、以及全仓 500 行上限扫描后，再次执行 `.\venv\Scripts\python.exe deploy_186.py` 增量更新 186 测试服静态产物并校验页面行为；
   - 执行 `scripts\build_apk.bat release` 产出最新签名 Release APK（`android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`）完成交付。

