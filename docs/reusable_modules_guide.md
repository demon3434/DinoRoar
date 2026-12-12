# DinoRoar 全栈可复用模块与工具开发手册

> **活文档定位**：本手册是 DinoRoar 全栈工程的**唯一可复用底座索引中心**（随 `ch-202612031553-refactor-codebase-architecture` 全仓拆分解耦重构建立）。所有模块路径与导出符号均以当前代码仓库为准。

---

## 开发前必查规范

1. **先查后写**：在开发任何新页面、新接口、新弹窗或工具方法前，**必须先查阅本手册**。已有底座的直接复用或做向后兼容的参数扩展，严禁在业务视图或接口里重新造轮子或整段复制粘贴。
2. **二次出现即抽离**：尚未收录但逻辑或结构在 **≥ 2 处**出现时，必须当场抽离为共享模块并同步登记到本手册；各文件物理行数严格控制在 **500 行以内**（详见 [ADR-0004](./adr/0004-fullstack-modular-architecture-and-reuse-standard.md)）。
3. **只记可复用底座**：单页面私有的内部切片（例如某页专属卡片或表格区块）放在页面目录的 `components/` 下即可，**无需登记**在本手册中。

---

## 高频场景 10 秒速查表

| 我要做什么 | 直接复用模块 / 符号 | 所在端 |
| :--- | :--- | :---: |
| 管理端打开自定义弹窗 / 抽屉 / 灯箱（防拖拽误触 + ESC 逐层关闭） | `BaseModal.vue` 或 `useModalStack` + `useBackdropClose` | Vue 3 |
| 管理端二次确认弹窗（替代 `window.confirm`） | `showConfirm()`（`useConfirm.ts` + 全局挂载 `ConfirmModal.vue`） | Vue 3 |
| 管理端轻量提示与 API 报错（替代 `window.alert`） | `showToast()`（`utils/toast.ts`）与 `apiClient`（`api/client.ts`） | Vue 3 |
| 管理端列表拖拽排序 / 批量多选 / 分页栏 | `useDragReorder` / `useBatchSelection` / `usePagination` + `PaginationBar.vue` | Vue 3 |
| 管理端资产系列头部与搜索重命名 / ZIP 导入导出 / 图片裁剪 | `AssetSeriesHeader.vue` + `useAssetSeriesList` / `useZipExportImport` + `triggerBlobDownload` / `CropperDropzone.vue` + `useImageCropper` | Vue 3 |
| 管理端日期时间与文件大小格式化 / 侧边栏菜单配置 | `utils/format.ts` / `constants/navMenu.ts` | Vue 3 |
| 后端管理接口管理员权限校验 | `Depends(get_current_admin)`（`auth.py`） | Python |
| 后端 Pydantic 入参/出参模型与导入导出 | `schemas/` 包（经 `schemas/__init__.py` 聚合导出）与 `services/pack_io_utils.py` | Python |
| 后端排序重排 / 商品联动与批量计价 / 蛋能量交易 / 孤儿清理 | `services/sort_utils.py` / `services/shop/items.py` + `pricing.py` / `energy_service.py` + `energy_display.py` / `services/cleanup.py` | Python |
| 孩子端 Web 心情恐龙配置与标签 / 大图 Lightbox 预览 | `static/js/shared/dino_config.js` / `static/js/shared/lightbox.js` | 孩子端 Web |
| Android 新建受保护独立子 Activity（自动防误锁屏 + 主题） | 继承 `ExternalProtectedActivity`（`ui/common/ExternalProtectedActivity.kt`） | Android |
| Android 调起系统相机 / 相册 / 音频 / 外部播放器防锁屏 | `ActivityStateTracker`（`data/local/ActivityStateTracker.kt`） | Android |
| Android 三层本地磁盘目录隔离与贴纸/画布库存字符串编解码 | `StorageDirs` / `StickerInventoryCodec` | Android |
| Android 贴纸/画布数据同步落库（防 UI 闪空） | `CanvasRepository` / `StickerRepository` | Android |
| Android 左右联动双栏 / 顶栏与角标 / 状态过滤胶囊 / 全屏放大图 | `LinkedCategorySplitPane` / `AssetTopAppBar` + `StickerCountBadge` / `ElegantFilterChip` / `ZoomableImagePreviewDialog` | Android |
| Android 图片/视频异步解码与下载 / 日期、文件与拼音工具 | `MediaPreviewUtils.kt` / `DateUtils` / `FileUtils` / `PinyinUtils` | Android |
| Android 关系人物色板、标签与表单 / 画布几何、背景与媒体编辑卡片 | `DinoColorPalette` + `PersonCommonComponents.kt` / `StickerCanvasGeometry.kt` + `CanvasBackgroundLayer.kt` + `EditableMediaGridCard.kt` | Android |

