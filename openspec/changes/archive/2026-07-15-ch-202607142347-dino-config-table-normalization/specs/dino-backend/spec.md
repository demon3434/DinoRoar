# dino-backend Specification

## MODIFIED Requirements

### Requirement: Web端日志分页查询与多维筛选接口
FastAPI 服务端必须（MUST）公开一个新的接口 `GET /api/logs/list`，支持以下查询参数：
- `page`: 当前页码（从 1 开始，默认 1）
- `page_size`: 每页大小（默认 10）
- `query`: 关键字检索（支持匹配 title 和 content）
- `person_uuid`: 过滤特定人物关联
- `mood_dino`: 过滤特定心情恐龙，支持整型主键 ID（如 `11`）或旧的英文字符串（如 `"Dilophosaurus"`，后端将其自动映射为整型 ID）
- `start_date` 和 `end_date`: 日期区间过滤
接口必须（MUST）返回包含总记录数 `total`、当前页码 `page`、每页数量 `page_size` 以及日志简报列表的 JSON 结构。

#### Scenario: 分页请求与多维组合查询
- **WHEN** 客户端以 `page=1&page_size=5&query=暴龙&mood_dino=11` 访问该接口时
- **THEN** 服务端在数据库中做联合条件查询，仅返回满足条件的前 5 条数据，并在响应中返回 `total` 总匹配条数

## ADDED Requirements

### Requirement: 日志同步接口对旧心情字段的自动转换
FastAPI 服务端的日志同步接口（`POST /api/logs/sync`）在接收到客户端上传的 `mood_dino` 字符串时，必须（MUST）自动根据 `legacy_key` 字段在 `dino_config` 表中查询，将其转换为对应的整型 `dino_id` 后写入 logs 数据库，以保证与旧版 Android 客户端的向后兼容。

#### Scenario: 旧版客户端上传字符串心情同步成功
- **WHEN** 旧版客户端调用日志同步接口，上传包含 `"mood_dino": "Triceratops"` 的日志记录时
- **THEN** 服务端自动将该条记录的 `mood_dino_id` 转换为 `1` 写入数据库，并返回同步成功响应
