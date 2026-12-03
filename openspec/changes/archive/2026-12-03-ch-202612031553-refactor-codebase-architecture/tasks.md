# Tasks

> **执行门禁规范**：本变更分为 5 个独立阶段。每完成一个阶段的开发与部署/编译验证后，**必须暂停并等待用户确认通过**，方可进入下一阶段的开发。

## 1. 阶段一：过时与零引用文件核验清理

- [x] 1.1 对 `backend/app/templates/` 与 `backend/app/static/` 中待删除的 24 个旧版 Admin & Login 文件（11 个模板：`admin_*.html`、`login.html`；11 个 JS：`admin_*.js`；2 个 CSS：`admin_base.css`、`admin_stickers.css`）执行全仓路由与引用复核，确认与在用孩子端 8 个页面零交叉后安全删除
- [x] 1.2 对 `frontend/src/` 中待删除的 14 个孤儿文件（`style.css`、`styles/glassmorphism.css`、`HelloWorld.vue`、废弃未引用的 `api/{canvases,stickers,promotions}.ts`、`Canvas{Table,Filter,EditModal,AddSeriesModal}.vue`、`Sticker{Grid,Filter,EditModal}.vue`、`ImageUploader.vue`）执行全仓 `import` 复核，确认零引用后删除
- [x] 1.3 **【阶段一验收与确认门禁】** 执行 `frontend` 的 `npm run build` 验证零报错，部署至 186 测试服务器验证所有 Admin 菜单与孩子端 8 个 Web 页面正常访问，向用户汇报结果并等待确认后再进入阶段二

## 2. 阶段二：Frontend（Vue 3 管理端）弹窗底座、重复抽象与超限文件拆分

- [x] 2.1 建设全局弹窗与确认底座：新增 `composables/useModalStack.ts`、`components/common/BaseModal.vue`、`composables/useConfirm.ts`（在 `App.vue` 挂载全局 `<ConfirmModal>`），修复 `CanvasLightboxModal.vue` 遮罩防误触，并将全仓 24 个弹窗/抽屉统一接入，验证 `npm run build` 通过
- [x] 2.2 抽离贴纸/画布及列表页复用模块：新增 `useDragReorder.ts`、`useBatchSelection.ts`、`utils/download.ts`、`useZipExportImport.ts`、`useAssetSeriesList.ts`、`AssetSeriesHeader.vue`、`useImageCropper.ts`、`CropperDropzone.vue`、`usePagination.ts`、`PaginationBar.vue`、`utils/format.ts`，完成 `CanvasListView.vue`、`StickerListView.vue`、`CanvasDetailModal.vue`、`StickerDetailModal.vue`、`CanvasUploadCropModal.vue`、`StickerUploadCropModal.vue` 瘦身（均 < 500 行）
- [x] 2.3 拆解其余超 500 行核心视图与导航：重构 `CanvasImportModal.vue`（复用 `CanvasLightboxModal` + 拆出 `CanvasImportSeriesAccordion.vue`）、拆分 `CheckinConfigView.vue`（抽 `api/checkin.ts`、`utils/checkinSimulator.ts` 与 4 个卡片子组件）、拆分 `EnergyLedgerView.vue`（抽 `api/energy.ts`、`constants/energyEvents.ts` 与筛选/表格子组件）、重构 `SidebarNav.vue`（抽 `constants/navMenu.ts` 并修复 `/admin/energy/ledger` 高亮 Bug），确认均 < 500 行
- [x] 2.4 统一错误 Toast 与样式模块化：扩展 `api/client.ts` 支持 `silentError` 并清理业务 `catch` 中的重复错误 Toast；将 `styles/main.css` 拆分为 7 个模块化 CSS 文件并由 `main.css` 按原顺序 `@import`（每个文件均 < 500 行）
- [x] 2.5 **【阶段二验收与确认门禁】** 运行前端行数扫描与 `npm run build` 验证全量文件 < 500 行且构建零报错，部署至 186 测试服务器回归验证 Admin 全菜单、多主题切换、贴纸/画布拖拽与导入导出、多层弹窗 ESC 逐层关闭与遮罩防误触，等待用户确认后再进入阶段三

## 3. 阶段三：Backend（Python + 在用孩子端 Web）路由拆分与公共服务抽离

