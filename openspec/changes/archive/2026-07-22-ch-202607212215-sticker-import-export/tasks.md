## 1. 后端导出 API 与打包逻辑服务实现

- [x] 1.1 在 `backend/app/services/stickers.py` 中编写 `export_sticker_series_zip(db, series_ids)` 打包函数，生成包含 `pack_info.json` 和子目录 `series.json` 结构的 Zip 内存字节流。
- [x] 1.2 在 `backend/app/routers/stickers.py` 中添加 `GET /api/stickers/export` 路由接口，返回 ZIP 下载文件流。

## 2. 后端导入预检与冲突处理落库实现

- [x] 2.1 在 `backend/app/services/stickers.py` 中实现 Zip 路径穿越安全解压函数及 `preview_import_zip(zip_file)` 预检校验逻辑。
- [x] 2.2 在 `backend/app/services/stickers.py` 中实现 `confirm_import_stickers(temp_token, selected_series, conflict_resolution)` 事务落库与物理图片转存逻辑。
- [x] 2.3 在 `backend/app/routers/stickers.py` 中增加 `POST /api/stickers/import/preview` 与 `POST /api/stickers/import/confirm` API 接口。

## 3. Web 管理端 UI 模式与交互弹窗

- [x] 3.1 修改 `backend/app/templates/admin_stickers.html`，在头部添加导出/导入按钮，在系列卡片添加多选选框，并追加“导入预检确认弹窗”HTML 结构。
- [x] 3.2 修改 `backend/app/static/css/admin_stickers.css`，完善多选选框、选中高亮 border 以及导入预检弹窗内缩略图横排样式。
- [x] 3.3 修改 `backend/app/static/js/admin_stickers.js`，实现卡片多选状态控制、`handleExportStickers()` 下载及 `handleImportStickers()` 上传预检与提交流程。

## 4. 端到端功能验证

- [x] 4.1 验证单系列及多系列导出生成的 ZIP 包内部文件结构规范性。
- [x] 4.2 验证 ZIP 路径穿越防护、界面精细化选择导入及同名冲突自动重命名逻辑。