---

## 一、Frontend（Vue 3 管理端，`frontend/src/`）

| 模块路径 | 职责说明 | 核心导出 / 组件 Props | 使用要点 |
| :--- | :--- | :--- | :--- |
| `composables/useModalStack.ts` | 全局 LIFO 弹窗栈协调与遮罩防拖拽误触守卫 | `useModalStack(isOpen, onClose)`、`useBackdropClose(onClose)` | 全局唯一 `Escape` 监听按栈顶逐层关闭；`onBackdropMouseDown`/`onBackdropClick` 必须绑定到遮罩容器 |
| `components/common/BaseModal.vue` | 管理端统一弹窗容器 | Props: `open`、`zIndex`、`overlayClass`、`dialogClass`、`closeOnBackdrop`、`closeOnEsc`、`onEscape`；Emit: `close` | 内置 `<Teleport to="body">`、`useModalStack` 与 `useBackdropClose`；所有新弹窗直接复用此组件，严禁手写遮罩/ESC |
| `composables/useConfirm.ts`<br>`components/common/ConfirmModal.vue` | 命令式全局确认对话框 | `showConfirm({ title, message, confirmText, cancelText, type })`、`confirmState`、`resolveConfirm` | `<ConfirmModal>` 已全局挂载在 `App.vue`，业务组件直接 `await showConfirm(...)` 获取 `boolean`，无需在页面内重复挂载模板 |
| `utils/toast.ts`<br>`components/common/ToastContainer.vue` | 全局轻量消息提示条 | `showToast(message, type, duration)`、`toastState` | 支持 `'success' \| 'error' \| 'warning' \| 'info'`；已全局挂载在 `App.vue`，严禁使用 `window.alert` |
| `api/client.ts` | Axios 统一请求拦截器与单次错误出口 | 默认导出 `apiClient`（扩展配置 `AxiosRequestConfig.silentError?: boolean`） | 自动注入 `Bearer Token`、401 清理登录态跳转 `/login`；请求失败默认弹出单次 Toast，业务 `catch` **不得**重复 `showToast`（需自定义提示时传 `{ silentError: true }`） |
| `composables/useDragReorder.ts` | HTML5 拖拽排序控制器 | `useDragReorder({ getList, setList, itemSelector, isDisabled, onReorder })` | 返回 `handleDragStart`、`handleDragOver`、`handleDragEnter`、`handleDragLeave`、`handleDrop`、`handleDragEnd` |
| `composables/useBatchSelection.ts` | 批量选择与删除模式状态机 | `useBatchSelection({ getItems, isSelectable })` | 返回 `isBatchMode`、`selectedIds`、`selectableItems`、`isAllSelected`、`enterBatchMode`、`exitBatchMode`、`toggleSelect`、`toggleSelectAll` |
| `composables/usePagination.ts`<br>`components/common/PaginationBar.vue` | 通用分页状态与页脚组件 | `usePagination(initialPageSize)`；Props: `total`、`page`、`totalPages`、`pageSize`、`totalNoun`、`unitLabel`、`pageSizeOptions` | 组合使用：`usePagination` 管理响应式页码，`<PaginationBar>` 通过 `@change-page` 与 `@change-page-size` 联动 |
| `composables/useAssetSeriesList.ts`<br>`components/common/AssetSeriesHeader.vue` | 资产系列列表通用筛选、计算排序与顶栏 | `useAssetSeriesList({ seriesList, getChildNames, onRename, renameSuccessText })`；`<AssetSeriesHeader>` | 统一提供关键词筛选、下一顺位排序号 `defaultSeriesSort`、原地重命名回滚及导入/导出/新建顶栏 |
| `composables/useZipExportImport.ts`<br>`utils/download.ts` | 资产包 ZIP 导出勾选与导入预览解析 | `useZipExportImport(...)`、`triggerBlobDownload(data, filename, mimeType)` | 统一管理导出多选状态、`/export` Blob 下载与 `/import/preview` 上传解析弹窗联动 |
| `composables/useImageCropper.ts`<br>`components/common/CropperDropzone.vue` | Cropper.js 图片裁切、拖放与剪贴板粘贴 | `useImageCropper(...)`；Props 含 `existingImageUrl`/`existingImageTip`（编辑态原图预览）；Expose: `resetCropper`、`getCroppedBlob({ width?, height?, maxWidth?, maxHeight?, fillColor? })`、`hasCropper`、`hasPlaceholder` | 内置选文件、拖放图片、按钮读取剪贴板、弹窗打开期间 `Ctrl+V` 全局粘贴、`maxWidth/maxHeight` 上限裁切与编辑态原图灰棋盘格预览替换 |
| `utils/format.ts` | 日期时间与文件大小纯格式化工具 | `pad2`、`getCurrentMonthRange`、`formatDateTime`、`toLocalDatetimeInputString`、`formatFileSizeMB` | 前端展示日期、默认值与文件体积时直接调用，勿在视图内重复拼接 |
| `constants/navMenu.ts` | 管理后台侧边栏唯一导航配置源 | `ADMIN_NAV_GROUPS`、`DEFAULT_OPEN_GROUPS`、`isGroupActive`、`getGroupFromPath` | 新增管理端路由时同步在此注册 `matchPrefixes` 与 `children`，确保路由激活与分组高亮一致 |
| `constants/energyEvents.ts` | 蛋能量事件类型下拉选项与徽标元数据 | `ENERGY_EVENT_OPTIONS`、`getEventMeta(eventTypeId)` | 流水展示与筛选条件复用统一图标、标签与配色 |
| `utils/checkinSimulator.ts` | 签到配置规则解析、校验与蒙特卡洛测算 | `DEFAULT_STREAK_LIST`、`parseStreakJson`、`serializeStreakList`、`validateCheckinConfig`、`runCheckinMonteCarloSimulation` | 剥离自配置视图的纯计算工具 |
| `styles/main.css` | 管理端全局样式模块化汇总入口 | 按顺序 `@import` 10 个独立样式模块；`assets-manager.css` 含公共 `.media-upload-stage` | 依次引入 10 个样式模块；`.media-upload-stage`（`drag-hover`、`has-media` 中性灰透明棋盘格）统一多模式图片上传空态与加载态样式 |

