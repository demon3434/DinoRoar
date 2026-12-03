## Why

在多环境部署或多人部署 DinoRoar 的场景下，管理员创建的自定义贴纸无法便捷地在不同服务节点间共享与备份。提供贴纸包的导入与导出功能，能够大幅降低手账贴纸内容的迁移与共享成本。

## What Changes

- **贴纸包导出功能**：管理员可以在后台“自定义贴纸管理”页面勾选一个或多个贴纸系列，点击导出生成符合统一标准规范（含根路径 `pack_info.json` 与各系列子目录 `series.json`）的 ZIP 压缩包并下载。
- **贴纸包导入功能**：管理员可以上传他人导出的 Zip 贴纸包，系统自动校验并解析其中包含的系列与贴纸，在前端弹窗提供精细化的可勾选导入预览及重名处理选项，确认后写入云端数据库并转存图片。

## Capabilities

### New Capabilities
- `sticker-import-export`: 提供自定义贴纸系列的打包导出与批量导入校验与落库能力。

### Modified Capabilities
<!-- 无修改的现有 spec 要求 -->

## Impact

- **后端 APIs 与服务**：
  - 新增 `GET /api/stickers/export` 导出接口，支持按 `series_ids` 组装并返回 ZIP 字节流。
  - 新增 `POST /api/stickers/import/preview` 导入预检接口，解压暂存包并解析元数据。
  - 新增 `POST /api/stickers/import/confirm` 导入落库接口，执行落库与图片复制。
- **前端页面与交互**：
  - 更新 `admin_stickers.html` 与 `admin_stickers.js`，增加批量导出模式、复选框交互与导入解析预览弹窗。
