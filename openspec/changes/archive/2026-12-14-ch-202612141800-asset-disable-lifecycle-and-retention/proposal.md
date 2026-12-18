## Why

当前系统中，已停用贴纸与背景画布在商城展示、兑换结算、写日记选择、存量日记编辑与详情渲染等环节存在多处严重割裂与隐性缺陷（如孩子端 Web 可绕过停用系列直接购买、编辑已停用画布套会误重新上架 `ShopItem`、Android 端进商城或选择器会全表清空 `canvas_instances` 导致存量停用画布蒸发或假冒污染 `3001`、以及贴纸历史渲染强依赖未过滤停用项的漏洞等）。本次变更旨在建立全栈统一且符合「策略 B（停售不停用 / 老用户保权）」的停用资产全生命周期治理方案，并补齐管理端单张贴纸启停与禁止符号交互规范。

## What Changes

- **全栈确立策略 B（停售不停用 / 老用户已购保权）**：
  - 商城展示（Web / Android / `/api/shop/items`）与兑换结算（`/api/shop/exchange`、`/api/stickers/exchange`、`/api/canvases/exchange`）严格校验父系列及子资产双重启用状态（画布套额外要求至少 1 个启用实例），任何停用商品均禁止在商城展示或被新购。
  - 写日记选择器（Android「我的贴纸」「我的画布」）允许用户继续选用背包中已拥有的停用资产（标「已停售」标签），未拥有或耗尽的停用资产对新日记不可见、不可选。
  - 系统内置默认画布 `3001（森林家园）` 同步遵循纯正策略 B：移除所有硬编码强塞 `3001` 的兜底；新建账号与系统自愈仅在 `3001` 及其所属「恐龙世界」系列均启用时写入初始背包，停用后已拥有老用户保留使用权、新账号不再自动发放；默认恐龙贴纸初始发放同样校验系列启用状态。
- **彻底解耦「在售目录」与「存量日记历史渲染」**：
  - 后端 `/api/stickers/config` 默认仅返回在售贴纸（对齐规格），并新增 `include_owned_inactive=true` 供选择器按策略 B 拉取，另新增轻量只读接口 `GET /api/stickers/render-map` 专供历史日记贴纸渲染。
  - 后端 `/api/canvases/config` 新增 `include_owned_inactive=true` 支持策略 B 选择器；`sync_logs_service` 清洗非法 `canvas_instance_id <= 0` 为 `NULL`。
  - **BREAKING（Room Schema v17 → v18）**：Android `LogCanvasEntity` 新增 `canvasImageUrl` 列并在 `DiaryLogSyncer` 与 `DiarySaveUseCase` 中直接快照存盘，详情/编辑页优先直读该快照；移除 `DiaryLogSyncer` 向 `canvas_instances` 伪造 `canvasSetId = 3001` 的补丁，彻底根绝存量画布蒸发与污染 `3001`。
  - 修复 Android 编辑存量停用画布进选择器未变更却写入 `0` 覆盖原画布、以及移除背景传 `0` 变兜底图的问题，统一使用 `-1` 与显式移除标记。
  - 修复孩子端 Web 日记详情页“纯背景画布、零贴纸日记不渲染画布”的问题，以及促销横幅/管理看板对停用系列的统计与播报偏差。
- **管理端补齐单贴纸启停与禁止符号交互规范**：
  - 后端新增单贴纸启停接口 `POST /api/stickers/admin/stickers/{sticker_id}/toggle-active`，串联系列启停、单品启停、编辑与 ZIP 合并导入对 `ShopItem.is_active` 的精确联动（`series.is_active && asset.is_active`，重启系列不误复活单停用子项）。
  - Vue 3 管理端画布套件卡片与贴纸详情卡片统一弃用播放器图标 `⏸️/▶️`，启用态停用按钮统一改用禁止符号 `🚫`，停用态显示绿色恢复按钮并叠加 `🚫` 禁止角标；内置 `3D恐龙` 贴纸补全删除按钮禁用锁定。
- **Android 版本升级**：客户端升级至 `v1.3.0`（`versionCode = 30`）并构建签名 Release APK。

## Capabilities

### New Capabilities
（无）

### Modified Capabilities
- `sticker-exchange-and-management`: 补齐单张贴纸启停接口与 `ShopItem` 联合联动；明确 `GET /api/stickers/config` 默认过滤停用系列/贴纸及 `include_owned_inactive=true` 策略 B；新增 `GET /api/stickers/render-map` 只读历史贴纸字典；规范默认贴纸初始赠送校验所属系列启用状态。
- `sticker-background-canvas`: 确立画布与贴纸停用后的纯正策略 B 选择器保权（含 `3001` 去硬编码）；规范 `LogCanvasEntity.canvasImageUrl` 持久化消除存量画布蒸发与 `3001` 污染；修正画布选择器移除/未选不传 `0` 脏值；修复孩子端 Web 纯画布无贴纸日记的展示。
- `shop-and-promotions`: 统一商城列表、结算接口及数据迁移在父系列+子资产层面的双重启停校验与 `ShopItem.is_active` 精确同步；促销横幅自动跳过指向已停用系列的规则。
- `admin-vue3-refactor`: 规范画布套件与单张贴纸启停交互图标（统一采用禁止符号 `🚫` + 绿色恢复图标，禁止使用 `⏸️/▶️` 播放器图标），补齐单贴纸启停 UI 与内置贴纸防误删锁定。
- `child-web-portal`: 规范孩子端 Web 贴纸/画布商城严格排除停用系列与零实例画布、日记列表/详情页改用 `/api/stickers/render-map`、以及日记详情页纯画布展示一致性。

## Impact

- **Backend (`backend/app/`)**：`services/shop/{items,migration,promotions}.py`、`services/stickers/{crud,inventory,import_export,__init__}.py`、`services/canvases_service.py`、`services/canvases/import_export.py`、`services/{log_service,system_init,admin_dashboard_service}.py`、`schemas/{assets,__init__}.py`、`routers/{stickers,admin_stickers,canvases,admin_canvases,admin_users}.py` 与 `backend/tests/test_asset_disable_lifecycle.py`。
- **Frontend & Child Web**：`frontend/src/views/canvases/components/CanvasSetDetailCard.vue`、`frontend/src/views/stickers/{StickerListView.vue,components/StickerDetailModal.vue}`、`frontend/src/styles/assets-manager.css`、`backend/app/static/js/{stickers,canvases,diary,diary_detail}.js` 及编译产物 `backend/app/static/dist/`。
- **Android (`android/`)**：`network/DinoApiService.kt`、Room 数据库 `DinoDatabase.kt`（v17→v18 `MIGRATION_17_18`）/`Entities.kt`/`Daos.kt`/`DatabaseModule.kt`、`data/sync/{DiaryLogSyncer,StickerAssetSyncer}.kt`、`data/repository/{CanvasRepository,StickerRepository}.kt`、`ui/diary/*`、`ui/sticker/*`、`build.gradle.kts`（`versionCode = 30`, `versionName = "1.3.0"`）与单元测试。
- **Docs**：`docs/android/DinoRoar_已停用贴纸画布全生命周期与已购保权开发对接文档.md`、`docs/reusable_modules_guide.md`。

