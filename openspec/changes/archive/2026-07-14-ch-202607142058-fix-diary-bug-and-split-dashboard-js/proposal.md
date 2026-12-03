## Why

目前 DinoRoar Web 端存在两个关键问题：
1. **分页竞态 Bug**：用户在“查看日记”页面翻页时，由于页面初始化时产生了双重并发的日志请求，且缺乏请求控制机制，导致在翻页（如第2页）时，较慢的第一页请求响应会覆盖并抹除第2页的日记数据。此外，分页和过滤器变更时频繁调用了不必要的全局 Overview 统计接口，拖慢了加载速度。
2. **代码臃肿与高耦合**：单文件 `dashboard.js` 体积过大（超过 100KB，包含 2300 多行代码），将首页大屏图表、日记检索、关系人看板排序、主题设置、密码修改等逻辑强行杂糅在一起，极难维护。

重构网页路由与拆分 JS 文件可以彻底修复上述 Bug，提升前端性能，并降低系统后续的维护成本。

## What Changes

1. **Bug 修复**：
   - 彻底解除 `fetchLogs` 翻页/过滤与 `updateOverview` 全局大屏统计的冗余调用。
   - 引入请求流水号校验（Request ID Tracker）机制，忽略过时的异步响应，彻底杜绝翻页和过滤器的竞态条件。
2. **路由重构**：
   - 将原先所有路由共用单个大 HTML Shell 的模式，重构为基于 FastAPI 后端路由直接渲染对应的独立子页面。
   - 引入 Jinja2 模板继承，创建 `base.html` 承载通用的 Sidebar 导航外壳、主题加载、以及通用的二次确认弹窗等。
3. **JS 脚本拆分**：
   - 将原 monolithic 的 `dashboard.js` 拆分为职责单一的多个小 JS 文件：`overview.js`（首页看板）、`diary.js`（日记搜索/列表）、`diary_detail.js`（日记详情/手账贴纸）、`kanban.js`（关系人看板与Modal）、`personal.js`（主题/密码修改）。
   - 在各独立页面按需加载所需的 JS 脚本，减少网络开销与内存占用。

## Capabilities

### New Capabilities
- 无 (本项目属于前端内部重构与 Bug 修复，未引入新的系统业务功能)

### Modified Capabilities
- `dino-backend`: 增加 Web 端分页翻页的防竞态控制及性能要求，防止翻页闪烁与数据覆盖。

## Impact

- **Affected Code**: 
  - 后端页面路由：[pages.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/routers/pages.py) (重构为多页面返回)
  - 前端 HTML 模板：[dashboard.html](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/templates/dashboard.html) (重构为母版继承结构)，并新建其他子页面模板。
  - 前端 JS 脚本：[dashboard.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/dashboard.js) (废弃/拆分)
- **APIs**: 无任何 REST API 接口修改。
- **Android App**: 对 Android 客户端没有任何影响，无需适配及修改 Android 端。
