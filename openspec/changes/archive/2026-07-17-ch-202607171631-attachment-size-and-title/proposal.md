## Why

在多媒体日记编辑时，用户可以为附件录入备注（title 属性），但在查看日记详情时，Web 端 and Android 端既没有展示附件的备注信息，也没有展示附件的文件大小（KB/MB）。这降低了记忆多媒体回顾时的信息丰富度和体验。

为了优化多媒体日记的回顾体验，我们需要在双端（Web / Android）的日记详情预览界面，将附件的“备注”和“文件大小”优雅地展现给用户。

## What Changes

- **后端数据持久化与接口修改**：在后端 `Attachment` 实体中增加 `title`（备注）字段，接口 `/api/attachments/upload` 及 `/api/attachments/check-md5` 支持接收与克隆该字段。同步拉取日志接口返回的附件列表中也应包含 `title` 字段。
- **Web 端详情显示**：优化 Web 端日记详情页，在多媒体附件的标题处动态显示“备注”和“文件大小”（如 `📷 图片印记 - "秘密基地" (2.3 MB)：`）。
- **Android 端详情显示**：
  - 图片/视频：在其三列缩略图网格项目的顶部或右下角以半透明标签叠加展示其大小；在缩略图预览/Dialog大图视频播放中，展示附件的备注信息。
  - 音频：在其播放按钮的文本中，格式化显示其大小与备注（如 `▶ 播放录音留言: "留言备注" (120.5 KB)`）。
- **Android 同步逻辑**：在 Android 端的 `SyncManager` 中，将本地 `title` 通过秒传和常规上传接口上传到服务器，并从服务器拉取 `title` 元数据。

## Capabilities

### New Capabilities
- 无

### Modified Capabilities
- `dino-backend`: 后端附件持久化和传输接口需要支持 `title` 备注字段。

## Impact

- 后端数据库 `attachments` 表物理表结构（自动添加 `title` 列）。
- 后端附件上传接口 `/api/attachments/upload`、`/api/attachments/check-md5`、数据传输 DTO `AttachmentResponse`。
- Web 端的日记详情渲染 JS [diary_detail.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary_detail.js)。
- Android 端网络层 [DinoApiService.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/network/DinoApiService.kt)、数据同步层 [SyncManager.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/sync/SyncManager.kt)、日记详情页 [LogDetailScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogDetailScreen.kt)。
