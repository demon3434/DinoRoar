# Design

## Context

详见 `proposal.md` 的动机部分。当前管理端画布模块在架构与样式上有三处现状约束了方案选型：

1. **主题体系**：管理端支持 6 套暗色 + 10 套亮色共 16 套预设主题，颜色令牌集中定义在 `frontend/src/styles/variables.css` 与 `themes.css`（`--primary`、`--surface-subtle`、`--surface-hover`、`--card-border`、`--accent-border`、`--text-main`、`--text-muted`）。`CanvasSetDetailCard.vue` 当前写死了 `#121824`、`#8b5cf6` 与 `rgba(255, 255, 255, ...)`，在亮色主题下对比度差。
2. **裁剪公共组件**：`CropperDropzone.vue` 已内置 `existingImageUrl` 与 `existingImageTip` 属性（在尚未加载新图片时于灰棋盘格中预览既有图片），但 `CanvasUploadCropModal.vue` 未接入该属性；底层 `useImageCropper.ts` 默认使用 `viewMode: 0` 且将画布裁剪结果导出为 PNG 后交由后端 Pillow 按 `1440px` 宽转 JPEG（`.convert("RGB")`），若选框拖出图片边界会导致透明边变黑边。
3. **文件落盘命名**：后端单图上传接口固定按 `canvases/series_{series_id}/canvas_{set_id}_{ratio_suffix}.jpg` 覆盖落盘，数据库 `image_url` 同名覆盖后 URL 字符串本身不变，浏览器容易命中本地缓存继续展示旧图。

## Goals / Non-Goals

**Goals:**
- 抽离统一的画布长宽比解析与缓存版本拼接工具，消除 5 个管理端组件中的重复逻辑。
- 让管理端画布详情卡片默认展示真实存在的有效长宽比，缺失比例以“虚线灰显 + 禁用态 + 无小绿点”呈现，彻底移除「未上传该比例」红字提示。
- 通过“非 `16:9` 比例采用同图毛玻璃放大铺底 + 前景原比例 `contain` 展示”与主题令牌适配，兼顾 45+ 卡片网格整齐度、构图辨识度与 16 套亮/暗主题视觉一致性。
- 打通“上传弹窗旧图预览 + 状态提示 + `viewMode: 1` 防黑边裁剪 + 上传后自动切比例并破缓存刷新”的补传/覆盖闭环。

**Non-Goals:**
- 不修改后端接口字段、数据库表结构、Pillow 重采样尺寸（宽 `1440px` JPEG `quality=90`）与 ZIP 导入逻辑。
- 不改动孩子端 Web（`canvases.js`）及 Android 客户端代码（二者已支持按有效比例回退展示）。
- 本次不在卡片上新增单个比例实例的独立删除按钮。

## Decisions

### 决策 1：抽离 `frontend/src/utils/canvasRatios.ts` 共享纯工具
- **做法**：在 `frontend/src/utils/canvasRatios.ts` 中集中导出：
  - `STANDARD_CANVAS_RATIOS = ['16:9', '4:3', '1:1', '2:1'] as const`
  - `CanvasRatioInstanceLike` 结构化接口（兼容详情接口 `{ aspect_ratio, image_url?, is_deleted? }` 与导入预览 `{ aspect_ratio, image_b64?, file_path? }`）
  - `isValidCanvasInstance(inst)`：若 `inst.is_deleted` 为真则无效；否则满足 `Boolean(inst.image_url || inst.image_b64 || inst.file_path)` 为有效
  - `findValidCanvasInstance(instances, ratio)` 与 `hasValidCanvasRatio(instances, ratio)`
  - `resolveEffectiveCanvasRatio(instances, preferredRatio?)`：若 `preferredRatio` 有效则沿用，否则依次按 `STANDARD_CANVAS_RATIOS` 命中首个有效比例，若无标准比例则取首个有效实例的 `aspect_ratio`，若全无有效实例（0 图空套件）返回 `null`
  - `getCanvasImageVersionKey(setId, ratio)` 与 `appendImageVersion(url, version)`（自动识别已有 `?` 查询符拼入 `v=<timestamp>`，仅对非空且非 `data:` URL 附加）
- **复用收口**：同步改造 `CanvasDetailModal.vue`、`CanvasSetDetailCard.vue`、`CanvasImportModal.vue`、`CanvasImportSeriesAccordion.vue`、`CanvasSeriesCard.vue`（同时补全 `CanvasSeriesCard` 对 `!inst.is_deleted` 的过滤），并将 `canvasRatios.ts` 登记入 `docs/reusable_modules_guide.md`。
- **替代方案及取舍**：最初考虑仅在详情弹窗内修复。但全仓检索发现 `CanvasImportModal` 与 `CanvasImportSeriesAccordion` 已存在完全重复的 `resolveEffectiveRatio`，按仓库“二次出现即抽离”规范选择统一收敛。

