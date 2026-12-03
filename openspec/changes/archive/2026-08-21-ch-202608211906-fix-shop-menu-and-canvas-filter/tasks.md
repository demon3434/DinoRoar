# Tasks: 商城菜单页面靠顶排版与画布商城停用过滤

## 阶段一：手账商城菜单页面排版与元素精简

- [x] 1.1 改造 `HandcraftShopMenuScreen.kt`
  - 移除“🛍️ 欢迎光临手账商城”标题及副标题 Text 元素
  - 将根容器 `Column` 的 `verticalArrangement` 改为 `Arrangement.Top`
  - 添加合适的顶部间距（`Spacer(modifier = Modifier.height(16.dp))`）并优化 Banner 与各卡片之间的间距

---

## 阶段二：画布商城停用商品过滤与同步缓存修复

- [x] 2.1 改造 `CanvasExchangeScreen.kt` 网络同步逻辑
  - 在配置同步时，写入前先执行 `canvasSeriesDao.deleteAll()`、`canvasSetDao.deleteAll()`、`canvasInstanceDao.deleteAll()`
  - 确保全量覆盖，消除本地孤儿脏数据
- [x] 2.2 改造 `CanvasExchangeScreen.kt` UI 渲染层过滤
  - 优化 `visibleSeriesList`：过滤掉下属无有效套件的系列分类
  - 优化 `setsInSeries`：严格校验 `isActive && !isDeleted` 且必须包含有效 `instances`
  - 确保“未拥有”筛选模式与普通模式下均能准确过滤停用画布

---

## 阶段三：编译验证与代码规范核查

- [x] 3.1 运行 Android 编译构建验证（`./gradlew assembleRelease`），确保 100% 编译通过并生成 Release APK
- [x] 3.2 检查各 Kotlin 文件行数与规范要求（单文件均控制在 500 行以内）
- [x] 3.3 验证日志与备查表一致性（本次无新增/删除调试日志）
