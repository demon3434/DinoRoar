# 技术设计方案：Web 管理端向 Vue 3 + Vite 现代化重构

## 1. 架构总览与视觉继承原则

本项目将管理端从传统的 **Jinja2 + 原生 DOM 操作** 单体模式，重构为 **现代化 SPA 独立前端 + FastAPI 纯 API 服务端** 架构。

> [!IMPORTANT]
> **视觉保真原则（Visual Fidelity）**：重构的核心是“**工程内核重构与组件解耦**”，而非“视觉改版”。前端将 100% 继承原有的深色星空渐变、毛玻璃质感、卡片圆角、10 套多主题切换系统以及恐龙色彩体系，操作体验与视觉无缝衔接。

```
┌────────────────────────────────────────────────────────────────────────┐
│                        前端工程 (frontend/)                            │
├───────────────────┬───────────────────┬────────────────────────────────┤
│ Vite 6 + Vue 3.5  │ TypeScript 5.x    │ Pinia (状态) + Vue Router (路由)│
│ 原生主题继承系统  │ Tailwind / Scss   │ Axios (统一网络层与拦截器)     │
└─────────┬─────────┴─────────┬─────────┴────────────────┬───────────────┘
          │                   │                          │
          ▼ 编译产物          ▼ 源码开发                 ▼ 强类型定义
┌───────────────────┐ ┌───────────────────┐    ┌─────────────────────────┐
│ frontend/dist/    │ │ frontend/src/     │    │ frontend/src/types/     │
└─────────┬─────────┘ └───────────────────┘    └─────────────────────────┘
          │ (静态资源挂载 / Static Mount)
┌─────────▼──────────────────────────────────────────────────────────────┐
│                    后端服务 (FastAPI / backend/)                       │
├────────────────────────────────────────────────────────────────────────┤
│ • app/main.py: 挂载 /dist 为 SPA 静态入口 (SPA HTML5 History 路由回退)  │
│ • app/routers/api_v1/: 纯净 RESTful JSON 接口 (Schemas Pydantic 校验)  │
└────────────────────────────────────────────────────────────────────────┘
```

---

## 2. 视觉资产与样式系统设计 (Styling System)

### 2.1 CSS 变量与主题体系（1:1 沉淀）
在 `frontend/src/styles/variables.css` 中完整沉淀已有的核心视觉 Tokens：
- **背景与布局**：`--bg-gradient: linear-gradient(135deg, #070f1e 0%, #0d1e36 50%, #152b4a 100%)`
- **毛玻璃与边框**：`--card-bg: rgba(13, 27, 49, 0.55)`、`--card-border: rgba(96, 165, 250, 0.15)`
- **恐龙与情绪色**：`--dino-green: #22c55e`、`--dino-orange: #f97316`、`--accent-sunny: #f59e0b`
- **10 套主题切换**：支持并在 Pinia 中持久化 `theme-light-warm`、`theme-sakura-peach`、`theme-nordic-cool`、`theme-macaron-*` 等原有主题类名。

---

## 3. 前端工程目录结构设计 (Directory Structure)

严格遵循单文件不超过 500 行（建议 150~300 行）、职责单一、高度组件化原则：

