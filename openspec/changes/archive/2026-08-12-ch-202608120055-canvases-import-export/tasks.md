## 1. 后端导入导出服务与路由实现

- [x] 1.1 新增 canvases 导入导出服务模块 `backend/app/services/canvases/import_export.py`，实现 `export_canvas_series_zip`。
- [x] 1.2 在 `import_export.py` 中实现 `preview_import_canvas_zip`（解包、路径安全校验、元数据解析、图片转 Base64 预览）。
- [x] 1.3 在 `import_export.py` 中实现 `confirm_import_canvases`（冲突解决策略逻辑：merge / rename / skip，拷贝文件入库及事务配合）。
- [x] 1.4 新增画布后台路由接口 `/api/canvases/admin/export` (GET)、`/api/canvases/admin/import/preview` (POST)、`/api/canvases/admin/import/confirm` (POST) 供前台调用。

## 2. 前端 JS 网络请求与逻辑交互

- [x] 2.1 修改 `admin_canvases_api.js`，新增 `exportCanvases`、`importPreview` 和 `importConfirm` 方法对接后端 API。
- [x] 2.2 修改 `admin_canvases.js` 与 `admin_canvases_drag.js`，实现“批量导出”模式下 folder card 的复选框选中动作，确认导出时请求 API 下载压缩包。
- [x] 2.3 修改 `admin_canvases.html`，植入导入/导出按钮、隐藏式文件 input、导入预览模态框（渲染包含 temp_token、多冲突规避选项、导入卡片列表及物理图预览）HTML 与 CSS 结构。
- [x] 2.4 修改 `admin_canvases.js`，编写 `triggerImportCanvasPack`、`handleImportZipSelected`、`renderImportPreviewModal`、`handleConfirmImportSubmit` 等前端交互流程控制器。

## 3. 本地构建与 194 Staging 部署验证

- [x] 3.1 运行本地测试部署脚本 `deploy_local_test_194.py`，确保后端与前端代码无编译与渲染错误。
- [x] 3.2 手动上传测试 Zip 压缩包，验证冲突重命名、合并及图片预览展示是否均符合预期。
- [x] 3.3 打包最新镜像并推送至阿里云 ACR，并重新部署热重启实机服务。
