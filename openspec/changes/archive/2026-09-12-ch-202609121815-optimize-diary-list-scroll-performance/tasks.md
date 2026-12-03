## 1. ViewModel 数据预聚合与辅助工具优化

- [x] 1.1 在 `MainScreenViewModel.kt` 中新增 `logAttachmentsMap` 状态流，将所有未删除附件按 `logUuid` 进行分组映射，验证在 ViewModel 层面提供 O(1) 附件检索
- [x] 1.2 在 `MainScreenViewModel.kt` 中暴露解析好的贴纸配置字典 `stickerConfigMap` 与服务器基准 URL，避免 UI 重复读取 Prefs
- [x] 1.3 在 `DinoHelper.kt` 中实现静态的 `getDinoResourceByLegacyKey` 映射函数，彻底替代 `context.resources.getIdentifier` 反射，验证各恐龙 legacyKey 返回正确 Drawable ID

## 2. 日记列表组件（DiaryListTab）虚拟化与移除伪分页

- [x] 2.1 在 `DiaryListTab.kt` 中移除 `pageSize`、截断切片及底部自动扩容的 `CircularProgressIndicator`，由 `LazyColumn` 原生虚拟化接管列表
- [x] 2.2 在 `DiaryListTab.kt` 的 `items` 调用中指定 `key = { it.log.uuid }`，确保列表项具有稳定的复用标识
- [x] 2.3 移除 `DiaryListTab.kt` 列表项内的 `LaunchedEffect(log.uuid)` 数据库查询协程，改用外部传入的 `logAttachmentsMap` 直接取值

## 3. 日记卡片组件（DiaryLogCard）轻量化与去重构

- [x] 3.1 改造 `DiaryLogCard.kt` 签名，移除其内部的 `SecurePrefs` 构造及字符串 `split` 缓存解析，改为直接接收预聚合的贴纸配置 Map
- [x] 3.2 使用 `DinoHelper` 的静态查找方法替代 `context.resources.getIdentifier` 反射逻辑
- [x] 3.3 将卡片内部贴纸展示的 `LazyRow` 替换为标准 `Row`，降低嵌套懒布局容器的组合与测量开销
- [x] 3.4 将贴纸匹配正则表达式提升为静态常量，避免在每次重组时重复调用 `Pattern.compile`

## 4. 页面串联与整机验证

- [x] 4.1 在 `MainScreen.kt` 中将 ViewModel 的 `logAttachmentsMap` 及贴纸配置对接传递至 `DiaryListTab`，完成参数链路闭环
- [x] 4.2 编译构建项目，验证代码无编译错误，并在日记列表页快速向下滑动，确认无丢帧、无卡顿及无尺寸抖动
