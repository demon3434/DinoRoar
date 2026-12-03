## MODIFIED Requirements

### Requirement: 用户贴纸库存与蛋能量持久化与初始化
服务端必须（MUST）在 `users` 数据库表中存储用户的贴纸库存与累计的蛋能量。
1. 新用户账号在创建时，其贴纸库存 `sticker_inventory` 必须（MUST）默认初始化，采用纯数字 ID 格式且禁止任何转换映射，赋值为拥有原始 3 类贴纸各 3 张，格式为 `"1003:3,1001:3,1002:3"`。
2. 新用户账号创建时，其累计的蛋能量 `egg_energy` 必须（MUST）默认初始化并赋值为 `0`。

#### Scenario: 新用户账号注册时的资产初始化
- **WHEN** 新用户执行注册或账号初始化建表插入时
- **THEN** 数据库在 users 表中将该用户的 `sticker_inventory` 列初始化赋值为 `"1003:3,1001:3,1002:3"`
- **AND** 将 `egg_energy` 字段自动设为 `0`

### Requirement: 贴纸及能量库存同步 API
服务端必须（MUST）在 `/api/stickers` 路由路径下，公开仅对经 JWT 签名认证的用户有效的资产拉取接口。
1. `GET /api/stickers/inventory`：服务端返回当前用户的资产字典，包含最新的 `egg_energy` 和 `sticker_inventory`。
2. 服务端不再支持客户端上传并全量覆写整个资产，以防作弊扣减。原有的 `POST /api/stickers/inventory` 接口已废弃，兑换贴纸等资产交易逻辑必须在服务端进行强校验。

#### Scenario: 客户端拉取最新贴纸及能量资产
- **WHEN** 客户端发送 `GET /api/stickers/inventory` 请求
- **THEN** 服务端成功返回包含当前用户蛋能量（积分）和贴纸库存的 JSON
