# Spec Delta

## MODIFIED Requirements

### Requirement: 贴纸系列与嵌套配置查询 API
服务端应当（SHALL）提供 API 路由 `/api/stickers/config` 供客户端拉取配置，输出格式必须（MUST）按系列进行嵌套，包含每个系列旗下的贴纸列表，均按排序字段进行升序排列。

#### Scenario: 客户端拉取嵌套贴纸配置
- **WHEN** 客户端访问 `GET /api/stickers/config` 接口（未传 `for_admin=true` 且未传 `include_owned_inactive=true`）时
- **THEN** 服务端仅返回当前已启用且未删除的贴纸系列列表，且每个系列中仅包含其下已启用且未删除的贴纸列表（排除没有任何有效贴纸的空系列），包含名称、图片、描述和 `exchange_price`

#### Scenario: 客户端按策略 B 拉取包含已拥有停用贴纸的选择器配置
- **WHEN** 已登录用户访问 `GET /api/stickers/config?include_owned_inactive=true` 时
- **THEN** 服务端返回所有在售贴纸（系列与贴纸均启用）以及当前用户贴纸背包中持有数量大于 0 的已停用贴纸（含所属系列已停用或单张已停用），并保留系列与贴纸真实的 `is_active` 状态字段；未拥有（库存为 0）的停用贴纸不得返回

### Requirement: 服务端强校验贴纸兑换交易 API
系统必须（MUST）在服务端控制和强校验贴纸兑换，以确保游戏资产和能量账户的最终安全，严禁客户端自主生成贴纸库存或在余额不足时强制兑换。
1. 提供接口 `POST /api/stickers/exchange`。
2. 服务端必须（MUST）在数据库事务中运行，校验目标贴纸及其所属贴纸系列均处于启用且未软删除状态（`is_active == True` 且 `is_deleted == False`），若任一层级已停用或软删除，必须（MUST）中止并拒绝兑换（返回 `400 Bad Request` 或 `404 Not Found`）。
3. 服务端必须（MUST）校验当前用户的 `egg_energy` 是否大于或等于请求兑换贴纸的实时有效价格。
4. 若余额不足，必须（MUST）中止事务并返回 `400 Bad Request` 和错误详情。
5. 若余额充足，服务端必须（MUST）将用户的 `egg_energy` 扣减该单价，并在 `sticker_inventory` 中将对应贴纸 ID 的库存数量累加 1。

#### Scenario: 用户蛋能量充足成功兑换贴纸
- **WHEN** 登录的用户发送 `POST /api/stickers/exchange` 请求，参数包含所属系列和自身均已启用的贴纸 ID `1001`
- **THEN** 服务端在事务中查询用户 egg_energy 余额为 50，大于三角龙贴纸的单价 20
- **AND** 扣减用户 egg_energy 至 30，增加其 sticker_inventory 中对应 1001 的数量 1，提交事务并返回最新资产

#### Scenario: 所属系列或单张贴纸已停用时拒绝兑换
- **WHEN** 登录的用户发送 `POST /api/stickers/exchange` 请求兑换属于已停用系列或自身已停用的贴纸时
- **THEN** 服务端拒绝本次兑换并回滚事务，返回 HTTP 400 错误，用户蛋能量与贴纸库存保持不变

#### Scenario: 用户蛋能量不足拒绝兑换贴纸
- **WHEN** 登录的用户发送 `POST /api/stickers/exchange` 请求兑换贴纸 ID `1001`
- **THEN** 服务端查询用户 egg_energy 余额为 10，小于贴纸单价 20
- **AND** 拒绝兑换并回滚，返回 HTTP 状态码 400

## ADDED Requirements

### Requirement: 单张贴纸启停接口与有效在售态联动
系统 MUST 支持管理员针对单张贴纸执行启用/停用切换，并确保系列启停、单张贴纸启停、编辑与合并导入均精确联动统一商品销售表 `shop_items` 的有效上架状态（`series.is_active && sticker.is_active`）。

#### Scenario: 停用与恢复单张贴纸并联动商城状态
- **WHEN** 管理员向 `POST /api/stickers/admin/stickers/{sticker_id}/toggle-active` 发送请求将某张内置或自定义贴纸切换为停用状态时
- **THEN** 后端将该贴纸及其关联 `ShopItem` 的 `is_active` 更新为 `false`，商城立即隐藏且禁止兑换，而管理端（`for_admin=true`）仍可见且支持再次点击恢复启用

#### Scenario: 先停用单张贴纸后停用再启用所属系列时不误复活单贴纸
- **WHEN** 系列 A 下贴纸 X 已被单张停用（`X.is_active = false`）、贴纸 Y 处于启用状态，管理员先停用系列 A 后再重新启用系列 A 时
- **THEN** 仅贴纸 Y 关联的 `ShopItem.is_active` 随系列恢复为 `true`，贴纸 X 与其关联的 `ShopItem.is_active` MUST 保持为 `false`

### Requirement: 全量贴纸只读历史渲染字典 API
系统 MUST 提供独立且轻量的只读历史贴纸渲染接口 `GET /api/stickers/render-map`，返回所有贴纸的 ID、名称、图片 URL 及状态（含已停用与已软删除记录），确保双端存量日记详情页与列表页永久不依赖商城在售接口即可正确渲染历史贴纸图像。

#### Scenario: 停用或删除贴纸后存量日记仍可拉取原图路径
- **WHEN** 客户端请求 `GET /api/stickers/render-map` 时
- **THEN** 返回体中 SHALL 包含所有已启用、已停用及已软删除贴纸的 `id`、`name`、`image_url`、`is_active` 与 `is_deleted` 字段

### Requirement: 默认恐龙贴纸初始发放校验所属系列启用状态
当系统为新账号或空背包账号自动发放默认基础系列（如 `3D恐龙`）初始贴纸时，MUST 校验所属 `StickerSeries` 与 `StickerConfig` 均处于启用且未删除状态。

#### Scenario: 基础贴纸系列停用时新账号不自动发放该系列贴纸
- **WHEN** 管理员停用默认 `3D恐龙` 贴纸系列后，新建用户首次查询贴纸库存（`GET /api/stickers/inventory`）时
- **THEN** 服务端不得将已停用 `3D恐龙` 系列的贴纸写入该用户的初始 `sticker_inventory`

### Requirement: Android 贴纸选择器对已拥有停用贴纸执行策略 B 保权
Android 贴纸选择器（`StickerPickerActivity`）MUST 向已拥有停用贴纸（库存 `> 0`）的用户保留展示并允许贴入新日记（卡片标注「已停售」徽标），当用户消耗完该贴纸库存（归 `0`）或从未拥有时不得展示；贴纸商城（`StickerExchangeActivity`）MUST 严格隐藏所有已停用贴纸与系列。

#### Scenario: 已购买的停用贴纸可在贴纸选择器使用、商城不可见
- **WHEN** 用户背包持有 `2` 张已停用贴纸 `S1` 时打开 Android 贴纸商城与贴纸选择器
- **THEN** 贴纸商城中 SHALL NOT 出现 `S1`；贴纸选择器中「已拥有」列表 SHALL 正常显示 `S1`（标注「已停售」及库存 `2`）并允许加入日记；使用完 2 张导致库存归 0 后，新写日记的选择器不再展示 `S1`
