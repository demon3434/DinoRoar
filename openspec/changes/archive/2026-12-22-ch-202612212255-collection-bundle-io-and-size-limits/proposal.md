## Why

当前 Web 管理端的「📚 主题合集管理」页面尚未提供按主题多选导出与综合包导入能力，管理员迁移完整主题时必须分别进入贴纸与画布页重复勾选并导出多个 ZIP 包；与此同时，后端贴纸与画布导入体积上限硬编码在代码中（贴纸 100MB、画布 500MB），导出无体积估算与上限保护，且整包读写均基于内存（`io.BytesIO` / `await file.read()`）、前端默认 15s 超时并缺少上传进度条与原生流式下载，面对大体积 ZIP 包及玩客云等 1GB 内存设备极易发生 OOM、超时或浏览器内存膨胀。

## What Changes

- **新增分品类可配置导入导出体积上限**：在 SQLite 中新增单例配置表 `asset_io_configs`（自增整型主键 `id = 1`），支持按「贴纸包 / 画布包 / 主题合集包」分别热配置导入与导出上限（初始默认：`贴纸 50MB / 画布 50MB / 合集 100MB`）；导出上限支持填 `0` 表示「不限制」；在「系统维护」页新增可视化配置与一键恢复默认卡片。
- **新增主题合集多选按品类导出与智能产物输出**：在主题合集管理页增加多选导出模式与品类勾选（`贴纸` / `画布`，默认全选且至少保留一项），严禁导出当前勾选品类下 0 系列的主题合集；仅选贴纸产出标准 2.0 贴纸包，仅选画布产出标准 2.0 画布包，同时勾选产出 `spec_version: "2.0"`、`type: "collection_bundle"` 主题综合包（封面仅打包 1 份）。
- **新增非阻塞异步预计体积估算**：主题合集多选导出时防抖异步请求服务端估算预计打包大小与当前上限对比；若估算较慢或未完成不阻塞界面与确认按钮，点击「确认导出」时再展现并校验预估值。
- **实现三页双向兼容导入**：主题合集页支持导入 `collection_bundle` 综合包（双 Tab 同事务落库，共享新建合集缓存避免重复创建）及兼容单品类贴纸/画布包；贴纸页与画布页导入接口自动识别 `collection_bundle` 并分别提取 `stickers/` 或 `canvases/` 子域。
- **大体积 ZIP 流式防爆全链路改造**：
  - 后端导入改为 256KB 分块流式写盘并实时校验体积上限，超限立即中断并删除临时文件，基于磁盘路径安全解压防 Zip-Slip；
  - 后端打包改为落盘临时 ZIP，已压缩图片/媒体使用 `ZIP_STORED` 免重复压缩提速，JSON 元数据使用 `ZIP_DEFLATED`；
  - 导出改为 `prepare` 生成短时高熵票据（Ticket），前端通过浏览器原生下载管理器流式落盘（零 JS Blob OOM），兼容保留老 `/export` 接口并改为 `FileResponse` + 后台清理；
  - 前端补齐本地秒级超限预检、长超时、`onUploadProgress` 进度条浮层，并将临时导入导出目录纳入系统孤儿清理。
- **同步修复合集预览字段对齐**：`parse_preview_collections` 补齐 `will_create` 与 `matched_collection_name` 字段，系列解析同步返回 `collection_name` 与 `source_collection_name`。
- **更新外网反代文档与可复用手册**：补充大体积 ZIP 导入导出路由的 Nginx / 宝塔云 WAF 豁免、`client_max_body_size` 与超时配置建议（严禁 `access_by_lua_block`）。

### Non-goals
- 不涉及 Android 客户端功能、数据库或 UI 改造（无 Android 文本输入框变更，无需语音灵动岛接入）。
- 不调整 APK 自更新上传上限（500MB）与 STT 模型 ZIP 上传逻辑。
- 不恢复旧版 `data/settings.json` 与 `/admin/settings` 页面，配置存储采用独立 SQLite 业务表。

## Capabilities

### New Capabilities
- `asset-io-limits`: 资产包（贴纸 / 画布 / 主题合集）导入导出文件体积上限持久化、热更新 API、默认值 `50/50/100 MB`、导出 `0 = 不限制` 语义、系统维护页配置 UI 与前端本地秒级预检。
- `collection-bundle-io`: 主题合集多选按品类导出、0 系列禁选校验、异步非阻塞体积估算、智能产物输出（单品类 2.0 包 / `collection_bundle` 综合包）、三页双向兼容导入、单事务落库及大体积 ZIP 流式写盘 / `ZIP_STORED` / Ticket 原生下载能力。

### Modified Capabilities
- `sticker-import-export`: 将硬编码的贴纸导入 `100MB` 上限变更为读取动态可配置体积上限（默认 `50MB`），并扩展贴纸/画布导入接口支持识别并提取 `collection_bundle` 主题综合包中对应子域。

## Impact

- **后端数据库与模型**：新增 `backend/app/models_asset_io.py`（`asset_io_configs` 表），`models.py` 末尾追加 1 行重导出。
- **后端服务与路由**：新增 `asset_io_config.py`、`export_ticket_store.py`、`collections/bundle_io.py`、`stickers/export_writer.py`、`canvases/export_writer.py`、`schemas/asset_io.py`、`routers/admin_asset_io.py`；改造 `pack_io_utils.py`、`collections/pack_io.py`、`stickers/import_export.py`、`canvases/import_export.py`、`cleanup.py`、`admin_stickers_io.py`、`admin_canvases_io.py`、`main.py`。
- **前端 Vue 3 管理端**：新增 `api/assetIo.ts`、`components/common/UploadTransferOverlay.vue`、`views/settings/components/AssetIoLimitCard.vue`、`views/collections/components/CollectionExportToolbar.vue`、`views/collections/components/CollectionBundleImportModal.vue`；改造 `utils/download.ts`、`composables/useZipExportImport.ts`、`constants/navMenu.ts`、`MaintenanceView.vue`、`CollectionListView.vue`、`CollectionCard.vue`、`StickerListView.vue`、`CanvasListView.vue`、`StickerImportModal.vue`、`CanvasImportModal.vue`、`CanvasImportSeriesAccordion.vue`。
- **文档与测试**：更新 `docs/nginx_waf_media_optimization.md`、`docs/reusable_modules_guide.md`；新增 `backend/tests/test_collection_bundle_io_and_limits.py`。

