## 1. OpenSpec 与数据模型底座

- [x] 1.1 生成并校验 `ch-202612212255-collection-bundle-io-and-size-limits` 变更提案、设计与 Delta Specs
- [x] 1.2 新增 `backend/app/models_asset_io.py`（`asset_io_configs` 表）并在 `models.py` 末尾重导出（严格 <= 500 行）
- [x] 1.3 新增 `backend/app/services/asset_io_config.py`（默认 `50/50/100 MB`、导出 `0=不限制` 语义与限额校验）
- [x] 1.4 新增 `backend/app/schemas/asset_io.py` 并在 `schemas/__init__.py` 聚合导出

## 2. 后端流式 ZIP 引擎、票据与清理底座

- [x] 2.1 升级 `backend/app/services/pack_io_utils.py`（256KB 分块流式上传、磁盘解压防 Zip-Slip、`ZIP_STORED` 智能写入、`normalize_pack_type`）
- [x] 2.2 更新 `backend/app/services/collections/pack_io.py`（封面走 `write_file_smart_to_zip` 并补齐 `will_create` 与 `matched_collection_name`）
- [x] 2.3 新增 `backend/app/services/export_ticket_store.py` 并更新 `backend/app/services/cleanup.py` 清扫临时导出导入文件

## 3. 贴纸 / 画布 / 主题合集服务与路由

- [x] 3.1 拆分 `backend/app/services/canvases/export_writer.py` 与 `import_helpers.py` 并升级 `canvases/import_export.py`（动态上限、综合包提取、事务内落库 helper）
- [x] 3.2 拆分 `backend/app/services/stickers/export_writer.py` 并升级 `stickers/import_export.py`（动态上限、综合包提取、事务内落库 helper）
- [x] 3.3 新增 `backend/app/services/collections/bundle_io.py`（0 系列禁导、体积估算、智能产物打包、双向兼容预览与单事务确认落库）
- [x] 3.4 新增 `backend/app/routers/admin_asset_io.py` 并在 `main.py` 注册路由及启动初始化 `ensure_asset_io_config_initialized`
- [x] 3.5 改造 `backend/app/routers/admin_stickers_io.py` 与 `admin_canvases_io.py`（新增 `export/prepare`、流式预览、老 `/export` 改为 `FileResponse` + 后台清理）

## 4. 前端 Vue 3 管理端改造

- [x] 4.1 新增 `frontend/src/api/assetIo.ts`、扩展 `utils/download.ts`（`triggerNativeUrlDownload`）并新增 `components/common/UploadTransferOverlay.vue`
- [x] 4.2 升级 `composables/useZipExportImport.ts` 并接入 `StickerListView.vue`、`CanvasListView.vue`、`StickerImportModal.vue`、`CanvasImportModal.vue`、`CanvasImportSeriesAccordion.vue`
- [x] 4.3 新增 `views/settings/components/AssetIoLimitCard.vue` 并更新 `MaintenanceView.vue` 与 `constants/navMenu.ts`
- [x] 4.4 更新 `CollectionCard.vue`、新增 `CollectionExportToolbar.vue` 与 `CollectionBundleImportModal.vue` 并改造 `CollectionListView.vue`

## 5. 文档、测试验证与 186 部署

- [x] 5.1 更新 `docs/nginx_waf_media_optimization.md` 与 `docs/reusable_modules_guide.md`
- [x] 5.2 新增 `backend/tests/test_collection_bundle_io_and_limits.py` 并运行全量相关 pytest（27 passed）
- [x] 5.3 核查所有新建/修改源码文件物理行数 <= 500 行并执行前端 `npm run build`
- [x] 5.4 执行 `.\venv\Scripts\python.exe deploy_186.py` 部署到 186 测试服并验证健康检查与新接口鉴权
