## 1. 领域术语统一与存量 4 合集定制 4:3 封面素材制作

- [x] 1.1 在 `CONTEXT.md` 中新增「主题合集 (Asset Collection)」标准领域术语及中英文命名约定，明确避免混用无约束旧称，通过通读检查术语与现有词汇无冲突
- [x] 1.2 制作并生成 4 张风格统一的 `4:3` 比例（`800×600` WebP）主题合集封面图（恐龙乐园与泡泡马特 AI 绘制；新仙剑奇侠传与仙剑奇侠传二采用 AI 绘制并对比游戏官方封面图择优按 `4:3` 高质裁切），存盘至 `backend/app/static/images/default_collections/`（`col_8001_dino_park.webp`、`col_8002_pal1.webp`、`col_8003_pal2.webp`、`col_8004_popmart.webp`），并用 Pillow 脚本校验 4 张文件均可读且宽高比严格为 `4:3`

## 2. 后端主题合集模型、冷启动幂等迁移与管理接口

- [x] 2.1 在 `backend/app/models.py` 新增 `AssetCollection` 表（表名 `asset_collections`，8001 起步自增主键，含 `name`、`description`、`cover_image_url`、`sort_order`、`is_active`、`is_deleted`、`created_at`），并为 `StickerSeries` 与 `CanvasSeries` 增加 `collection_id` 外键及索引；校验 SQLAlchemy 元数据建表正常
- [x] 2.2 在 `backend/app/schemas/`（分域维护于 `assets.py` 并通过 `__init__.py` 导出）新增主题合集请求/响应模型（`AssetCollectionResponse`、`AssetCollectionAdminResponse`、`AssetCollectionReorderRequest`、`SeriesMoveCollectionRequest`），并在 `StickerSeriesResponse`、`CanvasSeriesResponse`、`StickerSeriesCreate`、`CanvasSeriesCreate` 中增加 `collection_id` 及所属合集透传字段，验证 Pydantic Schema 导入零报错
- [x] 2.3 新建 `backend/app/services/collections/` 包（拆分为 `storage.py`、`crud.py`、`migration.py` 与 `__init__.py` 保证单文件 `< 500` 行）：实现合集 `8001+` 主键生成、`4:3` 封面图裁剪缩放（`800×600` WebP）落盘至 `uploads/collections/`、合集 CRUD、按品类筛选过滤（自动排除 0 资产合集）、非空合集防误删拦截、合集全局拖拽排序以及冷启动幂等迁移（`8001~8004` 播种、默认封面复制、存量系列前缀映射与兜底归类）
- [x] 2.4 在 `backend/app/services/system_init.py` 的 `run_database_migrations_and_indexes` 与 `init_system_data` 中补齐 `sticker_series.collection_id` / `canvas_series.collection_id` 兼容建列并接入 `ensure_collections_migrated(db)`，确保 `system_init.py` 物理行数严格 `< 500` 且在本地空库与含存量系列测试库上重复执行两次均保持幂等零孤儿
- [x] 2.5 新建 C 端路由 `backend/app/routers/collections.py`（`GET /api/collections`）与 Admin 路由 `backend/app/routers/admin_collections.py`（使用 `Depends(get_current_admin)` 保护列表/新建/编辑/`4:3` 封面上传/重排/启停/安全删除），并在 `backend/app/main.py` 注册；将 `uploads/collections/` 纳入 `backend/app/services/cleanup.py` 孤儿文件清扫白名单，通过 FastAPI TestClient 验证各接口状态码与清理保护行为

## 3. 三层有效启用态、合集级促销与 ZIP 2.0 导入导出

