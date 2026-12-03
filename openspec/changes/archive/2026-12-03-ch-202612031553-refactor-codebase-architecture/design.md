# Design

## Context

详见 [proposal.md](./proposal.md) 的背景、范围与 5 阶段划分。本设计文档覆盖全仓 5 个阶段的关键架构决策与风险控制策略，确保每阶段均可独立交付、独立验证、独立回滚。

```
阶段 1 (清过时文件) ──▶ [186 验证 + 用户确认]
        │
        ▼
阶段 2 (Frontend 重构) ─▶ [186 验证 + 用户确认]
        │
        ▼
阶段 3 (Backend 重构) ──▶ [186 验证 + 用户确认]
        │
        ▼
阶段 4 (Android 底座+锁屏修复) ─▶ [APK 编译 + 确认]
        │
        ▼
阶段 5 (Android 大文件拆解) ────▶ [APK 编译 + 终验]
```

## Goals / Non-Goals

**Goals:**
- 通过 5 个强门禁阶段，系统性消除全仓所有在用超 500 行文件及跨模块高重复代码。
- 彻底清理已无任何路由或 `import` 指向的历史废弃文件，减少维护噪声。
- 同步根除体检暴露的 5 处隐蔽缺陷（Android 锁屏误写持久化字段、`canvases.py` 缺失 `import os`、贴纸系列级联删除漏删 `ShopItem`、Lightbox 缺少防误触、侧边栏菜单高亮遗漏）。

**Non-Goals:**
- 不变更任何数据库表结构、主键体系或既有 API 契约。
- 不删减任何在用功能（Admin 全部 Vue 菜单、孩子端 8 个 Web 页面、Android 全部页面功能 100% 保持）。
- 不引入重型第三方前端 UI 框架，100% 保持现有 10 套主题与毛玻璃设计语言。
- 未经用户明确要求，不执行 194 生产服务器部署或阿里云镜像推送（全部阶段默认在 186 测试服务器 / 本地 APK 验证）。

## Decisions

### 阶段 1：过时与零引用文件安全清理策略
- **判定标准**：仅删除满足“全仓无路由指向（后端 `pages.py`/`main.py` 零引用）且无 `import`/脚本标签引用（前端 `frontend/src/` 与在用模板零引用）”的文件。
- **明确保留红线**：`backend/app/templates/` 中供孩子端 8 个在用路由渲染的 9 个模板（`base.html`、`dashboard.html`、`diary.html`、`diary_detail.html`、`stickers.html`、`canvases.html`、`mall.html`、`settings_persons.html`、`settings_personal.html`）及其对应的 10 个孩子端 JS 与 `dashboard.css`/`fonts.css` **绝对保留**。
- **清理前二次校验**：删除前先执行全仓关键字检索并输出核对清单，清理后立即执行 `frontend` 构建与 186 部署验证，确保所有在用 Admin 与孩子端页面访问正常。

### 阶段 2：Frontend（Vue 3 管理端）底座与拆分架构
- **全局弹窗栈 `useModalStack.ts` + `BaseModal.vue` + `useConfirm.ts`**：模块级维护单一 LIFO 弹窗栈与唯一全局 `Escape` 监听器，`BaseModal` 内置 `<Teleport>`、`mousedown+click` 遮罩防误触与入栈出栈；`App.vue` 挂载全局 `<ConfirmModal>`，通过命令式 `showConfirm()` 替换 10 处散落确认框模板。
- **贴纸/画布共性下沉**：抽离 `useDragReorder`、`useZipExportImport`、`useAssetSeriesList`、`useImageCropper` + `CropperDropzone`、`AssetSeriesHeader`，保留各自业务层级差异（画布三级 vs 贴纸二级）。
- **大视图与样式拆解**：拆分 `CheckinConfigView`（含 `utils/checkinSimulator.ts`）、`EnergyLedgerView`（含通用 `PaginationBar`）、`CanvasImportModal`（复用 `CanvasLightboxModal`）、`SidebarNav`（单一 `constants/navMenu.ts` 驱动）；`styles/main.css` 改为严格按原级联顺序 `@import` 7 个模块 CSS。
- **单一错误 Toast**：保留 `api/client.ts` 拦截器为统一报错出口，支持可选 `silentError`，清理业务 `catch` 中的重复 `showToast`。

