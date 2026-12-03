## Context

目前画布图片在两个路径下保存为 PNG 格式：
1. **单张上传**（`canvases_service.py::process_and_save_canvas_instance`）：
   PNG + optimize=True，文件名 `canvas_{set_id}_{ratio}.png`
2. **批量导入**（`canvases/import_export.py::confirm_import_canvases`）：
   对原图执行 PIL resize 后保存为 PNG；如果 PIL 失败则 shutil.copy

服务器上已有历史 PNG 画布文件存放于 `/mnt/sata/dinoroar/uploads/canvases/series_*/`。
参见 proposal.md → Why 了解变更动机。

## Goals / Non-Goals

**Goals:**
- 单张上传改为 JPEG quality=90，文件名后缀改为 `.jpg`
- 批量导入跳过二次压缩，直接用原图；文件名后缀与原图一致
- 提供运维脚本将服务器历史 PNG 转换为 JPEG，并同步更新数据库

**Non-Goals:**
- 不修改贴纸图片的存储格式（贴纸有独立逻辑）
- 不修改 Android 端任何代码（URL 由 API 下发，客户端无感知）
- 不修改画布导出逻辑（导出只是把现有文件打包，不涉及格式转换）

## Decisions

### 决策 1：单张上传使用 JPEG quality=90 而非 WebP

**选择**：JPEG（quality=90）

**理由**：
- Android 端 Glide / Coil 均原生支持 JPEG，兼容性最佳
- JPEG quality=90 在视觉质量上几乎无损，文件体积约为同尺寸 PNG 的 25–35%
- WebP 虽然压缩率更高，但编码速度较慢，且部分 Android 5 以下设备不支持（本项目最低 SDK 支持情况需确认，故保守选 JPEG）

**替代方案**：
- `PNG + optimize=True`（当前方案）：体积大，网络传输慢 ❌
- `WebP quality=90`：压缩更好，但兼容性风险 ❌

### 决策 2：批量导入直接拷贝原图，不执行二次重采样

**选择**：`shutil.copy` 直接拷贝原图

**理由**：
- 设计师导出的画布图片通常已是目标分辨率，二次 resize 纯属冗余
- 二次 JPEG 压缩会引入叠加损失（JPEG→JPEG 二次压缩），反而降低质量
- 原图已由设计师控制质量，服务端无需再处理
- 文件名后缀与原图一致，由 import_export 读取实际后缀写入 URL

**替代方案**：
- 强制转 JPEG：会造成 PNG→JPEG 二次有损压缩 ❌
- 继续 resize：若原图已是 1440px 宽则完全多余 ❌

### 决策 3：历史 PNG 转换脚本放在 `backend/tools/`

**选择**：独立脚本 `backend/tools/convert_canvas_png_to_jpeg.py`

**理由**：
- 与现有 `backend/app/services/compress_historical.py` 相似的一次性运维模式
- 不进入应用主流程，避免影响正常业务
- 支持 `--dry-run` 保证安全可预览

**执行顺序**：先转图片、再更新数据库、最后删 PNG，任意步骤失败可重跑

### 决策 4：`image_url` 字段在 `CanvasInstance` 中保存完整相对 URL

当前字段已为字符串，只需将 `.png` 改为 `.jpg`，无需迁移字段结构。

## Risks / Trade-offs

- **客户端缓存问题** → URL 后缀变更后客户端会请求新 URL，不存在旧缓存命中问题；Android Glide 按 URL 缓存，自然失效。
- **脚本幂等性** → 脚本扫描文件时跳过已为 `.jpg` 的文件，可安全重跑。
- **PIL 无法读取损坏图片** → 脚本捕获异常，记录失败列表，不中断整体执行。
- **Docker 挂载目录** → 依照 `docs/server_info.md` 规范，脚本需在容器内或宿主机挂载路径下执行；README 中说明。

## Migration Plan

1. 部署代码变更（`canvases_service.py`、`import_export.py`）到服务器
2. 在服务器 Docker 容器内或宿主机挂载目录下执行：
   ```bash
   # 预览
   python backend/tools/convert_canvas_png_to_jpeg.py --dry-run
   # 正式转换
   python backend/tools/convert_canvas_png_to_jpeg.py
   ```
3. 验证数据库中所有 `canvas_instances.image_url` 后缀均为 `.jpg`
4. 验证 Android 端画布图片正常加载（Glide 会请求新 URL）

**回滚**：历史 PNG 已删除无法回滚图片文件，但可从 ZIP 备份重新导入；
新上传的 JPEG 如需回退可重新上传。建议在脚本执行前备份 uploads 目录。
