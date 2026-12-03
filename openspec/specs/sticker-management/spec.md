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

