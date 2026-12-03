## Context

参见 `proposal.md`。
当前后端单端口 8080 同时承载 API 与 Web 页面，Vue 3 SPA 产物挂载在 `/workspace/app/static/dist`。旧版本中磨合成熟的孩子端模板与原生 JS/CSS 已完整封存在 `docs/legacy_frontend_vanilla_backup.zip` 中。
Android 端基于 Jetpack Compose、Room 与 Retrofit，目前存在注销硬抹除数据库（`clearAllData`）与 401 拦截缺失的问题。

## Goals / Non-Goals

**Goals:**
- 完整恢复封存的孩子端专属 Web 模板与交互能力（`/dashboard`、`/diary`、`/diary/detail`、`/stickers`、`/canvases`、`/mall`、`/settings/*`），与 Vue 3 管理后台（`/admin/*`）平稳分流，实现真正的双轨服务；
- 彻底解决普通用户登录后因不存在 `/dashboard` 而报 404 的缺陷，保持普通用户非管理员权限；
- Android 客户端网络层拦截 401，阻断假登录，弹出对话框引导用户重新输入密码验证；
- 建立 Android 端离线日记未同步守卫（方案一）：会话超时重登保留本地 Room 未同步数据，主动退出换号前检测未同步数据并强安全弹窗拦截，杜绝数据误删与账号串号；
- 同步在 `../DinoRoar-Android/docs/` 撰写详细中文改造文档。

**Non-Goals:**
- 不将旧版原生孩子端页面重写为 Vue 3 组件（用户明确要求原汁原味复活磨合已久的页面）；
- 不改动既有的数据库数据模型和表结构字段。

## Decisions

### 1. Web 端双轨分流架构决策
- **选择方案**：解压恢复 `templates/` 与静态脚本，并在 FastAPI [pages.py](file:///e:/code/DinoRoar/backend/app/routers/pages.py) 中重新挂载 `Jinja2Templates` 处理孩子端前台路由；`/admin` 及 `/admin/{subpath:path}` 继续分流直传 Vue 3 SPA。
- **理由**：孩子端原版 HTML、CSS 和 JS 是长期精细磨合的成果（信纸全屏背景计算、贴纸拖拽位置还原、录音播放波形等交互成熟）。采用原样复原能 100% 还原用户体验，且零侵入现有 Vue 3 管理后台。
- **登录分流规则**：
  - 前端 [LoginView.vue](file:///e:/code/DinoRoar/frontend/src/views/login/LoginView.vue)：
    - `meRes.is_admin == true` -> `router.push('/admin/users')`；
    - `meRes.is_admin == false` -> `window.location.href = '/dashboard'`；
  - 权限拦截守卫：孩子端如果在浏览器直接访问 `/admin/*`，前端路由守卫重定向回 `/dashboard`。

### 2. Android 端离线日记保护与未同步守卫（方案一）
- **选择方案**：区分【会话过期 / 令牌失效重登】与【主动切换账号退出】：
  - **会话失效时**：仅置空内存与持久化的 `securePrefs.token = null`，**严禁调用 `clearAllData()`**，Room 数据库中的未同步记录（`isSynced = false`）完整保留；
  - **重新登录同一账号时**：登录成功拿到新 Token 后，本地原有未同步日记依然完好存在，点击云朵同步即可顺畅上报；
  - **主动切换账号时**：在 `SettingsScreen` 或侧边栏退出前，先异步查询 `logDao.getUnsyncedLogs(currentUserId)`。若存在未同步日记，弹窗警告拦截：“⚠️ 当前账号存在 [N] 篇离线日记未同步，切换账号将导致这些日记丢失，建议先联网同步”，由用户确认后再执行清理，杜绝串号污染。
- **替代方案对比**：
  - *全表不清空（简单粗暴）*：如果换成另一个孩子的账号，两人的本地日记会混淆，方案不可行；
  - *分账号独立 DB 文件*：改动面过大，需重构 Room 动态数据库加载工厂与 Hilt 单例依赖，风险过高。方案一逻辑清晰、安全性极高且改动可控。

### 3. Android 全局 401 鉴权拦截与弹窗重登
- **选择方案**：
  - 在 `AuthInterceptor.kt` 检查 `response.code == 401`，排除登录接口本身；
  - 清空 `securePrefs.token`，通过单例事件流 `SessionEventManager` 发送 `SessionExpired`；
  - 在 `MainActivity` 或根导航 `Navigation.kt` 监听该事件，弹出符合项目约定的居中弹窗：提示“通行凭据已过期，请重新输入密码验证”，点击确认后导航至 `LoginScreen` 并自动回填原用户名。

## Risks / Trade-offs

- **[Jinja2 与 SPA 静态资源路由冲突]** → 确保 `pages.py` 中静态资源挂载顺序清晰，`/assets` 映射 Vue 3 构建产物，`/static` 映射公共图片与原生脚本，路由互不干扰。
- **[401 拦截引发多次弹窗风暴]** → 引入 `AtomicBoolean` 或防抖标志位 `isSessionExpiredHandled`，首个 401 触发后即刻锁定，直至重新登录成功后复位。

## Migration Plan

1. 本地代码库解压恢复模板与原生脚本，更新 `pages.py` 与 `frontend/src/views/login/LoginView.vue`；
2. Android 端改造 `AuthInterceptor.kt`、`Navigation.kt` 与未同步守卫；
3. 本地构建 Vue 3 产物并同步，在 186 测试服务器部署验证全链路；
4. 验证通过后撰写 Android 端中文开发文档。
