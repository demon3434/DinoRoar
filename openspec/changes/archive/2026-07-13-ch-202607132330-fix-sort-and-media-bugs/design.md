## Context

当前系统的日记在 Android 和 Web 双端的列表中存在三个影响体验的 Bug：
1. **排序与显示时间不一致（双端）**：日记卡片和详情页上显示的“写于”标签错误地渲染了创建时间 `createdAt`，但列表排序实际上是按照发生时间 `incidentDate` 降序排列。
2. **Web 端详情页音频缺失**：渲染音频时，span 标签的 style 属性存在未闭合双引号的低级语法错误。
3. **Web 端图片附件点击触发下载而非预览**：后端 `/api/attachments/download/{uuid}` 接口默认强制加上了 `Content-Disposition: attachment` 头。

## Goals / Non-Goals

**Goals:**
* 将双端（Android卡片、Android详情、Web卡片）渲染“写于”日期改绑为 `incidentDate` / `incident_date`。
* 修复 Web 端的音频渲染语法错误，确保 `<audio>` 播放器无损展现。
* 升级服务端附件下载 API 以支持预览模式（`inline`）和下载模式（`attachment`）。

**Non-Goals:**
* 改变数据库中已存日志的 `createdAt` 和 `incidentDate` 物理值。
* 重构整个多媒体的上传与网络下载框架。

## Decisions

### 决策 1：统一单事实源为发生时间（incidentDate）
* **决策**：将 UI 上的“写于：”统一绑定为 `incidentDate`（Web端为 `incident_date`），替代原先错绑的 `createdAt`。
* **rationale**：`incidentDate` 代表“事件写盘发生/撰写的日期”，而且后端的 SQL 查询和 Room 内部的 LiveData/Flow 查询均是通过 `ORDER BY incidentDate DESC` 进行排序。只有展示字段与排序字段完全统一，才能消除“编辑/同步后排序位置错位”的疑惑。

### 决策 2：FastAPI FileResponse 预览优化
* **决策**：在 `/api/attachments/download/{uuid}` API 中加入可选 Query 参数 `download: bool = False`。如果 `download` 为 `True`，则返回带 `filename` 参数的 `attachment` 响应，强制下载；否则，将 `content_disposition_type` 设置为 `inline` 且不传 `filename` 参数。
* **rationale**：对于图片附件，在新标签页中 `inline` 响应能让浏览器直接原生解码并放大预览；同时对于音频和视频，内联的流式传输也是在浏览器原生播放器中无阻播放的最佳标准实践。

## Risks / Trade-offs

* **[Risk] 旧有日记因 `incidentDate` 与 `createdAt` 不同步可能在改动后产生显示日期的变化**
  * **Mitigation**：由于这正符合用户真实的日记发生物理时序排序，即使对于旧有冲突数据展现出其原本的 `incidentDate` 也是预期和正确的，无需额外迁移旧数据。
