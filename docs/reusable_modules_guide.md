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
| 管理端画布与贴纸系列卡片底部三图标操作栏（启停 / 重命名 / 红色警示删除） | `components/common/AssetSeriesActionBar.vue` | Vue 3 |
| 管理端资产系列头部与搜索重命名 / ZIP 导入导出 / 图片裁剪 | `AssetSeriesHeader.vue` + `useAssetSeriesList` / `useZipExportImport` + `triggerBlobDownload` / `CropperDropzone.vue` + `useImageCropper` | Vue 3 |
| 管理端日期时间与文件大小格式化 / 侧边栏菜单配置 | `utils/format.ts` / `constants/navMenu.ts` | Vue 3 |
| 管理端画布标准四比例回退解析与覆盖破缓存 URL 拼接 | `utils/canvasRatios.ts` | Vue 3 |
| Web 端单源会话存储、双键同步与跨标签页探活 | `utils/authSession.ts` / `stores/auth.ts` | Vue 3 & 孩子端 Web |
| 后端管理接口管理员权限校验 | `Depends(get_current_admin)`（`auth.py`） | Python |
| 后端 Pydantic 入参/出参模型与导入导出 | `schemas/` 包（经 `schemas/__init__.py` 聚合导出）与 `services/pack_io_utils.py` | Python |
| 后端排序重排 / 商品联动与批量计价 / 蛋能量交易 / 活动生命周期 / 孤儿清理 | `services/sort_utils.py` / `services/shop/{items,migration,pricing}.py` / `energy_service.py` + `energy_display.py` / `services/campaign_lifecycle.py` / `services/cleanup.py` | Python |
| 孩子端 Web 心情恐龙配置与标签 / 大图 Lightbox 预览 | `static/js/shared/dino_config.js` / `static/js/shared/lightbox.js` | 孩子端 Web |
| Android 新建受保护独立子 Activity（自动防误锁屏 + 主题） | 继承 `ExternalProtectedActivity`（`ui/common/ExternalProtectedActivity.kt`） | Android |
| Android 调起系统相机 / 相册 / 音频 / 外部播放器防锁屏 | `ActivityStateTracker`（`data/local/ActivityStateTracker.kt`） | Android |
| Android 三层本地磁盘目录隔离与贴纸/画布库存字符串编解码 | `StorageDirs` / `StickerInventoryCodec` | Android |
| Android 贴纸/画布数据同步落库（防 UI 闪空）与策略 B 过滤 | `CanvasRepository` / `StickerRepository` / `AssetRetentionFilter` | Android |
| Android 左右联动双栏 / 顶栏与角标 / 状态过滤胶囊 / 全屏放大图 | `LinkedCategorySplitPane` / `AssetTopAppBar` + `StickerCountBadge` / `ElegantFilterChip` / `ZoomableImagePreviewDialog` | Android |
| Android 图片/视频异步解码与下载 / 日期、文件与拼音工具 | `MediaPreviewUtils.kt` / `DateUtils` / `FileUtils` / `PinyinUtils` | Android |
| Android 关系人物色板、标签与表单 / 画布几何、背景与媒体编辑卡片 | `DinoColorPalette` + `PersonCommonComponents.kt` / `StickerCanvasGeometry.kt` + `CanvasBackgroundLayer.kt` + `EditableMediaGridCard.kt` | Android |

---

## 一、Frontend（Vue 3 管理端，`frontend/src/`）