- [x] 3.1 扩展 `backend/app/services/sort_utils.py` 与贴纸/画布 CRUD 路由及服务（必要时拆分系列移动/重排子模块确保 `admin_stickers.py` 与 `canvases_service.py` 均 `< 500` 行）：新建/更新系列强制校验非空 `collection_id` 与同合集内名称唯一性；新增单条及批量 `move-collection` 接口与服务实现跨合集迁移末尾追加及原合集紧凑重排；在 `/api/stickers/config` 与 `/api/canvases/config` 中按合集排序+系列排序返回并过滤停用合集（策略 B 选择器保留已购停用项）
- [x] 3.2 升级 `backend/app/services/shop/items.py` 与 `migration.py`：实现 `sync_collection_shop_items_active` 并在三层有效态判定（`collection.is_active && series.is_active && asset.is_active`）中全面接入合集启用态校验，保证停用并重启合集不误复活原已停用系列或单品，且 `/api/shop/items`、`/api/shop/exchange`、`/api/stickers/exchange`、`/api/canvases/exchange` 均拦截已停用合集商品购买
- [x] 3.3 升级 `backend/app/schemas/shop_energy.py`、`backend/app/services/shop/pricing.py`、`promotions.py` 与 `collections/crud.py`：新增 `target_scope = "COLLECTION"`（支持 `ALL`/`STICKER`/`CANVAS_SET` 三态）参与最优比价与向下取整计算，在 `get_active_promotions_summary` 中输出合集优惠描述并自动剔除已停用合集规则，在 `GET /api/collections` 返回准确 `has_active_promo` 标志
- [x] 3.4 升级 `backend/app/services/pack_io_utils.py`、`services/stickers/import_export.py`、`services/canvases/import_export.py`、`routers/admin_{stickers,canvases}_io.py` 及离线工具 `scripts/animated_sticker_toolkit/zip_packager.py`：导出升级 `spec_version: "2.0"` 携带 `collections` 元数据、封面文件及 `collection_name`；导入阶段支持 `2.0` 自动按名称匹配/自动新建合集及人工改选、强制校验 `1.0` 老包必须指定目标合集，并将重名冲突检测限定在目标合集内部
- [x] 3.5 编写并运行后端 pytest 集成测试（`backend/tests/test_asset_collections.py`）：覆盖 4 大存量合集幂等迁移、三层启用态与策略 B、非空防删与跨合集迁移重排、`COLLECTION` 三态促销比价与横幅过滤、ZIP `2.0` 导出回导与 `1.0` 无合集拦截，验证全部用例 100% 通过

## 4. Vue 3 管理端重构与生产静态产物构建

- [x] 4.1 更新 `frontend/src/constants/navMenu.ts` 与 `frontend/src/router/index.ts`，在「🎨 手账资产管理」首位注册 `📚 主题合集管理`（`/admin/collections`），并新建 `frontend/src/views/collections/{CollectionListView.vue, components/CollectionCard.vue, components/CollectionFormModal.vue}`（复用 `BaseModal.vue`、`CropperDropzone.vue`、`useDragReorder.ts`、`showConfirm()` 实现 `4:3` 封面裁剪、拖拽排序、启停与空合集安全删除），验证侧边栏路由激活与样式正常
- [x] 4.2 抽离管理端共享二级下钻公共底座（确保全文件 `< 500` 行）：新建 `frontend/src/composables/useCollectionDrilldown.ts` 与 `frontend/src/components/common/{CollectionFolderGrid.vue, CollectionBreadcrumbBar.vue, MoveToCollectionModal.vue}`，并扩展 `AssetSeriesActionBar.vue` 增加 `⇄ 移动合集` 操作按钮
- [x] 4.3 改造 `frontend/src/views/stickers/StickerListView.vue`、`frontend/src/views/canvases/CanvasListView.vue` 及对应 `AddSeriesModal`/`SeriesModal` 为二级文件夹下钻视图：第 1 层支持含 0 系列空合集卡片、合集拖拽排序、整合集导出与**穿透搜索**；第 2 层支持面包屑导航、默认绑定当前合集新建/导入、合集内系列排序与单条/批量 `⇄ 移动合集`
- [x] 4.4 改造 `StickerImportModal.vue` 与 `CanvasImportModal.vue` 适配 ZIP `2.0`/`1.0`：展示包内合集信息、支持按包自动匹配/新建或一键改选目标合集/行内新建合集；对未指定合集的 `1.0` 老包阻断确认按钮并高亮引导选择或新建合集
- [x] 4.5 改造 `frontend/src/views/promotions/components/{PromotionFormModal.vue, PromotionTargetPicker.vue}`：支持新增「指定主题合集（全合集 / 仅贴纸 / 仅画布）」优惠规则与可视化选择合集，并在选择「指定系列」时顶部增加按主题合集过滤与合集名称标签；在 `frontend/` 执行类型检查与 `npm run build` 验证编译无报错且构建产物同步落入 `backend/app/static/dist/`

