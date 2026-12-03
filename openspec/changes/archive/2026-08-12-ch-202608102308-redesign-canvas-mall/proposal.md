## Why

1. 系统的“主题背景商城”名称不够简洁直观，需要统一更名为“画布商城”。
2. 系统内置的 4 张默认画布图片（16:9, 4:3, 1:1, 2:1）实际上物理长宽比全都是 1024x1024 (1:1)，且使用了火山、棕榈树等不同的画面场景，这导致在商城切换比例时看起来长宽比实际都一致，且不是同一套风景。需修改图片以物理呈现正确的 aspect ratio，并统一为相同的“森林家园”主题场景。
3. 现有的 4 种长宽比画布图片在商城中缺少大图预览功能，需支持点击大图以弹窗层进行查看，并支持鼠标滚轮缩放、鼠标拖拽平移和重置，以对齐 SproutMemo Web 端的查看笔记图片弹出层体验。

## What Changes

1. **更名画布商城**: 
   - 将 Web 前端页面中所有“主题背景商城”、“背景商城”相关文案统一修改为“画布商城”。
   - 主要涉及 `canvases.html` 和 `mall.html` 等模板文件。
2. **修改内置画布图片**:
   - 将 `canvas_fallback_*.jpg` 四张内置托底图片修改为符合其命名比例的图片。
   - 使用 `canvas_fallback_2_1.jpg`（湖泊森林家园）作为主图，利用 Python 脚本从中心垂直裁剪出 16:9、4:3 和 2:1 的版本，1:1 保持原图。
   - 这不仅让它们具有物理上正确的宽高比，而且确保它们视觉上是同一个“森林家园”主题，且完全消除了图片拉伸。
3. **增加画布大图预览弹窗**:
   - 在 `canvases.html` 中新增 Lightbox 弹出层 HTML 与 CSS 样式。
   - 在 `canvases.js` 中，为画布预览图绑定点击事件，点击后以弹出层展示大图。
   - 弹出层顶部包含标题栏（显示画布名称及当前比例）和缩放控制组件（`-` 按钮、缩放比例百分比显示、`+` 按钮、`100%` 重置按钮）以及关闭按钮 `✕`。
   - 弹出层内容区支持鼠标滚轮（wheel）进行无缝缩放，在放大状态下支持鼠标按下并拖拽（mousedown/mousemove/mouseup）平移画布图片。
   - 修复 `canvases.js` 中现有 `showConfirm` 中关于按钮 ID `confirmModalOkBtn` (应为 `confirmModalConfirmBtn`) 的 Typo 错误。

## Capabilities

### New Capabilities

*(无)*

### Modified Capabilities

- `sticker-background-canvas`: 将“主题背景商城”文案统一改为“画布商城”，并明确商城内画布图片的大图 Lightbox 弹出预览（支持缩放与平移）以及内置托底图的物理宽高比对齐要求。

## Impact

- **Web 前端模板**: [canvases.html](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/templates/canvases.html), [mall.html](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/templates/mall.html)
- **Web 前端逻辑**: [canvases.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/canvases.js)
- **内置静态资源**: 
  - [canvas_fallback_16_9.jpg](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/images/canvas_fallback_16_9.jpg)
  - [canvas_fallback_4_3.jpg](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/images/canvas_fallback_4_3.jpg)
  - [canvas_fallback_1_1.jpg](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/images/canvas_fallback_1_1.jpg)
  - [canvas_fallback_2_1.jpg](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/images/canvas_fallback_2_1.jpg)
