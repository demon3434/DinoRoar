## 1. Web 端孩子专属前台模板与静态资产恢复

- [x] 1.1 从 `docs/legacy_frontend_vanilla_backup.zip` 中安全解压复原孩子端旧版模板至 `backend/app/templates/`（含 `dashboard.html`、`diary.html`、`diary_detail.html`、`canvases.html`、`stickers.html`、`mall.html`、`settings_personal.html`、`settings_persons.html`、`base.html`），并验证文件完整性
- [x] 1.2 从备份包中解压复原配套原生 JS 脚本至 `backend/app/static/js/`（含 `diary.js`、`diary_detail.js`、`overview.js`、`canvases.js`、`stickers.js` 等）及 CSS 样式表，验证静态资源就绪

## 2. 后端 pages.py 路由挂载与登录分流健全化

- [x] 2.1 在 `backend/requirements.txt` 中重新引入 `jinja2` 模板引擎依赖并完成环境配置校验
- [x] 2.2 重构 `backend/app/routers/pages.py`：恢复 `Jinja2Templates` 挂载，恢复面向孩子端的路由映射（`/dashboard`、`/diary`、`/diary/detail`、`/stickers`、`/canvases`、`/mall`、`/settings/persons`、`/settings/personal`），同时保留 `/admin` 及其子路径直传 Vue 3 SPA
- [x] 2.3 校验前端登录组件 `frontend/src/views/login/LoginView.vue` 与路由守卫：普通用户登录后正常进入 `/dashboard`，管理员进入 `/admin/users`；普通账号访问 `/admin/*` 强制拦截重定向回 `/dashboard`，验证普通账号无管理员权限且登录不再出现 404

## 3. Android 端离线日记保护与未同步守卫

- [x] 3.1 改造 `Navigation.kt`：彻底废除会话失效或注销时的 `repository.clearAllData()` 硬清空逻辑，确保本地 Room 数据库中未同步日记（`isSynced = false`）完好保留
- [x] 3.2 在 `SettingsScreen.kt` 与 `Navigation.kt` 中实现主动切换账号的未同步数据守卫：在执行退出前异步检查 `logDao.getUnsyncedLogs(currentUserId)`，若存在未同步日记则弹出强安全警告弹窗提示用户先联网同步，由用户明确确认是否继续退出
- [x] 3.3 验证离线日记安全场景：模拟令牌过期下编写离线日记，退出后重新登录同一账号，本地离线日记完好保留且点击同步能够成功上传

## 4. Android 端全局 401 拦截与会话过期优雅重登

- [x] 4.1 改造 `AuthInterceptor.kt`：全局检测网络响应的 `401 Unauthorized` 状态码（排除登录接口本身），即时清除内存失效 Token，阻断后台无意义轮询并发送全局会话过期事件
- [x] 4.2 在全局导航或主界面中实现会话过期提示弹窗：展示“通行凭据已过期，请重新登录”提示，点击确认导航至 `LoginScreen` 并自动回填原用户名，重新输入密码后顺利换取新 Token
- [x] 4.3 验证 401 拦截体验：模拟 Token 过期时请求鉴权接口，验证弹窗正常唤起且重登后所有功能正常恢复

## 5. Android 双端协同开发文档与集成部署验证

- [x] 5.1 按照开发规范，在 `../DinoRoar-Android/docs/` 目录下编写详细的中文技术开发文档，涵盖 401 拦截机制、未同步数据守卫与离线保护交互约定
- [x] 5.2 重新编译前端产物同步至 `backend/app/static/dist/`，并在 186 测试服务器上完成部署构建与双端联调验证
