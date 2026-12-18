# Tasks

## 1. 共享画布比例与缓存版本工具抽离及文档登记

- [x] 1.1 新建 `frontend/src/utils/canvasRatios.ts`（控制在 500 行以内），导出 `STANDARD_CANVAS_RATIOS`、`isValidCanvasInstance`、`findValidCanvasInstance`、`hasValidCanvasRatio`、`resolveEffectiveCanvasRatio`、`getCanvasImageVersionKey` 与 `appendImageVersion`，确认 `npx vue-tsc --noEmit` 类型检查无报错
- [x] 1.2 在 `docs/reusable_modules_guide.md`「一、Frontend（Vue 3 管理端，`frontend/src/`）」及顶部速查表中同步登记 `utils/canvasRatios.ts` 的路径、职责、核心导出符号与使用要点

## 2. 画布详情卡片与详情弹窗美化改造

- [x] 2.1 更新 `frontend/src/views/canvases/components/CanvasDetailModal.vue`（严格控制在 500 行以内）：接入 `resolveEffectiveCanvasRatio` 计算各套件默认及刷新后的有效比例（不再硬编码回退 `'16:9'`），禁止选择缺失比例，并接收 `imageVersionMap` 与 `lastUploadedTarget` 在上传成功后自动将对应套件激活比例切至新传比例
- [x] 2.2 更新 `frontend/src/views/canvases/components/CanvasSetDetailCard.vue`（严格控制在 500 行以内）：
  - 移除红字「未上传该比例」及 4px 小绿点样式（`.has-image::after`）；
  - 比例切换行改为三态胶囊（当前激活高亮、可用描边可点、缺失比例原生 `disabled` + `.is-disabled` 虚线灰显 + 引导补传 `title` 提示）；
  - 预览区实现方案 A（仅在有效预览图且非 `16:9` 比例时渲染同图轻量毛玻璃铺底 `.set-card-preview-backdrop`，前景使用 `object-fit: contain` 完整比例展示并带悬停轻柔放大角标），0 图空套件呈现主题自适应的温和虚线上传占位（点击直接触发 `open-upload`）；
  - 将硬编码色值替换为 `variables.css` / `themes.css` 语义化主题令牌，修正 `:focus-visible` 焦点光晕以适配 16 套亮/暗主题，并接入 `imageVersionMap` + `appendImageVersion` 刷新缩略图与灯箱大图

## 3. 画布管理其余视图比例逻辑统一收口

- [x] 3.1 重构 `frontend/src/views/canvases/components/CanvasImportModal.vue` 与 `frontend/src/views/canvases/components/CanvasImportSeriesAccordion.vue`（各自控制在 500 行以内），移除组件内重复的 `STANDARD_CANVAS_RATIOS` 与 `resolveEffectiveRatio` 定义，统一调用 `@/utils/canvasRatios`
- [x] 3.2 更新 `frontend/src/views/canvases/components/CanvasSeriesCard.vue`（控制在 500 行以内），使用 `resolveEffectiveCanvasRatio` + `findValidCanvasInstance` 提取封面四宫格缩略图（同步补齐过滤 `!is_deleted`）并接入 `imageVersionMap` 保持封面即时更新

## 4. 单图上传裁剪弹窗三项优化与补传闭环

- [x] 4.1 改造 `frontend/src/views/canvases/components/CanvasUploadCropModal.vue`（严格控制在 500 行以内）：
  - 基于 `targetSet.instances`（过滤 `!is_deleted`）在目标比例下拉框动态标注「已上传，将覆盖」或「未上传」，并在打开弹窗时智能定位 `initialRatio` 或当前有效比例；
  - 接收 `imageVersionMap`，计算当前选中比例已上传图片 URL 传给 `CropperDropzone` 的 `:existing-image-url` 与 `:existing-image-tip`，切换目标比例时实时预览已有底图；
  - 为 `:cropper-extra-options` 补充 `viewMode: 1`，限制裁剪选框不越出原图物理边界；
  - 上传成功后 `emit('uploaded', { setId, aspectRatio, uploadedAt })`