---

## 二、Backend（Python FastAPI，`backend/app/`）

| 模块路径 | 职责说明 | 核心导出符号 | 使用要点 |
| :--- | :--- | :--- | :--- |
| `auth.py` | JWT 鉴权、签发与角色守卫 | `create_access_token`、`get_current_user`、`get_optional_current_user`、`get_current_admin` | 管理端路由**必须**使用 `Depends(get_current_admin)`，严禁在路由函数内手写 `if not current_user.is_admin` |
| `schemas/__init__.py` | 分域 Pydantic Schema 聚合导出包 | 聚合导出 `core.py`、`assets.py`、`shop_energy.py` 全部请求/响应模型 | 新 Schema 按领域写入对应子模块并在 `__init__.py` 导出，保持 `from ..schemas import ...` 兼容，严禁把 Schema 塞在 `routers/` 中 |
| `services/sort_utils.py` | 通用系列与条目 `sort_order` 重排工具 | `batch_update_sort_order`、`compact_series_sort_order`、`reorder_item_in_series` | 适用于所有带 `series_id`、`sort_order`、`is_deleted` 的资产表排序更新与删除紧凑重排 |
| `services/pack_io_utils.py` | ZIP 资源包导入导出通用引擎 | `make_series_dir_name`、`build_pack_info`、`clean_stale_temp_imports`、`cancel_import_temp`、`safe_extract_pack_zip`、`generate_thumbnail_b64`、`order_parsed_series`、`resolve_series_conflict` | `safe_extract_pack_zip` 内置体积上限、Zip-Slip 路径穿越校验与 `pack_info.json` 校验；`resolve_series_conflict` 统一 `skip`/`merge`/`rename` |
| `services/shop/items.py` | 统一商品销售表同步、批量查询与兑换结算 | `sync_asset_shop_item`、`get_shop_item_map`、`set_asset_shop_items_active`、`soft_delete_asset_shop_items`、`list_shop_items`、`exchange_shop_items` | 资产增删改/启停必须调用同步与软删函数；批量获取配置价格须用 `get_shop_item_map` 消除 N+1 查询 |
| `services/shop/pricing.py` | 节日促销最优价与向下取整计价引擎 | `calculate_item_price(original_price, item_type, shop_item_id, series_id, active_targets)` | 遵循 ADR-0002：向下取整（`math.floor`）且保底 `1` 蛋能量，返回 `(current_price, is_on_sale)` |
| `services/energy_service.py`<br>`services/energy_display.py` | 蛋能量原子事务引擎与流水物化组装 | `EnergyEngineService.apply_transaction`、`InsufficientEnergyException`、`resolve_transaction_asset`、`serialize_energy_transaction` | 所有蛋能量增减**必须**经由 `apply_transaction` 执行并传 `request_uuid` 保证幂等；流水 DTO 复用 `serialize_energy_transaction` |
| `services/cleanup.py` | 静态 URL 解析与磁盘孤立文件清扫 | `resolve_static_url_to_path`、`purge_untracked_files`、`perform_orphan_cleanup` | 贴纸、画布或未来新素材清理孤儿文件时直接调用 `resolve_static_url_to_path` + `purge_untracked_files` |
| `services/stickers/image_processor.py` | 贴纸图片边缘连通去白底工具 | `remove_background_and_shadow(input_path, output_path, tolerance)` | 自动采样四角去白底并保留 3D 阴影与透明通道 |
| `services/stickers/animated_builder.py` | 多帧动图检测、像素放大、黑底透明发光与 WebP 合成 | `is_animated_image`、`crop_frames_union_bbox`、`apply_luma_to_alpha_glow`、`upscale_pixel_frame`、`build_animated_webp` | 存盘与导入前须先调用 `is_animated_image`，多帧图禁止走单帧重写覆盖；`crop_frames_union_bbox(frames, pad=0)` 先统一对齐异尺寸帧再按 Alpha 联合包围盒裁切（不破坏帧间位移）；`build_animated_webp` 默认 `auto_crop=True` 并遵循“去黑底 → 对齐 → 裁切 → 缩放”顺序，小像素整数倍放大至 ~520px |
| `routers/{stickers,admin_stickers,admin_stickers_io}.py`<br>`routers/{canvases,admin_canvases,admin_canvases_io}.py` | 路由按角色与职责三分标准范式 | 分别为 C 端业务、Admin CRUD、Admin 导入导出路由 | 后续新增大型资源域（如音乐、装饰、字体）时按此三分结构拆解路由，避免单文件臃肿 |

