# 任务清单：Web 管理端向 Vue 3 + Vite 现代化重构

- [x] 1. **阶段一：前端工程脚手架与基础架构搭建**
  - [x] 1.1 初始化 `frontend/` 目录，配置 `package.json`、`vite.config.ts`、`tsconfig.json` 与主题/图标库引入
  - [x] 1.2 配置 Axios 网络客户端（`src/api/client.ts`），实现统一拦截器、鉴权 Token 挂载、全局 Toast 与 401 路由跳转
  - [x] 1.3 搭建基础骨架组件：`AdminLayout.vue`、`SidebarNav.vue`、`HeaderBar.vue`（含 10 套主题切换）
  - [x] 1.4 封装符合规范的公共弹窗小部件：`ConfirmModal.vue`（内置防拖拽误触与 ESC 栈式退出）和 `ImageUploader.vue`
  - [x] 1.5 配置 Vue Router 路由表与鉴权守卫（`src/router/index.ts`）以及 Pinia Auth 状态库

- [x] 2. **阶段二：高复杂度核心模块迁移与解耦（消除超千行大文件）**
  - [x] 2.1 **贴纸管理模块迁移** (`views/stickers/`)：
    - [x] 2.1.1 编写贴纸 API 服务 (`api/stickers.ts`) 与 TypeScript 接口定义 (`types/sticker.ts`)
    - [x] 2.1.2 拆分构建 `StickerFilter.vue`、`StickerGrid.vue`、`StickerEditModal.vue` 与批量导入导出弹窗
    - [x] 2.1.3 完成 `StickerListView.vue` 容器页面集成（控制行数 $\le 200$ 行）
  - [x] 2.2 **画布套件管理模块迁移** (`views/canvases/`)：
    - [x] 2.2.1 编写画布 API 服务 (`api/canvases.ts`) 与 TypeScript 接口定义 (`types/canvas.ts`)
    - [x] 2.2.2 拆分构建 `CanvasFilter.vue`、`CanvasTable.vue`、`CanvasEditModal.vue` 与 `CanvasExportModal.vue`
    - [x] 2.2.3 完成 `CanvasListView.vue` 容器页面集成（替代原 1200 行 HTML 与 1108 行 JS）
  - [x] 2.3 **商城与促销管理模块迁移** (`views/promotions/`)：
    - [x] 2.3.1 编写促销 API 服务 (`api/promotions.ts`) 与 TypeScript 接口定义 (`types/promotion.ts`)
    - [x] 2.3.2 拆分构建 `PromotionTable.vue`、`PromotionFormModal.vue`、`PromoCodeModal.vue`
    - [x] 2.3.3 完成 `PromotionListView.vue` 容器页面集成

- [x] 3. **阶段三：剩余管理模块迁移与全面解耦**
  - [x] 3.1 迁移用户管理模块 (`views/users/UserListView.vue`) 与 API 客户端
  - [x] 3.2 迁移日记查看与数据看板模块 (`views/diaries/DiaryListView.vue`)
  - [x] 3.3 迁移人物库管理模块 (`views/persons/PersonListView.vue`)
  - [x] 3.4 迁移系统设置与密码修改模块 (`views/settings/SystemSettingsView.vue`)
  - [x] 3.5 迁移登录页面 (`views/login/LoginView.vue`)

- [x] 4. **阶段四：后端 API 适配、Docker 静态托管与上线验证**
  - [x] 4.1 FastAPI `main.py` 挂载 `frontend/dist` 静态资源目录并配置 SPA HTML5 History 路由回退
  - [x] 4.2 执行 `npm run build` 生成编译产物并无损同步至 `backend/app/static/dist`
  - [x] 4.3 验证所有新建单文件代码行数严格控制在 300 行以内（无任何超 500 行文件）