- [x] 3.1 拆分 `routers/stickers.py` 与 `routers/canvases.py`：各自拆为 C 端路由、Admin CRUD 路由与 Admin 导入导出路由；内联 Pydantic Schema 迁入 `schemas.py`；将 34 处手写 `is_admin` 校验统一替换为 `Depends(get_current_admin)`；修复 `canvases.py` 缺失 `import os` 缺陷并补充单测/导入校验
- [x] 3.2 抽离后端公共服务模块：新增 `services/pack_io_utils.py`（统一贴纸/画布 ZIP 导入导出引擎）、`services/sort_utils.py`（统一排序与紧凑重排），在 `services/shop/items.py` 统一收口 `ShopItem` 同步/软删（修复贴纸系列级联删除漏删 `ShopItem`）与批量预取计价消除 N+1 查询，在 `services/cleanup.py` 抽离通用孤儿文件清理函数
- [x] 3.3 拆分在用孩子端超 500 行 Web 文件：将 `overview.js` 拆分为 `shared/dino_config.js`（同步供 `diary.js`、`diary_detail.js` 复用）、`overview.js`、`overview_ledger.js`、`overview_receipt.js`（替换原生 `alert`/`prompt`）；将 `canvases.html` 内联样式抽至 `mall_common.css`、`lightbox.css`、`canvases.css`；将 `dashboard.css` 拆分为 `theme_vars.css`、`layout.css`、`components.css`
- [x] 3.4 **【阶段三验收与确认门禁】** 运行后端行数扫描（排除 `fonts.css`）与已有测试套件，确认所有在用 `.py`/`.html`/`.js`/`.css` 文件 < 500 行，部署至 186 测试服务器回归验证 Admin 接口与孩子端全部 8 个页面，等待用户确认后再进入阶段四

## 4. 阶段四：Android 资产双体系底座抽离与锁屏安全修复

- [x] 4.1 修复高危锁屏状态 Bug：移除 `LogCreateScreen.kt` 与 `LogCreateMediaPreviewList.kt` 对废弃 `securePrefs.isExternalActivityActive` 的写入，全部统一使用内存态 `ActivityStateTracker` 原子引用计数，理顺外部 Activity 跳转时父页与子页成对生命周期调用
- [x] 4.2 抽离贴纸/画布双体系公共底座：新增 `ExternalProtectedActivity` 基类、`LinkedCategorySplitPane<T>`、`CanvasRepository` & `StickerRepository`（事务化网络拉取与 Room 落库，消除 UI 层直接写库）、`StickerInventoryCodec`、`StickerCountBadge` 与 `AssetTopAppBar`
- [x] 4.3 基于公共底座重构 `CanvasPickerActivity.kt`、`StickerPickerActivity.kt`、`StickerExchangeActivity.kt`、`CanvasExchangeScreen.kt`（清理死状态，抽离独立商品卡片与确认弹窗组件），确认 4 个文件及其拆分产物均 < 500 行
- [x] 4.4 **【阶段四验收与确认门禁】** 执行 `scripts\build_apk.bat release` 编译 Release APK（`android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`）确认零编译与混淆错误，验证贴纸/画布选择器与商城切换、兑换、外部音视频/贴纸/画布跳出返回不误触恐龙锁屏且后台切回锁屏正常，等待用户确认后再进入阶段五

## 5. 阶段五：Android 日记 / 人脉 / 设置 / 导航大文件拆解与最终验收

- [x] 5.1 抽离跨页通用组件与工具：合并 `ZoomableImagePreviewDialog`、`MediaPreviewUtils`、`PersonFormFields`、`PersonTagChip`、`DinoColorPalette`、`PinyinUtils`、`utils/DateUtils`、`formatFileSize`
- [x] 5.2 拆解日记链路超 500 行文件：拆分 `LogDetailScreen.kt`（抽 `LogDetailViewModel` + `LogDetailAttachmentsSection.kt`）、`StickerEditorCanvas.kt`（抽 `StickerCanvasGeometry.kt`、`CanvasBackgroundLayer.kt`、`StickerTransformHandles.kt`）、`LogCreateSections.kt`（拆出 `LogCreateVoiceTextFormSection.kt`）、`LogCreateMediaPreviewList.kt`（合并图片/视频卡片为 `EditableMediaGridCard`）、`LogCreateScreen.kt`（引入 `LogCreateUiState`/`Callbacks` + `rememberLogCreateLaunchers`）与 `LogCreateViewModel.kt`（抽 `DiarySaveUseCase` + `LogCreateMediaManager`），确认均 < 500 行
- [x] 5.3 拆解人脉、设置与导航超 500 行文件：按设置域将 `SettingsSubScreens.kt` 拆为 4 个独立文件；拆分 `PersonCategoryManageScreen.kt`（合并 6 个弹窗 + 抽离归档卡片与分类节）与 `PersonSelectScreen.kt`；拆分 `Navigation.kt`（抽 `NavigationLifecycleGuard.kt`、`SessionAndLogoutDialogs.kt` 与按域分组的路由注册），确认均 < 500 行
- [x] 5.4 **【阶段五最终验收与确认门禁】** 执行全仓三端行数扫描确认无超 500 行在用手写源码文件，执行 `scripts\build_apk.bat release` 编译 Release APK（`android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`）验证零错误，并完成日记新建/编辑/详情、人脉管理、设置子页与锁屏返回全链路回归验证，待用户确认后归档本次变更

