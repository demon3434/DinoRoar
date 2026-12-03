# Tasks

## 1. 主屏顶部主栏高度收紧与快捷清除

- [x] 1.1 修改 MainScreen.kt 中日记列表顶部的 OutlinedTextField 及筛选按钮的高度限制为紧凑的 46.dp
- [x] 1.2 在筛选按钮右侧添加红色高亮的 ✕ 快捷清除按钮，有任何筛选条件生效时显现，点击一键清除所有过滤条件

## 2. 外置已选条件 Chip 摘要条

- [x] 2.1 在联合主栏下方，动态渲染一排可滑动的 FilterChip 条件摘要
- [x] 2.2 人物 Chip 采用 DinoColorPalette 对应颜色的高亮背景色与文字渲染，点击 ✕ 可直接在主页取消单项过滤

## 3. 阻断弹窗手势下滑误触关闭

- [x] 3.1 在 ModalBottomSheet 的 sheetState 中通过 confirmValueChange 拦截下滑手势，确保用户只能通过点击 ✕ 确认或关闭，防止误触

## 4. 人物筛选从单选重构为多选

- [x] 4.1 全局状态 selectedFilterPersonUuid 重构为 Set<String> 类型的 selectedFilterPersonUuids
- [x] 4.2 暂存状态 tempFilterPersonUuid 重构为 Set<String> 类型的 tempFilterPersonUuids
- [x] 4.3 修正 filteredLogs 过滤判断，使其支持多选关联人物匹配

## 5. 弹窗内交互组件精细化

- [x] 5.1 移除弹窗内本地人物检索 OutlinedTextField 的固定高度限制，修复提示词截断遮挡问题
- [x] 5.2 弹窗内各分类折叠人物 Chip，完全套用其 colorTag 进行对应恐龙配色的多彩渲染

## 6. 验证与回归

- [x] 6.1 运行 Kotlin 编译，确认无语法及构建错误
- [x] 6.2 运行 Release 打包，验证 R8 优化无误