| 模块路径 | 职责说明 | 核心导出 / 组件 Props | 使用要点 |
| :--- | :--- | :--- | :--- |
| `api/collections.ts` | 主题合集与跨合集系列迁移 API 客户端 | `AssetCollectionItem`、`fetchAdminCollections`、`createAdminCollection`、`updateAdminCollection`、`reorderAdminCollections`、`toggleAdminCollectionActive`、`deleteAdminCollection`、`moveAssetSeriesToCollection` | 统一封装主题合集 CRUD、全局重排与贴纸/画布单条/批量迁移动作 |
| `composables/useCollectionDrilldown.ts` | 管理端资产二级文件夹下钻、穿透搜索与批量移动控制器 | `DrilldownSeriesBase`、`useCollectionDrilldown`、`ensureValidActiveCollection` | 同步 URL `?collectionId`、搜索词非空自动触发跨合集穿透搜索，并在切换品类或空合集失效时自动修正当前选中合集 |
| `components/common/CollectionFolderGrid.vue` | 管理端第 1 层 `4:3` 主题合集文件夹卡片网格 | Props: `collections`、`allSeries`、`assetType`、`isExportMode`、`selectedExportSeriesIds`；Emit: `enter`、`toggle-collection-export` | 仅展示当前品类存在系列的主题合集（隐藏 0 系列空合集）并禁用第 1 层拖拽排序，支持导出模式下整合集一键勾选导出 |
| `components/common/CollectionPickerModal.vue` | 管理端宽屏 4 列主题合集搜索与筛选大弹窗 | Props: `open`、`collections`、`selectedId`、`currentCollectionId`、`disableCollectionId`、`assetType`、`confirmMode`、`zIndex`；Emit: `update:open`、`select`、`confirm` | 基于 `BaseModal.vue` 固定头尾与搜索过滤栏（`全部/仅启用/0系列空合集/已停用`），支持回车快速选定与单击即选/确认提交双模式 |
| `components/common/CollectionSearchSelect.vue` | 紧凑已选主题合集触发条 + 宽屏弹窗选择器封装 | Props: `modelValue`、`collections`、`assetType`、`excludeCollectionId`、`currentCollectionId`、`modalTitle`；Emit: `update:modelValue`、`select` | 表单内展示已选封面/名称/`#ID`/系列数触发按钮，点击呼出 `CollectionPickerModal` 完成高密度浏览与搜索定位 |
| `components/common/SeriesEditModal.vue` | 贴纸与画布系列原子属性编辑弹窗 | Props: `open`、`assetType`、`series`、`collections`、`allSeries`；Emit: `update:open`、`saved` | 替代行内重命名，基于 `BaseModal.vue` 一次性原子提交系列名称、所属主题合集与合集内 `sort_order` |
| `components/common/CollectionBreadcrumbBar.vue` | 管理端第 2 层合集面包屑导航与批量移动工具栏 | Props: `collections`、`activeCollection`、`seriesCount`、`isBatchMoveMode`、`selectedMoveCount`、`isExportMode`、`assetType`；Emit: `back`、`switch-collection`、`toggle-batch-move`、`open-batch-move` | 展示返回入口、带封面与宽屏弹窗快切的合集触发器、停用警示与批量移动合集模式开关 |
| `components/common/MoveToCollectionModal.vue` | 跨主题合集迁移目标选择器弹窗 | Props: `open`、`assetType`、`seriesIds`、`collections`、`currentCollectionId`；Emit: `update:open`、`moved` | 复用 `CollectionPickerModal`（`confirm-mode` + 置灰当前合集），支持单系列 `⇄` 迁移与多系列批量移动 |
| `components/common/ImportCollectionSelector.vue` | ZIP `2.0`/`1.0` 导入目标主题合集策略选择器 | Props: `specVersion`、`packCollections`、`existingCollections`、`defaultCollectionId`、`seriesHaveCollectionName`；Emit: `change` | `2.0` 默认按包自动匹配/新建并展示封面，`1.0` 无合集包强引导选择已有合集或行内新建，未满足时通过 `isReady=false` 阻断确认 |
| `composables/useModalStack.ts` | 全局 LIFO 弹窗栈协调与遮罩防拖拽误触守卫 | `useModalStack(isOpen, onClose)`、`useBackdropClose(onClose)` | 全局唯一 `Escape` 监听按栈顶逐层关闭；`onBackdropMouseDown`/`onBackdropClick` 必须绑定到遮罩容器 |
| `components/common/BaseModal.vue` | 管理端统一弹窗容器 | Props: `open`、`zIndex`、`overlayClass`、`dialogClass`、`closeOnBackdrop`、`closeOnEsc`、`onEscape`；Emit: `close` | 内置 `<Teleport to="body">`、`useModalStack` 与 `useBackdropClose`；所有新弹窗直接复用此组件，严禁手写遮罩/ESC |
| `composables/useConfirm.ts`<br>`components/common/ConfirmModal.vue` | 命令式全局确认对话框 | `showConfirm({ title, message, confirmText, cancelText, type })`、`confirmState`、`resolveConfirm` | `<ConfirmModal>` 已全局挂载在 `App.vue`，业务组件直接 `await showConfirm(...)` 获取 `boolean`，无需在页面内重复挂载模板 |
| `utils/toast.ts`<br>`components/common/ToastContainer.vue` | 全局轻量消息提示条 | `showToast(message, type, duration)`、`toastState` | 支持 `'success' \| 'error' \| 'warning' \| 'info'`；已全局挂载在 `App.vue`，严禁使用 `window.alert` |
| `api/client.ts` | Axios 统一请求拦截器与单次错误出口 | 默认导出 `apiClient`（扩展配置 `AxiosRequestConfig.silentError?: boolean`） | 自动经 `getAuthToken()` 注入 `Bearer Token`、401 同步清理登录态并广播通知 Pinia 跳转 `/login`；请求失败默认弹出单次 Toast，业务 `catch` **不得**重复 `showToast`（需自定义提示时传 `{ silentError: true }`） |
| `utils/authSession.ts` | Web 全端单源会话管理与服务端单飞探活 | `AUTH_STORAGE_KEYS`、`getAuthToken`、`getCachedUser`、`saveAuthSession`、`clearAllAuthSession`、`verifySessionFromServer`、`hasVerifiedInCurrentPage`、`resetVerificationCache` | 兼容并同步双写 `dinoroar_token` 与 `token`；损坏 JSON 自动清理；`/api/auth/me` 单飞探活仅在 `401`/`403` 清态，网络异常或 `5xx` 保留本地凭据防误踢 |
| `composables/useDragReorder.ts` | HTML5 拖拽排序控制器 | `useDragReorder({ getList, setList, itemSelector, isDisabled, onReorder })` | 返回 `handleDragStart`、`handleDragOver`、`handleDragEnter`、`handleDragLeave`、`handleDrop`、`handleDragEnd` |
| `composables/useBatchSelection.ts` | 批量选择与删除模式状态机 | `useBatchSelection({ getItems, isSelectable })` | 返回 `isBatchMode`、`selectedIds`、`selectableItems`、`isAllSelected`、`enterBatchMode`、`exitBatchMode`、`toggleSelect`、`toggleSelectAll` |
| `composables/usePagination.ts`<br>`components/common/PaginationBar.vue` | 通用分页状态与页脚组件 | `usePagination(initialPageSize)`；Props: `total`、`page`、`totalPages`、`pageSize`、`totalNoun`、`unitLabel`、`pageSizeOptions` | 组合使用：`usePagination` 管理响应式页码，`<PaginationBar>` 通过 `@change-page` 与 `@change-page-size` 联动 |
| `components/common/AssetSeriesHeader.vue` | 资产系列列表通用筛选、计算排序与顶栏 | `<AssetSeriesHeader>` | 统一提供关键词筛选与导入/导出/新建顶栏 |
| `components/common/AssetSeriesActionBar.vue` | 贴纸/画布系列卡片底部极简操作栏 | Props: `isActive`、`isBuiltin`、`assetNoun`、`showMoveCollection`；Emit: `toggle-active`、`edit-series`、`move-collection`、`delete` | 按「启停（`🚫`/绿色恢复）→ 原子编辑（`✏️`，弹出 `SeriesEditModal` 改名/迁合集/调序）→ [可选移动合集 `⇄`] → 醒目红色 `<Trash2 />` 删除（内置系列禁用）」排列 |
| `composables/useZipExportImport.ts`<br>`utils/download.ts` | 资产包 ZIP 导出勾选与导入预览解析 | `ImportPackCollectionMeta`、`useZipExportImport(...)`（含 `importSpecVersion`、`importPackCollections`、`toggleExportSelectBatch`）、`triggerBlobDownload(...)` | 统一管理按系列/整合集勾选导出、`/export` Blob 下载与 `/import/preview` v2.0/v1.0 元数据解析 |
| `composables/useImageCropper.ts`<br>`components/common/CropperDropzone.vue` | Cropper.js 图片裁切、拖放与剪贴板粘贴 | `useImageCropper(...)`；Props 含 `existingImageUrl`/`existingImageTip`、`stageMaxWidth`；Expose: `resetCropper`、`getCroppedBlob(...)`、`hasCropper`、`hasPlaceholder` | 内置选文件、拖放图片、按钮读取剪贴板、`Ctrl+V` 全局粘贴、`stageMaxWidth` 紧凑画布约束（`4:3` 封面传 `360px`）与编辑态原图预览替换 |
| `utils/format.ts` | 日期时间与文件大小纯格式化工具 | `pad2`、`getCurrentMonthRange`、`formatDateTime`、`toLocalDatetimeInputString`、`formatFileSize`、`formatFileSizeMB` | 前端展示日期、默认值与自适应文件体积（B/KB/MB/GB）时直接调用，勿在视图内重复拼接 |
| `components/common/QrCodeBox.vue` | 通用二维码渲染、复制链接与保存图片组件 | Props: `url`、`size`、`downloadFilename`、`showActions` | 基于轻量 `qrcode` 包生成 DataURL，供管理端「客户端更新」与登录页下载弹窗复用 |
| `utils/canvasRatios.ts` | 画布标准四比例有效解析与图片版本查询参数工具 | `STANDARD_CANVAS_RATIOS`、`isValidCanvasInstance`、`findValidCanvasInstance`、`hasValidCanvasRatio`、`resolveEffectiveCanvasRatio`、`getCanvasImageVersionKey`、`appendImageVersion` | 统一兼容详情实例（`image_url` + `!is_deleted`）与导入预览（`image_b64`/`file_path`），按 `16:9 -> 4:3 -> 1:1 -> 2:1 -> 首有效实例` 回退，0 图套件返回 `null`；覆盖上传后配合 `appendImageVersion` 局部破除同名文件浏览器缓存 |
| `constants/navMenu.ts` | 管理后台侧边栏唯一导航配置源 | `ADMIN_TOP_LINKS`、`ADMIN_NAV_GROUPS`、`DEFAULT_OPEN_GROUPS`、`isGroupActive`、`getGroupFromPath` | 「📊 首页看板」位于 `ADMIN_TOP_LINKS` 顶部直达入口；新增管理端分组子路由同步在 `ADMIN_NAV_GROUPS` 注册，确保路由激活与主题 `--primary` 高亮一致 |
| `styles/themes.css`<br>`styles/variables.css` | 全量 16 套亮/暗主题语义化设计令牌中心 | `--primary`、`--surface-subtle`、`--surface-hover`、`--surface-elevated`、`--accent-soft`、`--accent-border`、`--card-shadow`、`--chart-grid` | 6 套暗色与 10 套亮色主题各自绑定协调主色与高对比度表面色；所有管理端看板、弹窗与侧边栏配色优先引用上述令牌 |
| `constants/energyEvents.ts` | 蛋能量事件类型下拉选项与徽标元数据 | `ENERGY_EVENT_OPTIONS`、`getEventMeta(eventTypeId)` | 流水展示与筛选条件复用统一图标、标签与配色 |
| `utils/checkinSimulator.ts` | 签到配置规则解析、校验与蒙特卡洛测算 | `DEFAULT_STREAK_LIST`、`parseStreakJson`、`serializeStreakList`、`validateCheckinConfig`、`runCheckinMonteCarloSimulation` | 剥离自配置视图的纯计算工具 |
| `styles/main.css` | 管理端全局样式模块化汇总入口 | 按顺序 `@import` 11 个独立样式模块；含 `collections.css`（主题合集卡片与面包屑样式）与 `assets-manager.css`（公共 `.media-upload-stage`） | 依次引入各独立样式模块，防止单 CSS 文件膨胀超 500 行 |

