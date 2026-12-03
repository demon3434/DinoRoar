## ADDED Requirements

### Requirement: 贴纸自增 ID 统一与 Seed 初始化插表
服务端必须（MUST）使用标准的数据库纯粹自增主键整数 ID（`INTEGER PRIMARY KEY AUTOINCREMENT`）管理所有贴纸记录，禁止（MUST NOT）使用任何预设段位防线或 UUID 异构 ID。服务端在应用初始化或数据库启动阶段，必须（MUST）检查贴纸表，若表为空则自动运行 Seed 脚本将 3D 恐龙贴纸作为第一批基础数据插入数据库（生成自增 ID 1~11），并将贴纸图片物理存储路径统一配置为 `/static/uploads/stickers/sticker_3d_xxx.png`。

#### Scenario: 服务端首次启动 Seed 自动插入内置贴纸
- **WHEN** 服务端应用首次启动且贴纸表为空时
- **THEN** 服务端自动初始化 Seed 数据，将 3D 恐龙贴纸写入数据库，并配置统一静态访问路径 `/static/uploads/stickers/`

#### Scenario: 新增自定义贴纸继续自增 ID
- **WHEN** 管理员通过 Web 后台上传或导入新的自定义贴纸时
- **THEN** 服务端在贴纸表接续自增分配下一个整数 ID（如 12, 13 ... 10000+），使用完全一致的表结构与字段规范

### Requirement: 贴纸全量与增量配置同步 API
服务端必须（MUST）提供标准的贴纸配置 API `GET /api/v1/stickers/config`，返回全量贴纸系列与贴纸列表 Payload。Payload 中的每个贴纸元素必须（MUST）包含纯数字 ID (`id`)、系列 ID (`series_id`)、名称 (`name`)、统一静态图片 URL (`image_url`) 及价格 (`exchange_price`)。

#### Scenario: 客户端拉取贴纸配置 Payload
- **WHEN** 客户端请求 `GET /api/v1/stickers/config` 接口时
- **THEN** 服务端返回 200 状态码及 JSON Payload，所有贴纸均包含自增数字 ID 及 `/static/uploads/stickers/` 统一路径
