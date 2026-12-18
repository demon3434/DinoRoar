# DinoRoar 主题合集（Asset Collection）与移动端窄屏交互升级开发对接文档

> **关联变更**：`ch-202612161039-asset-theme-collections`  
> **适用范围**：服务端（FastAPI / SQLite）、Android 客户端（Room v19 + Jetpack Compose）  
> **前置架构规范**：[ADR-0003 存储分层与公共素材规范](../adr/0003-android-storage-tier-and-public-asset-standard.md)、[ADR-0004 全栈拆分解耦规范](../adr/0004-fullstack-modular-architecture-and-reuse-standard.md)

---

## 一、领域模型与核心约束

1. **共享顶层模型 — 主题合集（`AssetCollection` / `asset_collections`）**
   - 贴纸系列（`sticker_series`）与画布系列（`canvas_series`）共同外键挂载于同一张 `asset_collections` 表。
   - **独立整数主键段**：`8001` 起步自增（禁止使用字符 key 作为主键或外键；贴纸系列保持 `101+`，画布系列保持 `1+`，完全独立不冲突）。
   - **强制归属与同合集内唯一性**：任意系列必须归属于某一个未删除的 `AssetCollection`；不同主题合集允许存在同名系列（如均有“角色精选”），同一合集下禁止重名。

2. **存量 4 大默认主题合集与迁移规则**
   - `8001 恐龙乐园`（`col_8001_dino_park.webp`）：承载内置 `3D恐龙`、`恐龙世界` 及未匹配关键词的存量系列。
   - `8002 新仙剑奇侠传`（`col_8002_pal1.webp`）：承载所有 `新仙剑*` 贴纸与画布系列（含早期停用的 `7 新仙剑` 9 套画布及后续 `8~12` 系列）。
   - `8003 仙剑奇侠传二`（`col_8003_pal2.webp`）：承载所有 `仙剑2*` 贴纸与画布系列。
   - `8004 泡泡马特`（`col_8004_popmart.webp`）：合并收录泡泡马特（含泡泡玛特）联名盲盒贴纸（仙剑节日系列 & 仙剑乐器系列），**0 套画布**。

3. **三层有效启用态与策略 B（停售不停用、已购保权）**
   - 商品是否在商城上架与可购买由三层联动严格判定：`collection.is_active && series.is_active && asset.is_active`（且三者均 `is_deleted == False`）。
   - **合集复启不误复活子项**：停用主题合集仅将下属商品对应的 `ShopItem.is_active` 置为 `False`，不改写子系列或单品的原始 `is_active`；重新启用合集时精确恢复原启用状态，原本已停用的系列或单品保持停用。
   - **策略 B 选择器保权**：请求 `?include_owned_inactive=true` 且用户持有对应资产库存/背包解锁记录时，已停用合集及已停售资产仍保留在选择器中并标记 `isDiscontinued = true`；耗尽或未购项彻底隐藏。

---

## 二、服务端接口契约（FastAPI）

### 2.1 新增公共接口：`GET /api/collections`
- **Query 参数**：
  - `asset_type`（可选）：`"STICKER"` | `"CANVAS_SET"`。传 `"CANVAS_SET"` 时，仅返回下属存在至少 1 个活跃画布套件的合集（自动过滤如仅含贴纸的 `8004 泡泡马特`）。
  - `include_owned_inactive`（布尔，默认 `false`）：为 `true` 且携带有效用户 Token 时，按策略 B 额外保留用户已购资产所在的停用合集。
- **响应体（`List<AssetCollectionDto>`）**：
  ```json
  {
    "id": 8002,
    "name": "新仙剑奇侠传",
    "description": "少年李逍遥结缘赵灵儿，携手林月如、阿奴闯荡江湖、仗剑除魔，共赴守护苍生的仙侠传奇",
    "cover_image_url": "/static/uploads/collections/col_8002_pal1.webp",
    "sort_order": 2,
    "is_active": true,
    "is_deleted": false,
    "created_at": "2026-12-16T00:00:00",
    "sticker_series_count": 4,
    "sticker_count": 482,
    "canvas_series_count": 6,
    "canvas_set_count": 187,
    "has_active_promo": true
  }
  ```

