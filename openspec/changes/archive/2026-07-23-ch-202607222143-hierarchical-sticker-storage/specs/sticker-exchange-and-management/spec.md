# sticker-exchange-and-management Specification

## MODIFIED Requirements

### Requirement: 管理员上传与网页辅助裁剪功能
系统应当（SHALL）为管理员提供贴纸系列及贴纸上传功能，且在贴纸上传的 Web 页面中必须（MUST）集成 Cropper.js 或 Canvas 工具提供 1:1 正方形辅助裁剪，生成高宽为 256x256 像素、透明背景的 PNG 标准格式贴纸图片。
1. 提供管理员 API `POST /api/admin/stickers/series` 新增贴纸分类。
2. 提供管理员 API `POST /api/admin/stickers/upload` 上传贴纸图片并存储到 `static/uploads/stickers/series_{series_id}/` 目录中，在数据库中写入相应的贴纸配置。

#### Scenario: 管理员在后台上传贴纸并成功保存
- **WHEN** 管理员在页面端裁剪完毕并触发上传请求至 `POST /api/admin/stickers/upload`
- **THEN** 后端接收图片、进行验证，将图片以标准化 PNG 格式写入 `series_{series_id}/` 静态资源子文件夹，并自动写入包含子路径的静态 URL `image_url`
