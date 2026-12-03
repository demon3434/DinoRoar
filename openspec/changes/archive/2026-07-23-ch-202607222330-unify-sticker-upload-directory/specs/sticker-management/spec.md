# Sticker Management Delta Spec

## MODIFIED Requirements

### Requirement: Unified Sticker Physical Upload Directory
贴纸物理存储必须位于统一上传根目录 `settings.upload_dir` 下的 `stickers/` 目录中。

#### Scenario: Save uploaded sticker image to unified stickers directory
- **WHEN** 管理员新增或更新贴纸图片
- **THEN** 系统的贴纸物理文件必须保存于 `settings.upload_dir/stickers/series_{series_id}/{filename}`，且返回的相对访问路径为 `/static/uploads/stickers/series_{series_id}/{filename}`。
