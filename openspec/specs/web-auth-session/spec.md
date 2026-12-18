# web-auth-session Specification

## Purpose

规范 DinoRoar Web 全端（Vue 3 管理端与孩子端 Web 前台）的统一登录态存储、单飞服务端探活、角色路由精准分流、多标签页会话同步及异常防误踢机制，确保已登录用户新开标签页访问任意入口均保持稳定登录态。

## Requirements

### Requirement: Web 全端单源会话存储与双键同步清理
Web 端所有页面与模块 MUST 通过统一规则读写认证凭据：读取 Token 时统一兼容 `dinoroar_token` 与 `token`（优先取 `dinoroar_token` 并在仅存在单键时自动对齐补全另一键），写入或登出清理时 MUST 同步更新或原子移除 `dinoroar_token`、`token`、`dinoroar_user` 与 `cachedTheme`（以及同步刷新内存态与响应式登录状态），并对本地用户信息反序列化提供异常兜底。当同一浏览器同源下其他标签页发生登录、切号或登出导致本地存储键变更时，当前标签页 MUST 通过存储变更事件自动同步状态并触发对应路由收敛。

#### Scenario: 管理端退出登录彻底清除全部跨端凭证
- **WHEN** 管理员在管理后台点击退出登录按钮并确认退出时
- **THEN** 系统 SHALL 同时从本地存储移除 `dinoroar_token`、`token`、`dinoroar_user` 与 `cachedTheme`，并清空内存中的认证状态；随后在同一浏览器新开标签页访问站点根路径 `/` 或 `/admin/*` 时，系统 SHALL 重定向至 `/login`，不得因残留 `token` 键绕过登录守卫。

#### Scenario: 跨标签页登出后另一标签页同步收敛
- **WHEN** 用户在标签页 A 退出登录或因 401 清除本地凭证，随后切回已打开的管理端标签页 B 时
- **THEN** 标签页 B SHALL 监听浏览器 `storage` 事件感知 `dinoroar_token` 与 `token` 已被移除，同步清空内存认证状态并自动跳转至 `/login`。

#### Scenario: 本地缓存用户信息 JSON 损坏时安全降级
- **WHEN** `localStorage` 中 `dinoroar_user` 内容损坏无法解析为合法 JSON 时
- **THEN** 前端初始化认证状态时 SHALL 捕获解析异常并将缓存用户置空（同时清理损坏的 `dinoroar_user` 键），由后续服务端探活重新补全身份，系统不得因 JSON 解析异常白屏崩溃。

### Requirement: 登录页与根路径的已登录自动分流及服务端探活
当浏览器本地已存在有效认证 Token 时，访问 `/login`、站点根路径 `/` 或 `/admin/*` 页面 MUST 经由服务端 `/api/auth/me` 完成身份与角色校验（并发请求共享单飞缓存以防重复发包），并依据服务端返回的 `is_admin` 状态自动执行精准分流：管理员账号直达管理端首页看板 `/admin/dashboard`，普通孩子账号直达 `/dashboard`；若服务端返回明确 `401`（或 `403` 账号停用），系统 MUST 清理本地失效凭据并停留在 `/login`。

#### Scenario: 已登录管理员新开标签页访问根路径或登录页自动直达首页看板
- **WHEN** 管理员已在同源浏览器登录过，随后新开标签页直接访问站点根路径 `/` 或因地址栏补全进入 `/login` 时
- **THEN** 前端路由守卫 SHALL 检测到有效 Token 并经服务端探活确认 `is_admin = true`，自动将页面无感重定向至 `/admin/dashboard`，不会停留在登录输入框页面。

#### Scenario: 已登录孩子账号通过根路径或 `/login` 访问自动进入孩子端看板
- **WHEN** 孩子账号已在同源浏览器登录过（即使本地 `dinoroar_user` 缓存缺失），随后新开标签页访问 `/` 或 `/login` 时
- **THEN** 路由守卫 SHALL 通过 `/api/auth/me` 补全角色信息并判定 `is_admin = false`，随后自动将浏览器跳转至 `/dashboard`。

#### Scenario: 本地残留过期 Token 访问时自动清态回退登录页
- **WHEN** 服务端因密钥轮换、实例指纹变更或 30 天过期导致本地 Token 失效，用户访问 `/admin/stickers` 或 `/login` 时
- **THEN** 路由守卫调用 `/api/auth/me` 收到 `401` 响应后 SHALL 立即清理本地全部登录态键并导航至 `/login`，杜绝“首屏免鉴权接口假在线”现象。

### Requirement: 孩子端鉴权网络与服务端临时异常防误踢
孩子端 Web 公共基座在校验与维持登录态时，MUST 兼容读取 `token` 与 `dinoroar_token`；通过 URL 查询参数 `?token=...` 免密登录时 MUST 同步双写 `token` 与 `dinoroar_token` 并清除陈旧的 `dinoroar_user` 缓存。孩子端发起 `/api/auth/me` 校验时，仅当收到明确 `401`（未授权）或 `403`（账号停用）响应时才允许清理本地凭证并跳回 `/login`；遇到 `5xx` 服务端临时异常、网络波动或快速切页导致的请求中止时，MUST 保留本地有效 Token 不得误踢用户。

#### Scenario: 孩子端快速切页中断校验请求不清空 Token
- **WHEN** 孩子用户在 `/dashboard` 页面尚未完成 `/api/auth/me` 请求时快速点击进入 `/diary` 导致前序 `fetch` 被浏览器中止触发异常时
- **THEN** `base.html` 捕获异常后 SHALL 保留本地 `token` 与 `dinoroar_token`，不得因请求被中断而删掉 Token 导致下一次开页被迫重登。

#### Scenario: 孩子端缺失 Token 立即中断后续空授权请求
- **WHEN** 浏览器本地既无 `token` 也无 `dinoroar_token` 时访问孩子端受保护页面（如 `/dashboard` 或 `/stickers`）
- **THEN** 页面脚本 SHALL 在发起跳转 `/login` 后立即 `return` 终止当前函数，不再继续向 `/api/auth/me` 或业务接口发送 `Bearer null` 请求。

