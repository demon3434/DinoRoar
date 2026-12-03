## Why

当前系统的日记在 Android 和 Web 双端的列表中存在三个影响体验的 Bug：
1. **排序与显示时间不一致（双端）**：日记卡片和详情页上显示的“写于”标签错误地渲染了创建时间 `createdAt`，但列表排序实际上是按照发生时间 `incidentDate` 降序排列。当编辑旧日记或同步出现时间差时，这会导致日记虽然写于过去，但在界面上却被显示为最新时间，在列表中又被排在后面的错乱情况。
2. **Web 端详情页音频缺失**：渲染音频时，span 标签的 style 属性存在未闭合双引号的低级语法错误，阻断了 `<audio>` 播放器的正确解析和渲染。
3. **Web 端图片附件点击触发下载而非预览**：后端 `/api/attachments/download/{uuid}` 接口默认强制在 Response Header 中加上 `Content-Disposition: attachment` 头，使得在 Web 端点击附件图片时只能下载，无法内联放大预览。

为了解决这些问题，我们需要对界面上的时间绑定和后端媒体文件传输协议进行修复升级。

## What Changes

* **双端渲染日期修复**：将 Android 端 `MainScreen`、`LogDetailScreen` 和 Web 端 `dashboard.js` 中日记卡片与详情的“写于”时间展示源，由 `createdAt` 全部修改为真正的发生时间 `incidentDate`（Web 端为 `incident_date`）。
* **Web 端音频组件修复**：修复 `dashboard.js` 中音频渲染 span 的 style 引号闭合语法错误。
* **服务端下载 API 升级**：为 `/api/attachments/download/{uuid}` API 添加 `download: bool = False` 参数，仅在 `download=True` 时加上附件下载头，默认返回 `inline` 以支持网页中图片的直接内联预览和音视频的流畅流式播放。

## Capabilities

### New Capabilities
无

### Modified Capabilities
- `dino-android`: 修复日记列表与详情页中“写于”时间的渲染绑定，由物理创建时间纠正为事件发生时间 `incidentDate`。
- `dino-backend`: 纠正 Web 界面日记“写于”时间的渲染绑定为 `incident_date`；修复音频渲染语法错；升级媒体文件下载 API 支持 inline 预览。

## Impact

* **影响文件**：
  * `app/src/main/java/com/example/dinoroar/ui/main/MainScreen.kt`
  * `app/src/main/java/com/example/dinoroar/ui/diary/LogDetailScreen.kt`
  * `backend/app/static/js/dashboard.js`
  * `backend/app/routers/attachments.py`
