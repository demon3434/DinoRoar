# Design: 管理员控制台二级菜单重构与配色复用

## Architecture Overview
管理员端将废除单页面一嵌到底的结构，改为使用 Jinja2 模板引擎的模板继承方案。新建母版 `admin_base.html` 负责全局布局（侧边栏、二级菜单导航），子页面通过 `{% extends "admin_base.html" %}` 进行继承并填充对应区域。

```
┌────────────────────────────────────────┐
│             admin_base.html            │
│  ┌──────────────┐┌──────────────────┐  │
│  │   侧边栏导航  ││   子页面工作区     │  │
│  │   (二级菜单)  ││  (Block Content) │  │
│  └──────────────┘└──────────────────┘  │
└────────────────────────────────────────┘
                  ▲
                  │  继承继承
                  ├───────────────────┬───────────────────┬───────────────────┐
                  │                   │                   │                   │
         admin_users.html    admin_settings.html admin_maintenance.html admin_personal.html
```

## Detailed Designs

### 1. 配色主题复用设计
在 `admin_base.html` 头部，利用阻塞性内联 Script，在 DOM 渲染前通过 `GET /api/auth/me` 获取管理员用户信息并加载主题：
```javascript
const token = localStorage.getItem('token');
async function applyInitialThemeAndUser() {
    // ... 发送请求 ...
    if (user.theme) {
        document.documentElement.className = 'theme-' + user.theme;
    }
}
applyInitialThemeAndUser();
```
一旦类名被设置为 `theme-xxx`（如 `theme-sakura-peach`），引入的 `/static/css/dashboard.css` 将会自动应用当前主题的 CSS 颜色变量（如 `--bg-gradient`、`--card-bg` 等），无需重写样式，管理员端所有卡片和按钮可 100% 共享孩子端现成的全部漂亮配色。

### 2. 目录拆分与行数控制
为了满足“单个前端文件原则上不超过 500 行”的规范，进行如下解耦：
- `admin_base.html`：包含侧边栏框架、子菜单动画和收缩逻辑，行数约 150 行。
- `admin_users.html`：继承母版，移入孩子账号列表表格和新增账号、密码/锁重置模态框，行数约 330 行。
- `admin_settings.html`：服务发现表单，行数约 120 行。
- `admin_maintenance.html`：磁盘物理附件一键扫除，行数约 50 行。
- `admin_personal.html`：管理员改密与主题下拉选择，行数约 110 行。

### 3. 路由与二级菜单导航交互
- 侧边栏的二级菜单在页面加载时根据后台传入的 `active_tab` 动态高亮并控制展开折叠：
  - `active_tab == "admin-users-list"` ➔ 展开“账户管理”并激活“孩子账号列表”。
  - `active_tab == "admin-system-settings"` ➔ 展开“系统维护”并激活“全局服务发现”。
  - `active_tab == "admin-system-maintenance"` ➔ 展开“系统维护”并激活“磁盘冗余清理”。
  - `active_tab == "admin-personal-settings"` ➔ 展开“个人设置”并激活“密码与主题”。
- 页面链接对应后台子路由，例如 `/admin/users`、`/admin/settings` 等。
