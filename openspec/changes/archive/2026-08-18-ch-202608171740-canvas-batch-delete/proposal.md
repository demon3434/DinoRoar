# 变更提案：画布列表弹出层支持卡片批量勾选与批量删除（参考贴纸设计）

## 1. 业务背景与问题阐述

目前管理后台在画布管理页面（`CanvasListView.vue`）中，当管理员打开某个分类系列的详情弹窗（`CanvasDetailModal.vue`）时，所有画布商品套件以 5 列卡片网格形式排布。
目前存在以下操作与体验痛点：
1. **仅支持单套画布逐一删除**：当需要清理或下架某个系列下的多套画布时，管理员必须在每个卡片底部逐个点击垃圾桶图标并逐一确认，操作效率低下；
2. **双端管理交互不一致**：在同系统的“贴纸管理”模块中，贴纸详情弹窗已经支持了完善的“批量删除”模式（包含进入批量模式、全选、高危红色确认按钮、整卡点击勾选、选中发光与防误触）；而画布详情弹窗缺少对标的批量删除能力；
3. **安全防护边界一致性**：系统预设的托底画布（如 `id === 3001`）需具备系统级锁定防误删保护，在批量勾选时同样需要强制置灰与安全过滤。

## 2. 拟定改造范围与解决方案

本次变更将在保持画布卡片现有精致排版的前提下，对标贴纸列表弹出层的交互范式与视觉样式，在画布详情弹层中引入完整的批量删除能力：

1. **Header 操作栏状态机平滑切换**：
   - 常规浏览态：右上角并列展示 `[🗑 批量删除]`（紫色线框 `btn-outline-purple`）与 `[+ 新增画布套件]`；
   - 批量删除态：右上角平滑切换为红色危险主题操作组，包括：红色全选勾选框（`<label><input type="checkbox" /> 全选</label>`）、`[🔥 确认删除 (N)]` 红色实心按钮（实时显示选中计数）以及 `[退出批量删除]` 按钮。
2. **画布卡片（`set-detail-card`）批量勾选交互与样式对齐**：
   - 右上角浮现 20px 红色复选框（`type="checkbox"`，`accent-color: #ef4444`）；
   - 支持**整卡点击直达勾选**（无需精准点击右上角小框）；
   - **选中高亮**：采用与贴纸一致的危险红边框（`border: 2px solid #ef4444`）、柔和微红背景发光（`background: rgba(239, 68, 68, 0.08)`）及红色弥散阴影；
   - **防误触互斥防御**：批量模式下自动禁用卡片 HTML5 拖拽排序（`:draggable="!isBatchDeleteMode"`），并对卡片底部的单项操作栏（✏️/📤/🚫/🗑）和比例切换按钮添加点击阻断与半透明遮蔽；
   - **系统级预设资产保护**：针对系统预设底图（`set.id === 3001`），自动禁用勾选（`disabled`）并在全选时自动排除。
3. **二次危险确认弹窗（ConfirmModal）**：
   - 点击 `🔥 确认删除 (N)` 时，唤起统一的 `ConfirmModal`（严禁原生 `confirm`），提示将同时级联软删除下属的所有尺寸裁剪图片。
4. **后端批量软删除接口实现**：
   - 在 `backend/app/routers/canvases.py` 与 `canvases_service.py` 中新增 `POST /api/canvases/admin/sets/batch-delete` 路由；
   - 接收 `{"set_ids": [1001, 1002, ...]}`，在数据库事务内批量软删除画布套件（`CanvasSet.is_deleted = True`）、级联软删除下属所有比例图片（`CanvasInstance.is_deleted = True`）以及级联下架商城商品（`ShopItem.is_deleted = True, is_active = False`），并跳过 `3001`。

## 3. 影响评估与兼容性

- **前端影响**：修改 `frontend/src/views/canvases/components/CanvasDetailModal.vue` 及 `frontend/src/styles/main.css`，不破坏既有卡片布局与响应式展示；
- **后端影响**：在 `backend/app/routers/canvases.py` 和 `backend/app/services/canvases_service.py` 中新增批量接口，原有单套删除接口完全保持不变；
- **规范遵循**：严格遵循中文字符规范、Modal 弹窗防拖拽误触（`mousedown` + `click`）与 ESC 键分层关闭约定。
