## 1. 客户端交互逻辑修改

- [x] 1.1 在 `PersonCategoryManageScreen.kt` 中清除顶栏的全局 `isReorderMode` 排序开关。
- [x] 1.2 在 `PersonCategoryManageScreen` 中定义局部激活状态 `reorderingCategoryUuid: String?`。
- [x] 1.3 升级 `CategorySection`，当该卡片未处于排序态时，在标题栏右侧展示 `↕` 排序按钮，点击后将 `reorderingCategoryUuid` 设为该分类的 UUID。
- [x] 1.4 当卡片处于排序态时，标题栏隐藏 `➕`、`编辑`、`删除`，显示成打勾 `✓` 按钮，点击即可退出排序。
- [x] 1.5 传入 `isReorderMode = (reorderingCategoryUuid == category.uuid)` 到 `CategorySection`，使其仅在对应分类卡片下展示关系人的 `▲`/`▼` 调整键。

## 2. 验证与归档

- [x] 2.1 编译并验证逻辑。
- [x] 2.2 在实机测试并确认各个分类内部人物可以局部排序，排序后正常被日记引用且云端成功同步。
- [x] 2.3 通过 `openspec` 验证并归档变更。
