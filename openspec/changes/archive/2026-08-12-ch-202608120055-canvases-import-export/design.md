## Context

参照 `proposal.md` - Why。当前系统已拥有基于 Zip 解析的贴纸导入导出能力（`backend/app/services/stickers/import_export.py`），本设计将参照并重构该架构以支持画布的三级嵌套模型（`CanvasSeries -> CanvasSet -> CanvasInstance`），并实现平齐的前端交互。

## Goals / Non-Goals

**Goals:**
- 实现画布分类系列（CanvasSeries）、商品套（CanvasSet）及宽高比物理图片实例（CanvasInstance）的批量 Zip 导出打包与无损导入落库。
- 提供“合并”、“重命名分类”和“跳过”三种重名冲突解决策略。
- 引入前端导入预检预览灯箱，直接在正式写入前向管理员展示包内所含画布预览图。
- 强制执行路径穿越安全验证，防止利用 Zip 压缩包漏洞上传任意文件。

**Non-Goals:**
- 导出或迁移用户的资产所有权（只分发画布本身，不含用户已购记录）。
- 支持其他的压缩格式（如 `.rar`、`.tar` 等，仅锁定为 `.zip`）。

## Decisions

### 1. Canvases Zip 包内部文件规范设计
- **pack_info.json**：置于压缩包根目录，描述总导出元数据。
- **子目录命名**：每个分类系列导出一个子目录，命名为 `series_{id}_{safe_name}`。
- **series.json**：置于每个系列子目录下，记录系列本身的排序及下属所有的 `canvas_sets`；每个商品套内部包含 `instances` 数组记录其多比例物理图片的文件名、高宽和比例。
- **物理图片存储**：各比例物理图片文件直接平铺存储在对应的系列子目录下。

### 2. 物理文件与数据库事务的原子性配合
- 导入上传时，先安全解压到 `backend/app/static/uploads/temp/<temp_token>` 临时目录下，然后读取物理图片并将其转换为 Base64 数据返回前端展示。
- 管理员点击“确认导入”后，依次执行：
  1. 判断命名冲突并应用策略（如 `rename` 则通过循环加后缀 `_X` 规避）。
  2. 拷贝图片文件至永久目录 `backend/app/static/uploads/canvases/`。
  3. 执行数据库 Insert。如果发生任何 SQL 异常，使用 SQLAlchemy 事务回滚 `db.rollback()`，并清理对应的物理文件，确保原子性。

### 3. API 接口设计
- `GET /api/canvases/admin/export?series_ids=1,2`：打包所选分类系列并返回 `.zip` 二进制流。
- `POST /api/canvases/admin/import/preview`：接收 Zip 文件上传，解压并返回预览 JSON（包含 `temp_token` 和系列预览列表）。
- `POST /api/canvases/admin/import/confirm`：接收 `temp_token`、选中的系列名称列表及 `conflict_resolution` 策略以执行最终写入。

## Risks / Trade-offs

- **[Risk] Zip 路径穿越漏洞（Zip Slip）** 
  * *Mitigation*：在解压时循环读取 `infolist()`，强制执行 `os.path.realpath` 获取提取路径的绝对路径规范化形式，校验其是否以临时根目录 `target_dir` 绝对路径为前缀。若不匹配，拒绝解压并立刻清理。
- **[Risk] 临时图片缓存无限积压** 
  * *Mitigation*：每次导入确认完成后，强制递归删除对应的临时缓存目录。同时提供磁盘清理接口的兜底清扫。