## 5. 孩子端 Web B1 主题合集改造

- [x] 5.1 抽离 `backend/app/static/js/shared/collection_mall.js` 并扩展 `backend/app/static/css/mall_common.css`：实现统一的 B1 `4:3` 主题合集封面墙、搜索框、`onlyUnowned` 实时重算隐藏已集齐合集、收集进度与 `🔥 特惠` 徽标、下钻顶栏合集下拉切换、以及单系列合集自动隐藏左侧 `.series-sidebar` 全宽展示样式（严禁使用原生浏览器弹窗 API）
- [x] 5.2 改造 `backend/app/templates/{stickers,canvases}.html` 与 `backend/app/static/js/{stickers,canvases}.js` 接入 `collection_mall.js`：确保画布商城自动排除 0 画布合集（如 `8004`）、贴纸商城与画布商城下钻后完整保留兑换结算、库存角标与 `lightbox.js` 大图预览，并在桌面与手机视口模拟下验证无横向溢出

## 6. Android 客户端 B1（商城）+ D（选择器）与 Room v19 升级

- [x] 6.1 拆分补充网络 DTO 与接口：从 `DinoApiService.kt` 拆出独立 `network/AssetDtos.kt`（保证两文件均 `< 500` 行），新增 `AssetCollectionDto` 并在 `StickerSeriesDto`/`CanvasSeriesDto` 增加 `collection_id` 等字段，在 `DinoApiService` 增加 `getCollections(assetType, includeOwnedInactive)` 接口；编译验证接口序列化正常
- [x] 6.2 升级 Room 数据库与本地仓库（`v18 → v19`）：在 `Entities.kt`、`Daos.kt`、`DinoDatabase.kt` 与 `DatabaseModule.kt` 新增 `AssetCollectionEntity`、`AssetCollectionDao` 与 `MIGRATION_18_19`（为 `sticker_series` 与 `canvas_series` 增补 `collection_id` 列并保留用户存量数据）；在 `StorageDirs.kt` 增加 `collections` L2 目录常量；新建 `data/repository/CollectionRepository.kt` 并在 `StickerRepository` / `CanvasRepository` 同步合集与系列映射，编写迁移单测验证无损升级
- [x] 6.3 扩展纯函数过滤工具 `AssetRetentionFilter.kt`：新增按合集归属汇总贴纸/画布收集进度、`onlyUnowned` 过滤空合集排除、`COLLECTION` 促销标记计算及选择器策略 B 合集列表构建方法，补充 JUnit 单元测试覆盖 0 画布合集排除、单系列判定、停用合集策略 B 与未拥有重算
- [x] 6.4 新建三个共享 Compose UI 底座（全文件 `< 500` 行）：`ui/common/CollectionCoverGrid.kt`（B1 2 列 `4:3` 封面墙 + 搜索 + 进度 + 促销徽标 + L2 封面缓存加载）、`ui/common/CollectionSwitchHeader.kt`（专场顶栏 `合集名 ▾` 原地快切）与 `ui/common/DualTopCollectionBar.kt`（D 方案第 1 行合集横滑 + 右端 `☰` 全部合集带封面搜索 `ModalBottomSheet` 抽屉 + 第 2 行系列胶囊且单系列自动折叠隐藏）
- [x] 6.5 改造 `StickerExchangeActivity.kt` 与 `CanvasExchangeScreen.kt` 为 B1 流程（封面墙 → 下钻专场；多系列复用 `LinkedCategorySplitPane`，单系列自动隐藏左侧栏全宽 2 列；切换合集保留贴纸购物车状态；画布商城自动排除 0 画布合集）
- [x] 6.6 改造 `StickerPickerActivity.kt`、`CanvasPickerActivity.kt` 及 `LogCreateLaunchers.kt` 为 D 流程：取消左侧栏，接入 `DualTopCollectionBar` + 100% 全宽网格（贴纸升为 4 列、画布放大展示）；支持从日记编辑器传入当前已选画布所属合集 ID 自动预定位贴纸选择器同主题合集，并执行 `./gradlew testDebugUnitTest` 全部通过

