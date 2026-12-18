## Why

随着手账贴纸与背景画布素材库持续扩充（测试服实库已达 13 套贴纸系列 1,011 张、11 套画布系列 372 套，且同一 IP 如《新仙剑》《仙剑2》各自拆分为多套贴纸与画布系列），当前平铺的单层系列导航已出现明显的浏览杂乱、长列表性能下降与跨品类主题割裂问题；而在手机端（约 360dp 窄屏）直接将左侧系列栏拆成两级联动列表，又会严重挤压右侧展示区宽度，导致商城 2 列图片卡片与选择器 3 列网格无法正常排版。本次变更旨在建立全栈共享的一级「主题合集（`AssetCollection`）」收纳架构，并面向大屏 Web 与窄屏移动端提供差异化的最优分层交互，同时打通合集级促销、ZIP 2.0 归属迁移与存量资产一键平滑升级。

## What Changes

- **领域模型与术语统一：新增共享一级「主题合集（`AssetCollection`）」表及强绑定外键**
  - 在 `CONTEXT.md` 确立领域术语 **主题合集（Asset Collection）**；后端 `models.py` 新增 `asset_collections` 表（独立数字主键从 **`8001`** 起步），包含 `id`、`name`、`description`、`cover_image_url`（标准 `4:3` 比例）、`sort_order`、`is_active`、`is_deleted`、`created_at`。
  - **BREAKING（强制归属约束）**：`sticker_series` 与 `canvas_series` 各自新增非空关联列 `collection_id`（外键指向 `asset_collections.id`）；新建、编辑、ZIP 导入全链路强制校验系列必须归属至有效合集。
  - 升级全栈有效启用态为**三层联合判定**（`collection.is_active && series.is_active && asset.is_active`），精确联动 `ShopItem.is_active` 并严格保留策略 B（停售不停用 / 老用户已购保权，重新启用合集绝不误复活原本单独停用的系列或单品）；合集下存在任意未删除贴纸或画布系列时禁止删除；同名系列唯一性约束收口至「同一合集内部唯一」，不同合集允许复用相同系列名（如均包含 `战斗场景`、`人物立绘`）。

- **存量 4 大主题合集定制 `4:3` 封面与冷启动幂等迁移**
  - 设计并生成风格统一的 4 张 `4:3`（`800×600` WebP）主题合集封面图（优先 AI 定制绘制，仙剑系列若 AI 图不如游戏官方封面美观则直接选用游戏官方封面图高质 `4:3` 裁剪）并内置于 `backend/app/static/images/default_collections/`：
    - `8001 恐龙乐园`（承接贴纸 `3D恐龙` + 画布 `恐龙世界`，各 1 个系列）
    - `8002 新仙剑奇侠传`（合并承接新仙剑 4 套贴纸系列 + 6 套画布系列，含早期存量 `新仙剑` 画布与分卷/战斗/水墨系列）
    - `8003 仙剑奇侠传二`（承接仙剑2 7 套贴纸系列 + 4 套画布系列）
    - `8004 泡泡马特`（合并承接泡泡马特仙剑盲盒节日与乐器 2 套贴纸系列，**0 画布**，用于验证纯贴纸合集在画布商城/选择器中的自动过滤体验）
  - 通过 `system_init.py` 委托独立迁移模块执行启动幂等迁移与自动补库，确保正在运行的 186 测试服与未来生产库在升级启动后自动完成合集创建、封面落地与存量系列归属。

- **手机端窄屏双模式体验升级（Android 商城 B1 封面墙下钻 + 选择器 D 去左栏双层顶栏全宽）**
  - **手账商城（B1 分馆封面墙 → 下钻专场）**：保留「贴纸商城」「画布商城」双入口；各自首屏改为 **2 列 `4:3` 主题合集封面墙**（自带搜索框、「未拥有」实时重算、收集进度与 `🔥 特惠` 徽标），并按当前品类自动过滤空合集（例如画布商城自动隐藏无画布的 `8004 泡泡马特`）；点入合集专场后顶部支持 `合集名 ▾` 原地快切，多系列合集沿用左系列栏 + 右 2 列卡片，**单系列合集（如 `8001 恐龙乐园`）自动隐藏左侧栏全宽展示**，消除多余套娃层级。
  - **写日记选择器（D 去左栏双层顶栏 + 100% 全宽）**：`StickerPickerActivity` 与 `CanvasPickerActivity` 彻底取消左侧分类栏，改为顶部第 1 行合集横向胶囊条（自动过滤无符合条件资产的合集 + 最右 `☰` 全部合集网格抽屉与搜索）+ 第 2 行当前合集下二级系列胶囊（单系列合集自动折叠隐藏第 2 行）+ 下方 **100% 全宽内容区**（贴纸选择器升级为 **4 列**高密度网格，画布选择器宽幅画布图更大更清晰；打开贴纸选择器时若当前日记已选某合集画布，自动智能预定位到同一合集）。
  - **BREAKING（Room Schema v18 → v19）**：Android Room 新增 `asset_collections` 表及 `sticker_series.collection_id`、`canvas_series.collection_id` 列（提供无损 `MIGRATION_18_19`）；合集封面图物理缓存严格落入 ADR-0003 L2 服务器公共目录 `cacheDir/server_scoped/collections/`。

