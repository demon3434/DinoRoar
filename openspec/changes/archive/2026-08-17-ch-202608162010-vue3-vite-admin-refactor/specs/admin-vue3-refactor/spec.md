# 规格说明书：Web 管理端 Vue 3 + Vite 现代化重构规范

## ADDED Requirements

### Requirement: 视觉风格与主题色彩 100% 忠实继承
前端重构必须严格保留 DinoRoar 现有的视觉规范、色彩 Tokens、毛玻璃质感与 10 款多主题体系，严禁因引入通用组件库而破坏既有设计语言。

- **WHEN** 渲染后台侧边栏、主内容卡片、数据表格、按钮与弹窗时
- **THEN** 界面必须应用原有的深色星空渐变背景（`--bg-gradient`）、毛玻璃卡片（`--card-bg` / `--card-border`）以及恐龙主题色（`--dino-green` / `--dino-orange` / `--accent-sunny` 等），并支持 10 款既有主题的无缝切换。

### Requirement: 前端单页应用（SPA）工程化架构与单文件大小控制
Web 管理后台必须基于 Vue 3 + Vite + TypeScript 搭建独立单页前端工程，且所有组件和模块必须严格遵循单文件行数限制与职责单一原则。

- **WHEN** 开发者创建或维护前端单文件组件（`.vue`）或 TypeScript 模块（`.ts`）时
- **THEN** 单个文件代码行数原则上必须控制在 300 行以内，严格禁止超过 500 行；复杂页面必须按视图容器、过滤栏、数据表格、弹窗与抽屉等子组件进行解耦拆分。

### Requirement: 统一网络请求层与异常提示
前端必须封装基于 Axios 的统一网络请求客户端，集中拦截并处理 Token 注入、响应状态码与错误反馈。

- **WHEN** 前端发起向后端 FastAPI 的 RESTful API 请求时
- **THEN** 请求头自动携带当前登录态的 Authorization Token；当接口返回业务异常或网络错误时，自动触发统一设计的 Toast/Message 提示，禁止使用原生 `window.alert()`。
- **WHEN** 接口返回 401 未授权状态码时
- **THEN** 前端自动清除本地无效登录态并平滑重定向至登录页（`/login`）。

### Requirement: 自定义弹窗防误触与 ESC 层级关闭交互守卫
所有模态框组件必须严格遵循 DinoRoar 全局交互规范，杜绝选中文本拖出导致误关闭，并支持键盘 ESC 键层级退出。

- **WHEN** 用户在弹窗遮罩区域点击关闭时
- **THEN** 组件必须使用 `mousedown` 与 `click` 双事件守卫，仅当鼠标按下与抬起均位于遮罩层本身时才执行关闭，防止文本拖拽滑出误关闭。
- **WHEN** 用户在界面按下键盘 `Escape` 键且当前存在弹窗时
- **THEN** 系统必须按后进先出（LIFO）顺序仅关闭最顶层弹窗，禁止一次性全部关闭。

### Requirement: Docker 多阶段构建与零停机部署兼容
系统必须支持在标准 Docker 镜像构建流程中自动编译前端产物，并由 FastAPI 统一托管。

- **WHEN** 在服务器执行 Docker 构建与容器启动时
- **THEN** Docker 镜像第一阶段由 Node.js 镜像环境执行 `npm run build` 产出静态文件，第二阶段将产物复制至 Python 后端镜像并由 FastAPI 托管挂载；宿主机运维命令与端口暴露保持不变。