### 决策 2：预览区采用方案 A（非 `16:9` 同图毛玻璃铺底 + 前景原比例 `contain`）
- **做法**：
  - 在 `.set-card-preview-box`（宽约 `194px`、高 `110px`，`overflow: hidden; position: relative;`）中：
    - 当存在有效预览图且当前比例不为 `'16:9'` 时，先在底层渲染 `.set-card-preview-backdrop`（同一 `src`、`aria-hidden="true"`、`draggable="false"`、`position: absolute; inset: -12px; width: calc(100% + 24px); height: calc(100% + 24px); object-fit: cover; filter: blur(10px) brightness(0.62) saturate(1.1); transform: scale(1.06); pointer-events: none;`）。
    - 前景 `.set-card-preview-img` 使用 `position: relative; z-index: 2; max-width: 100%; max-height: 100%; width: auto; height: auto; object-fit: contain;` 与轻阴影，完整呈现原图比例（`4:3` 左右微留氛围边、`1:1` 方正居室、`2:1` 上下氛围衬底）。
    - 对占主流的 `'16:9'` 比例直接省去模糊 Backdrop 节点以降低 45+ 张卡片同屏滚动时的 GPU 合成开销（仅当主图本身完整填满 `16:9` 容器时无需背景填充）。
  - 预览框悬停时右上角平滑淡入轻量 `🔍` 放大角标（`pointer-events: none`），点击预览区域打开 `CanvasLightboxModal`。
- **替代方案及取舍**：
  - 方案 B（全部 `object-fit: cover` 铺满）：虽网格绝对齐整，但 `1:1` 竖向水墨人像容易在缩略图裁掉头脚，且切换 `4:3 ↔ 1:1` 时构图差异不直观；
  - 方案 C（纯底色画框）：空白区域偏冷清。方案 A 兼顾满框视觉、不裁切主体与比例辨识度。

### 决策 3：三态比例切换行（虚线灰显 + 可用保留小绿点）与 16 主题令牌适配
- **做法**：
  - 保留可用比例右上角 `4px` 小绿点（`.btn-ratio-switch.has-image::after`）增强“已上传比例”辨识度，同时在 `.btn-ratio-switch.active.has-image::after` 中加浅白描边以确保在绿色主题下清晰可见；缺失比例不挂载 `has-image` 故不显示绿点。
  - 比例按钮绑定原生 `:disabled="!hasRatio(r)"` 与 `.is-disabled`：
    1. **选中态**：`background: var(--primary); color: #ffffff; border: 1px solid var(--primary); font-weight: 800;`
    2. **可用未选中态**：`background: var(--surface-subtle); color: var(--text-main); border: 1px solid var(--card-border);`（悬停时切向 `var(--surface-hover)` 与 `var(--accent-border)`）
    3. **缺失禁用态**：`background: transparent; color: var(--text-muted); border: 1px dashed var(--card-border); opacity: 0.42; cursor: not-allowed; pointer-events: auto;`（保留 `pointer-events: auto` 确保鼠标悬停展示 `title="未上传 ${r} 比例，可点击下方 📤 补传"`，`@click.stop` 中同时以 `if (!hasRatio(r)) return` 守卫防止任何意外触发）
  - 移除组件内所有硬编码颜色（`#121824`、`#8b5cf6`、`rgba(255,255,255,0.02/0.03)`），全部替换为 `variables.css` 语义令牌；重写 `:focus` / `:focus-visible` 为 `outline: 2px solid var(--accent-border); outline-offset: 1px;`，避免截图中的浏览器原生黑框。

### 决策 6：抽离 `AssetSeriesActionBar.vue` 统一贴纸/画布系列卡片与全站红色 `<Trash2 />` 删除图标
- **做法**：
  - 将系列卡片底部操作栏抽离为公共组件 `frontend/src/components/common/AssetSeriesActionBar.vue`（登记于 `docs/reusable_modules_guide.md`），同时将贴角数量角标（`top: 3px; left: 3px;`）、卡片顶部 `21px` 防遮挡内边距、单行省略标题与三态按钮样式收口至公共样式 `frontend/src/styles/assets-manager.css` 的 `.folder-card` / `.series-action-bar` 中，并清理已废除的 `.rename-trigger`、`.card-capsule-switch*` 与 `.small-action-btn*` 死样式；
  - `CanvasSeriesCard.vue` 与 `StickerSeriesCard.vue` 同步移除右上角重命名铅笔图标，统一复用 `<AssetSeriesActionBar>` 实现「启停（`🚫`/绿色恢复）→ 修改（`✏️` 并自动聚焦全选重命名框）→ 红色删除（`<Trash2 />`）」；
  - 在 `frontend/src/styles/buttons.css` 新增 `.btn-outline-danger`，并将管理端其余删除入口（`CanvasSetDetailCard`、`CanvasDetailModal`、`StickerDetailModal`、`SttModelsView`、`CheckinStreakEditor`、`PersonListView`）统一替换为 `lucide-vue-next` `<Trash2 />`，常规态呈现红框/浅红底/红字（或实心 `.btn-sm-danger`），悬停切为实心 `#ef4444` 红底白字，禁用态保持低对比中性灰显。