---

## 三、孩子端 Web（`backend/app/static/` & `backend/app/templates/`）

| 模块路径 | 职责说明 | 核心导出 / 作用 | 使用要点 |
| :--- | :--- | :--- | :--- |
| `static/js/shared/dino_config.js` | 孩子端公共心情恐龙配置与人物标签渲染 | `FALLBACK_DINOS`、`populateDinoMaps`、`fetchSharedDinoConfig(onLoaded)`、`getPersonTagHtml(pObj)` | 供 `overview.js`、`diary.js`、`diary_detail.js` 共用，禁止在页面脚本内重复硬编码恐龙映射与人物色标 |
| `static/js/shared/lightbox.js` | 孩子端画布大图 Lightbox 预览交互引擎 | `openLightbox(imageUrl, title)`、`closeLightbox()`、`initLightboxEvents()` | 内置 `mousedown+click` 防误触、ESC 关闭、滚轮缩放与鼠标拖拽平移，配合 `lightbox.css` 使用 |
| `static/css/dashboard.css` | 孩子端基础样式聚合入口 | `@import` `theme_vars.css`、`layout.css`、`components.css`、`kanban_modals.css` | 商城与灯箱公共样式另见 `static/css/mall_common.css` 与 `static/css/lightbox.css` |

---

## 四、Android 客户端（`android/app/src/main/java/com/example/dinoroar/`）

