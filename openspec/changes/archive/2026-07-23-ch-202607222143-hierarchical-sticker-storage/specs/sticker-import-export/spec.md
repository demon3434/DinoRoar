# sticker-import-export Specification

## MODIFIED Requirements

### Requirement: 精细化可选择导入与冲突落库
系统 SHALL 允许管理员在 UI 上二次勾选需要导入的系列，并依据冲突策略写入数据库与存盘图片至 `series_{series_id}/` 子目录中。

#### Scenario: 确认选择性导入与生成全新独立自增 ID
- **WHEN** 管理员在导入预检弹窗中勾选部分系列并点击"确认导入"
- **THEN** 系统仅将勾选的系列及其贴纸导入，为系列与贴纸生成当前服务端数据库全新的自增数字 ID，将贴纸图片转存至 `uploads/stickers/series_{series_id}/` 子目录并清空临时缓存文件。
