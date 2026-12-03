## Context

在目前的系统中，Android 端本地有为附件（图片、音频、视频）输入备注的交互，但是：
1. 后端数据库 `attachments` 表中没有 `title` 列，不支持备注的持久化。
2. 后端相关的 DTO（`AttachmentResponse`）以及上传/秒传接口均未包含 `title` 字段，导致双端同步时备注数据丢失。
3. 双端的日记详情页在渲染多媒体附件时，均未展示文件的大小（已存在于数据库，但未展示）与备注信息。

## Goals / Non-Goals

**Goals:**
- 后端附件模型、DTO、上传与秒传接口全面打通 `title` 备注字段的保存与传输。
- 后端启动时自动为 SQLite 物理表添加 `title` 列（免去手动 Alembic 迁移）。
- Web 端详情展示附件的大小（格式化为 KB/MB）及备注内容。
- Android 端网络层及同步逻辑打通 `title` 字段的双向同步。
- Android 端详情展示附件的大小的备注：
  - 图片/视频：在其三列网格的 Box 右下角叠加半透明小标签显示大小；在有备注时，在网格顶部叠加半透明备注条。
  - 音频：在其大按钮文本中动态加入大小和备注。
  - 大图预览 Dialog / 视频播放 Dialog：在弹窗中底部显示清晰的备注。

**Non-Goals:**
- 不涉及除日记详情外的其它页面（如日记列表卡片）的大布局改造，仅对详情做增强展示。

## Decisions

### 1. 后端表结构原地热升级
为了避免繁琐的 Alembic 物理表变更以及客户端版本差异导致的脏数据问题：
- 我们将在后端的 [main.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/main.py) 的 `startup` 迁移逻辑处，自动注入判断逻辑。如果 `attachments` 表缺少 `title` 列，则直接通过 SQL 执行 `ALTER TABLE attachments ADD COLUMN title VARCHAR`，实现原地热升级。
- API 接收参数设为可选（`Form(None)`），保证向下兼容性。

### 2. Android 端三列网格 UI 叠加设计（WOW 级视觉）
由于 Android 端详情页以三列 `Row` 重复排布多媒体预览图，如果在图片/视频网格下方硬塞文本，会导致高度不一引起排版错乱。
- **决定**：
  - **大小标签**：叠加在缩略图 `Box` 的 `Alignment.BottomEnd`（右下角），半透明黑色背景，霓虹微光文字，展示格式化后的大小（如 `1.2 MB`）。
  - **备注标签**：若有备注，在缩略图 `Box` 的 `Alignment.TopStart`（顶部）叠加一层微型半透明底色长条，展示单行截断的备注文本（如 `秘密基地...`）。
  - **详情弹窗**：在用户点击图片/视频弹出的大图预览 Dialog 及视频播放 Dialog 的底部，渲染完整清晰的备注。

### 3. Android 网络接口与 DTO 增强
- `DinoApiService` 相关的 `AttachmentResponse` 和 `CheckMd5Payload` 均加入 `val title: String? = null`。
- 上传接口 `/upload` 增加 `@Part("title") title: RequestBody?`。
- 同步器 `SyncManager` 在进行秒传和物理上传时，将 Room 本地的 `title` 发送至云端。

## Risks / Trade-offs

- **[Risk]** 旧版本客户端上传附件时没有 `title` 参数，导致接口报错。
  - **[Mitigation]** 后端 FastAPi 接口接收参数使用 `Form(None)` 作为 Optional 字段，避免强制校验。
- **[Risk]** 升级时可能存在字段为空导致 Kotlin 序列化失败。
  - **[Mitigation]** 所有的网络 DTO 均将 `title` 声明为可选属性（默认值为 `null`），确保健壮的解析容错性。