- **孩子端 Web 商城同步 B1 升级**
  - 保留 `mall.html` 双商城入口；`/stickers` 与 `/canvases` 同步改造为「`4:3` 主题合集封面墙 → 下钻合集专场（左系列栏 + 右大网格 / 单系列自动收起左栏 + 顶栏合集切换）」，自动过滤无对应品类资产的合集并支持搜索、实时未拥有重算与促销角标。

- **Vue 3 管理端全盘操作流重构**
  - 侧边栏「🎨 手账资产管理」下新增独立入口 **`📚 主题合集管理`（`/admin/collections`）**，作为**主题合集全局排序的唯一收口**，提供合集新建/编辑、`4:3` 封面裁剪（复用并增强 `CropperDropzone.vue`：固定弹窗标题栏与底栏不随滚动条滚动、收窄并紧凑居中 `4:3` 裁剪画布背景消除过宽留白）、**排序权重全量联动重排**（新建插队、编辑改权重或删除空合集时其余合集自动连续 `1..N` 重排）、全局拖拽排序、总启停开关、跨品类系列统计（0 系列品类徽标禁止空跳转）及直达贴纸/画布下钻视图的快捷跳转。
  - **`🦄 贴纸管理`（`/admin/stickers`）与 `🖼️ 画布管理`（`/admin/canvases`）升级为二级文件夹下钻视图**：第 1 层仅展示该品类下至少含 1 个系列的主题合集文件夹（自动隐藏诸如无画布的 `8004 泡泡马特` 等 0 系列空合集），**不允许在贴纸/画布管理页调整主题合集排序**（仅允许进入第 2 层调整合集内部系列排序），支持整合集导出与**穿透搜索**直达匹配的系列或单品；第 2 层展示面包屑导航、本合集内系列拖拽排序、**单个系列卡片 `✏️` 铅笔编辑升级为统一「编辑系列弹窗（`SeriesEditModal.vue`）」一站式原子修改系列名称、归属主题合集（支持关键字搜索全量合集与停用合集警示）及合集内排序顺位（含跨合集同时改名迁移）**、单条/批量 `⇄ 移动合集`、导入到当前合集与系列勾选导出；**新建贴纸系列 / 新建画布系列（以及导入、编辑、跨合集移动）弹窗仍加载全量未删除合集（含 0 系列合集）并提供关键字搜索定位主题合集能力**（第 2 层打开时默认自动定位当前合集，新建归属于其他合集时保存后自动进入目标合集）。

- **促销活动新增「主题合集（`COLLECTION`）」优惠维度**
  - `PromotionTarget.target_scope` 新增 `"COLLECTION"`，`target_id` 指向 `asset_collections.id`，`target_type` 支持三态（`ALL` 全合集贴纸+画布、`STICKER` 仅合集贴纸、`CANVAS_SET` 仅合集画布），接入计价引擎参与向下取整与最优比价；生效活动横幅与商城封面墙自动联动渲染合集优惠并自动跳过已停用合集。
  - 管理端优惠规则作用范围下拉框顺序明确为：**`🌟 全场通用` → `📚 指定主题合集`（排第 2 位）→ `📦 按商品大类` → `📁 指定系列`**，支持选择适用类型（全合集 / 仅贴纸 / 仅画布），且既有「指定系列」选择器增加按合集筛选与合集标签展示。

- **ZIP 导入导出规范升级为 `2.0`（向下兼容 `1.0`）**
  - 导出贴纸包或画布包时写入 `spec_version: "2.0"`，在 `pack_info.json` 中携带 `collections` 元数据及各系列的 `collection_name`，并将合集封面图片打入 `collections/` 目录实现跨服务器完整迁移。
  - 导入 `2.0` 包自动按名称匹配现有合集或自动新建合集及封面（同时允许管理员通过搜索定位改选目标合集）；导入老版 `1.0` 包时强制管理员在预览弹窗搜索选择或现场新建目标合集后才可确认落库；离线工具 `scripts/animated_sticker_toolkit` 同步支持可选合集字段。

