# Tasks

## 1. Android 客户端修复

- [x] 1.1 修改 MainScreen.kt 中日记列表卡片的显示日期，由 log.createdAt 改为 log.incidentDate
- [x] 1.2 修改 LogDetailScreen.kt 中日记详情的显示日期，由 log.createdAt 改为 log.incidentDate

## 2. 服务端与 Web 端修复

- [x] 2.1 修改 dashboard.js 中日记卡片与详情模态框的日期，由 log.created_at 改为 log.incident_date
- [x] 2.2 修复 dashboard.js 中的音频渲染 span style 的未闭合双引号语法错误
- [x] 2.3 升级 attachments.py 下载接口，增加 download 参数，支持 inline/attachment 状态切换

## 3. 功能验证

- [x] 3.1 运行 Android 编译无误
- [x] 3.2 运行功能测试验证排序、音频展现和图片预览功能正常
