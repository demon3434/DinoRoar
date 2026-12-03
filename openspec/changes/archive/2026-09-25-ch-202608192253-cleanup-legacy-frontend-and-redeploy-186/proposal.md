# 变更提案：备份并清理旧版原生前端代码、重构路由及 186 全新初始化部署验证

## 1. 业务背景与问题阐述

DinoRoar Web 端现已全面重构并升级至 **Vue 3 + Vite + TypeScript + Pinia** 的现代单页应用（SPA）工程体系。在此前渐进式平滑过渡期间，代码库中依然保留了历史旧版的 Jinja2 模板与 Vanilla JavaScript 文件作为向下兼容兜底。

随着 Vue 3 管理后台全部核心模块（贴纸、画布、促销、用户、日记、人物、系统设置、签到调控、资金对账等）的顺利完成和稳定运行，旧代码的冗余和维护负担逐渐显现：
1. **代码冗余与包体积负担**：
   - [backend/app/templates/](file:///e:/code/DinoRoar/backend/app/templates) 存放了 20 个已废弃的 Jinja2 HTML 文件（约 270KB）；
   - [backend/app/static/js/](file:///e:/code/DinoRoar/backend/app/static/js) 存放了 21 个已废弃的原生 JS 文件（约 500KB），存在多个超千行的历史单体文件；
   - [backend/app/static/css/](file:///e:/code/DinoRoar/backend/app/static/css) 包含多个已废弃的旧样式表。
2. **后端路由层逻辑混杂**：
   - [backend/app/routers/pages.py](file:///e:/code/DinoRoar/backend/app/routers/pages.py) 仍维持 `Jinja2Templates` 渲染与 SPA 的双轨分流判断，保留了大量旧版前台和管理路由的回退映射；
   - `backend/requirements.txt` 中仍无必要地引入了 `jinja2` 模板引擎依赖。
3. **部署环境的历史脏数据隔离**：
   - 186 测试服务器（`192.168.7.186:8081`）经历了多轮迭代，宿主机挂载目录（数据库、上传文件等）存在历史测试残留，需进行全面重置初始化与端到端闭环验证。

## 2. 拟定改造范围与解决方案

本次变更将按计划执行四个阶段的工作：

1. **旧代码完整归档备份**：
   - 编写备份逻辑，将所有的 Jinja2 模板（`backend/app/templates/`）、原生 JS 脚本（`backend/app/static/js/`）与废弃 CSS 样式表完整压缩打包至 [docs/legacy_frontend_vanilla_backup.zip](file:///e:/code/DinoRoar/docs/legacy_frontend_vanilla_backup.zip) 进行永久归档存证。
2. **代码库彻底瘦身与后端路由精简**：
   - 物理删除 `backend/app/templates/` 与 `backend/app/static/js/` 目录及废弃 CSS；
   - 保护并保留公共静态资源（`backend/app/static/images/` 与 `fonts/`）；
   - 彻底重构 [backend/app/routers/pages.py](file:///e:/code/DinoRoar/backend/app/routers/pages.py)，移除 `Jinja2Templates`，统一将所有 Web 访问入口直传托管至 Vue 3 SPA 单页应用产物（`static/dist/index.html`）；
   - 移除 `backend/requirements.txt` 中的 `jinja2` 依赖。
3. **186 测试服务器全新初始化部署**：
   - 清理 186 宿主机上的容器、数据挂载目录（`/opt/docker/dinoroar/data` 与 `uploads`）实现干净重置；
   - 本地重新编译构建 Vue 3 最新产物并无损同步到 `backend/app/static/dist/`；
   - 重新打包后端代码并在 186 服务器上通过 `--no-cache` 无缓存重新构建镜像与拉起容器。
4. **全业务链路 E2E 接口与测试数据录入验证**：
   - 编写自动化端到端测试套件，验证初始化后系统的健康度与所有核心业务接口（用户登录/创建、贴纸/画布管理、商城促销、签到与期望测算、蛋能量账户流水、日记/人物流转等），录入真实测试数据确保系统 100% 稳健可用。

## 3. 影响评估与兼容性

- **Web 管理端**：纯正 SPA 体验，路由响应更快，资源体积大幅缩减。
- **Android 移动端**：所有移动端 API 契约与直传直收逻辑完全不受影响。
- **运维与部署**：构建体积减少，部署流程更加纯粹，消除模板渲染的潜在安全隐患。