| 模块路径 | 职责说明 | 核心导出 / 符号 | 使用要点 |
| :--- | :--- | :--- | :--- |
| `ui/common/ExternalProtectedActivity.kt` | 独立子 Activity 安全托管基类 | `abstract class ExternalProtectedActivity`（`baseSecurePrefs`、`baseSyncManager`、`ProtectedContent()`） | 任何新独立子 Activity **必须继承此基类**，自动成对托管 `ActivityStateTracker` 计数、EdgeToEdge、主题与 `DinoLockWrapper` |
| `data/local/ActivityStateTracker.kt` | 内存级防误锁屏状态引用计数单例 | `onExternalActivityStarted`/`Destroyed`、`onSystemExternalJumpStarted`/`Finished`、`markOneShotSystemExternalJump`/`consumeOneShotSystemExternalJump`、`shouldSkipLockOnStop` | 严格内存隔离（严禁写 `SharedPreferences`）；系统选择器/相机用成对计数，无回调 `ACTION_VIEW` 用 `markOneShotSystemExternalJump` |
| `NavigationLifecycleGuard.kt` | 全局屏幕方向与前后台/返回死锁守卫 | `NavigationLifecycleGuard(backStack, securePrefs)` | 统一接管防侧滑绕过 `BackHandler` 与前后台切换锁屏检查 |
| `data/local/StorageDirs.kt` | ADR-0003 三层物理隔离存储目录入口 | `sttModelsDir`/`logsDir`（L1）、`serverCacheDir`/`serverAssetSubDir`（L2）、`userMediaCacheDir`（L3） | L1 退登/换服永久保留；L2 按 `<asset_type>` 存公共素材大文件，同服保留、换服全删；L3 随会话全清 |
| `data/local/SecretPrefsVault.kt` | 方案 A 敏感凭据加密保险库（后台预热 + 超时/损坏自愈降级） | `SecretPrefsVault`、`SecretVaultInitResult`、`initialize()`、`runWithKeystoreTimeout` | 仅存 `jwt_token` 与 `lock_pattern_*`；3s Keystore 超时或加密损坏时置空凭据引导重登，严禁写入明文分区 |
| `data/local/SecurePrefsMigration.kt` | 首选项 v0/v1 → v2 方案 A 一次性幂等迁移器 | `migrateAndroidIfNeeded(...)`、`migrateIfNeeded(...)` | 无历史旧加密 XML 时跳过 Keystore 初始化；若当前敏感库处于降级态则暂缓迁移并保留原旧库 |
| `data/local/SecurePrefs.kt` | 方案 A 三区首选项协调与响应式状态流中心 | `isReadyFlow`、`isSecretDegradedFlow`、`serverUrlFlow`、`currentUserIdFlow`、`lockPatternFlow`、`eggEnergyFlow`、`warmUpAsync()`、`awaitReady()` | L1（`dinoroar_device_plain_prefs`）与 L3 业务区采用普通 `MODE_PRIVATE`，敏感区委托 `SecretPrefsVault`；清理调用 `clearSessionPrefs()` |
| `network/NetworkRouteManager.kt` | 自适应双轨路由选线中枢（去重、冷却与内网先发窗口） | `routeReadyEvents`、`isCurrentIntranet()`、`raceAndSwitchRoutes()`、`raceAndSwitchRoutesOnResume()`、`INTRANET_HEAD_START_MS` | 配合 `ServerHealthProbe.kt` 的 `NetworkSignature` 屏蔽 RSSI 抖动；自动/前台探测受冷却节流保护，切线后广播 `routeReadyEvents` |
| `data/local/StickerInventoryCodec.kt` | 贴纸与画布背包字符串编码解码纯工具 | `parseStickerInventory`、`formatStickerInventory`、`computeRemainingInventory`、`parseCanvasInventory` | 统一替代手写 `"1001:2,1002:1"` 与 `"3001,3002"` 字符串拆分拼接 |
| `data/repository/CanvasRepository.kt`<br>`data/repository/StickerRepository.kt` | 资产配置与用户背包同步仓储 | `syncCanvasesAndInventory`、`exchangeCanvasSet`、`fetchStickersAndInventory` | 所有网络同步与 Room 事务写库均在 Repository 内完成，严禁在 Composable UI 层直接查接口/删库重插 |
| `ui/common/LinkedCategorySplitPane.kt` | 泛型左右联动双栏分类浏览组件 | `LinkedCategorySplitPane<T>(items, labelSelector, emptyMessage, ...)` | 适用于左侧目录 + 右侧内容双向滚动联动的全部选择器与商城页面 |
| `ui/common/AssetCommonComponents.kt` | 资产选择/商城统一顶栏与库存角标 | `AssetTopAppBar(...)`、`StickerCountBadge(count)` | 统一处理标题、蛋能量展示、筛选胶囊、跳转按钮与右上角红底库存数字角标 |
| `ui/common/ElegantFilterChip.kt` | 平滑状态过滤胶囊 | `ElegantFilterChip(text, selected, onToggle, activeColor)` | 用于各类筛选开关，避免文字宽度变化引发布局抖动 |
| `ui/common/ZoomableImagePreviewDialog.kt` | 全屏双指捏合缩放图片预览弹窗 | `ZoomableImagePreviewDialog(imageUri, onDismiss, caption, showTopCloseBar)` | 支持透明状态栏全屏显示、双指缩放与底部留念文案 |
| `ui/common/MediaPreviewUtils.kt` | 媒体缩略图异步解码与附件下载 | `rememberUriImage`、`rememberVideoThumbnail`、`downloadAttachmentFile` | 自动处理图片缩放采样、视频首帧兼容提取（fd + Uri 回退）与流式落盘 |
| `theme/DinoColorPalette.kt` | 关系人物高亮标签色板与标色映射 | `DinoColor`、`DinoColorPalette`（`allColorTags`、`macOSColorMap`、`getColorByTag`） | 详情、编辑、筛选与人脉管理统一取色 |
| `ui/person/components/PersonCommonComponents.kt` | 关系人物标签与表单公共组件集 | `DEFAULT_RELATION_SUGGESTIONS`、`PersonTagChip`、`PersonNameAbbrevFields`、`PersonRelationField`、`PersonCategoryDropdown`、`PersonColorSquareSelector`、`PersonColorDotSelector`、`PersonFormFields` | 弹窗与编辑页直接复用完整人物表单或单项字段，自动联动拼音首字母缩写 |
| `ui/person/PersonEditResultBus.kt` | 人物编辑保存结果轻量事件总线 | `PersonEditResultBus`（`editedPersonUuid`、`postPersonSaved`） | 新建或转正人物保存后通知日记编辑页自动回选 |
| `ui/diary/StickerCanvasGeometry.kt` | 手账画布逻辑坐标、12 张贴纸上限、真实宽高比/旋转角四壁碰撞、无截断选框、控制柄贴边内收与图层/还原纯函数 | `STICKER_MAX_COUNT`（12）、`STICKER_MIN_SCALE`（1.0f）、`STICKER_CANVAS_LOGICAL_W/H`、`computeFittedStickerBaseSize`、`computeRotatedUnitHalfExtents`、`computeOuterStickerScaleCeiling`、`computeMaxStickerScale`、`parseCanvasAspectMetrics`、`computeStickerBounds`、`clampStickersToAspectRatio`、`computeStickerHandleLayout`、`resetStickerTransform`、`hasStickerTransformChanged`、`Modifier.unboundedStickerBox`、`Modifier.disallowParentScroll`、`applyStickerPickerResult`、`StickerLayerAction`、`reorderStickerLayer` | 保证双端坐标系一致、`12` 张上限校验、按真实可视宽高比与旋转角 AABB 限制缩放与四壁碰撞不越界、`unboundedStickerBox` 解除父框截断、`computeStickerHandleLayout` 在放大贴边时自动内收 `R`/旋转/四角柄防止被画布裁剪、统一重排与一键还原纯函数 |
| `ui/diary/StickerTransformActions.kt` | 贴纸工具栏纯几何变换与跨层切换动作 | `STICKER_SCALE_STEP`（0.1f）、`STICKER_ROTATION_STEP_DEG`（10f）、`normalizeStickerRotation`、`snapRotationNearZero`、`applyStickerScale`、`stepStickerScale`、`applyStickerRotation`、`stepStickerRotation`、`computeCanvasCenterOrigin`、`isStickerCenteredOnCanvas`、`centerStickerOnCanvas`、`toggleStickerFlip`、`removeStickerById`、`selectAdjacentSticker` | 复用 `StickerCanvasGeometry.kt` 计算真实宽高比四壁限位；旋转归一化至 `[-180°, +180°]` 且超过上限时自动回缩缩放；`selectAdjacentSticker` 支持多层叠放时循环切层选中 |
| `ui/diary/StickerToolbarIcons.kt` | 贴纸双排工具栏 24×24 纯矢量图标底座 | `StickerToolbarIcon`（18 枚图标枚举）、`StickerToolbarVectorIcon(icon, tint, size, strokeWidth)` | 支持描边与实心填充路径（一实一空翻转图标）；`ROTATE_CW`/`ROTATE_CCW` 沿用 SproutMemo 方形旋转箭头，`MANAGE` 为三行横滑钮 |
| `ui/diary/StickerSelectionToolbar.kt`<br>`ui/diary/StickerToolbarSecondaryBar.kt`<br>`ui/diary/StickerToolbarSlider.kt` | 选中贴纸时的手机相册式双排纯图标联动浮动工具栏 | `StickerToolbarCategory`、`StickerSelectionToolbarHost(stickers, selectedSticker, stickerAspectMap, canvasAspectRatio, onSelectedStickerChange)`、`StickerToolbarSecondaryBar(...)`、`StickerLabeledSlider(...)` | 下栏包含 `[◀ x/n ▶]` 跨层切换胶囊与 4 项纯图标分类胶囊坞（跨贴纸记忆上次分类），上栏滑块数值居中置于轨道正上方防重叠（旋转 0° 中心对称刻度），自动适配 18 套亮暗主题高对比配色 |
| `ui/diary/CanvasBackgroundLayer.kt` | 背景画布层与贴纸图片通用渲染器 | `CanvasBackgroundLayer`、`StickerImageContent(..., onIntrinsicAspectRatio)` | 编辑器与只读查看器共用，自动处理服务器地址拼接、本地内置贴纸、4 比例兜底画布及解码后真实宽高比回调 |
| `ui/diary/EditableMediaGridCard.kt` | 日记多媒体（图片/视频）可编辑卡片 | `EditableMediaGridCard(...)` | 统一承载缩略图、压缩中遮罩、体积角标、删除与底部重命名输入 |
| `ui/diary/LogCreateUiContracts.kt` | 复杂页面状态/回调聚合示范与文本清洗 | `sanitizeMultilineText`、`LogCreateUiState`、`LogCreateCallbacks`、`LogCreateLaunchers`、`rememberLogCreateLaunchers` | 复杂页面多状态透传（超过 8~10 个参数）必须参照此模式聚合为 `@Stable` 状态体与回调对象 |
| `utils/DateUtils.kt` | 全局日期时间生成与多格式解析 | `nowIsoLocal`、`nowIsoUtc`、`nowFileTimestamp`、`parseLogDate`、`formatLogDateTime` | 统一替换散落的 `SimpleDateFormat` 手写逻辑 |
| `utils/FileUtils.kt` | 文件体积格式化、图片压缩与 MD5 校验 | `formatFileSize(bytes, decimals)`、`compressImage`、`calculateMd5` | 统一处理字节数可读文本与 L3 目录图片压缩 |
| `utils/PinyinUtils.kt` | 中文姓名拼音首字母缩写提取 | `PinyinUtils.getAbbreviation(input)` | 人物录入与搜索索引复用 |
| `media/DiagnosticFileStore.kt` | L1 磁盘环形诊断黑匣子存储与轮转引擎 | `DiagnosticFileStore`、`appendAsync`、`appendSync`、`readCombinedLogs`、`clear` | 写入 `filesDir/logs/diag_current.log`，满 256 KB 自动轮转至 `diag_prev.log`，支持崩溃同步落盘 |
| `media/DiagnosticLogger.kt` | 应用内环形诊断、崩溃捕获与磁盘持久化日志 | `initDiskPersistence`、`installCrashHandler`、`log`、`trace`、`traceStage`、`getLogs`、`getPersistedLogs`、`clear` | 崩溃或关键 `trace`/`Error` 自动双写内存与 L1 磁盘黑匣子；设置页支持区分查看与一键复制本次/历史留存日志 |

