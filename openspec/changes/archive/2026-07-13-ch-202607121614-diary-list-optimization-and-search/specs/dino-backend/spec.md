## ADDED Requirements

### Requirement: 同步日志接口及数据库支持标题字段
FastAPI 服务端必须（MUST）更新本地 SQLite 数据库中 `logs` 表的 Schema，增加 `title` 字段（字符类型，允许为空）。同时，更新日志同步 API 端点（`POST /api/logs/sync`），解析客户端上报的 `title` 字段并正确写入数据库；在向客户端下发增量同步数据时，必须（MUST）在日志数据包中携带对应的 `title` 字段。

#### Scenario: 同步携带标题的日志数据
- **WHEN** 客户端请求日志同步，上报带有 `title: "恐龙公园大冒险"` 的日志记录时
- **THEN** 服务端成功将“恐龙公园大冒险”存入 logs 表的 title 字段
- **AND** 响应中包含成功合并的版本状态

### Requirement: Web端日志分页查询与多维筛选接口
FastAPI 服务端必须（MUST）公开一个新的接口 `GET /api/logs/list`，支持以下查询参数：
- `page`: 当前页码（从 1 开始，默认 1）
- `page_size`: 每页大小（默认 10）
- `query`: 关键字检索（支持匹配 title 和 content）
- `person_uuid`: 过滤特定人物关联
- `mood_dino`: 过滤特定心情恐龙
- `start_date` 和 `end_date`: 日期区间过滤
接口必须（MUST）返回包含总记录数 `total`、当前页码 `page`、每页数量 `page_size` 以及日志简报列表的 JSON 结构。

#### Scenario: 分页请求与多维组合查询
- **WHEN** 客户端以 `page=1&page_size=5&query=暴龙&mood_dino=T-Rex` 访问该接口时
- **THEN** 服务端在数据库中做联合条件查询，仅返回满足条件的前 5 条数据，并在响应中返回 `total` 总匹配条数

### Requirement: Web页面日记列表分页与详情模态框展示
Web 端日记看板（`dashboard.html`）必须（MUST）支持对日记列表进行后端分页加载。页面底部必须（MUST）呈现包含“上一页”、“下一页”以及页码数字的分页器组件。列表中的日记卡片必须（MUST）精简正文（展示前 100 字加省略号）并截断。日记卡片上必须（MUST）提供“查看详情”按钮，点击后必须（MUST）以浮层模态框（Modal）形式沉浸式展示日记的全部正文、悄悄话、关联人物，并加载大图、视频和语音播放器。

#### Scenario: 点击查看详情模态框
- **WHEN** 用户在 Web 列表页点击某篇日记卡片的“查看详情”按钮时
- **THEN** 界面展示全屏高亮的模态框浮层，加载该日志的完整详情和录音、大图
- **WHEN** 点击模态框的关闭“&times;”或浮层外部时
- **THEN** 模态框安全销毁，返回列表页面，不丢失当前的分页与筛选状态