## 7. 文档同步、合规门禁、186 实库部署验证与 Release APK 生成

- [x] 7.1 撰写中文 Android 对接文档 `docs/android/DinoRoar_主题合集与移动端窄屏交互升级开发对接文档.md`，并同步更新 `docs/reusable_modules_guide.md` 登记所有新增后端、Vue 3、孩子端 Web 与 Android 共享底座模块
- [x] 7.2 运行三端源码 500 行上限自动扫描命令（覆盖 `frontend/src`、`backend/app`、`android/app/src/main/java`），确认除豁免文件外所有手写源码物理行数均 `<= 500` 行
- [x] 7.3 执行 `.\venv\Scripts\python.exe deploy_186.py` 将服务与前端静态构建产物部署至 `192.168.7.186:8081` 测试服，实测验证启动后数据库自动创建 `8001~8004` 四个主题合集、13 贴纸系列与 11 画布系列 100% 绑定非空合集、4 张 `4:3` 封面图 HTTP 200 可访问、且 `GET /api/collections?asset_type=CANVAS_SET` 自动过滤仅含贴纸的 `8004`
- [x] 7.4 升级 `android/app/build.gradle.kts` 版本至 `versionCode = 31`、`versionName = "1.4.0"`，执行 `scripts\build_apk.bat release` 构建并校验签名 Release APK（`android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`）成功生成

## 8. 验收精修：Web 合集视图/表单/系列编辑/促销排序、Android 全端语音灵动岛与全局约束沉淀

