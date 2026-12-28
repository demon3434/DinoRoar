## MODIFIED Requirements

### Requirement: 贴纸包多帧动图原样导入与预览保留
系统在处理包含多帧动图贴纸（`.webp` / `.gif`）的 ZIP 贴纸包导入与预检时，MUST 保证动画帧完整性与高容量资产包导入稳定性：
1. 上传预检阶段允许的单包文件大小上限 MUST 读取数据库 `asset_io_configs.sticker_import_max_mb` 动态可配置上限（默认初始值 `50MB`），严禁硬编码固定上限；
2. 预检生成 `image_b64` 预览数据时，若源贴纸为多帧动图且单文件体积在合理预览阈值内（如 `<= 512KB`），系统 SHALL 保留原格式动态预览 Data URL（如 `data:image/webp;base64,...`），避免在导入确认弹窗中退化为静止缩略图；
3. 确认导入落库阶段检测到源贴纸文件为多帧动图（动画帧数大于 `1`）时，系统 SHALL 直接将 ZIP 内原始多帧图片字节拷贝至 `uploads/stickers/series_{series_id}/` 并保留原扩展名（`.webp` 或 `.gif`），严禁经单帧图像重编码覆盖导致动画丢失。

#### Scenario: 导入包含多帧 Animated WebP 的贴纸包后动画完整保留
- **WHEN** 管理员上传大小不超过当前 `sticker_import_max_mb` 配置（默认 `50MB`）、内含多帧 `.webp` 动图贴纸的 ZIP 贴纸包，经预览确认并执行导入落库时
- **THEN** 系统 SHALL 在预览阶段展示动态缩略图，并在确认落库后将完整的多帧 `.webp` 原文件写入 `uploads/stickers/series_{series_id}/`，数据库 `image_url` 使用 `.webp` 后缀，导入后的贴纸在三端均正常循环播放动画。

#### Scenario: 导出含动图贴纸的系列包时无损打包原动画文件
- **WHEN** 管理员勾选包含 `.webp` 动图贴纸的系列并执行 ZIP 导出时
- **THEN** 系统导出的 ZIP 压缩包中 SHALL 以 `ZIP_STORED` 方式包含原始多帧 `.webp` 物理文件及匹配的 `series.json` 引用，再次导入后仍保持全部动画帧完好无损。

## ADDED Requirements

### Requirement: 贴纸与画布导入入口兼容提取主题综合包对应子域
贴纸管理页导入接口（`/api/stickers/admin/import/*`）与画布管理页导入接口（`/api/canvases/admin/import/*`）MUST 自动识别 `type: "collection_bundle"` 的主题综合包：贴纸页仅解析并导入 `stickers/` 子域下的贴纸系列，画布页仅解析并导入 `canvases/` 子域下的画布系列；若综合包内不包含对应品类数据，服务端 SHALL 清理临时目录并返回明确的 HTTP 400 提示。

#### Scenario: 在贴纸页导入主题综合包仅提取贴纸系列
- **WHEN** 管理员在贴纸管理页上传同时包含贴纸与画布的 `collection_bundle` 综合包并确认导入时
- **THEN** 预览响应 SHALL 仅返回 `stickers/` 子域的贴纸系列，确认后仅落库贴纸数据与关联主题合集且不导入画布数据。

#### Scenario: 在画布页导入主题综合包仅提取画布系列
- **WHEN** 管理员在画布管理页上传同时包含贴纸与画布的 `collection_bundle` 综合包并确认导入时
- **THEN** 预览响应 SHALL 仅返回 `canvases/` 子域的画布系列，确认后仅落库画布数据与关联主题合集且不导入贴纸数据。

