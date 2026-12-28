## Context

DinoRoar 的主题合集（`AssetCollection`，`8001+`）统领贴纸系列与画布系列。现有 `pack_io_utils.py`、贴纸/画布导入导出服务和 `useZipExportImport.ts` 已具备 `spec_version: "2.0"` 单品类打包与导入能力，但在面对完整主题迁移和大体积 ZIP 包时存在四类瓶颈：
1. 主题合集页没有多选导出与综合包导入入口；
2. 贴纸 `100MB`、画布 `500MB` 体积上限硬编码，导出无预检与上限控制；
3. 导入使用 `await file.read()` 全量进内存，导出使用 `io.BytesIO()` 全量驻留内存，图片使用 `ZIP_DEFLATED` 重复压缩；
4. 前端默认 `15s` 超时，无本地超限拦截、无上传进度条，导出使用 JS `Blob` 接收。

本设计遵循仓库 ADR-0004（500 行上限与模块化复用）和 `AGENTS.md`（独立数字主键、中文文档、统一自定义弹窗与 `Depends(get_current_admin)` 鉴权），并避免修改已接近/超过 500 行的 `models.py`（491 行）、`canvases/import_export.py`（483 行）、`system_init.py`（508 行）与 `collections.css`（435 行）。

## Goals / Non-Goals

**Goals:**
- 按贴纸 / 画布 / 主题合集分别持久化导入与导出体积上限（初始 `50/50/100 MB`），导出支持 `0` 表示「不限制」，修改即时热生效。
- 主题合集页支持按品类（贴纸 / 画布，默认全选且至少保留一项）多选导出，严禁导出当前勾选品类下 0 系列的合集。
- 根据勾选品类智能生成单品类 `2.0` 包或 `type: "collection_bundle"` 主题综合包（封面仅打包 1 份）。
- 实现主题合集页、贴纸页、画布页三页双向兼容导入，综合包导入采用单事务与共享 `created_col_cache`。
- 实现大包全链路流式改造：分块写盘、磁盘 ZIP 解压、`ZIP_STORED` 媒体零重压、短时 Ticket 原生下载、前端本地预检、进度条浮层与长超时。

**Non-Goals:**
- 不改造 Android 客户端与孩子端 Web。
- 不修改 APK 上传或 STT 模型上传接口。
- 不使用 `data/settings.json`。

## Decisions

### 1. 独立配置模型 `asset_io_configs`
- 在新建 `backend/app/models_asset_io.py` 中定义 `AssetIoConfig(Base)`，自增整型主键 `id`（固定单例行 `id = 1`）：
  - `sticker_import_max_mb` = 50、`sticker_export_max_mb` = 50
  - `canvas_import_max_mb` = 50、`canvas_export_max_mb` = 50
  - `collection_import_max_mb` = 100、`collection_export_max_mb` = 100
  - `updated_at`
- 约束范围：导入 `1..10240 MB`，导出 `0..10240 MB`（`0` 代表不限制）。
- 在 `main.py` lifespan 中 `init_system_data(db)` 之后调用 `ensure_asset_io_config_initialized(db)` 幂等建表并写入默认行，不触碰 `system_init.py`。

### 2. 主题综合包 ZIP 2.0 规范（`type: "collection_bundle"`）
```text
dinoroar_collections_bundle_{YYYYMMDDHHMMSS}.zip
├── pack_info.json          # spec_version: "2.0", type: "collection_bundle",
│                           # included_types: ["stickers", "canvases"],
│                           # collections: [...],
│                           # sticker_series_count, sticker_series_list,
│                           # canvas_series_count, canvas_series_list
├── collections/            # 去重 4:3 合集封面（仅打包 1 份）
├── stickers/               # 贴纸子域（与单品类 2.0 贴纸包内部结构一致）
│   └── series_{id}_{name}/
└── canvases/               # 画布子域（与单品类 2.0 画布包内部结构一致）
    └── series_{id}_{name}/
```
- 仅勾选贴纸时直接委托贴纸 2.0 导出（`dinoroar_stickers_export_{ts}.zip`）；仅勾选画布时直接委托画布 2.0 导出（`dinoroar_canvases_export_{ts}.zip`）。
- 双向兼容策略：
  - 主题合集页接受 `("collection_bundle", "stickers", "canvases")`；
  - 贴纸页接受 `("stickers", "collection_bundle")`，遇综合包扫描 `stickers/` 与 `sticker_series_list`；
  - 画布页接受 `("canvases", "collection_bundle")`，遇综合包扫描 `canvases/` 与 `canvas_series_list`。
