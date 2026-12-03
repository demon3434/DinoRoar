## Why

我们已确定每个人物（除了临时路人外）都必须属于某个具体的分类。现有的设计允许人物处于“未分类”状态已过时，且在 Web 端看板、拖拽移动以及 Android 端选择筛选等场景中存在数据隐形与泄露的 Bug。本变更旨在重构关系人管理及分类机制，全面消除“未分类”（unclassified / category_uuid = null）相关的逻辑缺陷。

## What Changes

- **关系人分类必选强化**：新增及编辑正式关系人时，强制必须选择一个活跃的分类。如果用户尚未创建分类，则拦截并提示其先创建分类。
- **防止拖拽降级为未分类**：Web 端拖拽正式关系人卡片时，禁止将其拖拽入“一次性临时路人”列，避免导致人物脱离分类分类属性丢失。
- **停用分类关系人逻辑隔离**：停用某分类后，该分类下属的活跃正式人物在日记选择页中将不可见，但在后台与已停用折叠面板中依然完整保留归属。
- **临时转正强制分类**：Android 端及 Web 端在将“临时路人”转正时，增加分类选择必选校验，禁止在没有分类的情况下提交转正。
- **重命名图表及文案中的未分类**：将后端统计与 Android 筛选底栏中的“未分类”文案统一替换为“临时路人”或分类本身，消除“未分类”的文案概念。

## Capabilities

### New Capabilities
<!-- 无新增宏观功能，主要是优化已有功能 -->

### Modified Capabilities
- `person-management`: 重构人物管理和分组停用的约束规则，停用某分类时其下属人物在日记选择页不可见，且正式人物必须指定分类。

## Impact

- **Web 前端**：影响 `persons-modals.js`、`persons-drag-drop.js`、`persons-board.js`。
- **Android 前端**：影响 `PersonSelectScreen.kt`、`PersonEditScreen.kt`、`LogDetailScreen.kt`、`FilterBottomSheet.kt`。
- **后端服务**：影响 `log_service.py` 统计接口及 `schemas.py` 字段校验。
