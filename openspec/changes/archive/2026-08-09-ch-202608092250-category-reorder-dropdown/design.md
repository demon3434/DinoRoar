## Context

用户需要调整分类之间的顺序，同时保留之前实现好的局部人员排序，并确保界面保持精简。

## Goals / Non-Goals

**Goals:**
- 提供在各分类卡片上独立移动分类（上移/下移）的能力。
- 保留单卡片局部人员排序功能。
- 在常规态下将分类的繁杂按钮（重命名、停用、位移、人物排序）统一收纳进 `DropdownMenu`，减少视觉噪音。

## Decisions

1. **改造 `CategorySection` 右侧头部动作组**：
   在 `CategorySection` 头部动作区域：
   - 常规态下（`isReorderMode == false`）：
     - 显示 `➕` (快速加人) 按钮。
     - 显示 `⋮` (MoreVert) 图标按钮。点击它控制本地状态 `showMenu = true` 展示下拉菜单。
   - 排序态下（`isReorderMode == true`）：
     - 仅展示 `✓` 图标按钮，点击调用 `onToggleReorderMode` 退出。
2. **定义 DropdownMenu 内容**：
   在 `⋮` 下方声明 `DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false })`：
   - **重命名分类**：`DropdownMenuItem(text = { Text("✏️ 重命名分类") }, onClick = { showMenu = false; onEditCategory() })`
   - **停用分类**：`DropdownMenuItem(text = { Text("🚫 停用分类") }, onClick = { showMenu = false; onDeleteCategory() })`
   - **上移分类**：`DropdownMenuItem(text = { Text("🔼 上移分类") }, enabled = index > 0, onClick = { showMenu = false; onMoveCategoryUp() })`
   - **下移分类**：`DropdownMenuItem(text = { Text("🔽 下移分类") }, enabled = index < totalCategories - 1, onClick = { showMenu = false; onMoveCategoryDown() })`
   - **调整人物顺序**：`DropdownMenuItem(text = { Text("↕️ 调整人物顺序") }, onClick = { showMenu = false; onToggleReorderMode() })`

## Risks / Trade-offs

- **权衡**：使用系统标准的 Material 3 `DropdownMenu` 拥有平滑的弹出过渡和防误触点击拦截，能无缝适应移动端界面。分类的移动按钮在 enabled 不足时会自动置灰（比如最顶部分类的上移菜单项会被置灰），交互安全。
