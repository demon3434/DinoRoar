## 1. 客户端逻辑修改

- [x] 1.1 在 `PersonCategoryManageScreen.kt` 中恢复 `isReorderMode` 全局布尔状态。
- [x] 1.2 在 TopAppBar 中恢复 `SwapVert` 图标的排序切换 IconButton。
- [x] 1.3 在 `LazyColumn` 上方恢复全局排序开启提示 Banner 气泡。
- [x] 1.4 改造 `CategorySection` 头部动作区域，在常规态下恢复平铺 `➕`/编辑/删除，在排序态下恢复平铺 `🔼`/`🔽` 分类移位图标。
- [x] 1.5 传入全局 `isReorderMode` 到 `CategorySection`，当排序态开启时，所有分类下关系人右侧平铺展示 `▲`/`▼` 移位图标。

## 2. 验证与归档

- [x] 2.1 编译并验证逻辑。
- [x] 2.2 测试全局排序切换，验证分类位移和人物位移功能恢复，数据正常落库与同步。
- [x] 2.3 通过 `openspec` 验证并归档。
