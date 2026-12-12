# sticker-management Specification

## Purpose
Defines the unified physical upload directory structure under `settings.upload_dir` for sticker image assets.
## Requirements
### Requirement: Unified Sticker Physical Upload Directory
The system MUST save physical sticker images under `settings.upload_dir/stickers/`.

#### Scenario: Save uploaded sticker image to unified stickers directory
- **WHEN** 管理员新增或更新贴纸图片
- **THEN** 系统的贴纸物理文件 MUST 保存于 `settings.upload_dir/stickers/series_{series_id}/{filename}`，且返回的相对访问路径为 `/static/uploads/stickers/series_{series_id}/{filename}`。

### Requirement: Builtin Transparent Sticker Asset Seeding
The system SHALL pre-package 256x256 RGBA transparent PNG assets for default 3D dinosaur stickers under `static/images/default_stickers/` and synchronize them directly to `uploads/stickers/` during initial application lifespan startup without executing real-time image background removal algorithms.

#### Scenario: Lifespan initial startup file synchronization
- **WHEN** the application starts and default sticker files are missing in `uploads/stickers/series_1/`
- **THEN** the system SHALL copy the pre-packaged transparent PNG files directly from `static/images/default_stickers/` to `uploads/stickers/series_1/`

### Requirement: Modular Background Removal Utility Service
The system SHALL provide a modular image processing utility service `image_processor.py` that accepts an input image and outputs a transparent RGBA PNG with background and shadow elements removed.

#### Scenario: Processing custom sticker background removal
- **WHEN** the system invokes `remove_background_and_shadow` with an input image file
- **THEN** the service SHALL process the image and output a clean 256x256 RGBA PNG with transparent background

### Requirement: Custom Sticker Upload Background Removal Option
The system SHALL support an optional `remove_background` parameter during custom sticker upload, invoking the `image_processor` service when set to true.

#### Scenario: User uploads custom sticker with auto background removal
- **WHEN** a user uploads a custom sticker with `remove_background=true`
- **THEN** the system SHALL process the uploaded image using `image_processor` before saving it as a sticker asset

### Requirement: 多帧动图无损保留存储规范
后端贴纸物理存盘服务在接收并保存管理员上传或更新的贴纸图片时，MUST 先检测文件是否为多帧动画图片（`.webp` 或 `.gif` 且动画帧数大于 `1`）。若为多帧动图，系统 SHALL 原样保留全部帧序列与原始扩展名写入 `settings.upload_dir/stickers/series_{series_id}/` 目录，严禁调用单帧图像保存覆盖或执行去白底算法破坏动画帧；若为静态单帧图片，则继续保持既有图像压缩及可选去白底逻辑。

#### Scenario: 直接上传多帧 Animated WebP 动图保留全部帧落盘
- **WHEN** 管理员通过上传或更新贴纸接口提交一个包含 `8` 帧的多帧 `.webp` 动图文件时
- **THEN** 后端 SHALL 将完整的多帧 `.webp` 文件落盘至 `uploads/stickers/series_{series_id}/`，落盘后的文件重新读取时 `n_frames` 仍等于 `8`，且返回对应 `.webp` 结尾的 `image_url`。

#### Scenario: 上传 GIF 动图时同样保留多帧不退化为静态图
- **WHEN** 管理员上传一个包含多帧的 `.gif` 动图贴纸（即使意外传入去背景标记）时
- **THEN** 后端 SHALL 跳过单帧重编码与静态去白底处理，保留完整 `.gif` 多帧动画并正确生成数据库记录及商品联动条目。

### Requirement: 管理端动图直传与多帧 PNG 在线合成上传
系统 MUST 在管理后台支持管理员直接上传现成的动图文件（`.webp`/`.gif`），以及上传多张有序静态图片（PNG 等）在线合成高清 Animated WebP 贴纸：
1. 后端 MUST 提供仅限管理员访问的多帧合成上传接口（`POST /api/stickers/admin/upload-animated`），接收有序多帧图片文件、所属系列 `series_id`、贴纸名称 `name`（严格校验长度不超过 `6` 个字符）、帧率 `fps`（限定合理范围如 `1–30`）、是否开启像素风整数高清放大开关 `pixel_upscale`、是否开启仙术黑底转发光透明开关 `remove_black_glow`、兑换价格 `exchange_price` 与排序 `sort_order`，合成高清晰度 Animated WebP 后写入磁盘、落库并同步商城商品表。
2. Vue 管理端新增贴纸弹窗 MUST 提供「静态图裁切」、「动图直传（跳过前端 Canvas 压扁）」与「多帧序列在线合成（支持帧序调整、FPS 调节、像素高清放大/去黑底开关及实时动画预览）」三种上传模式，且弹窗与表单交互不得使用浏览器原生弹窗 API。

#### Scenario: 管理端选择动图直传跳过静态裁剪保留完整动画
- **WHEN** 管理员在 Vue 管理端新增贴纸弹窗切换至「动图直传」模式，选择一个多帧 `.webp` 文件并填写名称「灵儿步行」与价格 `20` 后点击上传时
- **THEN** 前端 SHALL 直接以原始动图二进制流上传至后端接口，不经前端 `<canvas>` 重绘裁剪，上传成功后列表中展示持续播放的「灵儿步行」动图贴纸。

#### Scenario: 管理端上传多张 PNG 序列帧在线合成高清动图
- **WHEN** 管理员在「多帧序列在线合成」模式拖入 `27-1.png` 至 `27-8.png` 共 `8` 张像素帧，设置 `fps = 8` 并勾选像素高清放大开关，填写名称「赵灵儿正」后提交上传时
- **THEN** 后端 SHALL 将 8 帧按提交顺序以最近邻整数倍放大并合成为含完整透明通道的 Animated WebP 文件入库，同时同步创建对应商城商品条目并返回新贴纸配置对象。

#### Scenario: 多帧合成接口拦截超长名称或非法帧数请求
- **WHEN** 调用多帧合成接口时传入超过 `6` 个字符的贴纸名称、非管理员凭证或少于 `1` 帧的有效图像数据时
- **THEN** 系统 SHALL 拒绝请求并返回明确校验错误状态码（`400` 或 `401/403`），且不在磁盘或数据库写入半成品脏数据。