- **Android 全端通用语音灵动岛按需动态接入与全局研发约束**
  - **贴纸/画布商城专场（B1 下钻）**：顶栏 `合集名 ▾` 切换下拉控件顶部新增关键字搜索框；**不展开下拉时严禁展示语音灵动岛，仅在展开合集切换下拉时动态浮现语音灵动岛**，收起即隐藏，且下拉搜索框与灵动岛均自动避让输入法（IME）；商城首屏封面墙搜索栏同步接入语音灵动岛。
  - **贴纸/画布选择器（D 方案）**：平时不展示语音灵动岛；**点击顶栏右端 `☰` 唤出「选择主题合集」抽屉时动态浮现语音灵动岛**，抽屉本体与灵动岛均采用同窗 IME 自适应机制，**绝不被软键盘遮挡**且不发生手势冲突，关闭抽屉即隐藏。
  - **日常文本输入页与弹窗顺手接入**：将「我的日记」（`DiaryListTab` 避让右下角 `+` FAB 与 IME、`FilterBottomSheet` 动态语音搜人）、「关系人管理」全链路（`PersonEditScreen` 姓名联动拼音首字母 + 关系双字段切换、`PersonSelectScreen` 避让已选底栏 + 快速新增弹窗、`CategorySelectScreen`、`PersonCategoryManageScreen` 分类命名弹窗）及 `LogCreatePersonDialog` 一并接入通用语音灵动岛；纯技术凭证类输入框（登录账号密码、服务器 IP/URL、安全锁设置）明确豁免。
  - **全局研发规范沉淀**：将「Android 文本输入语音灵动岛默认接入、按需动态显隐与 IME 防遮挡规范」写入仓库根目录 `AGENTS.md` 与 `openspec/config.yaml`，确保今后每次出新 change 方案均自动评估。

- **186 测试服部署、文档与 Android Release 发版**
  - 全量实现与验收精修后通过 `deploy_186.py` 部署至 186 测试服务器并验收实库数据与封面；Android 客户端升级版本号至 `v1.4.0`（一期）/ `v1.4.1`（`versionCode = 32`，二期语音与体验精修）并构建签名 Release APK；同步更新 `docs/android/` 中文对接文档与 `docs/reusable_modules_guide.md`。

## Capabilities

### New Capabilities
- `asset-collections`: 定义跨贴纸与画布共享的一级「主题合集（`AssetCollection`）」核心数据模型（`8001` 起步）、`4:3` 封面存储与裁剪、强制归属约束、主题合集全局排序权重连续联动、单系列同事务原子编辑（名称 + 归属合集 + 合集内顺位）、三层有效启用态（合集×系列×单品）与策略 B、删除防孤儿、跨合集系列迁移、存量 4 合集 AI 定制封面与启动幂等迁移，以及 Android Room v19 与 ADR-0003 L2 缓存隔离规范。

### Modified Capabilities
- `shop-and-promotions`: 新增 `COLLECTION` 促销作用域（支持全合集 / 仅贴纸 / 仅画布三态，管理端作用范围下拉排第 2 位）、`collection_id` 参与最优比价与横幅过滤规则、三层启用态在统一商城与兑换校验中的强一致性，以及管理端合集促销配置与按合集分组的系列选择器。
- `sticker-import-export`: 升级贴纸与画布 ZIP 导入导出引擎至 `2.0`（携带 `collections` 元数据与封面文件），保留 `1.0` 老包兼容并在导入预览阶段强制搜索指定或新建目标合集，收口同名冲突检查至目标合集内部，并同步更新离线打包工具元数据支持。
- `sticker-exchange-and-management`: 新增贴纸系列强制归属 `collection_id` 与三层启用态联动；Android 贴纸商城升级为 B1（`4:3` 封面墙附语音搜索 → 下钻专场、单系列隐藏左栏、顶栏 `合集名 ▾` 下拉带关键字搜索与展开时动态语音灵动岛、防 IME 遮挡）；Android 贴纸选择器升级为 D（去左栏双层顶栏 + `☰` 全部合集网格抽屉含搜索与展开时动态语音灵动岛防 IME 遮挡 + 单系列折叠第二行 + 全宽 4 列网格 + 智能跟随当前日记画布合集）。
- `sticker-background-canvas`: 新增画布系列强制归属 `collection_id` 与三层启用态联动；Android 画布商城升级为 B1（`4:3` 封面墙自动隐藏 0 画布合集并支持语音搜索 → 下钻专场、顶栏下拉带搜索与动态语音灵动岛防 IME 遮挡、单系列隐藏左栏）；Android 画布选择器升级为 D（去左栏双层顶栏 + `☰` 全部合集网格抽屉含搜索与动态语音灵动岛防 IME 遮挡 + 单系列折叠第二行 + 100% 全宽画布卡片）。
- `admin-vue3-refactor`: 管理端侧边栏新增 `📚 主题合集管理` 主控台页面（唯一合集排序入口，含固定标题/底栏的合集弹窗、紧凑 `4:3` 裁剪画布及排序权重联动刷新）；贴纸管理与画布管理统一升级为「非空合集文件夹 → 系列文件夹」二级下钻视图（自动隐藏该品类 0 系列空合集、禁止合集拖拽排序、支持穿透搜索、合集内系列拖拽排序、单系列 `✏️` 弹窗一站式改名/改合集/改顺位、`⇄ 移动合集`、整合集导出与新建弹窗内搜索定位全量主题合集）。
- `child-web-portal`: 孩子端 Web 贴纸商城（`/stickers`）与画布商城（`/canvases`）同步升级为 B1 主题合集封面墙 → 下钻专场交互（自动隐藏空合集、搜索、实时未拥有重算、收集进度、促销角标、顶栏合集切换与单系列全宽展示）。
- `stt-voice-input`: 抽离 Android 全端通用语音灵动岛与同窗 IME 防遮挡底座（`ui/common/voice/` + `LocalSttCoordinator`），落地按需动态显隐机制（商城切换下拉与选择器 `☰` 抽屉展开即现、收起即隐），顺手接入「我的日记」「关系人管理」及日常输入弹窗，并将语音灵动岛全局研发约定沉淀至 `AGENTS.md` 与 `openspec/config.yaml`。