### 2.2 `/api/stickers/config` 与 `/api/canvases/config` 新增透传字段
每个 `StickerSeriesDto` 与 `CanvasSeriesDto` 均向后兼容新增以下可空/默认字段（零客户端 ID 转换映射）：
- `collection_id: Int? = null`
- `collection_name: String? = null`
- `collection_sort_order: Int = 0`
- `collection_is_active: Boolean = true`
- `collection_cover_image_url: String? = null`

返回顺序统一按 `(collection_sort_order ASC, series.sort_order ASC, series.id ASC)` 排序。

### 2.3 合集级促销作用域（`PromotionTarget.target_scope = "COLLECTION"`）
- 促销规则新增 `target_scope = "COLLECTION"`，`target_id` 为 `asset_collections.id`，`target_type` 支持三态：
  - `"ALL"`：对该合集下的贴纸与画布全部生效；
  - `"STICKER"`：仅对该合集下的贴纸生效；
  - `"CANVAS_SET"`：仅对该合集下的画布生效。
- 计价仍遵守 ADR-0002：多规则取最低价、百分比折扣向下取整（`math.floor`）、保底 `1` 蛋能量。
- `GET /api/promotions/active-summary` 自动剔除已停用主题合集规则及停用合集下的系列规则；`GET /api/collections` 返回实时计算的 `has_active_promo`。

---

## 三、Android 客户端架构升级说明

### 3.1 Room 数据库 `v18 → v19` 与 ADR-0003 存储分层
- **实体与迁移**（`Entities.kt`、`Daos.kt`、`DinoDatabase.kt`、`DatabaseModule.kt`）：
  - 新增 `@Entity(tableName = "asset_collections") AssetCollectionEntity` 与 `AssetCollectionDao`；
  - `StickerSeriesEntity` 与 `CanvasSeriesEntity` 新增 `@ColumnInfo(name = "collection_id") val collectionId: Int? = null`；
  - `MIGRATION_18_19` 创建 `asset_collections` 表并为 `sticker_series`、`canvas_series` 增补 `collection_id` 列，**100% 无损保留存量日记、多媒体附件与画布绑定记录**；
  - `CanvasInstanceDao.getCollectionIdByInstanceId(instanceId)` 提供日记已选画布到所属主题合集的反查能力。
- **L2 服务器公共素材封面缓存**（`StorageDirs.kt`、`CollectionRepository.kt`）：
  - 新增 `StorageDirs.COLLECTION_COVERS_ASSET_TYPE = "collections"`，合集 4:3 封面图物理缓存落入 `cacheDir/server_scoped/collections/`；
  - 同服切换账号时复用封面缓存，切换服务器或主动断连时随 `SessionResetCoordinator` 的 `FULL_SERVER_RESET` 整目录清空；
  - 仅在拉取全量 `assetType == null` 时于单个 `database.withTransaction` 原子替换 `asset_collections` 表，防止画布单品类同步冲掉贴纸独占合集 `8004`。

### 3.2 窄屏交互分流：商城 B1 vs 选择器 D
| 场景 | 交互方案 | 核心共享底座与交互特性 |
| :--- | :--- | :--- |
| **贴纸商城 / 画布商城**<br>（`StickerExchangeActivity`、`CanvasExchangeScreen`） | **B1 封面墙下钻** | 1. 保留 `HandcraftShopMenuScreen` 双入口；<br>2. 首屏展示 2 列 `4:3` 合集封面墙（`CollectionCoverGrid.kt`：顶部搜索 + 封面墙语音灵动岛避让底栏与 IME、进度条、`🔥 特惠`、`onlyUnowned` 实时隐藏已集齐合集、画布商城自动排除 `8004`）；<br>3. 下钻专场日常浏览态**隐藏语音灵动岛**，顶部提供 `CollectionSwitchHeader.kt`（`← 全部合集` + `合集名 ▾`）；点开切换下拉触发同窗 `CollectionSwitcherDropdownOverlay`，顶部支持关键字输入并在展开时动态浮现语音灵动岛（自动避让 IME，原地切合集不清空购物车）；<br>4. 多系列复用 `LinkedCategorySplitPane`，**单系列合集自动隐藏左侧栏全宽 2 列**；<br>5. 专场内系统返回键优先退回封面墙。 |
| **贴纸选择器 / 画布选择器**<br>（`StickerPickerActivity`、`CanvasPickerActivity`） | **D 双顶栏 + 全宽网格** | 1. **彻底移除左侧栏**，改用 `DualTopCollectionBar.kt`：第 1 行合集横滑胶囊 + 右端 `☰`（常规浏览态隐藏语音灵动岛，点击 `☰` 打开同窗 `CollectionIndexSheetOverlay` / `VoiceEnabledBottomSheetOverlay` 搜索抽屉时动态浮现语音灵动岛，抽屉、搜索框与灵动岛三者避让 IME 互不遮挡）；第 2 行系列胶囊（**单系列自动折叠隐藏**）；<br>2. 下方内容 100% 全宽展示：**贴纸选择器升为 4 列紧凑网格**（保持 `12` 张上限），**画布选择器全宽显示大图与比例切换**；<br>3. **同主题智能预定位**：`LogCreateScreen.kt` 打开贴纸选择器时传入 `current_canvas_collection_id` Intent Extra，若存在且可见则自动定位至当前画布相同的主题合集。 |

