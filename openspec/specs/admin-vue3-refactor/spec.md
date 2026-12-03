# 规格说明书：Web 管理端 Vue 3 + Vite 现代化重构规范

## Purpose
规范 Web 管理后台基于 Vue 3 + Vite + TypeScript 的工程化单页架构，确保设计规范忠实继承、高复杂度模块彻底解耦、严格控制单文件代码行数与提升交互安全性。

## Requirements

### Requirement: 视觉风格与主题色彩 100% 忠实继承
前端重构必须严格保留 DinoRoar 现有的视觉规范、色彩 Tokens、毛玻璃质感与 10 款多主题体系，严禁因引入通用组件库而破坏既有设计语言。

- **WHEN** 渲染后台侧边栏、主内容卡片、数据表格、按钮与弹窗时
- **THEN** 界面必须应用原有的深色星空渐变背景（`--bg-gradient`）、毛玻璃卡片（`--card-bg` / `--card-border`）以及恐龙主题色（`--dino-green` / `--dino-orange` / `--accent-sunny` 等），并支持 10 款既有主题的无缝切换。

### Requirement: 前端单页应用（SPA）工程化架构与单文件大小控制
Web 管理后台必须基于 Vue 3 + Vite + TypeScript 搭建独立单页前端工程，且彻底下线旧版 Jinja2 模板渲染与原生 JS 静态文件，所有路由统一由 Vue 3 SPA 接管。

- **WHEN** 客户端访问任何 Web 端页面路由（如 `/login`、`/admin/*`、`/` 等）时
- **THEN** 后端 FastAPI 服务必须直接返回单页应用入口（`static/dist/index.html`），完全由前端 Vue Router 处理视图渲染与客户端路由切换，不再保留 Jinja2 模板回退。
- **WHEN** 构建与打包后端服务时
- **THEN** 后端工程中不得包含已废弃的 `templates/` 目录及 `static/js/` 原生脚本，`backend/requirements.txt` 中不得包含 `jinja2` 依赖。

### Requirement: 统一网络请求层与异常提示
前端必须封装基于 Axios 的统一网络请求客户端，集中拦截并处理 Token 注入、响应状态码与错误反馈；业务视图的异常捕获不得重复触发已被拦截器处理的错误 Toast。

#### Scenario: 业务异常单次错误提示
- **WHEN** 前端发起 RESTful API 请求并返回业务异常或网络错误时
- **THEN** 请求拦截器自动触发单次统一设计的 Toast 提示，业务视图不重复弹出第二条错误提示，且严禁使用原生 `window.alert()`

#### Scenario: 401 未授权自动重定向
- **WHEN** 接口返回 401 未授权状态码时
- **THEN** 前端自动清除本地无效登录态并平滑重定向至登录页（`/login`）

### Requirement: 自定义弹窗防误触与 ESC 层级关闭交互守卫
所有模态框、抽屉与灯箱（Lightbox）组件必须统一接入全局弹窗栈协调机制，杜绝选中文本拖出导致误关闭，并确保键盘 ESC 键严格按层级逐个退出。

#### Scenario: 遮罩点击防拖拽误触
- **WHEN** 用户在弹窗、抽屉或灯箱内部按下鼠标拖拽文本，并在遮罩区域松开鼠标时
- **THEN** 组件因 `mousedown` 与 `click` 目标不一致而不触发关闭；仅当鼠标按下与抬起均位于遮罩层本身时才执行关闭

#### Scenario: 多层嵌套弹窗按 LIFO 顺序逐层关闭
- **WHEN** 页面同时打开多层弹窗（例如详情弹窗之上再打开确认弹窗或灯箱）且用户按下一次 `Escape` 键时
- **THEN** 全局弹窗栈仅关闭当前最顶层弹窗，下层弹窗保持打开状态，禁止一次性全部关闭

### Requirement: Docker 多阶段构建与零停机部署兼容
系统必须支持在标准 Docker 镜像构建流程中自动编译前端产物，并由 FastAPI 统一托管。

- **WHEN** 在服务器执行 Docker 构建与容器启动时
- **THEN** Docker 镜像第一阶段由 Node.js 镜像环境执行 `npm run build` 产出静态文件，第二阶段将产物复制至 Python 后端镜像并由 FastAPI 托管挂载；宿主机运维命令与端口暴露保持不变。

### Requirement: 历史旧前端资产安全归档
在物理清除历史原生 JS 和 HTML 模板之前，必须将其完整归档至专用压缩包，确保历史资产具备追溯能力。

- **WHEN** 执行旧代码清理任务时
- **THEN** 必须先将所有待删除的历史 Jinja2 模板与原生 JS 脚本完整打包并校验保存至 `docs/legacy_frontend_vanilla_backup.zip`。

### Requirement: 侧边栏导航单一配置驱动与路由高亮一致
管理后台侧边栏菜单分组、子项与路由激活态必须由单一导航配置表驱动，确保任意管理端子路由均能正确展开并高亮对应父菜单与子菜单。

#### Scenario: 访问蛋能量流水账本路由
- **WHEN** 管理员访问 `/admin/energy/ledger` 页面时
- **THEN** 侧边栏自动展开“签到与能量”分组并高亮“蛋能量流水账本”菜单项