### 阶段 3：Backend（Python + 在用孩子端 Web）路由与服务解耦
- **路由按角色与职责三分**：`routers/stickers.py` 与 `routers/canvases.py` 各自拆分为 C 端接口（`stickers.py`/`canvases.py`）、Admin CRUD（`admin_stickers.py`/`admin_canvases.py`）和 Admin 导入导出（`admin_stickers_io.py`/`admin_canvases_io.py`），内联 Pydantic Schema 迁入 `schemas.py`（或 `schemas/`），34 处手写 `if not current_user.is_admin` 全部替换为 `Depends(get_current_admin)`。
- **公共 Service 抽象**：
  - `services/pack_io_utils.py`：统一 ZIP 安全解压防穿越、临时目录清理、`pack_info.json` 校验、Base64 缩略图与 `skip`/`merge`/`rename` 冲突处理；
  - `services/sort_utils.py`：统一批量排序、顺位插入与删除紧凑重排；
  - `services/shop/items.py`：收口 `ShopItem` 同步/启停/软删除（同步修复贴纸系列级联删除漏删 `ShopItem`），并改为批量预取消除配置接口 N+1 查询；
  - `services/cleanup.py`：统一 `resolve_static_url_to_path` 与 `purge_untracked_files`。
- **在用孩子端 Web 瘦身**：`overview.js` 拆为 `shared/dino_config.js`（同步供 `diary.js`/`diary_detail.js` 复用）+ `overview.js` + `overview_ledger.js` + `overview_receipt.js`（替换原生 `alert`/`prompt`）；`canvases.html` 内联样式抽至 `mall_common.css`/`lightbox.css`/`canvases.css`；`dashboard.css` 拆分为 `theme_vars.css`/`layout.css`/`components.css`。

### 阶段 4：Android 资产双体系底座与锁屏安全修复
- **锁屏安全修复优先**：移除 `LogCreateScreen.kt`、`LogCreateMediaPreviewList.kt` 对废弃 `securePrefs.isExternalActivityActive` 的写入，全部统一为内存级 `ActivityStateTracker` 原子引用计数，并理顺外部 Activity 启动时父页与子页成对生命周期调用，杜绝状态互踩。
- **贴纸/画布四件套共享底座**：
  - `ExternalProtectedActivity` 基类：统一托管 `ActivityStateTracker`、`enableEdgeToEdge`、`DinoRoarTheme`、`DinoLockWrapper`；
  - `LinkedCategorySplitPane<T>`：统一 4 处左右双栏联动列表；
  - `CanvasRepository` / `StickerRepository`：将原散落在 Composable 里的网络拉取与 Room 清库写库下沉为事务方法，根治闪空；
  - `StickerInventoryCodec`、`StickerCountBadge`、`AssetTopAppBar`：消除库存串解析、红底角标与顶栏 4 份拷贝。

### 阶段 5：Android 日记 / 人脉 / 设置 / 导航大文件拆解
- **日记链路**：`LogDetailScreen` 拆出 `LogDetailViewModel` + `LogDetailAttachmentsSection`；`StickerEditorCanvas` 拆出 `StickerCanvasGeometry`、`CanvasBackgroundLayer`、`StickerTransformHandles`；`LogCreateSections` 拆出 `LogCreateVoiceTextFormSection`；`LogCreateMediaPreviewList` 合并图片/视频重复卡片为 `EditableMediaGridCard`；`LogCreateScreen` 引入 `LogCreateUiState`/`Callbacks` 消除 60+ 参数透传；`LogCreateViewModel` 拆出 `DiarySaveUseCase` 与 `LogCreateMediaManager`。
- **跨页公共组件**：合并 `ZoomableImagePreviewDialog`、`MediaPreviewUtils`、`PersonFormFields`、`PersonTagChip`、`DinoColorPalette`、`utils/DateUtils`、`formatFileSize`。
- **设置 / 人脉 / 导航**：`SettingsSubScreens` 按设置域拆为 4 个文件；`PersonCategoryManageScreen` 合并 6 个弹窗并拆出归档卡片与分类节；`Navigation.kt` 拆出 `NavigationLifecycleGuard`、`SessionAndLogoutDialogs` 与按业务域分组的路由注册。

## Risks / Trade-offs

- **[多端大范围重构引入回归风险] → Mitigation**：严格执行 5 阶段隔离开发与门禁机制，每阶段完成后独立构建、在 186 测试服务器或 Release APK 上验证并通过用户确认，确认无误后再启动下一阶段。
- **[CSS 模块化拆分引起样式层叠偏移] → Mitigation**：按原文件声明顺序组织 `@import`，不改变选择器优先级，并在 186 测试环境核验亮/暗多套主题。
- **[Android 锁屏与外部 Activity 生命周期边界敏感] → Mitigation**：严格遵循 `ActivityStateTracker` 原子引用计数与 `onCreate/onDestroy` 成对托管规范，实测相机、音频选择、视频播放、贴纸/画布选择器往返场景均不误锁屏，且切后台/手势返回锁屏防御依然生效。