---

## 五、离线素材加工与贴纸打包工具（`scripts/`）

> 离线贴纸制作规范、九步零留白流水线与《仙剑二》操作指南详见 [`docs/DinoRoar_动图贴纸制作与帧裁剪规范.md`](DinoRoar_动图贴纸制作与帧裁剪规范.md)。

| 模块路径 | 职责说明 | 核心导出符号 | 使用要点 |
| :--- | :--- | :--- | :--- |
| `scripts/animated_sticker_toolkit/frame_pipeline.py` | 通用零留白动图帧加工与 WebP 编码引擎 | `is_blank_frame`、`is_shadow_frame`、`apply_luma_to_alpha_glow`、`align_max_canvas`、`subsample_frames`、`crop_union_bbox`、`crop_sparse_particle_core`、`compute_size_for_kind`、`resolve_effective_fps`、`process_animation_to_webp` | 严格遵循“去黑底→抽帧→画布对齐→全帧 Alpha 联合包围盒裁切(`pad=0`)→[发光粒子能量核心裁切]→缩放（`pixel`/`combat` 长边 `<140px` 自动调 `sprite_upscaler`）→非最近邻兜底再裁切”；`magic + remove_black_glow` 默认启用 `crop_sparse_particle_core`，严禁单帧独立裁切破坏脚底对齐 |
| `scripts/animated_sticker_toolkit/sprite_upscaler.py` | 低分老游戏精灵（`<140px`）AI/矢量双分支超分模块 | `DEFAULT_UPSCALE_MODE`、`upscale_retro_sprite_frame`、`upscale_retro_sprite_frames` | 默认启用 `realesrgan_anime` 分支（前景外推防黑边 + `RealESRGAN-x4plus-anime` 批量目录推理 + YCbCr 色度保真 + Alpha xBR 0.65px 平滑）；保留已屏蔽的 `xbr` 分支代码，缺依赖时按 `realesrgan_anime → xbr → LANCZOS` 自动降级 |
| `scripts/animated_sticker_toolkit/frame_loader.py` | 通用帧加载与目录扫描清单生成器 | `natural_sort_key`、`load_image_frames`、`load_frames_from_dir`、`slice_frames`、`load_frames_for_spec`、`infer_kind_by_series_name`、`scan_directory_to_manifest` | 支持目录自然数字序、RPGViewer `{group_id}-{frame}.png` 混合目录及 GIF/Animated WebP 展开读取 |
| `scripts/animated_sticker_toolkit/zip_packager.py` | DinoRoar 1.0 标准贴纸包 ZIP 写入与图鉴渲染 | `clamp_sticker_name`、`make_series_dir_name`、`build_pack_info`、`pick_contact_thumb`、`render_series_contact_sheet`、`write_zip_bundle` | 自动保证 6 字名称上限、POSIX `/` 路径分隔符与 UTF-8 编码，100% 兼容 `/api/stickers/admin/import/preview` |
| `scripts/animated_sticker_toolkit/verifier.py` | 贴纸 ZIP 全量逐帧像素留白与元数据验收器 | `StickerCheckResult`、`ZipVerifyReport`、`verify_sticker_zip`、`format_verify_report` | 逐张扫描合并全部帧 Alpha 通道校验 `L=T=R=B <= max_margin`、空帧、名称长度与 JSON 完整性 |
| `scripts/animated_sticker_toolkit/cli.py` | 离线工具统一命令行入口（`python -m scripts.animated_sticker_toolkit`） | `pack-single`、`init-manifest`、`build`、`verify` | 支持单图调试、目录扫描生成清单、一键打包并自动执行 `--verify` 零留白门禁 |

