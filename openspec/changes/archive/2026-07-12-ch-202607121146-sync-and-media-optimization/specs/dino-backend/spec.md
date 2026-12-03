## ADDED Requirements

### Requirement: 附件 MD5 查重秒传校验
FastAPI 后端服务必须（MUST）在附件数据库表 `attachments` 中增加 `md5` 字段进行持久化存储。服务端必须（MUST）公开 `/api/attachments/check-md5` 接口，接收客户端提供的 MD5 参数，在数据库中进行精确匹配。若文件已存在，则直接返回已有附件的 ID 和 remoteUrl 信息供客户端复用，无需重复传输实际文件流。

#### Scenario: 客户端发起 MD5 查重匹配成功
- **WHEN** 客户端发送 `POST /api/attachments/check-md5` 并带上已存在文件的 MD5 校验和时
- **THEN** 服务端在数据库中查询匹配成功，返回 `{"status": "exists", "id": "<id>", "remote_url": "<url>"}`

### Requirement: 同步日志的版本锁冲突校验
FastAPI 服务端在处理客户端日志增量同步请求（`/api/logs/sync`）时，必须（MUST）比对每篇日记的版本号 `version`。若客户端提交日记的 `version` 小于数据库当前该日记的 `version`（说明此期间有其他设备更新了该日记），服务端必须（MUST）拒绝该篇日记的覆盖写入，并向客户端返回带有版本冲突标识的错误提示，以协助客户端触发冲突处理逻辑。

#### Scenario: 客户端上传低版本号日志触发同步冲突
- **WHEN** 客户端同步日记携带版本 `version = 2`，而服务端数据库中该日记版本为 `3` 时
- **THEN** 服务端在合并该日记实体时拦截写入，在响应中标记该日志发生冲突并提供冲突实体的最新内容
