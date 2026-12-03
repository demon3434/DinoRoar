## Context

目前 DinoRoar 后台“自定义贴纸管理”页面仅支持手动的单条系列创建与单张贴纸裁剪上传。缺乏跨服务器节点或多部署环境下的批量备份、迁移与导入能力。本次设计旨在定义贴纸导出与导入的内部元数据结构、API 协议规范、Zip 安全防御机制以及前端多选/预检互动 UI。

## Goals / Non-Goals

**Goals:**
- **统一导出规范**：无论是单系列还是多系列导出，Zip 包结构一律包含根目录 `pack_info.json` 及独立的 `series_<slug>/series.json` 目录包。
- **安全的导入解压**：防御 Zip Slip（路径穿越漏洞），限制上传包体积（50MB 内）与文件类型。
- **可控的选择性导入 UI**：上传导入包后，解析并向管理员呈现预览内容（包含缩略图与重名提醒），支持精细化筛选勾选导入与重名处理逻辑。
- **独立整型数字 ID 分配**：导入端自动根据当前数据库情况独立生成 `StickerSeries.id` 和 `StickerConfig.id`，遵循数据库主键自增规范与数据一致性规范。

**Non-Goals:**
- 不支持导出和迁移用户的历史手账应用记录（手账 log 内已贴贴纸的引用不受导入贴纸的新生成 ID 影响）。

## Decisions

### 1. Zip 包文件体系与格式（ZIP Layout Specification）
采用强制统一的标准规范体系：
- 根目录文件 `pack_info.json`：说明 `spec_version` (1.0)、`app` ("DinoRoar")、`exported_at`、`series_dirs`。
- 子目录文件 `series_<name>/series.json`：包含本系列的 `series_name`、`sort_order`、`description` 及其所属贴纸的 `stickers` 数组（贴纸名称、`image_file` 文件名、售价、描述等）。

### 2. 导出与导入 API 拆分与事务处理
- **导出 API** (`GET /api/stickers/export?series_ids=1,2,3`)：
  基于内存字节流 (`io.BytesIO`) 和 Python `zipfile` 动态打包，返回 HTTP 附件下载。
- **导入预检 API** (`POST /api/stickers/import/preview`)：
  接收上传文件，安全解压至 `uploads/temp_import_<uuid>` 临时目录，校验并解析元数据，校验贴纸同名情况并返回 JSON 预览。
- **导入确认落库 API** (`POST /api/stickers/import/confirm`)：
  依据前端送回的 `temp_token`、选中的系列列表和 `conflict_resolution` 策略（`rename` | `merge` | `skip`），开启 DB 事务落库，转存图片至存储目录后清理临时解压文件夹。

### 3. Zip 路径穿越防御 (Zip Slip Prevention)
在解压 Zip 压缩包内容时，强校验每个压缩项的绝对目标路径必须开始于指定的临时临时解压根目录（`os.path.commonpath`），严禁解压包含 `../` 的越权路径。

## Risks / Trade-offs

- **[风险] 临时文件泄露与磁盘积聚** → **缓解措施**：`temp_import_<uuid>` 目录设置定时过期清除，并在确认落库后无论成功失败均使用 `finally` 块强行强洗 `shutil.rmtree` 销毁。
- **[风险] 大体积图片耗尽服务内存** → **缓解措施**：流式传输下载 Zip 包，上传限制解压体积，并针对贴纸格式校验进行图片 Pillow 安全验证。