```
frontend/
├── package.json
├── vite.config.ts                   # Vite 构建与代理配置
├── tsconfig.json                    # TypeScript 类型配置
├── index.html                       # SPA 单页入口
└── src/
    ├── main.ts                      # Vue 应用启动入口
    ├── App.vue                      # 根组件
    ├── styles/                      # 样式库 (从现有 css 提炼)
    │   ├── variables.css            # DinoRoar 核心视觉变量与主题
    │   ├── glassmorphism.css        # 毛玻璃卡片与动效
    │   └── main.css                 # 字体与全局重置
    ├── router/                      # 路由定义与全局守卫
    │   └── index.ts
    ├── stores/                      # Pinia 状态管理
    │   ├── auth.ts                  # 用户登录与权限状态
    │   └── theme.ts                 # 10 款主题切换与持久化
    ├── api/                         # RESTful API 请求封装
    │   ├── client.ts                # Axios 实例与统一拦截器 (Toast / 401 处理)
    │   ├── stickers.ts              # 贴纸管理 API
    │   ├── canvases.ts              # 画布管理 API
    │   ├── promotions.ts            # 促销与商城 API
    │   └── logs.ts                  # 日记与用户 API
    ├── types/                       # TypeScript 接口与类型定义
    │   ├── sticker.ts
    │   ├── canvas.ts
    │   ├── promotion.ts
    │   └── common.ts
    ├── components/                  # 全局通用组件
    │   ├── layout/                  # 继承原有侧边栏与顶部栏布局
    │   │   ├── AdminLayout.vue      # 顶层布局 (<200行)
    │   │   ├── SidebarNav.vue       # 侧边栏导航 (<200行)
    │   │   └── HeaderBar.vue        # 顶部栏 (主题切换/用户信息)
    │   └── common/                  # 通用原子小部件
    │       ├── ConfirmModal.vue     # 规范化自定义确认弹窗 (防拖拽误触 + ESC 守卫)
    │       ├── ImageUploader.vue    # 图片拖拽与剪裁上传组件
    │       └── StatusBadge.vue      # 状态标签
    └── views/                       # 业务视图页面 (按模块细分)
        ├── login/
        │   └── LoginView.vue
        ├── stickers/                # 贴纸管理模块 (拆分为独立子组件)
        │   ├── StickerListView.vue  # 主页面 (调度容器, <250行)
        │   └── components/
        │       ├── StickerFilter.vue
        │       ├── StickerGrid.vue
        │       ├── StickerEditModal.vue
        │       └── StickerBatchImportModal.vue
        ├── canvases/                # 画布管理模块
        │   ├── CanvasListView.vue   # 主页面 (<250行)
        │   └── components/
        │       ├── CanvasFilter.vue
        │       ├── CanvasTable.vue
        │       ├── CanvasEditModal.vue
        │       └── CanvasExportModal.vue
        └── promotions/              # 促销活动管理模块
            ├── PromotionListView.vue
            └── components/
                ├── PromotionTable.vue
                ├── PromotionFormDrawer.vue
                └── PromotionTargetRules.vue
```

---

## 4. 核心设计规范与约束落实

### 4.1 弹窗与交互设计规范（落实 AGENTS.md 约定）
1. **禁用浏览器原生弹窗**：严禁在 Vue 中使用 `alert()` 或 `confirm()`，全部采用封装的 `ConfirmModal.vue` 或 Toast 组件，且样式与全站暗色毛玻璃弹窗保持 100% 视觉一致。
2. **防拖拽误触与 ESC 退出**：
   - 通用 Modal 组件在底层挂载 `mousedown` + `click` 坐标判定，防止用户选中文本拖出弹窗外导致误关闭；
   - 监听键盘 `Escape` 事件，若存在多层弹窗（如“修改活动” ➔ “放弃未保存更改确认”），支持层级出栈（LIFO）逐层关闭。

### 4.2 单文件大小与组件职责单一
- 每一个页面根组件（`*View.vue`）只负责数据流分发与页面布局；
- 每一个复杂的交互弹窗、抽屉（Drawer）、过滤器必须作为独立 `.vue` 单文件抽离在同级 `components/` 目录下；
- 业务计算逻辑下沉进 `stores/` 或 `utils/` 工具函数中，保证单文件行数 $\le 300$ 行。

---

## 5. 生产部署与 Docker 镜像构建方案

在 `Dockerfile` 中引入现代多阶段构建（Multi-stage Build），确保无需改变现有的服务器运维指令：

```dockerfile
# ==========================================
# 阶段 1: 前端静态构建环境 (Node.js)
# ==========================================
FROM node:20-alpine AS frontend-builder
WORKDIR /app/frontend
COPY frontend/package*.json ./
RUN npm ci --registry=https://registry.npmmirror.com
COPY frontend/ ./
RUN npm run build

# ==========================================
# 阶段 2: Python 生产运行环境
# ==========================================
FROM python:3.10-slim
WORKDIR /app
# 安装后端依赖与配置...
COPY backend/ ./backend
# 将阶段 1 的前端产物无缝复制至静态目录
COPY --from=frontend-builder /app/frontend/dist ./backend/app/static/dist
```

FastAPI 的 `main.py` 挂载单页应用（SPA）静态入口，并配置路由回退（Fallback）：
```python
# SPA 静态文件托管与 HTML5 History 路由回退
app.mount("/assets", StaticFiles(directory="app/static/dist/assets"), name="assets")

@app.get("/{full_path:path}")
async def serve_spa(full_path: str):
    return FileResponse("app/static/dist/index.html")
```
