## ADDED Requirements

### Requirement: 用户贴纸库存与蛋能量持久化与初始化
服务端必须（MUST）在 `users` 数据库表中存储用户的贴纸库存与累计的蛋能量。
1. 新用户账号在创建时，其贴纸库存 `sticker_inventory` 必须（MUST）默认初始化并赋值为原始拥有的 3 类贴纸各 3 张，数据格式为 `"T-Rex_proud:3,Triceratops:3,Pterodactyl_happy:3"`。
2. 新用户账号创建时，其累计的蛋能量 `egg_energy` 必须（MUST）默认初始化并赋值为 `0`。

#### Scenario: 新用户账号注册时的资产初始化
- **WHEN** 新用户执行注册或账号初始化建表插入时
- **THEN** 数据库在 users 表中将该用户的 `sticker_inventory` 列初始化赋值为 `"T-Rex_proud:3,Triceratops:3,Pterodactyl_happy:3"`
- **AND** 将 `egg_energy` 字段自动设为 `0`

### Requirement: 贴纸及能量库存同步 API
服务端必须（MUST）在 `/api/stickers` 路由路径下，公开仅对经 JWT 签名认证的用户有效的资产拉取与推送接口。
1. `GET /api/stickers/inventory`：服务端返回当前用户的资产字典。
2. `POST /api/stickers/inventory`：服务端验证并接收客户端上传的最新的贴纸库存字符串与蛋能量数值，更新当前用户的对应数据库记录。入参必须校验：
   - `sticker_inventory` 不能为空。
   - `egg_energy` 必须是大于或等于 0 的整数。

#### Scenario: 获取用户的最新贴纸与能量资产
- **WHEN** 经认证的用户通过客户端发送 `GET /api/stickers/inventory` 时
- **THEN** 服务端查询当前用户的数据库记录，返回 HTTP 200 及包含 `sticker_inventory` 和 `egg_energy` 的 JSON 对象

#### Scenario: 客户端推送最新资产实现云端覆盖
- **WHEN** 客户端向 `POST /api/stickers/inventory` 发送更新负载 `{"sticker_inventory": "3:2,1:3", "egg_energy": 125}` 时
- **THEN** 服务端将对应的 users 记录行修改更新，保存入库
- **AND** 返回包含最新资产数值的 JSON payload，响应状态码为 200
