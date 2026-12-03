# 变更提案：Web 管理端向 Vue 3 + Vite 现代化工程体系重构

## 变更背景与原因
当前 DinoRoar Web 管理后台（Admin Dashboard）采用 **Jinja2 模板服务端渲染 + 原生 Vanilla JS + 全局 CSS** 的传统单体模式。随着系统业务不断扩展（相继引入了贴纸分层、画布套件管理、促销折扣比价引擎、批量兑换码核销等复杂交互），当前模式暴露出以下严峻瓶颈：

1. **代码严重膨胀且超行数**：
   - 前端模板如 `admin_canvases.html`（1200 行）、`admin_promotions.html`（633 行）在一个 HTML 内堆砌了 5~6 个弹窗、复杂表格与搜索栏；
   - 前端脚本如 `admin_canvases.js`（1108 行）、`admin_promotions.js`（845 行）、`admin_stickers.js`（754 行）混杂了 DOM 动态拼接、AJAX 请求、文件上传转换、状态维护等职责；
   - 样式表 `dashboard.css`（1159 行）与 `admin_base.css`（799 行）高度耦合，难以维护。
2. **命令式 DOM 操作易错且脆弱**：
   - 大量通过 `document.getElementById` 与字符串模板手动拼接 HTML，视图更新与数据状态脱节，容易发生内存泄漏或事件重复监听；
   - 每次实现弹窗都要重复手写遮罩防误触（`mousedown` + `click`）与 ESC 键销毁逻辑。
3. **缺乏现代组件库生态与类型安全**：
   - 缺乏现代数据表格（排序、筛选、分页）、日期范围选择器、文件拖拽上传、树形选择等开箱即用的 UI 组件；
   - 缺少 TypeScript 类型系统保障，前后端数据字段对齐成本高。

为了紧跟时代前沿，彻底解决代码膨胀与架构腐化问题，本项目决定为 Web 管理端建立独立的**现代工程化架构（Vue 3 + Vite + TypeScript + 深度定制主题）**，实现前后端彻底解耦与组件化开发。

## 变更目标

1. **视觉与交互风格 100% 忠实继承（无感平滑过渡）**：
   - **保留原生视觉基因**：全面继承 DinoRoar 现有的星空暗色渐变（`#070f1e` ~ `#152b4a`）、毛玻璃卡片（`backdrop-filter: blur(20px)`）、恐龙色彩体系（`--dino-green`、`--accent-sunny` 等）与现存的 10 款精美主题（马卡龙、樱花粉、北欧冷淡等）；
   - **无感操作体验**：保持现有的侧边栏结构、卡片排版、按钮动效与弹窗布局，**绝不因为引入框架而变成千篇一律的白底粗糙默认 UI**，确保用户无任何学习成本。

2. **构建现代独立前端工程体系**：
   - 在项目根目录下建立 `frontend/` 独立工程目录，采用 **Vite 6 + Vue 3.5 (Composition API `<script setup>`) + TypeScript 5 + Pinia + Vue Router**；
   - 结合现有主题变量定制组件体系，提供统一高颜值的 UI 质感与开箱即用的高级功能。

3. **前后端职责彻底解耦与纯净 RESTful API**：
   - Web 管理端全面转变为单页应用（SPA），所有数据交互通过标准 JSON API 进行；
   - 统一网络请求封装（基于 Axios），集中处理 Token 鉴权、响应拦截、统一 Toast 提示与异常捕获。

4. **严格践行单文件 $\le 500$ 行与高度组件化解耦**：
   - 遵循规范，单个 `.vue` 组件与 `.ts` 模块代码行数严格控制在 300 行以内（上限 500 行）；
   - 将复杂页面拆解为：`SearchBar.vue`（筛选栏）、`DataTable.vue`（表格）、`ExportModal.vue`（导出弹窗）、`DetailDrawer.vue`（详情抽屉）等高内聚、低耦合的子组件。

5. **渐进式平滑迁移路径**：
   - **阶段一：视觉主题系统与核心公共组件搭建**（移植原有 CSS 变量/主题、统一 Axios API 客户端、Auth 路由守卫、Layout 布局骨架、继承原有样式的 Confirm/Toast 弹窗封装）；
   - **阶段二：重构最核心与膨胀模块**（贴纸管理 `AdminStickers`、画布套件管理 `AdminCanvases`、商城与促销管理 `AdminPromotions`）；
   - **阶段三：迁移剩余模块与系统设置**（用户管理 `AdminUsers`、日记看板 `AdminDiaries`、人物库 `AdminPersons`、系统配置）；
   - **阶段四：下线旧版 Jinja2 模板与原生 JS 静态文件**。

6. **Docker 多阶段构建（Multi-stage Build）与极简部署**：
   - 优化 `Dockerfile`：第一阶段利用 `node:20-alpine` 极速编译前端产物至 `/dist`，第二阶段由 Python FastAPI 统一挂载静态托管；
   - 保持 194 服务器生产部署命令（`docker compose --env-file .env -f docker-compose.yaml up -d`）与外部端口完全不变，实现零运维中断部署。

## 非目标 (Non-Goals)
- 本次重构严禁大幅变更原有的视觉设计语言与排版风格，必须对齐原 UI；
- 本次重构仅针对 Web 端管理后台（Admin Dashboard），不改动 Android 原生客户端代码及数据协议契约；
- 本次重构不改变后端 FastAPI 现有的数据库结构（SQLAlchemy Models）与核心业务计算逻辑；
- 移动端接口（`/api/logs`、`/api/shop/*`、`/api/stickers/*`）保持 100% 直传直收向后兼容。
