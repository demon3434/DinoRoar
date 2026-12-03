## Context

详见 [proposal.md](file:///e:/home/lyc/Documents/code/DinoRoar/openspec/changes/ch-202608102308-redesign-canvas-mall/proposal.md)。Web 前端没有引入 Vue/React 运行时，而是采用原生的 HTML + CSS + Vanilla JS 编写。因此，查看大图的弹出层控件（Lightbox）必须以纯 JS 逻辑与 CSS 实现，对齐 SproutMemo Web 端的 UI 与手势操作体验。

## Goals / Non-Goals

**Goals:**
- 实现纯 JavaScript 和 CSS 的全屏 Lightbox 弹出层，支持：
  - 缩放控制（滚轮缩放、工具栏按钮放大/缩小/重置为 100%）。
  - 图片放大后的鼠标拖拽平移（Drag and Pan）。
  - 点击遮罩背景或关闭按钮退出大图查看。
- 修改系统内置的 4 张默认画布图片，使之具有真正的 16:9, 4:3, 1:1, 2:1 物理宽高比且处于同一个“森林家园”主题场景中，杜绝渲染拉伸。
- 修改所有 Web 端“主题背景商城”和“背景商城”相关文案为“画布商城”。
- 修复 `canvases.js` 中现有 `showConfirm` 对 `confirmModalOkBtn` (应为 `confirmModalConfirmBtn`) 元素获取的 Typo 错误。

**Non-Goals:**
- 不改变数据库表结构与后端 API 接口。
- 本次改动仅限 Web 端，Android 客户端无需进行本 Lightbox 控件的改造。

## Decisions

### 决策 1: 内置默认画布的裁剪实现
- **方案选择**: 使用 Python PIL 库编写的脚本，以 `canvas_fallback_2_1.jpg` (森林湖泊图，尺寸 1024x1024) 为 Master 母图，从垂直中心进行比例截取：
  - 16:9 裁剪为 1024x576
  - 4:3 裁剪为 1024x768
  - 1:1 保持 1024x1024
  - 2:1 裁剪为 1024x512
- **理由**: 该湖泊图片是系统里最精致、最符合“远古绿野与清凉湖泊”描述的画面，且其主体视觉居中，垂直裁剪不会丢失核心元素，能保证 4 种长宽比图片完美呈现同一主题场景。

### 决策 2: 弹出层 Lightbox 交互设计与技术实现
- **方案选择**: 在 `canvases.html` 底部声明模态 DOM，使用 CSS 定位 `position: fixed` 结合 `z-index: 9999` 覆盖全屏，背景色为 `rgba(15, 23, 42, 0.9)`，并带 `backdrop-filter: blur(4px)` 磨砂效果。
- **状态维护**: 
  - 在 `canvases.js` 中声明全局状态变量：`lightboxScale = 1` (缩放级别), `lightboxTranslateX = 0`, `lightboxTranslateY = 0` (位移量), `lightboxIsDragging = false` (拖拽标识)。
  - **缩放实现**: 监听 `wheel` 事件（阻止默认滚动）与工具栏按钮事件。每次缩放变化幅度为 `0.25`，范围限制在 `0.5` 到 `4.0` 之间。
  - **平移实现**: 监听图片容器上的 `mousedown`、`mousemove`、`mouseup`、`mouseleave` 事件。通过计算相对于当前偏移的客户端坐标差，动态更新 `translateX` 和 `translateY`，并利用 CSS 3D 属性 `transform: translate3d(x, y, 0) scale(s)` 来确保极致流畅的渲染性能。
  - **关闭逻辑**: 遮罩背景点击、Toolbar 关闭按钮点击，以及按下 `Escape` 键均可关闭 Lightbox。

## Risks / Trade-offs

- **[Risk]** 图片修改后，由于浏览器强缓存，用户可能看不到最新的比例裁剪图。
  - **Mitigation**: 在 `canvases.html` 引入 `canvases.js` 脚本时带上版本号查询参数（如 `?v=202608102308`），并且静态图片路径会因后端重启时自动复制覆盖最新物理文件而生效。若遇到缓存问题，可提示用户清除缓存。由于 fallback 图片最终会被复制到 `/static/uploads/` 目录，我们也可以增加静态资源参数或清除历史 uploads 缓存文件。
- **[Risk]** 在移动端设备浏览器中触屏手势可能不如鼠标滚轮拖拽灵敏。
  - **Mitigation**: 本需求明确为 Web 桌面端商城设计，如遇移动端触碰，我们预留了基础的点击和缩放工具栏按钮，确保兼容性。