### 决策 4：0 图空套件温和占位与快捷上传入口
- **做法**：当 `resolveEffectiveCanvasRatio(set.instances)` 返回 `null` 时（例如刚点击「+ 新增画布」创建但尚未传图的套件）：
  - 4 个比例按钮全部进入虚线灰显禁用态；
  - 预览区渲染 `.set-card-empty-upload`（`var(--surface-subtle)` 背景、`1px dashed var(--card-border)` 边框、居中图标与文案 `暂无底图 · 点击上传`），悬停高亮 `var(--accent-border)`，点击直接触发 `emit('open-upload', set, '16:9')`；
  - 卡片底部操作栏 `📤` 按钮在 `activeRatio` 为 `null` 时同样默认以 `'16:9'` 唤起上传弹窗。

### 决策 5：单图上传裁剪弹窗三项体验优化与补传刷新闭环
- **做法**：
  1. **状态标注与已有底图预览**（`CanvasUploadCropModal.vue`）：
     - 基于 `props.targetSet.instances`（过滤 `!is_deleted`）动态构造 4 档比例选项：`{ value, label, hasImage, existingUrl }`；下拉框文案展示 `16:9 比例 (横向宽屏 · 已上传，将覆盖)` 或 `(横向宽屏 · 未上传)`；
     - 在弹窗头部或比例下方清晰提示目标比例当前状态，并将对应 `existingUrl`（经 `appendImageVersion` 拼装）传给 `CropperDropzone` 的 `:existing-image-url` 与 `:existing-image-tip="\`当前 ${selectedRatio} 底图 · 选图/拖拽/粘贴可替换\`"`；
     - 确保用户在切换目标比例下拉选项且尚未选择新本地文件时，`CropperDropzone` 自动切换展示对应比例的现存旧图或回归默认拖放引导。
  2. **选框防越界**：
     - 仅在 `CanvasUploadCropModal.vue` 传给 `CropperDropzone` 的 `:cropper-extra-options` 中设置 `viewMode: 1`（保留公共 composable `useImageCropper.ts` 默认值不变，避免影响贴纸留白场景），强制裁切选框始终落在原图物理边界内，消除透明留白经服务端转 RGB 产生的黑边。
  3. **覆盖破缓存与自动切比例闭环**（`CanvasUploadCropModal.vue` + `CanvasListView.vue` + `CanvasDetailModal.vue`）：
     - 上传成功时 `emit('uploaded', { setId: props.targetSet.id, aspectRatio: selectedRatio.value, uploadedAt: Date.now() })`；
     - `CanvasListView.vue` 维护 `imageVersionMap = ref<Record<string, number>>({})` 与 `lastUploadedTarget = ref<{ setId: number; aspectRatio: string; seq: number } | null>(null)`，收到事件后先更新 `imageVersionMap[getCanvasImageVersionKey(setId, aspectRatio)] = uploadedAt`，执行 `await loadData()` 刷新全量系列数据，随后更新 `lastUploadedTarget` 触发 `CanvasDetailModal` 自动将 `currentActiveRatios[setId]` 设为刚上传的 `aspectRatio`；
     - `CanvasDetailModal`、`CanvasSetDetailCard`、`CanvasSeriesCard` 与 `CanvasUploadCropModal` 统一消费 `imageVersionMap` 拼接图片 URL，覆盖上传后无需刷新页面即见最新底图。

## Risks / Trade-offs

- **CSS `filter: blur()` 滚动性能** → 仅在存在有效预览图且当前激活比例不为 `'16:9'` 时渲染毛玻璃铺底图（占多数的 `16:9` 卡片直接单层展示），并限制在 `.set-card-preview-box` 的 `overflow: hidden` 图层内，避免 45 张卡片同时触发全屏重绘。
- **`viewMode: 1` 对窄小原图的裁剪限制** → 若用户故意传入极窄素材想硬裁超宽 `2:1` 时选框会受原图边界约束而缩小选区范围，但导出的画布不会出现生硬黑边，整体画质更可控（文案可温和提示选框贴合原图边界）。
- **外部 URL 或带查询参数的图片 URL 拼接版本号** → `appendImageVersion` 先判断 `data:`/`blob:` 跳过，再依据是否已包含 `?` 选择 `?v=` 或 `&v=`（若已存在 `v=` 则替换），确保不会破坏已有签名或代理链接。
