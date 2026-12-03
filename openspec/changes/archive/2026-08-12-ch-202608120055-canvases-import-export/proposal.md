## Why

当前系统已支持「贴纸及其系列」的导入与导出（打包为 Zip 并在各实例间安全传输与迁移），但对于「背景画布及其系列」尚不具备对应的批量导入、导出和冲突合并机制。为了方便系统管理员快速分发、备份及同步不同环境之间的画布套件资产，急需在画布管理中实现平齐的导入导出功能。

## What Changes

- **列表操作头部按钮**：在「背景画布管理」主页面增加导入与批量导出按钮。
- **批量导出功能**：支持将选中的画布系列、下属商品套、裁剪物理图实例及元数据一并打包为符合 DinoRoar Canvases 规范的 Zip 文件。
- **批量导入功能**：支持上传 canvases 压缩包，解压后进行合法性及路径越权检测，提供重名冲突策略选择（重命名、合并、跳过），并实现无损落库。
- **导入预检弹窗**：实现导入画布包的预览模态框，直观展示所选包内包含的系列、套件数量及图片小图预览。

## Capabilities

### New Capabilities

*无*

### Modified Capabilities

- `sticker-background-canvas`: 新增画布及其系列的 Zip 导出（元数据及图片拼装）、Zip 导入安全校验、落库写入逻辑及导入预览交互。

## Impact

- **API 接口**：新增导出 `/api/canvases/admin/export`、导入预览 `/api/canvases/admin/import/preview`、导入确认 `/api/canvases/admin/import/confirm`。
- **后端服务**：新增 canvases 导入导出服务模块 `backend/app/services/canvases/import_export.py`（类似于贴纸的 `import_export.py`）。
- **前端页面**：修改 `admin_canvases.html` 及其静态 JS 控制器以支持导出模式选择、文件拖拽/点击上传及预览弹层展示。
