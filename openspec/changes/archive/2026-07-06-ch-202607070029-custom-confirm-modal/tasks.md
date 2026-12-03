## 1. 结构与样式配置

- [x] 1.1 在 `admin.html` 中新增 `customConfirmModal` 弹窗 HTML 标记与样式
- [x] 1.2 编写 `showCustomConfirm(message)` JavaScript 函数，完成 Promise 封装

## 2. 交互逻辑重构

- [x] 2.1 将 `deleteUser` 函数改造为基于 async/await 结合 `showCustomConfirm` 的双重确认逻辑


## 3. 部署与验证

- [x] 3.1 运行部署脚本并将最新代码发布至测试环境
- [x] 3.2 验证注销确认：点击注销图标，依次展现精美的自定义玻璃警告弹窗，测试取消和确定的控制逻辑

