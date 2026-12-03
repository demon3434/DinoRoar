## Context

目前小恐龙 DinoRoar Web 端的页面（孩子秘密基地）采用了准 SPA（单页面应用）架构：
* 后端 [pages.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/routers/pages.py) 对所有 URL 均返回同一个 [dashboard.html](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/templates/dashboard.html)。
* 前端由一个庞大的 [dashboard.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/dashboard.js) 控制所有的 Tab 切换、数据拉取、看板拖拽、Modal 交互。

这种模式带来两个严重的问题：
1. **分页覆盖 Bug（竞态条件）**：在直接访问或刷新 `/diary`（查看日记）时，`initPage()` 与路由恢复逻辑同时触发了两次并行的第一页日志请求（请求 A 和 B）。如果用户在加载中立即点击“下一页”（触发请求 C，取第2页），请求 C（只有 2 条数据）返回并渲染后，延迟完成的请求 B（10 条数据）会覆盖渲染结果，导致第二页的日记闪现后消失。并且，每次翻页时 `fetchLogs` 都会冗余调用 `updateOverview`（拉取 `/api/logs/stats/overview` 统计），极大拖慢了翻页速度。
2. **代码维护性差**：单个 `dashboard.js` 超过 100KB，包含大量的 UI 渲染和交互逻辑，极难定位问题和继续扩展。

## Goals / Non-Goals

**Goals:**
* **消除竞态 Bug**：通过请求流水号（Request ID Tracker）过滤机制，防止过时的异步响应覆盖最新的日记列表。
* **极速分页**：将 `updateOverview` 从 `fetchLogs` 中解耦，翻页时只渲染列表，不触发 overview 统计。
* **模块化拆分**：引入 Jinja2 模板继承，创建 `base.html` 作为全局 Sidebar 导航壳；将页面拆分为多个独立子页面，将 monolithic 的 `dashboard.js` 拆分为职责单一的多个 JS 脚本。
* **平滑演进**：保持现有 REST API 完全兼容。

**Non-Goals:**
* 对 Android 客户端有任何形式的代码改动或文档变更（完全 Web 内部重构）。
* 修改或新增数据库 Schema 以及后端 REST API。

## Decisions

### 决策一：采用多页面后端路由（FastAPI + Jinja2 继承）取代前端准 SPA 路由
* **设计方案**：在模板目录新建 `base.html`，通过 `{% block content %}` 挖坑供子页面填入各自的主体 HTML。通过 `{% block scripts %}` 动态按需加载对应的 JS 脚本。
* **理由**：
  - 彻底去除前端 `pushState`/`popstate`/`restoreTabFromPath` 状态维护逻辑，从根本上解决双重加载问题。
  - 简化开发：每个页面只需关注自身的 DOM 与 JS 绑定。
* **备选方案**：保留大 HTML Shell，仅在 JS 中动态 import 模块。
  - *否决原因*：仍然需要在前端处理复杂的历史记录和路由解析逻辑，容易残留各种边缘 Case Bug，且不如服务端直接渲染子页面干净。

### 决策二：在 `fetchLogs` 中引入请求计数校验（Request ID Tracker）
* **设计方案**：定义全局的 `fetchLogsCount` 变量。每次调用 `fetchLogs()` 时累加当前版本号，在 `fetch` 响应返回后校验版本是否一致。如果不一致，则说明有更新的请求已在处理或已完成，直接 return 丢弃过时响应。
* **理由**：
  - 轻量、安全，不依赖任何第三方库。
  - 比 `AbortController` 抛出并处理 Rejection Promise 更容易编写，且兼容性好。
* **备选方案**：使用 `AbortController` 终止之前的请求。
  - *否决原因*：开发成本略高，且在响应已经到达浏览器但尚未解析完成时可能产生边界异常。

### 决策三：解耦 `fetchLogs` 和 `updateOverview`
* **设计方案**：`fetchLogs()` 仅更新 `childLogs` 并渲染日志列表与分页。
* **触发时机**：
  - `updateOverview()` 仅在 `dashboard.html`（首页）的 `onload` 事件或关系人被修改/删除需要重绘星云拓扑时触发。
  - `fetchLogs()` 仅在 `diary.html`（日记搜索）的 `onload` 或过滤器/分页变更时触发。
* **理由**：
  - `/api/logs/stats/overview` 是一个非常重的聚合接口，不应该在每次翻页或简单过滤时反复调用。

## Risks / Trade-offs

### [Risk 1] 拆分为多个 JS 文件可能导致公共逻辑或工具函数被重复声明
* **Mitigation**：将登录态检验、通用的退出登录 `handleLogout()`、主题控制 `changeTheme()` 和自定义二次确认弹窗 `showCustomConfirm()` 等公共机制全部集成到 `base.html` 的公用脚本块或通用的通用文件中，各子 JS 仅负责该页面的业务逻辑。

### [Risk 2] 页面间的跳转会导致轻微的整页刷新
* **Mitigation**：由于系统的侧边栏采用轻量级布局，静态资源有浏览器缓存，整页刷新造成的体验延迟极小（< 100ms），这与彻底消除 SPA 状态冲突及代码体积缩减 70%+ 的收益相比，非常合算。
