# collection-bundle-io Specification

## Purpose

定义管理端主题合集多选按品类导出、0 系列禁导校验、非阻塞异步体积估算、ZIP 2.0 `collection_bundle` 主题综合包规范、三页双向兼容导入与单事务落库，以及面向玩客云等轻量主机的大体积 ZIP 流式读写、`ZIP_STORED` 提速与短时票据原生下载规范。

## Requirements

### Requirement: 主题合集管理页多选按品类导出与 0 系列禁选
Web 管理端「📚 主题合集管理」页 MUST 提供「📦 批量导出」多选模式与品类复选框（`贴纸`、`画布`，默认全选且至少保留勾选 1 项）。任何在当前勾选品类下系列数为 `0` 的主题合集 MUST 在界面禁用勾选并给出说明，同时后端 MUST 拒绝导出 0 系列合集或空品类请求。

#### Scenario: 切换导出品类自动禁选并剔除对应 0 系列合集
- **WHEN** 管理员进入主题合集批量导出模式并取消「贴纸」仅保留「画布」时
- **THEN** 仅包含贴纸而无画布系列的合集卡片 SHALL 自动置灰禁选，若先前已勾选则自动从选中列表中剔除；试图同时取消「贴纸」与「画布」时前端 SHALL 提示至少保留勾选一项并阻止取消。

#### Scenario: 后端拒绝 0 系列主题合集导出
- **WHEN** 直接调用主题合集估算或导出接口传入在所选品类下无任何未删除系列的合集 ID 时
- **THEN** 服务端 MUST 返回 HTTP 400 错误并明确告知不允许导出 0 系列合集。

### Requirement: 主题合集非阻塞异步预计体积估算
主题合集页多选导出时，前端 SHALL 防抖异步调用 `POST /api/admin/collections/export/estimate` 计算并展示预计体积与对应上限。若估算计算较慢或尚未返回，界面 MUST 保持可交互且不阻塞「确认导出」操作，并在点击「确认导出」时再展现与校验最新预估值。

#### Scenario: 估算响应及时时实时显示预计体积
- **WHEN** 管理员在导出模式下勾选一个或多个可用主题合集或切换品类时
- **THEN** 工具栏 SHALL 异步展示 `预计约 XX MB / 上限 YY MB`（上限为 0 显示「不限制」），超限时以警示样式提醒。

#### Scenario: 估算较慢或失败时不阻塞导出操作
- **WHEN** 体积估算接口尚未完成或临时超时失败时
- **THEN** 前端 SHALL 不弹出干扰性报错且保持「确认导出」按钮可点击，点击后在准备导出阶段继续完成并校验预估体积。

### Requirement: 智能导出产物与 ZIP 2.0 主题综合包规范
主题合集导出 MUST 根据勾选品类智能决定产物格式：仅勾选贴纸时直接导出标准 2.0 贴纸包（`type` 兼容贴纸导入）；仅勾选画布时直接导出标准 2.0 画布包（`type: "canvases"`）；同时勾选贴纸与画布时导出 `spec_version: "2.0"`、`type: "collection_bundle"` 主题综合包，其中 `collections/` 仅打包一份共享 4:3 封面，贴纸与画布分别置于 `stickers/` 与 `canvases/` 子目录，并在 `pack_info.json` 记录 `included_types`、`collections`、`sticker_series_list` 与 `canvas_series_list`。

#### Scenario: 双品类勾选导出标准主题综合包
- **WHEN** 管理员同时勾选贴纸与画布并导出包含两类资产的主题合集时
- **THEN** 导出的 ZIP 根目录 `pack_info.json` 的 `spec_version` 为 `"2.0"` 且 `type` 为 `"collection_bundle"`，`collections/` 仅存 1 份合集封面，`stickers/` 与 `canvases/` 各自包含完整子系列结构与 `series.json`。

### Requirement: 主题合集、贴纸与画布三页双向兼容导入与单事务落库
主题合集页 MUST 提供「📥 导入主题包」入口，可解析 `collection_bundle` 综合包（双 Tab 预览与勾选，复用画布原图预览接口）以及单品类贴纸包/画布包；确认导入综合包时 MUST 在同一数据库事务内共享 `created_col_cache` 落库，避免重复创建同名合集，失败时回滚数据库并清理已拷贝物理文件。

#### Scenario: 合集页导入综合包单事务同步建合集并落库双品类
- **WHEN** 管理员在主题合集页上传包含新合集「星际漫游」（含 1 个贴纸系列与 1 个画布系列）的 `collection_bundle` 综合包并确认导入时
- **THEN** 服务端 SHALL 在同一事务内仅创建 1 条「星际漫游」合集记录（附 4:3 封面），同时导入贴纸系列、画布系列及对应 `shop_items` 记录并清理临时目录。

#### Scenario: 合集页兼容导入单品类 2.0 包
- **WHEN** 管理员在主题合集页上传标准贴纸包或画布包时
- **THEN** 预览接口 SHALL 正常识别并返回对应品类的系列清单供确认导入。

### Requirement: 大体积 ZIP 流式读写、ZIP_STORED 提速与票据原生下载
所有资产包导入接口 MUST 采用 256KB 分块流式写盘并实时校验体积上限，超限立即中断并删除临时文件，基于磁盘路径执行防 Zip-Slip 安全解压；导出接口 MUST 写入临时 ZIP 文件，已压缩图片/媒体采用 `ZIP_STORED` 零重复压缩，JSON 元数据采用 `ZIP_DEFLATED`，并通过 `prepare` 接口签发短时高熵票据（Ticket）由浏览器经 `/api/admin/asset-io/download/{ticket}` 原生流式下载（不将 JWT 放入 URL）；容器部署 SHALL 将 `TMPDIR` 重定向至外接存储目录（`/workspace/uploads/temp/multipart`）以保护轻量主机机身 eMMC，流式落盘后立即关闭 `UploadFile` 并将解压与缩略图解析移出事件循环；系统孤儿清理 MUST 同步清扫 `uploads/temp/` 下的陈旧临时文件。

#### Scenario: 分块上传超限即刻中断并清理临时文件
- **WHEN** 客户端上传超过对应品类导入上限的 ZIP 文件至任意 `/import/preview` 接口时
- **THEN** 服务端 SHALL 在接收阶段累加字节超限瞬间中断读取、删除临时 `.zip` 文件并返回 HTTP 400。

#### Scenario: 大包导出使用 ZIP_STORED 与 Ticket 原生下载
- **WHEN** 管理员通过 `prepare` 接口准备导出并访问返回的 `download_url` 时
- **THEN** 生成的 ZIP 中图片条目采用 `ZIP_STORED` 存储、`pack_info.json` 与 `series.json` 采用 `ZIP_DEFLATED`，下载响应返回 `Content-Length` 与 `Cache-Control: no-store`，非法或过期票据 MUST 返回 HTTP 404。

