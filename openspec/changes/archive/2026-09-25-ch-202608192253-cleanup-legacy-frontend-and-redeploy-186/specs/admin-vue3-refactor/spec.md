# 规格变更：Web 管理端下线历史 Jinja2 模板与原生 JS 彻底转向纯 SPA 架构

## MODIFIED Requirements

### Requirement: 前端单页应用（SPA）工程化架构与单文件大小控制
Web 管理后台必须基于 Vue 3 + Vite + TypeScript 搭建独立单页前端工程，且彻底下线旧版 Jinja2 模板渲染与原生 JS 静态文件，所有路由统一由 Vue 3 SPA 接管。

- **WHEN** 客户端访问任何 Web 端页面路由（如 `/login`、`/admin/*`、`/` 等）时
- **THEN** 后端 FastAPI 服务必须直接返回单页应用入口（`static/dist/index.html`），完全由前端 Vue Router 处理视图渲染与客户端路由切换，不再保留 Jinja2 模板回退。
- **WHEN** 构建与打包后端服务时
- **THEN** 后端工程中不得包含已废弃的 `templates/` 目录及 `static/js/` 原生脚本，`backend/requirements.txt` 中不得包含 `jinja2` 依赖。

## ADDED Requirements

### Requirement: 历史旧前端资产安全归档
在物理清除历史原生 JS 和 HTML 模板之前，必须将其完整归档至专用压缩包，确保历史资产具备追溯能力。

- **WHEN** 执行旧代码清理任务时
- **THEN** 必须先将所有待删除的历史 Jinja2 模板与原生 JS 脚本完整打包并校验保存至 `docs/legacy_frontend_vanilla_backup.zip`。
