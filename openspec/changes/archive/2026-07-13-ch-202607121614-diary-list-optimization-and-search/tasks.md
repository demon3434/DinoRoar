## 1. 数据库与数据模型适配

- [x] 1.1 修改 Android 端 `LogEntity.kt`，为日志实体添加可选的 `title: String? = null` 属性
- [x] 1.2 在 Android 端 `DinoDatabase.kt` 中编写并配置数据库版本升级迁移（如 `MIGRATION_1_2`）以添加 `title` 字段
- [x] 1.3 修改 Android 端 `Daos.kt` 中的 `LogDao` 查询接口，确保插入与查询支持 `title` 字段
- [x] 1.4 修改 Android 端 `DataRepository.kt`，在保存和更新日志方法中增加 `title` 字段处理
- [x] 1.5 修改后端 `models.py` 日志表，新增 `title` 字段，并运行迁移语句生成对应的数据库字段

## 2. 后端同步 API 升级

- [x] 2.1 升级后端 FastAPI 的 Pydantic 数据同步传输协议类，使接口请求及响应支持可选的 `title` 字段
- [x] 2.2 升级后端的日志同步合并处理器（`/api/logs/sync`），使在做日志 LWW 合并时能够妥善比对并存取 `title`
- [x] 2.3 在后端同步处理中增加针对旧数据的兼容单元测试，确保无标题旧日志安全同步

## 3. Android 导航过渡与日记详情页实现

- [x] 3.1 在 `Navigation.kt` 及 `NavigationKeys.kt` 中声明独立的“日记详情预览页”路由
- [x] 3.2 编写 `LogDetailScreen.kt` 组件，提供沉浸式展示：大字标题、完整日记正文、高清大图大视频、语音播放组件、关联人物标签，以及完整“我的悄悄话”和精细化时间戳
- [x] 3.3 为 `LogDetailScreen` 的页面导航注册平滑滑入、滑出（Slide 左右水平切换）的进退场动效，确保手势或点击返回时当前页向右滑出

## 4. 日记编辑端标题录入逻辑

- [x] 4.1 修改 `LogCreateScreen.kt`，在编辑器首行添加单行“给记忆起个标题吧（选填）”输入控件，并绑定其状态
- [x] 4.2 完善日记保存与暂存逻辑，若用户未录入标题，自动截取正文第一行或前 15 个字作为缺省标题存盘

## 5. 日记列表页轻量化及联合搜索多维过滤

- [x] 5.1 压缩 `MainScreen.kt` 的 `DiaryLogCard` 高度，对 `content` 设置 `maxLines = 3, overflow = TextOverflow.Ellipsis` 截断全文
- [x] 5.2 精简 `DiaryLogCard` 中的附件展示，限制只显示 1 行紧凑的小图网格及多图计数指示，卡片不直接渲染视频播放器和音频播放条
- [x] 5.3 在 `MainScreen.kt` 顶部引入 SearchBar 并集成 Flow 的 `debounce(300)` 实现标题加正文的模糊关键字检索
- [x] 5.4 扩展列表筛选功能，增加心情恐龙多选过滤组件和月份时间归档筛选组件

## 6. 本地多媒体文件存储优化与动态拉取

- [x] 6.1 在设置页面 `SettingsScreen` 或者是附件管理中增加“优化手机存储空间”控制开关及手动清理按钮
- [x] 6.2 实现附件物理文件清理逻辑：清除已同步（`isSynced = true` 且 `remoteUrl != null`）的本地大文件，将本地路径 `localFilePath` 置为空
- [x] 6.3 在 `LogDetailScreen.kt` 加载多媒体时，如果 `localFilePath == null` 且有网，则后台异步下载附件至缓存目录并即时渲染，若无网则展示灰色占位状态与重试按钮

## 7. Web 端后端分页与筛选展示

- [x] 7.1 在后端 `main.py` 或日志路由中添加分页查询接口 `GET /api/logs/list`，支持查询过滤参数
- [x] 7.2 重构 `dashboard.html`，在筛选栏添加关键字、心情和日期过滤的输入控件并加入防抖事件监听
- [x] 7.3 在 `dashboard.html` 的 JavaScript 脚本中，实现基于 `page` 和过滤参数向 `/api/logs/list` 获取数据的请求逻辑，并渲染对应的翻页控制组件
- [x] 7.4 重构 `dashboard.html` 中的日记列表卡片渲染，实现正文 100 字截断展示，隐藏悄悄话和附件多媒体大图/播放器，仅展示媒体元数据概览
- [x] 7.5 在 `dashboard.html` 中实现日记详情模态框（Modal）样式与弹出逻辑，在模态框内展示日记完整文本及多媒体播放/大图