---

## 二、Backend（Python FastAPI，`backend/app/`）

| 模块路径 | 职责说明 | 核心导出符号 | 使用要点 |
| :--- | :--- | :--- | :--- |
| `auth.py` | JWT 鉴权、签发与角色守卫 | `create_access_token`、`get_current_user`、`get_optional_current_user`、`get_current_admin` | 管理端路由**必须**使用 `Depends(get_current_admin)`，严禁在路由函数内手写 `if not current_user.is_admin` |
| `schemas/__init__.py` | 分域 Pydantic Schema 聚合导出包 | 聚合导出 `core.py`、`assets.py`、`shop_energy.py`、`energy_boost.py` 全部请求/响应模型 | 新 Schema 按领域写入对应子模块并在 `__init__.py` 导出，保持 `from ..schemas import ...` 兼容，严禁把 Schema 塞在 `routers/` 中 |
| `services/sort_utils.py` | 通用系列与条目 `sort_order` 重排及全量联动引擎 | `batch_update_sort_order`、`compact_series_sort_order`、`reorder_item_in_series`、`compact_global_sort_order`、`reorder_global_item`、`reorder_series_in_collection` | 支持全局表（如 `asset_collections` `1..N`）、合集内系列以及系列内子项的增改删连续重排与双向联动顺延 |
| `services/pack_io_utils.py` | ZIP 资源包导入导出通用引擎 | `make_series_dir_name`、`build_pack_info`、`clean_stale_temp_imports`、`cancel_import_temp`、`safe_extract_pack_zip`、`generate_thumbnail_b64`、`order_parsed_series`、`resolve_series_conflict` | `safe_extract_pack_zip` 内置体积上限、Zip-Slip 路径穿越校验与 `pack_info.json` 校验；`resolve_series_conflict` 统一 `skip`/`merge`/`rename` |
| `services/collections/`<br>（`storage.py`、`crud.py`、`migration.py`、`pack_io.py`） | 主题合集 8001+ 主键分配、4:3 封面裁切、CRUD/防误删/跨合集迁移、8001~8004 冷启动幂等迁移与 ZIP 2.0/1.0 合集编解码 | `save_collection_cover_bytes`、`ensure_collections_migrated`、`list_collections`、`create_collection`、`update_collection`、`toggle_collection_active`、`delete_collection`、`move_series_to_collection`、`collect_export_collections`、`parse_preview_collections`、`resolve_import_target_collection` | 新增资产域须挂载有效 `collection_id`；`system_init.py` 冷启动双阶段接入 `ensure_collections_migrated`；合集停用联动 `ShopItem` 但保留子项原状态；增改删自动维护全局 `sort_order` `1..N` 联动 |
| `services/shop/items.py`<br>`services/shop/active_sync.py`<br>`services/shop/migration.py` | 统一商品销售表同步、三层有效启用态校验、批量查询与兑换结算 | `sync_asset_shop_item`、`get_shop_item_map`、`set_asset_shop_items_active`、`compute_effective_asset_active`、`sync_collection_shop_items_active`、`sync_series_shop_items_active`、`is_sticker_purchasable`、`is_canvas_set_purchasable`、`soft_delete_asset_shop_items`、`list_shop_items`、`exchange_shop_items` | 资产增删改/启停与导入须按「合集 × 系列 × 子资产」三层启用态计算 `compute_effective_asset_active`；合集/系列切换调 `sync_*_shop_items_active` 防误复活单停子项 |
| `services/stickers/series_crud.py`<br>`services/canvases/series_crud.py`<br>`services/canvases/crud_helpers.py` | 贴纸与画布系列 CRUD 及关联实例辅助拆分模块 | `create_sticker_series`、`rename_sticker_series`、`toggle_sticker_series_active`、`soft_delete_sticker_series`、`cascade_delete_series`；`create_canvas_series`、`update_canvas_series`、`canvases/crud_helpers.py` | 将系列管理（含改名+迁合集+排序联动+商品三层启用重算）、同合集唯一性校验与实体 DTO 附加逻辑独立拆出，避免 `crud.py` / `canvases_service.py` 超 500 行 |
| `services/stickers/inventory.py`<br>`services/canvases_service.py` | 贴纸与画布策略 B 背包解析及 `3001` 状态检测 | `parse_owned_sticker_ids`、`parse_owned_canvas_set_ids`、`is_builtin_canvas_3001_active`、`get_stickers_render_map` | `/config` 传 `include_owned_inactive=true` 时解析用户已持存集合实现“停售不停用、已购保权”；新建用户与启动播种必须先查 `is_builtin_canvas_3001_active`，禁止写死强赠 `3001` |
| `services/shop/pricing.py` | 节日促销最优价与向下取整计价引擎 | `calculate_item_price(original_price, item_type, shop_item_id, series_id, active_targets, collection_id=None)` | 遵循 ADR-0002：支持 `ALL`/`ITEM_TYPE`/`COLLECTION`/`SERIES`/`SHOP_ITEM` 多层作用域，向下取整且保底 `1` 蛋能量 |
| `services/energy_service.py`<br>`services/energy_display.py` | 蛋能量原子事务引擎与流水物化组装 | `EnergyEngineService.apply_transaction`、`InsufficientEnergyException`、`resolve_transaction_asset`、`serialize_energy_transaction` | 所有蛋能量增减**必须**经由 `apply_transaction` 执行并传 `request_uuid` 保证幂等；流水 DTO 复用 `serialize_energy_transaction` |
| `services/campaign_lifecycle.py` | 全站活动统一生命周期引擎（商城优惠 & 蛋能量加倍共用） | `normalize_to_local_naive`、`validate_time_range`、`auto_expire_campaigns`、`apply_campaign_status_filter`、`resolve_active_state_on_save`、`assert_can_manual_enable` | 统一提供时间归一化、先只读后单条批量 SQL 逾期自动停用（免读请求锁库）、四态筛选口径、改期自动启停及逾期禁启拦截 |
| `services/energy_boost/`<br>（`schema_sync.py`、`calculator.py`、`crud.py`、`summary.py`） | 蛋能量限时加倍活动表结构自愈、防刷倍率试算引擎、CRUD 战报与 C 端摘要 | `ensure_energy_boost_schema`、`strip_sticker_tags`、`calc_boosted_amount`、`resolve_log_reward_with_boost`、`resolve_log_media_boost_reward`、`get_user_active_boost_summary`、`build_dashboard_boost_overview` | `9001+` 独立主键；`Decimal` + `ROUND_CEILING` 向上取整；多活动取最高倍率不连乘；48h 离线宽限窗、自然逾期/人工停用区分及两阶段配图锁定补差 |
| `services/cleanup.py` | 静态 URL 解析与磁盘孤立文件清扫 | `resolve_static_url_to_path`、`purge_untracked_files`、`perform_orphan_cleanup` | 贴纸、画布或未来新素材清理孤儿文件时直接调用 `resolve_static_url_to_path` + `purge_untracked_files` |
| `services/apk_parser.py`<br>`services/app_update_service.py` | 纯 Python APK 清单校验解析器与最新安装包原子托管服务 | `EXPECTED_PACKAGE_NAME`、`ApkValidationError`、`ParsedApkInfo`、`parse_apk_manifest_xml`、`parse_and_validate_apk`；`ApkDowngradeConflictError`、`get_latest_release`、`save_uploaded_apk_from_temp`、`update_release_notes`、`delete_current_release` | 零新增依赖解析 UTF-8/UTF-16LE AXML 与可选 v1 证书指纹；文件统一托管于 `data/app_releases/` 并通过 `os.replace` 原子切换 `latest.json` |
| `services/stickers/image_processor.py` | 贴纸图片边缘连通去白底工具 | `remove_background_and_shadow(input_path, output_path, tolerance)` | 自动采样四角去白底并保留 3D 阴影与透明通道 |
| `services/stickers/animated_builder.py` | 多帧动图检测、像素放大、黑底透明发光与 WebP 合成 | `is_animated_image`、`crop_frames_union_bbox`、`apply_luma_to_alpha_glow`、`upscale_pixel_frame`、`build_animated_webp` | 存盘与导入前须先调用 `is_animated_image`，多帧图禁止走单帧重写覆盖；`crop_frames_union_bbox(frames, pad=0)` 先统一对齐异尺寸帧再按 Alpha 联合包围盒裁切（不破坏帧间位移）；`build_animated_webp` 默认 `auto_crop=True` 并遵循“去黑底 → 对齐 → 裁切 → 缩放”顺序，小像素整数倍放大至 ~520px |
| `routers/{stickers,admin_stickers,admin_stickers_io}.py`<br>`routers/{canvases,admin_canvases,admin_canvases_io}.py` | 路由按角色与职责三分标准范式 | 分别为 C 端业务、Admin CRUD、Admin 导入导出路由 | 后续新增大型资源域（如音乐、装饰、字体）时按此三分结构拆解路由，避免单文件臃肿 |

