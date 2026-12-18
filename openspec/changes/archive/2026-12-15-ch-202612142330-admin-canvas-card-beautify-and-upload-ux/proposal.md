# Proposal

## Why

- **画布详情卡片存在大量冗余与割裂感**：管理端画布系列详情弹窗（`CanvasDetailModal.vue` 与 `CanvasSetDetailCard.vue`）当前硬编码默认激活 `16:9` 且允许点击缺失比例，导致仅包含部分比例的套件（如新仙剑室内或方形场景仅含 `4:3`、`1:1`）普遍显示暗底红字「未上传该比例」，视觉杂乱；卡片多处写死暗色背景与主色，在亮色主题下对比度与层次感不足。
- **单图上传裁剪弹窗缺乏补传反馈与防黑边保护**：`CanvasUploadCropModal.vue` 的比例下拉框未标明各比例上传状态、未接入 `CropperDropzone.vue` 已内置的旧底图预览能力、裁剪器默认 `viewMode: 0` 允许选框拖出图片边缘产生透明留白（服务端转 RGB 后变为纯黑边），且同名 `.jpg` 覆盖上传后因 `image_url` 不变易命中浏览器旧图缓存。
- **比例回退逻辑散落多处**：管理端画布模块 5 个组件各自重复实现 `16:9 -> 4:3 -> 1:1 -> 2:1 -> 首有效实例` 解析逻辑，亟需统一抽离为共享底座。

## What Changes

1. **抽离画布比例与图片版本共享工具**
   - 新增 `frontend/src/utils/canvasRatios.ts`，统一标准四比例优先序、有效实例过滤、有效比例回退解析与 URL 版本参数拼接，收口至 `CanvasDetailModal.vue`、`CanvasSetDetailCard.vue`、`CanvasImportModal.vue`、`CanvasImportSeriesAccordion.vue`、`CanvasSeriesCard.vue` 共 5 处组件，并同步登记 `docs/reusable_modules_guide.md`。
2. **管理端画布详情卡片交互重构与视觉美化**
   - 每套画布初始化与刷新时自动按 `16:9 -> 4:3 -> 1:1 -> 2:1 -> 首有效实例` 落位到真实存在的有效比例；
   - 缺失比例按钮采用「虚线灰显 + 低透明 + 原生 `disabled` + `cursor: not-allowed` + 悬停引导补传提示」，可用比例按钮保留右上角 `4px` 小绿点直观标示已传状态（缺失比例无绿点）；
   - 贴纸与画布系列文件夹卡片（`StickerSeriesCard.vue` 与 `CanvasSeriesCard.vue`）统一将数量角标贴近左上角并与标题区纵向错开（长系列名单行省略且不再被角标或铅笔按钮遮挡），移除右上角铅笔按钮，底部统一复用公共组件 `AssetSeriesActionBar.vue` 呈现三枚图标操作按钮（启停禁止/恢复图标、中间铅笔重命名图标、右侧醒目红色垃圾桶删除图标）；
   - 全管理端所有页面的删除垃圾桶图标统一替换为 `lucide-vue-next` `<Trash2 />` 矢量图标并配置醒目红色警示外观（红框/浅红底/红字，悬停实心红底白字），清除全仓灰淡垃圾桶 emoji；
   - 预览区采用 **方案 A（非 `16:9` 比例使用同图毛玻璃放大铺底 + 前景原图 `object-fit: contain` 完整比例展示）**，既保证网格整齐无黑边，又能清晰辨识 `4:3` / `1:1` / `2:1` 真实画幅且不裁切主体，悬停呈现轻柔放大角标；
   - 0 图空套件（刚通过「+ 新增画布」创建）展示主题自适应的温和虚线上传占位（`暂无底图 · 点击上传`），点击直接唤起上传裁剪弹窗，彻底消除红字「未上传该比例」；
   - 卡片颜色与焦点边框全面切换为 `variables.css` / `themes.css` 语义化令牌，适配全站 16 套亮/暗主题。
3. **完善单图补传、覆盖裁剪与即时刷新闭环**
   - 在 `CanvasUploadCropModal.vue` 中动态标注目标比例的上传状态（`已上传，将覆盖` / `未上传`），接入 `CropperDropzone` 既有的 `existingImageUrl` 与 `existingImageTip` 实时展示当前比例已有底图；
   - 为画布裁剪注入 `viewMode: 1`，限制选框不越出原图物理边界，从源头杜绝透明留白转黑边；
   - 上传成功后回传 `{ setId, aspectRatio, uploadedAt }`，由 `CanvasListView.vue` 更新局部 `imageVersionMap` 破除同名 `.jpg` 浏览器缓存，并联动 `CanvasDetailModal.vue` 自动把对应卡片切换为刚上传的新比例预览。

## Capabilities

### New Capabilities

<!-- 无新增独立能力，全部需求归属于已有能力域 sticker-background-canvas -->

### Modified Capabilities
- `sticker-background-canvas`: 变更管理后台画布详情卡片的多比例默认展示与缺失比例禁用态规范，并新增单图补传与覆盖裁剪体验闭环需求。

## Impact

- **受影响代码**：仅涉及 Vue 3 管理端前端（`frontend/src/utils/canvasRatios.ts`、`frontend/src/views/canvases/CanvasListView.vue` 及 `components/{CanvasDetailModal,CanvasSetDetailCard,CanvasUploadCropModal,CanvasImportModal,CanvasImportSeriesAccordion,CanvasSeriesCard}.vue`）与可复用模块文档 `docs/reusable_modules_guide.md`。
- **兼容边界**：不修改后端 API、数据库表结构、图片存储格式或导入逻辑，也不涉及孩子端 Web 与 Android 客户端；所有改动文件严格遵守 500 行物理行数上限。
