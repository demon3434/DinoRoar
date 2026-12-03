## Why

目前在管理后台执行注销账号（删除用户）操作时，调用的是浏览器原生的 `confirm()` 弹窗。原生弹窗的样式与系统的暗色霓虹（Vibrant Glassmorphism）整体现代设计风格不符，视觉上较为突兀。为了提供更一致、高端的视觉体验，需要实现一个自定义的确认弹窗（Confirm Modal）以替代浏览器原生弹窗。

## What Changes

- **自定义确认模态框**：在 `admin.html` 页面中设计并引入一个精致的自定义确认弹窗 `customConfirmModal`。其外观符合系统的玻璃拟物化暗色主题。
- **重构 JS 确认逻辑**：修改 `deleteUser` 等高危操作的确认流程，废弃 `confirm()` 调用，改用自定义模态框，并在用户确认后执行相应的删除请求。

## Capabilities

### New Capabilities

无

### Modified Capabilities

- `dino-backend`: 调整管理后台前端注销账户等高危操作的确认弹窗。

## Impact

- **前端/Web管理端**：在 `admin.html` 中新增自定义确认模态框的 HTML、CSS 样式，并用 Promise 或回调机制重构 `deleteUser` 交互逻辑。
