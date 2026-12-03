## Context

目前注销用户操作使用的是浏览器的原生 `confirm` 警示窗，不仅破坏了后台界面的整体暗色玻璃设计感，且无法自定义内容（如多行排版和警告颜色）。为了统一界面并提升安全性，需要实现一个符合项目主题的自定义确认弹窗。

## Goals / Non-Goals

**Goals:**
- 在 `admin.html` 中实现基于现有 Modal 样式的 `customConfirmModal` 结构。
- 编写 Promise 化的异步 `showCustomConfirm(message)` JavaScript 函数，供页面各处代替 `confirm()` 进行确认操作。
- 将 `deleteUser` 修改为使用新版异步自定义二次确认逻辑。

## Decisions

### 1. 结构与样式设计
* **HTML**:
  在页面中放置一个专属模态框 `customConfirmModal`。内部包含一个消息显示区域 `<p>` 和两个操作按钮（取消、确定）。
* **样式**:
  复用已有的 `.modal` 及 `.modal-content` 等样式，保证和“密码重置”、“解锁序列重置”等弹窗样式的高度契合，保持暗色玻璃（Glassmorphism）的主题风格。

### 2. 交互与调用设计
* **Promise 化调用**:
  ```javascript
  function showCustomConfirm(message) {
      return new Promise((resolve) => {
          // 显示 Modal，绑定 click 监听器，并在确定时 resolve(true)，取消时 resolve(false)
      });
  }
  ```
* **重构 `deleteUser`**:
  ```javascript
  async function deleteUser(id, name) {
      const confirm1 = await showCustomConfirm("...");
      if (!confirm1) return;
      const confirm2 = await showCustomConfirm("...");
      if (!confirm2) return;
      // 执行 API 删除操作
  }
  ```

## Risks / Trade-offs

- **[Risk] 事件监听重复绑定导致冲突** -> [Mitigation] 在用户每次点击确定或取消后，通过 JS 的 `removeEventListener` 将绑定的确认和取消事件清理干净，防止重复触发或内存泄漏。