### 3.3 全端语音灵动岛底座与服务端精细化协同补充
- **Android 通用语音灵动岛（`ui/common/voice/`）**：
  - `MainActivity` 与 `ExternalProtectedActivity` 通过 `CompositionLocalProvider(LocalSttCoordinator provides sttCoordinator)` 统一向下提供 STT 协调器；
  - `DinoVoiceIslandOverlay` 支持受控 `visible` 动态显隐（隐藏即安全终止录音会话）、`isSearchField = true` 自动清理识别句末标点，以及跟随软键盘上浮并收紧边距；
  - 已统一覆盖：商城封面墙、商城同窗切换下拉（展开浮现）、选择器 `☰` 抽屉（展开浮现）、我的日记列表与筛选抽屉（避让 `+` FAB 与 `FilterBottomSheet`）、关系人选择/编辑/分类选择与日常新建弹窗（`CategoryNameInputDialog`、`QuickCreateFormalPersonDialog`、`LogCreatePersonDialog`），技术凭据类输入豁免。
- **服务端与管理端同步细节（2026-12-16 精修）**：
  - 主题合集新增/编辑/删除统一联动重排全量连续 `sort_order`（`1..N`）；
  - `PUT /api/admin/stickers/series/{series_id}` 与 `PUT /api/admin/canvases/series/{series_id}` 新增支持原子更新 `name`、`collection_id` 与合集内 `sort_order`，迁入/迁出自动完成双向顺延并按合集×系列×子资产三层重算 `ShopItem.is_active`。

---

## 四、移动端回归验收检查清单

- [ ] **360dp 窄屏无截断**：在 360dp 宽度真机/模拟器中，贴纸商城、画布商城、4 列贴纸选择器、全宽画布选择器均无横向滚动溢出或文字遮挡。
- [ ] **0 画布合集排除**：画布商城封面墙与画布选择器中不显示仅含贴纸的 `8004 泡泡马特`。
- [ ] **单系列自适应**：进入仅含 1 个系列的主题合集（如 `8001 恐龙乐园`）时，商城隐藏左侧系列栏并全宽 2 列展示；选择器隐藏第 2 行系列胶囊条。
- [ ] **编辑器同主题预定位**：先为日记选择《新仙剑奇侠传》或《仙剑奇侠传二》画布，再点“加贴纸”，验证贴纸选择器默认已打开同主题合集。
- [ ] **购物车与返回流**：贴纸商城在不同合集间切换或退回封面墙后，已加入购物车的贴纸数量与总价保持不变；专场内按物理/手势返回先回到封面墙，再次返回才退出商城 Activity。
- [ ] **语音灵动岛动态显隐与 IME 防遮挡**：商城专场/选择器浏览态隐藏语音胶囊，展开合集切换下拉或 `☰` 抽屉时动态浮现；弹起软键盘输入关键字时，下拉列表、抽屉、搜索框及「我的日记」/「关系人」弹窗按钮与语音灵动岛均不被遮挡。
- [ ] **Room v18 → v19 无损升级**：覆盖安装旧版本数据库后打开 App，验证历史日记、画布绑定、贴纸背包 100% 完好，切服后 `server_scoped/collections/` 被清空。

