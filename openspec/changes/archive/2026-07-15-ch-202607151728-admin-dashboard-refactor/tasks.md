# Tasks: 管理员控制台二级菜单重构与配色复用

- [x] 备份原 `admin.html`
  - [x] 重命名 `backend/app/templates/admin.html` 为 `admin.html.bak`

- [x] 编写管理员控制台母版 `admin_base.html`
  - [x] 引入 `dashboard.css`
  - [x] 挂载二级菜单侧边栏框架（账户管理、系统维护、个人设置）
  - [x] 编写前置 JavaScript 获取用户主题及昵称
  - [x] 挂载可折叠侧边栏及二级菜单 Toggle 脚本
  - [x] 挂载退出登录及全局 Toast 容器

- [x] 编写子功能渲染页面
  - [x] 创建 `admin_users.html`，移入孩子账户表格和相关的密码、重置锁和注销账号模态框，挂载列表渲染及操作 JS
  - [x] 创建 `admin_settings.html`，移入全局参数配置表单并编写提交请求 JS
  - [x] 创建 `admin_maintenance.html`，移入物理冗余附件清理卡片并编写执行 JS
  - [x] 创建 `admin_personal.html`，移入卡片化改密表单及 16 套主题实时切换的下拉选择框

- [x] 修改 `backend/app/routers/pages.py` 的页面渲染路由
  - [x] 重定向 `/admin` 路由至 `/admin/users`
  - [x] 添加四个新的页面路由端点，并向子模板传参 `active_tab`

- [x] 系统验证与部署检查
  - [x] 运行 `venv\Scripts\python.exe -m py_compile` 编译验证 Python 代码无任何语法错误
  - [x] 测试主题在各子页面间的平滑应用与保存
  - [x] 检查折叠侧边栏及子菜单展开的持久化情况
