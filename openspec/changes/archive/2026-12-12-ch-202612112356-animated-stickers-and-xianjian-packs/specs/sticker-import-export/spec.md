## ADDED Requirements

### Requirement: 贴纸包多帧动图原样导入与预览保留
系统在处理包含多帧动图贴纸（`.webp` / `.gif`）的 ZIP 贴纸包导入与预检时，MUST 保证动画帧完整性与高容量资产包导入稳定性：
1. 上传预检阶段允许的单包文件大小上限 MUST 提升至 `100MB`，以支持多套高清像素与大型仙术动图贴纸包整包导入；
2. 预检生成 `image_b64` 预览数据时，若源贴纸为多帧动图且单文件体积在合理预览阈值内（如 `<= 512KB`），系统 SHALL 保留原格式动态预览 Data URL（如 `data:image/webp;base64,...`），避免在导入确认弹窗中退化为静止缩略图；
3. 确认导入落库阶段检测到源贴纸文件为多帧动图（动画帧数大于 `1`）时，系统 SHALL 直接将 ZIP 内原始多帧图片字节拷贝至 `uploads/stickers/series_{series_id}/` 并保留原扩展名（`.webp` 或 `.gif`），严禁经单帧图像重编码覆盖导致动画丢失。

#### Scenario: 导入包含多帧 Animated WebP 的仙剑贴纸包后动画完整保留
- **WHEN** 管理员上传总大小不超过 `100MB`、内含多帧 `.webp` 动图贴纸的 ZIP 贴纸包，经预览确认并执行导入落库时
- **THEN** 系统 SHALL 在预览阶段展示动态缩略图，并在确认落库后将完整的多帧 `.webp` 原文件写入 `uploads/stickers/series_{series_id}/`，数据库 `image_url` 使用 `.webp` 后缀，导入后的贴纸在三端均正常循环播放动画。

#### Scenario: 导出含动图贴纸的系列包时无损打包原动画文件
- **WHEN** 管理员勾选包含 `.webp` 动图贴纸的系列并执行 ZIP 导出时
- **THEN** 系统导出的 ZIP 压缩包中 SHALL 包含原始多帧 `.webp` 物理文件及匹配的 `series.json` 引用，再次导入后仍保持全部动画帧完好无损。