## Execution Handoff Notes（实战部署规范与精确缺陷坐标）

### 当前进度与已确认里程碑
- **已完成并已验证**：阶段一（过时文件清理）、阶段二（Frontend 重构，已提交 `57f4b8f`）、阶段三（Backend + 孩子端 Web 重构，已提交 `6c8906d` 并完成 186 确认）、阶段四（Android 锁屏安全修复 + 资产双体系底座重构，已通过用户真机验证），以及阶段五（Android 日记/人脉/设置/导航全量拆解与全端终验：三端 0 个超 500 行文件、21/21 Android 本地单元测试通过、Release APK 编译成功）。当前 [tasks.md](./tasks.md) 进度为 `20/20`（任务 `1.1`–`5.4` 均已勾选 `[x]`）。
- **当前状态（阶段五门禁等待确认）**：等待用户在真机上完成阶段五 Release APK（`android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`，34,233,599 字节）的全链路回归测试确认；确认无误后即可执行 OpenSpec 归档。
- **阶段二、三、四、五落地补充**：
  - `frontend/src/styles/main.css`（原 2384 行）已按原层叠顺序拆分为 10 个模块 CSS + `main.css` 入口（共 11 个文件，含 16 套 `:root.theme-*` 主题），前端全量 93 个文件均 ≤ 500 行；
  - `backend/app/schemas.py` 拆分为 `backend/app/schemas/{__init__.py,core.py,assets.py,shop_energy.py}`；`routers/{stickers,canvases}.py` 各自拆为 C 端 + Admin CRUD + Admin IO 路由且全部使用 `Depends(get_current_admin)`；`services/` 抽离 `pack_io_utils.py`、`sort_utils.py`、`energy_display.py` 与 `ShopItem`/`cleanup` 公共方法；孩子端拆出 `shared/dino_config.js`、`shared/lightbox.js`、`overview_{ledger,receipt}.js`、`mall_common.css`、`lightbox.css`、`canvases.css`、`theme_vars.css`、`layout.css`、`components.css`、`kanban_modals.css`，全量 94 个非豁免文件均 ≤ 500 行；
  - Android 阶段四：移除 `SecurePrefs.isExternalActivityActive`，升级 `ActivityStateTracker` 区分 `protectedSubActivityCounter` / `systemExternalCounter` / `pendingOneShotSystemJump` + `shouldSkipLockOnStop(hostDepth)`，新增 `ExternalProtectedActivity`、`StickerInventoryCodec`、`LinkedCategorySplitPane`、`AssetCommonComponents`、`CanvasRepository`、`StickerRepository` 并重构 4 个贴纸/画布页面及其组件（全部 ≤ 369 行）；
  - Android 阶段五：新增 `utils/DateUtils.kt`、`utils/PinyinUtils.kt`、`theme/DinoColorPalette.kt`、`ui/common/{MediaPreviewUtils,ZoomableImagePreviewDialog}.kt`、`ui/person/{PersonEditResultBus.kt,components/{PersonCommonComponents,PersonManageDialogs,ArchivedCategoriesCard,CategorySection,PersonSelectComponents}.kt}`、`ui/diary/{LogDetailViewModel,LogDetailAttachmentsSection,LogDetailDialogs,StickerCanvasGeometry,CanvasBackgroundLayer,StickerTransformHandles,LogCreateVoiceTextFormSection,LogCreateVoiceIslandPanels,EditableMediaGridCard,DiarySaveUseCase,LogCreateMediaManager,LogCreateUiContracts}.kt`、`ui/settings/Settings{Security,AppearanceAndDiagnostics,Server,Media}Section.kt`（替代原 `SettingsSubScreens.kt`）及 `NavigationLifecycleGuard.kt`、`SessionAndLogoutDialogs.kt`、`NavigationRouteEntries.kt`；全量 153 个 `.kt` 源码文件均 ≤ 496 行（0 个超 500 行）。

### 186 测试服务器秒级复用缓存部署规范（阶段三部署必读）
- **目标环境**：`192.168.7.186`（部署目录 `/opt/docker/dinoroar`，访问地址 `http://192.168.7.186:8081`，SSH 凭据见 `docs/server_info.md`）。
- **安全替换流程**：
  1. 本地打包 `backend/`（排除 `__pycache__`、`.venv`、`.pytest_cache`、`data`、`uploads`、`*.pyc`）与 `docker-compose.186.yml`，通过 SFTP 上传并解压至 `/opt/docker/dinoroar`；
  2. 清理远程旧 `backend/` 前，**必须先执行** `test -d /opt/docker/dinoroar/data && test -d /opt/docker/dinoroar/uploads`，严禁删除或覆盖宿主机持久化数据目录。