- [x] 4.2 更新 `frontend/src/views/canvases/CanvasListView.vue`（严格控制在 500 行以内）：维护 `imageVersionMap` 与 `lastUploadedTarget`，处理 `CanvasUploadCropModal` 的 `uploaded` 事件更新对应比例版本号、调用 `await loadData()` 后自动聚焦最新上传比例，并将 `imageVersionMap` 向下透传给 `CanvasSeriesCard`、`CanvasDetailModal` 与 `CanvasUploadCropModal`

## 5. 全量构建校验与实机验收

- [x] 5.1 在 `frontend/` 目录执行 `npm run build`（含 `vue-tsc -b` 与 `vite build`）确认零报错，并核查全部改动源码文件均不超过 500 行、无硬编码死代码与原生 `alert/confirm/prompt` 调用
- [x] 5.2 通过 `.\venv\Scripts\python.exe deploy_186.py` 部署至 186 测试服并在浏览器实测验证：暗色与亮色主题下的部分比例卡片（毛玻璃铺底 + 原比例 + 虚线灰显无绿点）、0 图新建空套件点击占位上传、上传弹窗旧图预览与 `viewMode: 1` 防越界裁剪，以及补传/覆盖上传后自动切换比例并立即刷新新图

## 6. 实机反馈微调（绿点恢复与系列卡片防遮挡简化）

- [x] 6.1 在 `CanvasSetDetailCard.vue` 中恢复有效长宽比按钮右上角的 `4px` 小绿点（`.has-image::after` 并在 `.active` 态下加微描边防绿主题吞色，缺失比例无绿点且仍呈虚线灰显禁用），保持文件总行数 <= 500 行
- [x] 6.2 优化 `CanvasSeriesCard.vue`：移除右上角铅笔图标、数量角标收紧贴靠左上角并与标题区纵向错开（长标题单行省略）、底部操作栏精简为「启停（禁止/恢复图标）→ 修改（✏️）→ 删除（🗑️）」三图标按钮，保持文件总行数 <= 500 行
- [x] 6.3 同步更新 `proposal.md`、`design.md`、`specs/sticker-background-canvas/spec.md` 与 `openspec validate` 校验，执行 `npm run build` 并部署至 186 测试服验证 HTTP 200

## 7. 全站醒目红色删除图标与贴纸系列卡片同步重构

- [x] 7.1 新建公共组件 `frontend/src/components/common/AssetSeriesActionBar.vue` 并登记 `docs/reusable_modules_guide.md`；在 `frontend/src/styles/assets-manager.css` 收口 `.folder-card` 贴角防遮挡与 `.series-action-bar` 样式并清理 `.rename-trigger` / `.card-capsule-switch*` / `.small-action-btn*` 死样式；在 `frontend/src/styles/buttons.css` 新增 `.btn-outline-danger`
- [x] 7.2 同步重构 `CanvasSeriesCard.vue` 与 `StickerSeriesCard.vue`，统一移除右上角铅笔按钮、对齐左上角数字角标防遮挡并在底部复用 `AssetSeriesActionBar.vue`
- [x] 7.3 将全管理端全部灰淡垃圾桶（`CanvasSetDetailCard.vue`、`CanvasDetailModal.vue`、`StickerDetailModal.vue`、`SttModelsView.vue`、`CheckinStreakEditor.vue`、`PersonListView.vue`）统一替换为醒目红色 `<Trash2 />`，确认 `git grep -n "🗑" frontend/src/` 为空且所有文件 <= 500 行
- [x] 7.4 更新 OpenSpec 文档并通过 `openspec validate` 校验，执行 `.\venv\Scripts\python.exe deploy_186.py` 构建并部署至 186 测试服验收 HTTP 200