- 单事务保证：抽出 `import_sticker_series_in_tx` 与 `import_canvas_series_in_tx` 接收外部共享 `created_col_cache` 与 `copied_files` 列表，综合包确认导入时统一提交或回滚并清理已复制文件。

### 3. 流式读写、`ZIP_STORED` 与 Ticket 原生下载
- **分块上传**：`stream_upload_file_to_temp` 以 256KB 分块边写盘边累计字节，超限即中断并删除临时 `.zip`，避免内存峰值。
- **安全解压**：`safe_extract_pack_zip_file` 直接打开磁盘路径解压并严格校验 canonical 路径前缀防 Zip-Slip（含 `os.sep` 边界防护）。
- **智能压缩**：`write_file_smart_to_zip` 对 `.webp/.png/.jpg/.jpeg/.gif/.avif/.mp4/.webm/.zip` 采用 `ZIP_STORED`，JSON 元数据使用 `ZIP_DEFLATED`。
- **导出票据（Ticket）**：`POST .../export/prepare` 校验导出体积上限并流式打包至 `uploads/temp/exports/{ticket}.zip`（同时落 `{ticket}.json` sidecar），返回 `download_url = /api/admin/asset-io/download/{ticket}`；`ticket` 为 `secrets.token_urlsafe(24)`（30 分钟有效、正则白名单校验），`GET` 下载接口无需在 URL 暴露 JWT，使用 `FileResponse` 下发 `Content-Length` 与 `Cache-Control: no-store`。
- **路径动态读取与测试兼容**：`export_ticket_store.py` 与 `bundle_io.py` 每次动态读取 `Path(settings.upload_dir)`，且 `stickers/export_writer.py`、`canvases/export_writer.py` 接收调用方传入的上传目录以兼容既有测试对 `import_export.STICKERS_UPLOAD_DIR` / `CANVASES_UPLOAD_DIR` / `TEMP_IMPORT_DIR` 的 monkeypatch。

### 4. 前端非阻塞估算与大文件传输体验
- 主题合集页切换勾选或品类时防抖 250ms 异步请求 `POST /api/admin/collections/export/estimate`（带 `requestSeq` 防竞态，失败静默降级）。
- 估算若未完成或耗时超过 1.5s，工具栏显示轻提示且**绝不阻塞「确认导出」按钮**；点击确认导出时再展示/校验最新预估值（超限直接提醒并中止打包）。
- 统一 `UploadTransferOverlay.vue` 承载上传进度条（`onUploadProgress` + `timeout: 0`）与服务端解压/打包等待提示；确认落库请求放宽至 `timeout: 300_000`，`export/prepare` 放宽至 `600_000`。

### 5. 孤儿清理与反代配置
- `cleanup.py` 新增 `cleanup_temp_io_files(max_age_seconds=1800)`，清扫 `uploads/temp/{exports,collections,canvases,stickers}` 与 `uploads/temp_import` 下超时临时文件/目录并接入 `perform_orphan_cleanup`。
- `docs/nginx_waf_media_optimization.md` 增加大包导入导出路由的 WAF 豁免与流式透传配置，严禁添加 `access_by_lua_block`。

## Risks / Trade-offs
- **风险：老测试直接调用 `export_sticker_series_zip` / `preview_import_zip` 与 `/api/stickers/admin/export`** → 保留既有函数签名与路由端点，内部委托新的磁盘临时文件与 `FileResponse` + `BackgroundTask` 实现。
- **风险：主题综合包同时导入同名新建合集出现重复创建或部分成功** → 统一传入共享 `created_col_cache` 且不在子域 helper 中提前 `commit`，异常统一回滚并删除已拷贝文件。
- **风险：玩客云 USB 磁盘临时目录累积占用空间** → 上传结束即删临时 `.zip`，导入取消/确认即删解压目录，导出票据 30 分钟 TTL 自动清扫并接入「系统维护 → 执行系统清理」。

