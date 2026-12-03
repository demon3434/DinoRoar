# 实施任务清单：重构画布批量导入弹出层 UI 交互与细粒度勾选体系

- [x] 1. 后端接口与服务层支持细粒度套件选择 <!-- id: 1-backend-selective-import -->
  - [x] 1.1 更新 `backend/app/routers/canvases.py` 中的 `CanvasImportConfirmRequest` 数据模型，新增 `selected_sets_map: Optional[Dict[str, List[str]]] = None` 字段 <!-- id: 1.1-pydantic-model -->
  - [x] 1.2 更新 `backend/app/services/canvases/import_export.py` 中的 `confirm_import_canvases` 函数，实现根据 `selected_sets_map` 过滤套件及跳过未选中系列逻辑 <!-- id: 1.2-service-filter -->
  - [x] 1.3 确保落库的套件与实例均正确执行 `db.flush()` 并同步写入 `ShopItem` 商城统一商品表 <!-- id: 1.3-flush-and-shop-sync -->

- [x] 2. 前端画布导入确认弹窗重构 <!-- id: 2-frontend-import-modal-redesign -->
  - [x] 2.1 更新 `CanvasListView.vue` 的导入状态机，增加 `selectedSetsMap`、手风琴折叠状态 `isExpanded`、卡片长宽比状态 `activeRatio` 以及全选/反选联动计算属性 <!-- id: 2.1-state-machine -->
  - [x] 2.2 重构画布导入模态框模板：实现大尺寸容器、多系列手风琴折叠卡片面板、5 列响应式网格布局 <!-- id: 2.2-accordion-grid-template -->
  - [x] 2.3 移植/复用单个画布卡片微交互：左上角勾选框、右上角比例标、缩略图点击唤起全屏 Lightbox 大图预览、底部 4 比例胶囊切换按钮与价格信息条 <!-- id: 2.3-card-micro-interactions -->
  - [x] 2.4 完善防拖拽误触（`mousedown` + `click`）与 ESC 键分层关闭守卫 <!-- id: 2.4-modal-guards -->

- [x] 3. 构建、部署与双端验证 <!-- id: 3-build-and-deploy -->
  - [x] 3.1 本地执行 `npm run build` 并将前端产物同步至 `backend/app/static/dist/` <!-- id: 3.1-frontend-build -->
  - [x] 3.2 部署更新至 `192.168.7.186` 测试服务器并重启容器 <!-- id: 3.2-deploy-to-186 -->
  - [x] 3.3 验证多系列 Zip 导入、手风琴展开折叠、4 比例无缝切换、缩略图 Lightbox 放大预览及部分勾选导入落库功能 <!-- id: 3.3-verification -->
