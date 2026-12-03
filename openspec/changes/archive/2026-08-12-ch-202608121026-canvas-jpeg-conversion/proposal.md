## Why

当前画布图片全部以 PNG 格式保存，文件体积大（典型的 1440×810 画布 PNG 约 800KB–2MB），
而 JPEG（quality=90）可在几乎无损感知质量的情况下将体积压缩到 PNG 的 1/4–1/3，
大幅降低服务器存储占用和 Android 客户端的网络下载流量。
此外，批量导入画布时对已经由设计师精心压缩过的原图进行二次压缩会损失质量；
服务器上现存的 PNG 画布历史文件（包含用户上传文件和种子初始化复制文件）需统一转换为 JPEG，
保证全局规格一致。

## What Changes

- **单张上传**：`process_and_save_canvas_instance()` 将保存格式由 `PNG` 改为 `JPEG quality=90`，
  文件后缀由 `.png` 改为 `.jpg`，数据库 `image_url` 随之更新。
- **批量导入（confirm_import_canvases）**：取消对 ZIP 原图的二次重采样压缩，
  直接将原图拷贝至目标目录；文件名后缀与原图保持一致（`.jpg` 或 `.png`），
  数据库 `image_url` 使用实际后缀入库。
- **种子数据初始化修复（main.py）**：启动时将内置 fallback 图（已是 JPEG）复制到
  uploads 目录时，目标文件名由硬编码的 `.png` 改为 `.jpg`，数据库种子 `image_url` 同步更新。
- **服务器历史 PNG 批量转换**：在 194 服务器的 Docker 容器内执行
  `convert_canvas_png_to_jpeg.py`，扫描 `/workspace/uploads/canvases/series_*/canvas_*.png`，
  转换为 JPEG quality=90，更新数据库 `image_url` 字段，并删除原 PNG 文件。
  该脚本同时覆盖种子初始化产生的 `canvas_3001_*.png` 历史文件。

## Capabilities

### New Capabilities

（无新增业务能力，均为现有画布功能的格式规格调整）

### Modified Capabilities

- `sticker-background-canvas`：画布图片的物理存储格式由 PNG 改为 JPEG（quality=90），
  批量导入不再执行二次重采样，种子数据目标文件名改为 `.jpg`，
  新增服务端历史图片转换脚本的行为规格。

## Impact

- **后端文件**：`backend/app/services/canvases_service.py`、
  `backend/app/services/canvases/import_export.py`、
  `backend/app/main.py`（种子数据 canvas_ratios 目标文件名）
- **新增运维工具脚本**：`backend/convert_canvas_png_to_jpeg.py`
- **数据库**：`canvas_instances.image_url` 字段中的文件后缀由 `.png` 变更为 `.jpg`
  （历史记录由转换脚本在容器内执行时更新）
- **存储**：`/mnt/sata/dinoroar/uploads/canvases/series_*/` 目录下的物理文件
- **Android 端**：无需改动代码，图片 URL 由 API 下发，Android 端直接加载；
  Android 端不依赖文件后缀，仅使用 URL 字段。
