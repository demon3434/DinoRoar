## MODIFIED Requirements

### Requirement: Web页面日记列表分页与详情模态框展示
Web 端日记看板（`dashboard.html`）支持对日记列表进行后端分页加载。日记卡片和详情模态框上显示的“写于”日期时间必须（MUST）渲染并展示代表日记实际撰写/发生时间的 `incident_date` 字段，绝对禁止（MUST NOT）错误展示物理创建时间 `created_at`，以确保 Web 界面上的排序与展示一致。此外，在 Web 端日记详情模态框中，语音文件附件必须（MUST）以标准的 `<audio>` 标签渲染展示，且其 HTML/CSS 标记必须（MUST）正确闭合所有的双引号与分号，避免由于 CSS/HTML 属性缺失引号导致播放器整体无法展现。

#### Scenario: 点击查看详情模态框
- **WHEN** 用户在 Web 列表页点击某篇日记卡片的“查看详情”按钮时
- **THEN** 界面展示全屏高亮的模态框浮层，加载该日志的完整详情和录音、大图
- **WHEN** 点击模态框的关闭“&times;”或浮层外部时
- **THEN** 模态框安全销毁，返回列表页面，不丢失当前的分页与筛选状态

#### Scenario: Web 列表及详情展示发生时间
- **WHEN** 家长在 Web 端查阅日记列表页或日记详情模态框时
- **THEN** 日记展示处的“写于：”时间显示为 log.incident_date 所对应的时间
- **AND** 列表页中的日记排序与其显示的时间完全相符

#### Scenario: Web 详情音频展示正常
- **WHEN** 带有录音的日记在 Web 详情模态框中打开时
- **THEN** 音频组件 `<audio>` 正确无误地展现且可以播放

## ADDED Requirements

### Requirement: 附件文件下载与预览接口 (Web & Service)
服务端的多媒体附件下载 API `/api/attachments/download/{uuid}` 必须（MUST）提供可选的下载控制参数 `download: bool`（默认值为 False）。当 `download` 为 True 时，API 响应头带上 `filename` 参数并标记为 `attachment` 以强制触发文件下载；当 `download` 为 False 时，API 响应的 `content_disposition_type` 必须（MUST）设为 `inline` 且不携带 `filename` 参数，以便图片在新标签页中可被直接内联渲染放大显示，同时有利于音视频进行内联流畅流式播送。

#### Scenario: 附件下载与预览状态可切换
- **WHEN** 请求 /api/attachments/download/{uuid}?download=true 时
- **THEN** 接口返回 Content-Disposition: attachment 触发下载
- **WHEN** 请求 /api/attachments/download/{uuid}?download=false 或不传参数时
- **THEN** 接口返回 Content-Disposition: inline 且没有 filename 响应头，直接在浏览器中预览
