## ADDED Requirements

### Requirement: 管理端贴纸系列摘要接口与穿透搜索
系统 MUST 提供仅限管理员的 `GET /api/stickers/admin/series-summary`，支持 `collection_id`（限定单合集）与 `q`（跨合集匹配合集名、系列名、贴纸名）两种查询，返回每个系列的基础信息、未删除贴纸数量与前 4 个预览贴纸（含停用与空系列），MUST NOT 返回完整贴纸列表。

#### Scenario: 按合集拉取系列摘要
- **WHEN** 管理员请求 `series-summary?collection_id=8002` 时
- **THEN** 响应 SHALL 仅包含合集 `8002` 的系列，按合集内顺位排序，每个系列带 `item_count` 与最多 4 个预览项。

#### Scenario: 穿透搜索命中贴纸名
- **WHEN** 管理员请求 `series-summary?q=李逍遥`，而某系列下存在名为「李逍遥」的贴纸时
- **THEN** 响应 SHALL 包含该系列及其所属合集名称，且不返回无关系列。

### Requirement: 管理端单系列贴纸详情接口
系统 MUST 提供仅限管理员的 `GET /api/stickers/admin/series/{series_id}/detail`，仅返回该系列的完整贴纸列表（含停用贴纸、按系列内顺位排序）；系列不存在或已软删除时返回 `404`。

#### Scenario: 打开系列弹窗加载单系列详情
- **WHEN** 管理员点击某贴纸系列卡片并请求其 `detail` 时
- **THEN** 响应 SHALL 仅包含该系列的贴纸，且字段与既有 `/config?for_admin=true` 中的贴纸结构一致。

### Requirement: 贴纸整合集导出与 C 端合集过滤向后兼容扩展
贴纸导出接口 MUST 在原 `series_ids` 之外向后兼容支持 `collection_ids`，由服务端展开为该合集下全部未删除系列；C 端 `GET /api/stickers/config` MUST 向后兼容支持可选 `collection_id`，仅返回该合集下满足既有可见性规则的系列。

#### Scenario: 按合集整体导出
- **WHEN** 管理员在导出模式勾选整个合集并提交仅含 `collection_ids` 的导出请求时
- **THEN** 导出的 ZIP SHALL 包含该合集下全部未删除贴纸系列，结果与逐个勾选这些系列一致。

#### Scenario: 不传合集参数时行为不变
- **WHEN** 旧版客户端请求 `GET /api/stickers/config` 且未传 `collection_id` 时
- **THEN** 接口 SHALL 返回与改造前完全一致的全量配置。

### Requirement: 贴纸管理端首屏合集秒开与局部刷新
Vue 3 管理端「贴纸管理」页面 MUST 仅依赖合集列表接口即可渲染第 1 层合集卡片，进入合集时才加载该合集系列摘要，打开系列弹窗时才加载单系列详情；增删改、启停、排序等写操作后 MUST 仅局部刷新受影响的合集或系列，且 MUST NOT 重新拉取全库资产或展示全屏加载遮罩。

#### Scenario: 进入页面立即显示合集卡片
- **WHEN** 管理员打开「贴纸管理」页面时
- **THEN** 页面 SHALL 在合集列表接口返回后立即渲染合集卡片，不等待任何系列或贴纸数据。

#### Scenario: 修改单张贴纸后局部刷新
- **WHEN** 管理员在系列弹窗内停用一张贴纸时
- **THEN** 页面 SHALL 仅更新该贴纸状态与所属合集计数，不触发全库资产重拉。

#### Scenario: 跨路由返回命中短缓存
- **WHEN** 管理员从「画布管理」切回「贴纸管理」且期间无任何写操作时
- **THEN** 合集卡片 SHALL 立即显示缓存内容并静默校准，写操作后受影响缓存 SHALL 被精确失效。

### Requirement: 贴纸管理端搜索防抖与图片懒加载
管理端贴纸搜索 MUST 对输入防抖后调用服务端穿透搜索，快速连续输入时旧响应 MUST NOT 覆盖新结果；列表中的贴纸与封面图片 MUST 采用浏览器懒加载。

#### Scenario: 快速输入仅采用最后一次结果
- **WHEN** 管理员连续输入多个关键字且较早的请求较晚返回时
- **THEN** 页面 SHALL 仅展示最后一次输入对应的搜索结果。

