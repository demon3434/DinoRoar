## ADDED Requirements

### Requirement: 管理端画布系列摘要接口与穿透搜索
系统 MUST 提供仅限管理员的 `GET /api/canvases/admin/series-summary`，支持 `collection_id` 与 `q`（跨合集匹配合集名、系列名、套件名），返回每个系列的基础信息、未删除套件数量、`has_builtin_set` 标记与前 4 套件的预览（含 `instance_id` 与首选比例，供缩略图使用），MUST NOT 返回全部套件与实例。

#### Scenario: 按合集拉取画布系列摘要
- **WHEN** 管理员请求 `series-summary?collection_id=8003` 时
- **THEN** 响应 SHALL 仅包含该合集的画布系列，每个系列最多 4 个预览套件，预览比例遵循 `16:9 -> 4:3 -> 1:1 -> 2:1` 优先序，无图套件不返回预览图。

#### Scenario: 内置系列标记
- **WHEN** 系列下包含内置套件 `3001` 时
- **THEN** 该系列摘要的 `has_builtin_set` SHALL 为 `true`，前端据此禁用删除。

### Requirement: 管理端单系列画布详情接口
系统 MUST 提供仅限管理员的 `GET /api/canvases/admin/series/{series_id}/detail`，仅返回该系列全部未删除套件及其未删除实例（含停用项，实例按标准比例优先序排序）；系列不存在或已软删除时返回 `404`。

#### Scenario: 打开画布系列弹窗加载详情
- **WHEN** 管理员点击某画布系列卡片并请求其 `detail` 时
- **THEN** 响应 SHALL 仅包含该系列套件，字段结构与既有 `/config?for_admin=true` 中的套件一致。

### Requirement: 画布整合集导出与 C 端合集过滤向后兼容扩展
画布导出接口 MUST 在原 `series_ids` 之外向后兼容支持 `collection_ids`，由服务端展开为该合集下全部未删除画布系列；C 端 `GET /api/canvases/config` MUST 向后兼容支持可选 `collection_id`，仅返回该合集下满足既有可见性规则的系列。

#### Scenario: 按合集整体导出画布
- **WHEN** 管理员提交仅含 `collection_ids` 的画布导出请求时
- **THEN** 导出 ZIP SHALL 包含该合集下全部未删除画布系列，与逐个勾选这些系列的结果一致。

#### Scenario: 不传合集参数时行为不变
- **WHEN** 旧版客户端请求 `GET /api/canvases/config` 且未传 `collection_id` 时
- **THEN** 接口 SHALL 返回与改造前完全一致的全量配置。

### Requirement: 画布管理端首屏合集秒开与局部刷新
Vue 3 管理端「画布管理」页面 MUST 遵循与贴纸管理一致的三层按需加载：仅依赖合集列表渲染第 1 层，进入合集才加载系列摘要，打开弹窗才加载单系列详情；写操作 MUST 仅局部刷新受影响范围且不展示全屏加载遮罩，上传覆盖图片后 MUST 精确失效对应缓存并保留局部破缓存版本号。

#### Scenario: 进入画布管理立即显示合集卡片
- **WHEN** 管理员打开「画布管理」页面时
- **THEN** 页面 SHALL 在合集列表返回后立即渲染卡片，不等待任何系列、套件或实例数据。

#### Scenario: 上传画布比例图后局部刷新
- **WHEN** 管理员为某套件补传一个比例底图并保存时
- **THEN** 页面 SHALL 仅刷新该系列详情与所属合集计数，并立即显示新图。

### Requirement: 管理端画布列表接入缩略图并保留原图预览
管理端画布系列四宫格卡片与套件详情卡片 MUST 优先加载 `GET /api/canvases/instances/{id}/thumb` 缩略图（系列卡片 `w=360`，套件卡片 `w=540`），缩略图失败时 MUST 一次性回退原图；点击放大预览 MUST 加载完整原图；列表图片 MUST 采用浏览器懒加载。

#### Scenario: 列表使用缩略图
- **WHEN** 管理员浏览画布系列卡片或套件卡片时
- **THEN** 图片请求 SHALL 指向缩略图接口而非 1440px 原图。

#### Scenario: 缩略图失败自动回退
- **WHEN** 缩略图接口对某实例返回错误（如旧服务端 404）时
- **THEN** 该图片 SHALL 仅回退一次到原图地址，不产生循环重试。

#### Scenario: 全屏预览仍为原图
- **WHEN** 管理员点击套件预览图打开 Lightbox 时
- **THEN** 展示的图片 SHALL 为完整原图。

