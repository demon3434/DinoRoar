## 1. 静态资源修改与图片裁剪

- [x] 1.1 运行裁剪脚本，从 `canvas_fallback_2_1.jpg` 中心垂直裁剪出符合比例的内置托底图（16:9 裁剪为 1024x576, 4:3 裁剪为 1024x768, 2:1 裁剪为 1024x512）并保存至 `backend/app/static/images/`，覆盖对应的 fallback 图片。
- [x] 1.2 清理本地 `backend/uploads/canvases/` 缓存目录（如有），以触发后端 `main.py` 重启时自动覆盖更新最新的内置图片资源至 uploads 目录。

## 2. 页面更名与 Lightbox 模态框 HTML/CSS 植入

- [x] 2.1 修改 `mall.html`，将“主题背景商城”相关文案及按钮文字统一重命名为“画布商城”与“进入画布商城”。
- [x] 2.2 修改 `canvases.html`，将网页 Title、页面主标题“主题背景商城”相关文案统一重命名为“画布商城”。
- [x] 2.3 在 `canvases.html` 页面底部嵌入 Lightbox 弹出层所需的 HTML 结构（包括遮罩层、工具栏、控制按钮、主图片视图容器）。
- [x] 2.4 在 `canvases.html` 的 `<style>` 块中加入大图预览 Lightbox 相关的 CSS 样式（全屏高斯模糊遮罩、工具栏排版、自适应 containment、图片光标及过渡效果）。

## 3. JS 功能交互与弹窗 Typo 修复

- [x] 3.1 修复 `canvases.js` 中 `showConfirm` 的 `okBtn` 元素 ID 获取错误（将错误的 `confirmModalOkBtn` 修改为 `confirmModalConfirmBtn`）。
- [x] 3.2 在 `canvases.js` 中新增 Lightbox 相关的全局状态控制变量（`lightboxScale`、`lightboxTranslateX/Y`、`lightboxIsDragging`、`lightboxStartX/Y`）。
- [x] 3.3 实现 `openLightbox`、`closeLightbox`、`zoomIn`、`zoomOut`、`resetLightboxZoom` 和 `updateLightboxTransform` 等核心变换逻辑函数。
- [x] 3.4 监听并在 Lightbox 开启时重置状态，增加对关闭按钮、遮罩背景点击以及 ESC 按键的监听以关闭 Lightbox。
- [x] 3.5 实现鼠标滚轮缩放事件监听（`wheel`），放大时的鼠标拖拽平移事件监听（`mousedown`、`mousemove`、`mouseup`、`mouseleave`）。
- [x] 3.6 修改 `renderCanvasesGrid` 逻辑，在生成 `canvas-preview-img` 时，绑定点击事件并调用 `openLightbox`，大图 Title 组合为 `画布名称 - 当前选中比例`。
