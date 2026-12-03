## 1. 核心代码改造

- [x] 1.1 修改 [import_export.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/services/stickers/import_export.py) 的 [confirm_import_stickers](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/services/stickers/import_export.py#L205) 函数。
  - 在导入贴纸遍历体中，查询该系列下是否已存在同名且未删除的贴纸。
  - 若已存在同名贴纸，执行覆盖替换分支：
    - 保存并替换 `image_url`，同时物理删除原 `image_url` 对应的磁盘文件。
    - 将 `description`、`sort_order`、`exchange_price` 同步覆盖至原纪录。
  - 若不存在，执行原有的 `StickerConfig` 新建与落库流程。

## 2. 单元测试扩充与验证

- [x] 2.1 修改 [test_sticker_import_export.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/test_sticker_import_export.py)，添加对 `conflict_resolution == "merge"` 重名贴纸覆盖替换逻辑的测试用例。
- [x] 2.2 运行测试，保证其在各种导入场景下稳定通过。

## 3. 手动端到端验证

- [x] 3.1 准备测试 Zip 包（内含某系列及多张贴纸）。
- [x] 3.2 在 Web 后台自定义贴纸页面，先创建同名系列及重名贴纸。
- [x] 3.3 上传该 Zip 贴纸包，冲突解决选择“追加/合并到现有同名系列”，确认导入。
- [x] 3.4 检查数据库与页面，确认原同名贴纸图片已更换，属性已覆盖，没有生成重复命名的卡片。同时检查 `static/uploads/stickers/series_xxx` 物理文件夹，确保旧图片已被清除。
