# 技术设计：旧版 UI 视觉与控件系统精准对齐

## 1. 架构原则与解耦规范
- **Vue 3 现代化驱动 + 原版 HTML/CSS 视觉 100% 还原**：利用 Vue 3 的响应式、Pinia 状态管理与组件化，彻底消除旧版纯 JS 的 DOM 手工拼接脆弱性，但在外观层 100% 复现原有 CSS 变量与 HTML 结构。
- **单文件大小控制**：每个组件继续保持在 300 行以内，分工明确。
- **防误触弹窗与 ESC 退出**：继承 `mousedown` + `click` 遮罩双重守卫规范。

## 2. 组件与模块设计

### 2.1 侧边栏与主布局 (`AdminLayout.vue` & `SidebarNav.vue`)
- **品牌区域**：
  ```html
  <div class="sidebar-brand" @click="router.push('/admin/users')">
    <div class="dino-avatar" id="sidebarDinoAvatar">
      <img src="/static/images/ic_launcher.png" />
    </div>
    <div class="sidebar-title-container">
      <span class="sidebar-title">{{ authStore.user?.nickname || authStore.user?.username || '管理员' }}</span>
      <span class="sidebar-subtitle">控制面板</span>
    </div>
  </div>
  ```
- **折叠菜单组 (`menu-group`)**：
  - 维护每个折叠组的展开状态（`users-submenu`, `stickers-submenu`, `promotions-submenu`, `system-submenu`, `personal-submenu`）。
  - 根据当前路由（`route.path`）自动高亮对应父级 `menu-item active` 与子级 `submenu-item active`。
- **底部退出与折叠**：
  - 🚪 退出控制台按钮 (`.logout-btn`)
  - ◀ / ▶ 折叠按钮 (`.sidebar-collapse-btn`)

### 2.2 登录界面 (`LoginView.vue`)
- 结构包含 `.blob.blob-1`、`.blob.blob-2` 背景光晕；
- 卡片 `.login-card`，Logo 文字 `.logo-text`（`DinoRoar`）与副标题 `.logo-desc`（`🦖 恐龙风暴 · 私密树洞守护舱 🦕`）；
- 表单控件类名：`.input-group`、`.input-label`、`.input-field`、`.login-btn`（进入树洞）。

### 2.3 贴纸管理模块 (`src/views/stickers/`)
- **顶部操作栏**：包含系列分类药丸 Tab（含高亮指示线与胶囊边框）、新建系列、排序、新建贴纸按钮、导入/导出。
- **贴纸卡片网格**：
  - 卡片毛玻璃容器，图片悬浮放大特效；
  - 蛋能量价格气泡标签；
  - 上架/下架开关（Switch Toggle）；
  - 编辑/删除操作按钮。

### 2.4 画布套件管理模块 (`src/views/canvases/`)
- 支持多比例预览（1:1、4:3、16:9、2:1）；
- 画布套件卡片与多文件拖拽上传组件。

### 2.5 个人主题与系统设置 (`src/views/settings/`)
- 个人主题设置：10 款主题的调色板预览卡片，点击即时预览并保存至后端 `/api/auth/theme`。
- 系统维护：mDNS 服务广播开关与状态、磁盘碎片分析与清理。