- **复用默认 Docker builder 缓存构建（避免重复下载 `apt`/`pip` 依赖）**：
  - 宿主机默认 Docker builder 已预热 `dinoroar-app:0.2` 的 `apt-get`（`ffmpeg` 等）与 `pip` 依赖层。构建命令必须直接使用默认 builder：
    ```bash
    docker build --build-arg CACHEBUST=$(date +%s) -t <your-registry>/dinoroar-app:0.2 ./backend
    ```
    仅耗时约 0.3s 重建 `COPY . .` 层；**禁止**新建或切换到无缓存的空 buildx builder。
- **单容器精准重启与部署边界**：
  - 仅重建并重启 `app` 容器：`docker compose -f docker-compose.186.yml up -d --force-recreate --no-deps app`。
  - **严禁**重建或重启 `dinoroar-stt-186`，**严禁**推送阿里云镜像仓库（Aliyun CR）或部署 194 生产服务器。
- **部署后自动化回归核验清单**：
  - Admin SPA 路由（12 个）：`/`、`/login`、`/admin/users`、`/admin/stickers`、`/admin/canvases`、`/admin/promotions`、`/admin/checkin`、`/admin/energy/ledger`、`/admin/stt-models`、`/admin/maintenance`、`/admin/password`、`/admin/theme` → 均返回 `HTTP 200`；
  - 从 `/admin/stickers` HTML 提取的 `/assets/*` 静态资源 → 均返回 `HTTP 200`；
  - 孩子端在用 Web 路由（8 个）：`/dashboard`、`/diary`、`/diary/detail`、`/stickers`、`/canvases`、`/mall`、`/settings/persons`、`/settings/personal` → 均返回 `HTTP 200`。

### 阶段三（Backend + 孩子端 Web）精确缺陷与重构坐标
- **`backend/app/routers/canvases.py:531, 535, 536, 537`**：`get_import_preview_file` 调用了 `os.path.basename` / `os.path.realpath` / `os.path.exists`，但模块顶部缺失 `import os`；拆出 `admin_canvases_io.py` 时务必补齐并执行导入/接口校验。
- **贴纸系列级联删除与 N+1 计价修复**：在 `services/shop/items.py` 统一收口 `ShopItem` 同步/启停/软删，补齐贴纸系列删除时同步软删关联 `ShopItem`（对齐画布系列逻辑），并批量预取配置计价以消除 N+1 查询。
- **`backend/app/static/js/overview.js:734, 736`**：复制流水凭证单号仍使用原生 `alert(...)` 与 `prompt(...)`；拆入 `overview_receipt.js` 时替换为自定义提示层/Toast，严禁残留浏览器原生弹窗（孩子端其他 JS 若触及修改也需遵守此规范）。
- **行数扫描豁免口径**：`backend/app/static/css/fonts.css`（2508 行，自动生成字体 `unicode-range` 映射表）豁免 500 行上限；其余所有在用 `.py`、`.html`、`.js`、`.css` 文件须全部控制在 500 行以内。

### 阶段四 & 五（Android）精确缺陷坐标与 Release 构建规范
- **高危锁屏持久化写入缺陷坐标**：
  - `android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateMediaPreviewList.kt:298`：误写 `securePrefs.isExternalActivityActive = true`；
  - `android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt:445`：误写 `securePrefs.isExternalActivityActive = true`。
- **关联状态读写点（改造阶段四时需整体理顺）**：
  - 定义处：`data/local/SecurePrefs.kt:155`（清理废弃字段或确保无写入）、`data/local/ActivityStateTracker.kt:17`（改造为原子引用计数 + 成对托管）；
  - 其余分散写入/读取点：`ui/diary/LogCreateScreen.kt:300, 312, 390, 398, 408, 417, 421, 430`、`ui/main/components/HandcraftShopMenuScreen.kt:167`、`Navigation.kt:150`、`ui/lock/DinoLockWrapper.kt:34`。
  - **强制约束**：遵循 `.agents/AGENTS.md` 中的运行时状态内存隔离与 Activity 生命周期成对托管规范，严禁写入 `SharedPreferences`，严禁在启动子 Activity 时于 `onCreate`/`onStop` 提前重置状态为 `false`。
- **Release APK 验收编译规范**：
  - 阶段四与阶段五的门禁编译统一在仓库根目录执行：`scripts\build_apk.bat release`，输出产物为 `android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`。

