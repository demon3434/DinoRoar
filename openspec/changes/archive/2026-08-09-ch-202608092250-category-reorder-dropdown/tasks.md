## 1. 客户端逻辑修改

- [x] 1.1 在 `PersonCategoryManageScreen.kt` 的 `CategorySection` 中声明 `showMenu` 状态。
- [x] 1.2 改造 `CategorySection` 右上角操作区，在非排序态下将平铺的按钮隐藏，替换为 `➕` 按钮和 `⋮` (MoreVert) 按钮。
- [x] 1.3 在 `⋮` 按钮下声明 `DropdownMenu`，填充“重命名分类”、“停用分类”、“上移分类”、“下移分类”和“调整人物顺序”五个菜单项。
- [x] 1.4 各菜单项关联相应的 `onEditCategory`、`onDeleteCategory`、`onMoveCategoryUp`、`onMoveCategoryDown` 和 `onToggleReorderMode` 事件。

## 2. 验证与归档

- [x] 2.1 编译并验证逻辑。
- [x] 2.2 测试分类的上移下移和局部人员排序，验证数据库正常更新且云端成功同步。
- [x] 2.3 通过 `openspec` 验证并归档。
