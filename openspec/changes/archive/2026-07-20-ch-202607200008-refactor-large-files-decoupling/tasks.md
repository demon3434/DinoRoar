## 1. 后端服务层（Python Routers）解耦拆分

- [x] 1.1 提取 `logs.py` 中的 `extract_high_frequency_words` 到新服务层 `services/analytics_service.py`
- [x] 1.2 将 `logs.py` 里的图表统计聚合接口逻辑转移到 `services/log_service.py` 对应的 Service 函数中
- [x] 1.3 将 `sync_logs` 中的自愈落库逻辑下沉至 `services/log_service.py` 的同步子服务
- [x] 1.4 启动后端本地服务进行 REST APIs 的参数输入与返回集成验证，确保 logs.py < 500 行且接口运行正常

## 2. 网页端静态资源（HTML/CSS/JS）动静分离与模块重构

- [x] 2.1 剥离 `admin_base.html`、`admin_users.html` 与 `admin_stickers.html` 内联的 `<style>` 样式到独立 CSS 文件
- [x] 2.2 剥离 HTML 内联的 `<script>` 脚本，迁移到各自的 js 静态资源文件中
- [x] 2.3 将 `overview.js` 中复杂的 SVG 图表路径计算抽取至独立模块 `mood-jar.js`, `galaxy-map.js`, `balloon-charts.js` 与 `word-cloud.js`
- [x] 2.4 将 `kanban.js` 中的 HTML5 拖放事件与卡片排序处理独立至 `kanban-drag-drop.js`，弹窗管理抽离至 `kanban-modals.js`
- [x] 2.5 启动前端服务，结合浏览器 Console 控制台验证所有 Web 管理后台页面的渲染与 JS 模块逻辑，确保原 JS 文件 < 500 行

## 3. Android端 数据架构与后台同步层（Data/Sync）拆分

- [x] 3.1 拆解 `SyncManager.kt` 同步阶段为 `RelationshipSyncer.kt`、`DiaryLogSyncer.kt`、`AttachmentFileSyncer.kt` 及 `StickerAssetSyncer.kt`
- [x] 3.2 在 `SyncManager.kt` 中引入统一的异常捕获与阶段控制分发，精简主同步逻辑行数
- [x] 3.3 将 `MediaCompressor.kt` 外部的通用工具方法（如图片压缩和 MD5 散列计算）转移到 `FileUtils.kt` 或专门工具类中
- [x] 3.4 编译 Android Data 层，测试本地数据库同步自愈，确保其行数限制与逻辑严密性

## 4. Android端 界面与 UI 组件（UI/Screens）拆分解耦

- [x] 4.1 重构 `LogCreateScreen.kt`，抽离手账贴纸拖拽 Canvas 为独立组件 `StickerEditorCanvas`，控制最多 6 张的上限校验
- [x] 4.2 抽离 `LogCreateScreen.kt` 的多媒体拍摄/重命名控制模块 `MediaAttachmentSection` 和 `MoodSelectorDrawer`
- [x] 4.3 剥离 `DiaryLogCard.kt` 中的 `ConflictResolutionDialog` 冲突合并整理对话框，使其与日志卡片彻底解耦
- [x] 4.4 重构 `LogDetailScreen.kt`，提取贴纸展示 Canvas `StickerViewer` 与多媒体播放器 Overlay 弹窗 `ExoPlayerVideoDialog` 等组件
- [x] 4.5 将 `SettingsScreen.kt` 的子设置页（密码解锁、主题、服务器配置）解耦为独立 Composable 并抽取到 separate 文件中
- [x] 4.6 抽取 `StickerExchangeActivity`、`StickerPickerActivity` 等联动列表和购物车抽屉

## 5. 全链路编译、集成部署与服务器 Release 验证

- [x] 5.1 运行 Android 单元测试，执行 `./gradlew assembleRelease` 确保客户端能够打包混淆并成功生成 Release APK
- [x] 5.2 将重构后的后端服务端与 Web 端静态资源推送到 186 服务器，并执行部署运行
- [ ] 5.3 开启双端全系统功能联调，确保心情恐龙与手账贴纸的添加、保存与多端增量同步直传直收完整闭环