---

## 三、孩子端 Web（`backend/app/static/` & `backend/app/templates/`）

| 模块路径 | 职责说明 | 核心导出 / 作用 | 使用要点 |
| :--- | :--- | :--- | :--- |
| `static/js/shared/dino_config.js` | 孩子端公共心情恐龙配置与人物标签渲染 | `FALLBACK_DINOS`、`populateDinoMaps`、`fetchSharedDinoConfig(onLoaded)`、`getPersonTagHtml(pObj)` | 供 `overview.js`、`diary.js`、`diary_detail.js` 共用，禁止在页面脚本内重复硬编码恐龙映射与人物色标 |
| `static/js/shared/collection_mall.js` | 孩子端商城 B1 主题合集封面墙、进度/促销统计与单系列全宽控制器 | `DinoCollectionMall.createController`、`DinoCollectionMall.showToast`、`DinoCollectionMall.showConfirm`、`DinoCollectionMall.loadPromoBanner` | 统一驱动 `stickers.html` 与 `canvases.html` 两层交互及 `single-series-mode` 侧栏自适应，内部代理 `base.html` 自定义弹窗（零原生弹窗 API） |
| `static/js/shared/lightbox.js` | 孩子端画布大图 Lightbox 预览交互引擎 | `openLightbox(imageUrl, title)`、`closeLightbox()`、`initLightboxEvents()` | 内置 `mousedown+click` 防误触、ESC 关闭、滚轮缩放与鼠标拖拽平移，配合 `lightbox.css` 使用 |
| `static/css/dashboard.css`<br>`static/css/mall_common.css` | 孩子端基础样式与 B1 商城公共样式模块 | `mall_common.css` 含 `.collection-wall-grid`、`.collection-switch-bar`、`.single-series-mode` | 商城独有卡片规则放独立样式（如 `stickers.css`、`canvases.css`），公共容器与封面墙放 `mall_common.css` |