## Impact

- **后端（`backend/app/`）**：`models.py`、`schemas/{assets,shop_energy,__init__}.py`、`services/sort_utils.py`、`services/collections/*`（含全局排序联动、迁移与封面存储）、`services/system_init.py`、`services/shop/{items,pricing,promotions,migration}.py`、`services/stickers/*`、`services/canvases_service.py`、`services/canvases/import_export.py`、`services/pack_io_utils.py`、`services/cleanup.py`、`routers/{collections,admin_collections,stickers,admin_stickers,admin_stickers_io,canvases,admin_canvases,admin_canvases_io,shop}.py`、`main.py`、静态默认封面 `static/images/default_collections/` 及 pytest 测试套件。
- **Vue 3 管理端（`frontend/src/`）**：`constants/navMenu.ts`、`router/index.ts`、`views/collections/*`、共享下钻与编辑底座 `components/common/{CropperDropzone,CollectionFolderGrid,CollectionBreadcrumbBar,MoveToCollectionModal,CollectionSearchSelect,SeriesEditModal,ImportCollectionSelector,AssetSeriesActionBar,AssetSeriesHeader}.vue` 与 `composables/{useCollectionDrilldown,useAssetSeriesList}.ts`、`views/stickers/*`、`views/canvases/*`、`views/promotions/*`、`styles/{collections,assets-manager}.css` 及构建输出 `backend/app/static/dist/`。
- **孩子端 Web（`backend/app/`）**：`static/js/shared/collection_mall.js`、`static/css/{mall_common,stickers}.css`、`templates/{stickers,canvases}.html`、`static/js/{stickers,canvases}.js`。
- **Android 客户端（`android/`）**：`MainActivity.kt`、`data/local/{Entities,Daos,DinoDatabase,StorageDirs}.kt`（Room v18→v19 `MIGRATION_18_19`）、`network/{DinoApiService,AssetDtos}.kt`、`data/repository/{CollectionRepository,StickerRepository,CanvasRepository}.kt`、`ui/common/{ExternalProtectedActivity,CollectionCoverGrid,CollectionSwitchHeader,DualTopCollectionBar}.kt`、通用语音底座 `ui/common/voice/{VoiceIslandModels,VoiceIslandOverlay,VoiceIslandPanels,VoiceOverlayContainers}.kt`、`ui/diary/{AssetRetentionFilter,CollectionRetentionFilter,CanvasExchangeScreen,CanvasPickerActivity,LogCreateSttComponents,LogCreateDialogs}.kt`、`ui/sticker/{StickerExchangeActivity,StickerPickerActivity}.kt`、`ui/main/components/{DiaryListTab,FilterBottomSheet}.kt`、`ui/person/{PersonEditScreen,PersonSelectScreen,CategorySelectScreen,components/PersonManageDialogs,components/PersonSelectComponents}.kt`、`build.gradle.kts`（一期 `versionCode = 31` / `1.4.0`，二期 `versionCode = 32` / `1.4.1`）与单元测试。
- **离线工具、全局规范、文档与交付产物**：`scripts/animated_sticker_toolkit/zip_packager.py`、`AGENTS.md`、`openspec/config.yaml`、`CONTEXT.md`、`docs/reusable_modules_guide.md`、`docs/android/DinoRoar_主题合集与移动端窄屏交互升级开发对接文档.md`、186 测试服线上升级验证、签名 Release APK（`android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`）。

