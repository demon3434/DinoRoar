# 实施任务清单：画布列表弹出层卡片批量勾选与批量删除

- [x] 1. 后端批量删除接口与服务层开发 <!-- id: 1-backend-batch-delete -->
  - [x] 1.1 在 `backend/app/routers/canvases.py` 中增加 `CanvasSetBatchDeleteRequest` 模型及 `POST /api/canvases/admin/sets/batch-delete` 路由 <!-- id: 1.1-pydantic-and-route -->
  - [x] 1.2 在 `backend/app/services/canvases_service.py` 中实现 `batch_delete_canvas_sets` 函数，批量软删除 `CanvasSet` 与 `CanvasInstance`，级联更新 `ShopItem`，并过滤 `3001` 保留资产 <!-- id: 1.2-service-batch-delete -->
  - [x] 1.3 编写或执行测试验证接口安全性与返回格式 <!-- id: 1.3-backend-verification -->

- [x] 2. 前端画布详情弹层交互与样式重构 <!-- id: 2-frontend-canvas-detail-modal -->
  - [x] 2.1 在 `CanvasDetailModal.vue` 中增加批量删除模式状态 `isBatchDeleteMode`、选中套件 ID 数组 `selectedDeleteSetIds`、二次确认弹窗控制以及状态重置监听 <!-- id: 2.1-state-management -->
  - [x] 2.2 在 `CanvasDetailModal.vue` 的 Header 中增加批量模式切换栏（全选 Checkbox、确认删除按钮、退出批量按钮） <!-- id: 2.2-modal-header-toolbar -->
  - [x] 2.3 在 `CanvasDetailModal.vue` 的卡片中增加 `.set-batch-checkbox`、点击卡片切换选中逻辑、禁用拖拽与互斥禁用单项按钮控制，并对 `id === 3001` 进行锁定防御 <!-- id: 2.3-card-selection-and-guard -->
  - [x] 2.4 在 `frontend/src/styles/main.css` 中补充 `.set-detail-card.batch-delete-active`、`.set-detail-card.batch-delete-selected`、`.set-batch-checkbox` 等样式（与贴纸列表 100% 对齐） <!-- id: 2.4-css-styles-alignment -->
  - [x] 2.5 集成 `ConfirmModal` 二次确认弹层，点击“🔥 确认删除”后弹出危险提示，确认后发起 API 请求并触发数据刷新 <!-- id: 2.5-confirm-modal-integration -->

- [x] 3. 构建、部署与双端验证 <!-- id: 3-build-and-deploy -->
  - [x] 3.1 本地执行 `npm run build` 并将前端产物输出至 `backend/app/static/dist/` <!-- id: 3.1-frontend-build -->
  - [x] 3.2 验证批量勾选、全选/反选、3001 锁定保护、批量删除成功后的级联软删除及列表实时刷新 <!-- id: 3.2-verification -->
