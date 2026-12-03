# Proposal

## Why

经全仓库架构体检，DinoRoar 当前在 **Frontend（Vue 3 管理端）**、**Backend（Python + 孩子端 Web）** 和 **Android（Kotlin / Compose）** 三端均存在大量超过 500 行上限的巨型文件（在用超限文件共 25 个）以及显著的跨模块重复代码（尤以“贴纸 ↔ 画布”三端 1:1 镜像复制、前端 24 个弹窗手写防误触与 ESC 监听、后端 ZIP 导入导出整文件克隆最为突出），同时仓库内残留约 7,500 行已无任何路由或 `import` 指向的历史遗留文件，并暴露出 5 处隐蔽缺陷（含 Android 锁屏状态误写持久化字段、后端预览接口缺失 `import os` 等）。为统一追踪全仓重构进度并严格控制风险，本次设立一个全仓级变更，划分为 **5 个独立阶段**，每阶段独立开发、部署验证并经确认后再进入下一阶段。

## What Changes

本变更按以下 **5 个受控阶段**顺序推进（每阶段独立完成开发、构建、部署/真机验证与用户确认门禁）：

1. **阶段 1：过时与零引用文件核验清理**
   - 二次全仓复核确认零路由/零 `import` 引用后，清理已由 Vue 3 SPA 接管的旧版 `backend/app/templates/admin_*.html`、`login.html`、`backend/app/static/js/admin_*.js`、`admin_*.css`（24 个文件，保留全部在用孩子端 8 个页面模板与 JS），以及 `frontend/src/` 下 14 个零引用孤儿文件。
2. **阶段 2：Frontend（Vue 3 管理端）弹窗底座、重复抽象与超限文件拆分**
   - 建设 `useModalStack` + `BaseModal` + `useConfirm` 统一底座，消除 24 个弹窗的重复遮罩防误触与 ESC 样板；
   - 抽离 `useDragReorder`、`useZipExportImport`、`useImageCropper`、`CropperDropzone`、`PaginationBar`、`utils/format.ts`；
   - 拆解全部 7 个超 500 行文件（`main.css`、`CheckinConfigView`、`EnergyLedgerView`、`CanvasImportModal`、`CanvasListView`、`StickerListView`、`SidebarNav`）；
   - 修复 Lightbox 遮罩防误触缺失、侧边栏 `/admin/energy/ledger` 高亮遗漏与业务层重复错误 Toast。
3. **阶段 3：Backend（Python + 在用孩子端 Web）路由拆分与公共服务抽离**
   - 拆分 `routers/stickers.py`、`routers/canvases.py` 为 C 端 / Admin CRUD / Admin 导入导出路由，迁出内联 Schema，34 处手写权限校验统一改为 `Depends(get_current_admin)`；
   - 抽离 `services/pack_io_utils.py`、`services/sort_utils.py`、通用 `ShopItem` 同步与批量计价、`services/cleanup.py` 通用孤儿文件清理；
   - 拆分在用孩子端 `overview.js`、`canvases.html`、`dashboard.css` 并抽离 `shared/dino_config.js`；
   - 修复 `routers/canvases.py` 缺失 `import os` 与贴纸系列级联删除漏同步软删 `ShopItem` 缺陷。
4. **阶段 4：Android 资产双体系底座抽离与锁屏安全修复**
   - **优先修复高危安全缺陷**：清除 `LogCreateScreen` 与 `LogCreateMediaPreviewList` 误写废弃 `securePrefs.isExternalActivityActive` 的锁屏隐患，理顺 `ActivityStateTracker` 引用计数；
   - 抽离 `ExternalProtectedActivity`、`LinkedCategorySplitPane`、`CanvasRepository`/`StickerRepository`、`StickerInventoryCodec`、`StickerCountBadge`、`AssetTopAppBar`；
   - 瘦身 `CanvasPickerActivity`、`StickerPickerActivity`、`StickerExchangeActivity`、`CanvasExchangeScreen`。
5. **阶段 5：Android 日记 / 人脉 / 设置 / 导航大文件拆解与跨页去重**
   - 拆解剩余 10 个超 500 行 Kotlin 文件（`LogDetailScreen`、`SettingsSubScreens`、`PersonCategoryManageScreen`、`StickerEditorCanvas`、`LogCreateSections`、`PersonSelectScreen`、`LogCreateViewModel`、`LogCreateMediaPreviewList`、`LogCreateScreen`、`Navigation`）；
   - 抽离 `ZoomableImagePreviewDialog`、`EditableMediaGridCard`、`PersonFormFields`、`PersonTagChip`、`DinoColorPalette`、`StickerCanvasGeometry`、`CanvasBackgroundLayer`。

## Capabilities

### New Capabilities

（无新增对外业务能力，聚焦全仓架构解耦、重复模块抽象与隐蔽缺陷治理）

### Modified Capabilities

- `admin-vue3-refactor`: 强化前端全局弹窗栈 LIFO 协调、单次错误 Toast、侧边栏单一配置高亮及前端单文件 500 行上限要求。
- `code-health`: 扩展全仓单文件 500 行上限覆盖范围（涵盖 `.py`/`.vue`/`.ts`/`.js`/`.css`/`.html`/`.kt` 在用源码，排除自动生成字体映射表 `fonts.css`），并补充 Android 外部跳转运行时状态严格内存隔离要求。

## Impact

- **受影响范围**：覆盖 `frontend/src/`、`backend/app/` 与 `android/app/src/main/java/com/example/dinoroar/` 三端源码。
- **兼容性承诺**：不改变任何既有 REST API 契约、数据库表结构、UI 视觉主题风格与业务功能行为；孩子端 8 个 Web 页面与 Admin 全部菜单功能 100% 保留。
- **验证节奏**：阶段 1~3 每阶段独立部署至 **186 测试服务器**回归验证；阶段 4~5 每阶段独立执行 `scripts\build_apk.bat release` 编译 Release APK（`android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`）并完成真机/交互验证，均需用户确认后再推进下一阶段。