---

## 新模块登记规范与 500 行自检命令

### 登记原则与模板

- **必须登记**：任何跨 **≥ 2 处**复用的公共底座、通用组件、Composable、基类、公共 Service/Repository 或纯工具函数，须在**同一次开发/提交**中追加至上表对应端。
- **无需登记**：仅归属于单一页面的局部拆分组件（如某页面目录下的 `components/*Card.vue` / `*Section.kt`）不写入本手册。
- **登记行模板**：
  ```markdown
  | `相对模块路径` | 简明职责说明 | `核心导出函数/类/Props` | 关键约束或替代的旧模式 |
  ```

### 三端单文件 500 行上限快捷扫描（PowerShell）

在仓库根目录执行以下命令，检查三端在用手写源码是否出现超过 500 行的文件（自动排除 `fonts.css`、第三方压缩库 `chart.umd.min.js`、`static/dist/` 与 `__pycache__`）：

```powershell
$roots = @("frontend\src", "backend\app", "android\app\src\main\java")
$exts = @(".py", ".vue", ".ts", ".js", ".css", ".html", ".kt")
Get-ChildItem -Path $roots -Recurse -File | Where-Object {
    $p = $_.FullName
    ($exts -contains $_.Extension.ToLower()) -and
    ($p -notmatch "\\__pycache__\\") -and
    ($p -notmatch "\\backend\\app\\static\\dist\\") -and
    ($_.Name -ne "fonts.css") -and
    ($_.Name -ne "chart.umd.min.js")
} | ForEach-Object {
    $lines = (Get-Content -Path $_.FullName).Count
    if ($lines -gt 500) { [PSCustomObject]@{ Lines = $lines; File = $_.FullName.Replace((Get-Location).Path + "\", "") } }
} | Sort-Object Lines -Descending
```