---

## 四、Android 客户端（`android/app/src/main/java/com/example/dinoroar/`）

| 模块路径 | 职责说明 | 核心导出 / 符号 | 使用要点 |
| :--- | :--- | :--- | :--- |
| `ui/common/ExternalProtectedActivity.kt` | 独立子 Activity 安全托管基类 | `abstract class ExternalProtectedActivity`（`baseSecurePrefs`、`baseSyncManager`、`ProtectedContent()`） | 任何新独立子 Activity **必须继承此基类**，自动成对托管 `ActivityStateTracker` 计数、EdgeToEdge、主题与 `DinoLockWrapper` |
| `data/local/ActivityStateTracker.kt` | 内存级防误锁屏状态引用计数单例 | `onExternalActivityStarted`/`Destroyed`、`onSystemExternalJumpStarted`/`Finished`、`markOneShotSystemExternalJump`/`consumeOneShotSystemExternalJump`、`shouldSkipLockOnStop` | 严格内存隔离（严禁写 `SharedPreferences`）；系统选择器/相机用成对计数，无回调 `ACTION_VIEW` 用 `markOneShotSystemExternalJump` |
| `NavigationLifecycleGuard.kt` | 全局屏幕方向与前后台/返回死锁守卫 | `NavigationLifecycleGuard(backStack, securePrefs)` | 统一接管防侧滑绕过 `BackHandler` 与前后台切换锁屏检查 |
| `data/local/StorageDirs.kt` | ADR-0003 三层物理隔离存储目录入口 | `sttModelsDir`/`logsDir`（L1）、`serverCacheDir`/`serverAssetSubDir`/`appUpdatesCacheDir`（L2）、`userMediaCacheDir`（L3） | L1 退登/换服永久保留；L2 按 `<asset_type>` 存公共素材与更新 APK，同服保留、换服全删；L3 随会话全清 |
| `appupdate/AppUpdateManager.kt`<br>`appupdate/AppUpdateInstaller.kt`<br>`ui/common/AppUpdateDialog.kt`<br>`ui/common/AppUpdateHost.kt` | Android 应用内自更新下载校验、防误锁屏安装与防穿帮弹窗宿主 | `AppUpdateManager`、`AppUpdateInstaller`、`AppUpdateDialog`、`UnknownSourcesPermissionDialog`、`AppUpdateHost` | 仅内存记录「本次启动不再弹」；下载落 L2 `app_updates` 并支持后台下载与取消；跳转未知来源授权页与 `FileProvider` 安装全程接入 `ActivityStateTracker` 豁免 |
| `data/local/SecretPrefsVault.kt` | 方案 A 敏感凭据加密保险库（后台预热 + 超时/损坏自愈降级） | `SecretPrefsVault`、`SecretVaultInitResult`、`initialize()`、`runWithKeystoreTimeout` | 仅存 `jwt_token` 与 `lock_pattern_*`；3s Keystore 超时或加密损坏时置空凭据引导重登，严禁写入明文分区 |
| `data/local/SecurePrefsMigration.kt` | 首选项 v0/v1 → v2 方案 A 一次性幂等迁移器 | `migrateAndroidIfNeeded(...)`、`migrateIfNeeded(...)` | 无历史旧加密 XML 时跳过 Keystore 初始化；若当前敏感库处于降级态则暂缓迁移并保留原旧库 |
| `data/local/SecurePrefs.kt` | 方案 A 三区首选项协调与响应式状态流中心 | `isReadyFlow`、`isSecretDegradedFlow`、`serverUrlFlow`、`currentUserIdFlow`、`lockPatternFlow`、`eggEnergyFlow`、`warmUpAsync()`、`awaitReady()` | L1（`dinoroar_device_plain_prefs`）与 L3 业务区采用普通 `MODE_PRIVATE`，敏感区委托 `SecretPrefsVault`；清理调用 `clearSessionPrefs()` |
| `network/NetworkRouteManager.kt`<br>`network/ServerHealthProbe.kt` | 自适应双轨路由选线中枢与健康/代理穿透底座 | `routeReadyEvents`、`isRouteReachable`、`ensureRouteForSync`、`markRouteVerified`、`resetRouteCache`、`raceAndSwitchRoutes()`、`LanBypassProxySelector`、`formatProbeFailureReason`、`formatDualUnreachableSummary` | 私有网段与 `.local` 走 `LanBypassProxySelector` 直连绕过系统代理，外网探测放宽至 4s（`UNREACHABLE_RETRY_COOLDOWN_MS` 4s 快速恢复），`SyncManager` 前置 `ensureRouteForSync()` 阻断死转，登录/设置/切服联动状态与双端失败原因透出 |
| `data/local/StickerInventoryCodec.kt` | 贴纸与画布背包字符串编码解码纯工具 | `parseStickerInventory`、`formatStickerInventory`、`computeRemainingInventory`、`parseCanvasInventory` | 统一替代手写 `"1001:2,1002:1"` 与 `"3001,3002"` 字符串拆分拼接 |
| `data/local/EnergyBoostCacheStore.kt` | 蛋能量加倍活动 L3 会话隔离缓存、贴纸剥离与倍率实时试算引擎 | `EnergyBoostCacheStore`（`summaryFlow`、`refreshFromServerQuietly`）；`stripStickerPlaceholders`、`effectiveCharCount`、`ceilMultiply`、`formatMultiplier`、`formatWeekdaysMask`、`estimateDiaryReward` | 仅落 L3 `dinoroar_session_plain_prefs` 并随 `clearSessionPrefs()` 清空；前端试算横幅与 `DiarySaveUseCase` 乐观结算共用同一纯函数对齐后端 `calculator.py` |
| `network/AssetDtos.kt`<br>`network/EnergyBoostDtos.kt` | 主题合集、贴纸、画布、背包与蛋能量加倍活动 DTO 定义独立文件 | `AssetCollectionDto`、`StickerSeriesDto`、`StickerConfigDto`、`CanvasSeriesDto`、`CanvasSetDto`、`CanvasInstanceDto`、`ActiveEnergyBoostItemDto`、`ActiveEnergyBoostSummaryResponse` | 自 `DinoApiService.kt` 拆出保持单文件 `< 500` 行；含 `collection_id` 与加倍活动零转换字段 |
| `data/repository/CollectionRepository.kt`<br>`data/repository/CanvasRepository.kt`<br>`data/repository/StickerRepository.kt` | 主题合集、画布、贴纸配置与 L2 封面缓存同步仓储 | `CollectionRepository`（`syncCollections`、`resolveCoverImageModel`）、`CanvasRepository`、`StickerRepository` | 遵循 ADR-0003 L2 存储分层将合集封面缓存至 `cacheDir/server_scoped/collections/`；仅全品类请求执行 `asset_collections` 整表事务替换 |
| `ui/common/voice/`<br>（`VoiceIslandModels.kt`、`VoiceIslandOverlay.kt`、`VoiceIslandPanels.kt`、`VoiceOverlayContainers.kt`） | Android 全端通用语音灵动岛与同窗 IME 防遮挡底座 | `LocalSttCoordinator`、`VoiceTargetSpec`、`VoiceInputController`、`rememberSingleFieldVoiceController`、`cleanSearchVoiceText`、`mergeFormVoiceText`、`BoxScope.DinoVoiceIslandOverlay`、`VoiceEnabledBottomSheetOverlay`、`VoiceEnabledDialogContainer` | `MainActivity` 与 `ExternalProtectedActivity` 根层统一注入 `LocalSttCoordinator`；支持单字段搜索去句号、多字段焦点联动切框、受控 `visible` 隐藏即中断录音，以及同窗 `.imePadding()` 防软键盘/底栏遮挡 |
| `ui/common/CollectionCoverGrid.kt` | B1 商城 2 列 `4:3` 主题合集封面墙组件 | `CollectionCoverGrid(collections, serverBaseUrl, isLoading, emptyMessage, accentColor, searchQuery, onSearchQueryChange, onSelectCollection)` | 内置搜索栏、`🔥 特惠` 徽标、收集进度条、`bottom = 84.dp` 避让语音胶囊与 L2 封面磁盘缓存读取，适配 360dp 窄屏无横向溢出 |
| `ui/common/CollectionSwitchHeader.kt` | B1 商城下钻专场顶部合集切换栏与同窗带搜索切换浮层 | `CollectionSwitchHeader(activeCollection, accentColor, onBackToWall, onOpenSwitcher)`、`CollectionSwitcherDropdownOverlay(expanded, collections, activeCollectionId, accentColor, onDismiss, onSelectCollection)` | 提供 `← 全部合集` 与同窗带搜索 `合集名 ▾` 下拉（仅展开下拉时动态浮现语音灵动岛、收起即隐，内置 `.imePadding()` 防遮挡）；切换时不清空购物车 |
| `ui/common/DualTopCollectionBar.kt` | D 方案选择器双行顶部合集/系列切换条与同窗 `☰` 搜索抽屉 | `DualTopCollectionBar(..., onOpenDrawer)`、`CollectionIndexSheetOverlay(visible, collections, selectedCollectionId, serverBaseUrl, accentColor, onDismiss, onSelectCollection)` | 第 1 行合集胶囊 + 右端 `☰` 展开基于 `VoiceEnabledBottomSheetOverlay` 的同窗 2 列搜索网格（仅开抽屉时浮现语音灵动岛）；第 2 行系列胶囊在单系列合集下自动折叠 |
| `ui/common/LinkedCategorySplitPane.kt` | 泛型左右联动双栏分类浏览组件 | `LinkedCategorySplitPane<T>(items, labelSelector, emptyMessage, ...)` | 适用于左侧目录 + 右侧内容双向滚动联动的商城多系列专场页面 |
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
| `ui/main/DashboardEnergyDeltaHelper.kt` | 首页蛋能量周期增量统计桥接助手 | `fromServerSummary`、`computeLocalFallback` | 优先映射服务端 `EnergySummaryDto`（含 `last_week_income`）权威汇总，离线无网自动回退本地日记估算 |
| `ui/main/components/ActiveActivitiesDialog.kt` | 首页统一活动中心弹窗与活动起止时间段格式化公共工具 | `ActiveActivitiesDialog`、`formatActivityDateTime`、`formatActivityTimeRange` | 合并展示蛋能量加倍与商城优惠两类活跃/预告活动（免语音岛），`formatActivityTimeRange` 亦被手账商城入口页 `HandcraftShopMenuScreen.kt` 共用展示活动时间段 |
| `ui/diary/AssetRetentionFilter.kt`<br>`ui/diary/CollectionRetentionFilter.kt` | 贴纸与背景画布全生命周期及主题合集纯函数过滤（策略 B） | `AssetRetentionFilter`（`filterMallStickerSeries`、`filterPickerStickerSeries`、`filterMallCanvasSeries`、`filterPickerCanvasSeries`）；`CollectionRetentionFilter`（`CollectionMallCardModel`、`PickerCollectionGroup`、`buildStickerMallCollections`、`buildCanvasMallCollections`、`buildStickerPickerCollections`、`buildCanvasPickerCollections`） | 统一收口商城与选图器过滤规则：排除 0 画布合集、实时重算 `onlyUnowned`、三层有效启用态与停用合集已购保权标记 `isDiscontinued` |
| `utils/DateUtils.kt` | 全局日期时间生成与多格式解析 | `nowIsoLocal`、`nowIsoUtc`、`nowFileTimestamp`、`parseLogDate`、`formatLogDateTime` | 统一替换散落的 `SimpleDateFormat` 手写逻辑 |
| `utils/FileUtils.kt` | 文件体积格式化、图片压缩与 MD5 校验 | `formatFileSize(bytes, decimals)`、`compressImage`、`calculateMd5` | 统一处理字节数可读文本与 L3 目录图片压缩 |
| `utils/PinyinUtils.kt` | 中文姓名拼音首字母缩写提取 | `PinyinUtils.getAbbreviation(input)` | 人物录入与搜索索引复用 |
| `media/DiagnosticFileStore.kt` | L1 磁盘环形诊断黑匣子存储与轮转引擎 | `DiagnosticFileStore`、`appendAsync`、`appendSync`、`readCombinedLogs`、`clear` | 写入 `filesDir/logs/diag_current.log`，满 256 KB 自动轮转至 `diag_prev.log`，支持崩溃同步落盘 |
| `media/DiagnosticLogger.kt` | 应用内环形诊断、崩溃捕获与磁盘持久化日志 | `initDiskPersistence`、`installCrashHandler`、`log`、`trace`、`traceStage`、`getLogs`、`getPersistedLogs`、`clear` | 崩溃或关键 `trace`/`Error` 自动双写内存与 L1 磁盘黑匣子；设置页支持区分查看与一键复制本次/历史留存日志 |

---

## 五、离线素材加工与贴纸打包工具（`scripts/`）

> 离线贴纸制作规范、九步零留白流水线与《仙剑二》操作指南详见 [`docs/DinoRoar_动图贴纸制作与帧裁剪规范.md`](DinoRoar_动图贴纸制作与帧裁剪规范.md)；按游戏分级的画布与贴纸打包脚本目录（`scripts/game_assets/{pal1, pal2}/`）详见 [`scripts/game_assets/README.md`](../scripts/game_assets/README.md)。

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

