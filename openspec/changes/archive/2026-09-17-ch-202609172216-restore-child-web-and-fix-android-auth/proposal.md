## Why

当前系统在两端存在关键缺陷：
1. Web 端在经历 Vue 3 重构后移除了原先专门为普通用户（孩子端）开发的专属页面（包括仪表盘看板、日记列表、日记详情全屏预览、贴纸背包与信纸展馆等），且登录分流残留跳转至不存在的 `/dashboard`，导致普通账号登录直接报错 404；
2. Android 客户端在遇到 Token 30 天自然过期或服务端 401 时无全局捕获与重登提醒，导致应用处于“假登录”状态（签到及贴纸库存报错 401）；而在注销或断开连接时粗暴调用 `clearAllData()` 清空本地整个数据库，导致用户在离线期间编写的心血日记彻底丢失；同时若直接不清空又会在切换其他账号时造成数据串号。

为了恢复孩子端 Web 的全部磨合页面、守护离线日记安全并实现健全的鉴权失效闭环，亟需开展本次端到端专项改造。

## What Changes

- **Web 端 (恢复孩子端专属前台与权限隔离)**：
  - 解压并原样复活 [docs/legacy_frontend_vanilla_backup.zip](file:///e:/code/DinoRoar/docs/legacy_frontend_vanilla_backup.zip) 中磨合成熟的孩子端全部模板（`dashboard.html`、`diary.html`、`diary_detail.html`、`canvases.html`、`stickers.html`、`mall.html`、`settings_personal.html`、`settings_persons.html`）与配套静态资源；
  - 后端 [pages.py](file:///e:/code/DinoRoar/backend/app/routers/pages.py) 恢复挂载面向孩子的路由端点（`/dashboard`、`/diary`、`/diary/detail`、`/stickers`、`/canvases`、`/mall`、`/settings/*` 等）；
  - 前端登录流程健全化：根据 `is_admin` 角色精准分流，管理员进入 `/admin`，孩子端普通账号直达 `/dashboard`，并严格防范非管理员越权访问 `/admin`；
- **Android 端 (离线日记防丢守护与主动换号提醒)**：
  - 彻底废除 `Navigation.kt` 中注销时的 `repository.clearAllData()` 硬清空逻辑；
  - 区分【会话过期重登】与【主动切换账号】：会话过期或原账号重新登录时，完好保留本地 Room 数据库中标记为 `isSynced = false` 的离线日记；
  - 主动在设置中切换账号时，增加未同步日记检测守卫：若存在未同步离线数据，弹出强安全警告弹窗提示用户先联网同步，杜绝多账号串号污染的同时确保用户知情权；
- **Android 端 (全局 401 守卫与优雅重登感知)**：
  - 在 `AuthInterceptor.kt` 中全局捕获非登录接口的 `401 Unauthorized` 响应；
  - 即时清除内存失效 Token，阻断假登录态；
  - 全局弹出温馨重登对话框（*“🦕 恐龙基地通行证已过期，请重新输入密码验证”*），自动回填原用户名，引导平滑重登换取新 Token；
- **Android 双端协同文档**：
  - 在 `../DinoRoar-Android/docs/` 下同步输出详细中文技术改造文档。

## Capabilities

### New Capabilities
- `child-web-portal`: 孩子账号（普通用户）专属 Web 前台页面体系，包含看板、日记列表、信纸全屏详情预览、贴纸背包与画布展馆，具备独立的权限边界与登录分流机制。
- `android-offline-data-guard`: Android 端离线日记未同步守卫与多账号数据保护机制，确保同账号重登离线日记零丢失，主动换号防串号且具备离线数据保护拦截。
- `android-session-recovery`: Android 端全局 401 拦截守卫与会话过期优雅下线机制，阻断假登录并引导安全重登。

### Modified Capabilities
<!-- 本次无既有 spec 需求变更，由上述 3 个新 capability 承载 -->

## Impact

- **Web 端架构**：双轨平稳分流，管理员使用现代化 Vue 3 管理后台，孩子端享受原汁原味打磨成熟的前台体验，单端口 8080 统一对外服务。
- **Android 客户端**：彻底解决 30 天 Token 过期后的假登录死锁及离线日记丢失问题，提高系统鲁棒性与亲子陪伴记录的安全性。
- **文档体系**：Android 端新增中文技术对接规范文档。
