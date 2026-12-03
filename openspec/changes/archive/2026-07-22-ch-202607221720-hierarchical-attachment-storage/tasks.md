## 1. 附件上传与存储路径改造

- [x] 1.1 修改 `backend/app/routers/attachments.py` 中的 `upload_attachment` 逻辑，支持按 UTC 上传年月（`YYYY/MM`）自动创建并保存附件至子文件夹
- [x] 1.2 检查并确保秒传接口 `check_md5` 与下载/删除接口兼容新的分层 `file_path`

## 2. 存量附件平滑迁移服务

- [x] 2.1 创建平滑迁移服务 `backend/app/services/migrate_attachments.py`，遍历根目录下历史文件并移动至 `YYYY/MM` 文件夹
- [x] 2.2 在平滑迁移逻辑中同步更新 `attachments` 数据库表中对应的 `file_path` 记录
- [x] 2.3 在后端启动服务中增加一次性自动迁移或校验钩子

## 3. 定时清理与空目录回收

- [x] 3.1 重构 `backend/app/services/cleanup.py` 中的 `perform_orphan_cleanup` 函数，采用 `os.walk` 递归扫描附件深层目录
- [x] 3.2 实现无主孤儿文件删除与空子文件夹（Empty Subdirectories）自动清理与回收逻辑

## 4. 自动化测试与验证

- [x] 4.1 编写/执行上传测试，验证新文件成功保存至 `uploads/attachments/YYYY/MM/` 路径
- [x] 4.2 验证现有 API（下载、删除、秒传）在分层路径下的正常工作
- [x] 4.3 验证平滑迁移工具在旧存量附件上的正确执行与路径更新
