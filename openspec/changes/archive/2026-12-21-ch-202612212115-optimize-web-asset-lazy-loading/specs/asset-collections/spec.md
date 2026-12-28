## ADDED Requirements

### Requirement: 管理端主题合集统计采用数据库聚合
系统 MUST 在管理端合集列表（含 0 系列空合集与停用合集）中通过数据库聚合计算每个合集的贴纸系列数、贴纸数、画布系列数与画布套件数，MUST NOT 为计数而将全部资产记录加载到应用内存，且响应字段与既有结构保持完全一致。

#### Scenario: 大规模资产下合集列表毫秒级返回
- **WHEN** 系统存在 1,700+ 贴纸与数百套画布，管理员请求 `GET /api/admin/collections` 时
- **THEN** 接口 SHALL 返回全部未删除合集及准确的 `sticker_series_count`、`sticker_count`、`canvas_series_count`、`canvas_set_count`，响应耗时不随资产总量线性增长。

#### Scenario: 聚合结果与逐项统计一致
- **WHEN** 合集下存在已软删除系列与已软删除贴纸时
- **THEN** 聚合计数 SHALL 仅统计未软删除的系列与资产，与既有逐项统计结果完全一致。

### Requirement: C 端合集查询按品类剪枝并返回用户已拥有数量
C 端合集接口 `GET /api/collections` 在指定 `asset_type` 时 MUST 仅统计对应品类资产；用户已登录时 MUST 额外返回 `owned_sticker_count` 与 `owned_canvas_set_count`（仅统计当前有效在售资产中用户已持有的数量，未登录或无持有时为 `0`），原有字段与过滤语义保持不变。

#### Scenario: 已登录孩子请求贴纸合集获得已拥有数量
- **WHEN** 已登录用户持有合集 `8002` 下 3 张在售贴纸并请求 `GET /api/collections?asset_type=STICKER` 时
- **THEN** 返回项中合集 `8002` 的 `owned_sticker_count` SHALL 为 `3`，且 `sticker_count` 等既有字段值不变。

#### Scenario: 未登录请求向后兼容
- **WHEN** 未携带凭据的客户端（如旧版 Android）请求 `GET /api/collections` 时
- **THEN** 接口 SHALL 正常返回，`owned_sticker_count` 与 `owned_canvas_set_count` 均为 `0`，不影响既有解析。