- [x] 8.1 后端补强全局排序联动与单系列原子编辑能力：`backend/app/services/sort_utils.py` 新增 `compact_global_sort_order`、`reorder_global_item` 与 `reorder_series_in_collection`，并在 `services/collections/crud.py` 接入使新建/编辑排序权重/删除空合集时全局合集 `sort_order` 连续 `1..N` 联动；扩展 `PUT /api/stickers/admin/series/{series_id}`（`StickerSeriesRenameRequest` 增加可选 `collection_id`、`sort_order`）与 `PUT /api/canvases/admin/series/{series_id}`（`CanvasSeriesUpdate` 增加可选 `collection_id`、`sort_order`），单事务原子支持改名 + 跨合集迁移 + 顺位联动 + 三层 `shop_items` 状态重算，并在 `backend/tests/test_asset_collections.py` 补充单元测试验证
- [x] 8.2 改造 Web 主题合集表单与贴纸/画布管理端交互：`CollectionFormModal.vue` 改用三段式固定头尾布局（标题栏与关闭/保存栏不随垂直滚动条滚走）并扩展 `CropperDropzone.vue` 新增 `stageMaxWidth` 收窄紧凑居中 `4:3` 裁剪舞台（保存后刷新全量联动排序值）；贴纸/画布第 1 层移除合集拖拽排序并隐藏 0 系列空合集（删空/移空自动退回第 1 层、`CollectionCard.vue` 禁用 0 系列空跳转）；抽离 `CollectionSearchSelect.vue` 接入新建/导入/移动弹窗搜索定位全量合集；新增通用 `SeriesEditModal.vue` 将系列卡片 `✏️` 铅笔按钮升级为同弹窗修改名称、归属合集（含停用提示）与合集内顺位，并清除卡片与 `useAssetSeriesList.ts` 废弃行内重命名死代码
- [x] 8.3 调整 `frontend/src/views/promotions/components/PromotionRuleRow.vue` 优惠规则作用范围 `<select>` 顺序，确保「指定主题合集」排在第 2 位（`ALL` → `COLLECTION` → `ITEM_TYPE` → `SERIES`），执行 `npm.cmd run build` 验证 `vue-tsc -b && vite build` 零错误且输出至 `backend/app/static/dist/`
- [x] 8.4 抽离 Android 全端通用语音灵动岛与同窗防 IME 遮挡底座（`ui/common/voice/{VoiceIslandModels,VoiceIslandOverlay,VoiceIslandPanels,VoiceOverlayContainers}.kt`，单文件均 `< 500` 行）：提供 `LocalSttCoordinator` 并从 `MainActivity.kt` 与 `ExternalProtectedActivity.kt` 统一注入，支持单字段搜索去标点、受控 `visible` 隐藏即中断录音、底距避让、`VoiceEnabledBottomSheetOverlay` 同窗抽屉与 `VoiceEnabledDialogContainer` 同窗弹窗，同时将 `LogCreateSttComponents.kt` 重构复用该通用底座确保写日记页 0 回归
- [x] 8.5 改造 Android 商城与选择器交互：为 `CollectionSwitchHeader.kt` 增加带关键字搜索文本框的同窗合集切换下拉（仅展开下拉时动态浮现语音灵动岛、收起即隐、列表与灵动岛均自动避让 IME），为 `CollectionCoverGrid.kt` 封面墙接入搜索语音灵动岛（避让底栏/IME），并将 `DualTopCollectionBar.kt` 的 `☰` 抽屉迁移至同窗 `VoiceEnabledBottomSheetOverlay`（仅展开抽屉时动态浮现语音灵动岛，抽屉本体、搜索框与灵动岛均不被 IME 遮挡）
- [x] 8.6 为 Android「我的日记」与「关系人管理」全链路及日常文本弹窗接入通用语音灵动岛并验证防遮挡：`DiaryListTab.kt`（避让右下角 `+` FAB 与 IME）、`FilterBottomSheet.kt`（同窗筛选抽屉动态语音搜人）、`PersonEditScreen.kt`（姓名联动 `PinyinUtils` 首字母 + 关系双字段切换）、`PersonSelectScreen.kt`（避让已选底栏 + `QuickCreateFormalPersonDialog`）、`CategorySelectScreen.kt`、`CategoryNameInputDialog` 与 `LogCreatePersonDialog`；执行 `.\gradlew.bat testDebugUnitTest compileDebugKotlin` 验证全部单测与编译通过
- [x] 8.7 将「Android 文本输入语音灵动岛默认接入、按需动态显隐与 IME 防遮挡规范」写入仓库根目录 `AGENTS.md` 与 `openspec/config.yaml`（`context` 及 `rules`），同步更新 `docs/reusable_modules_guide.md` 与 `docs/android/DinoRoar_主题合集与移动端窄屏交互升级开发对接文档.md`
- [x] 8.8 执行全仓三端 500 行上限扫描（确认 `OVER_500_COUNT=0`），运行 `.\venv\Scripts\python.exe deploy_186.py` 将精修后的服务端与前端静态构建部署至 `192.168.7.186:8081` 实测校验；升级 `android/app/build.gradle.kts` 版本至 `versionCode = 32`、`versionName = "1.4.1"` 并运行 `scripts\build_apk.bat release` 校验最新签名 Release APK 成功生成


