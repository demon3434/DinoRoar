## Context

服务端贴纸图片文件统一保存在 `backend/app/static/uploads/stickers/`。随着后期贴纸分类与图片不断增长，平铺存放在单一根目录下会导致文件检索效率降低且不利于分类清理与维护。此外，`backend/app/services/stickers.py` 单文件行数超过 500 行，且混杂了历史废弃逻辑，急需进行架构解耦拆分。

## Goals / Non-Goals

**Goals:**
- 将贴纸图片物理存储目录升级为 `backend/app/static/uploads/stickers/series_{series_id}/`，彻底避免中文系列名称及 URL 编码隐患。
- 数据库 `sticker_configs.image_url` 字段统一保存带子目录的静态相对路径 `/static/uploads/stickers/series_{series_id}/<filename>`。
- 将 `backend/app/services/stickers.py` 重构拆分为 `backend/app/services/stickers/` 子包模块，确保单个 `.py` 文件严格低于 500 行。
- 清理所有废弃硬编码逻辑与已不使用的过渡搜索分支。
- 提供存量平铺图片的平滑迁移脚本与孤立文件/空目录的递归清理服务。
- 撰写 Android 端中文架构对接文档，记录层级 URL 规范及验证结果。

**Non-Goals:**
- 不修改 Android 端客户端贴纸图片处理逻辑（Android 使用 `substringAfterLast('/')` 完美天然兼容）。
- 不改变手账每篇日记 6 张贴纸的限制及蛋能量交易核心规则。

## Decisions

### 1. 存储目录采用 `series_{series_id}` 纯数字 ID 命名
- **决策**: 目录统一命名为 `series_{series_id}`（如 `series_1`、`series_2`）。
- **原因**: 系列名称可以被管理员在线修改，且可能包含中文或特殊字符（如空格、斜杠）。采用数据库自增 ID 作为子目录名，磁盘目录永不变更，且绝不会产生 URL 编码和操作系统跨平台兼容问题。
- **替代方案**:
  - *按系列名称命名（`series_恐龙/`）*: 存在中文编码问题，且名称修改后目录无法对应。
  - *按年月打散（`YYYY/MM/`）*: 无法在文件系统上一眼查验某个分类系列的全部文件。

### 2. 将 `stickers.py` 拆解为 `services/stickers/` 包结构
- **决策**:
  - `services/stickers/__init__.py`: 重导出所有公共方法。
  - `services/stickers/crud.py`: 贴纸与系列的增删改查、排序、停启用。
  - `services/stickers/inventory.py`: 用户资产查询与兑换事务。
  - `services/stickers/import_export.py`: 贴纸包打包导出与安全解压导入。
  - `services/stickers/storage.py`: 目录层级解析、旧平铺图片迁移与孤立文件递归清理。
- **原因**: 彻底符合 `AGENTS.md` 单 Python 文件不超过 500 行的架构规范，且模块职责清晰。

### 3. 旧图片平滑迁移与递归清理
- **决策**: 启动或运行迁移命令时，扫描 `uploads/stickers/` 根目录下的独立文件，查询 DB 归属后 `shutil.move` 到 `series_{series_id}/`，并更新 DB 记录。清理服务则递归扫描所有子目录，清理非 DB 孤立文件并清理空目录。

## Risks / Trade-offs

- **[Risk] 存量旧日记引用静态 URL** → 只要数据库 `sticker_configs.image_url` 更新，所有 API 接口（如 `GET /api/v1/stickers/config`）均返回最新 `image_url`。Android 端实时通过 API Payload 动态加载图片，无需硬编码，实现无缝衔接。

## Migration Plan

1. 创建 `services/stickers/` 目录结构并移入解耦后的代码。
2. 更新 `routers/stickers.py` 与 `main.py` 关联写入与初始化路径。
3. 执行 `migrate_legacy_sticker_files` 迁移已有本地测试图片到 `series_1/`。
4. 运行全量单元测试（`pytest`），验证新增、修改、导入、导出及交易功能正常。
