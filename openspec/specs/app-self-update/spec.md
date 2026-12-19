# app-self-update Specification

## Purpose

提供服务端最新 Android 安装包上传校验与免登录分发、公开扫码下载落地页、管理端/登录页入口，以及 Android 端启动静默检查、防伪装穿帮弹窗、后台下载、L2 缓存复用、防误锁屏安装与设置页手动检查能力。

## Requirements

### Requirement: 服务端 APK 上传托管与自动校验解析
系统 SHALL 在服务端独立目录 `data/app_releases/` 中仅托管最新 1 份 Android 安装包及其元数据文件 `latest.json`，并仅允许已认证管理员执行上传、修改更新说明与下架操作。

#### Scenario: 管理员上传合法 APK
- **WHEN** 管理员向上传接口提交包名为 `com.example.dinoroar` 的合法 `.apk` 文件及可选更新说明
- **THEN** 系统以流式分块落盘并边写边计算 SHA-256，自动从 APK 内的二进制 `AndroidManifest.xml` 解析出 `package_name`、`version_code`、`version_name`、ABI 列表与可选签名指纹，校验通过后原子替换 `latest.json` 并清除旧版 `.apk` 文件

#### Scenario: 非法文件或包名不匹配被拒绝
- **WHEN** 管理员上传非 `.apk`/损坏 ZIP 文件、缺少 `AndroidManifest.xml`/`classes*.dex` 的压缩包或包名不是 `com.example.dinoroar` 的 APK
- **THEN** 系统返回 HTTP 400 中文错误信息并立即清理临时文件，线上原有安装包与 `latest.json` 保持不变

#### Scenario: 同版本或降级覆盖需显式确认
- **WHEN** 服务端已存在版本 `V` 且管理员上传的新包 `version_code <= V.version_code`，且未传入 `allow_downgrade=true`
- **THEN** 系统返回 HTTP 409（含 `VERSION_NOT_HIGHER` 与新旧版本信息）并保留原包；仅当管理员确认后携带 `allow_downgrade=true` 重新提交时，才覆盖替换并清理旧包

#### Scenario: 独立编辑更新说明与一键下架
- **WHEN** 管理员调用修改更新说明接口或下架删除接口（未认证或非管理员请求须返回 401/403）
- **THEN** 修改说明时原子更新 `latest.json` 且无需重传 APK；下架时删除 `latest.json` 与目录内全部 `.apk`/`.tmp` 文件

### Requirement: 免登录版本检查与流式 APK 下载
系统 SHALL 向客户端与浏览器提供免登录的最新版本查询接口与流式 APK 下载接口，支持断点续传与完整性校验头。

#### Scenario: 免登录查询最新版本
- **WHEN** 客户端或 Web 登录页不携带 Authorization Token 请求 `GET /api/app-update/latest`
- **THEN** 服务端返回 HTTP 200（`Cache-Control: no-store`）；已发布时返回 `has_release: true` 及完整版本元数据，未发布时返回 `has_release: false`

#### Scenario: 免登录流式下载并支持 Range 断点续传
- **WHEN** 客户端或浏览器请求 `GET /api/app-update/download`（可携带 `Range` 请求头）
- **THEN** 服务端返回 `application/vnd.android.package-archive` 文件流，携带 `X-Apk-Sha256`、`X-Apk-Version-Code`、`X-Apk-Version-Name` 响应头，支持 HTTP 206 分片响应；无发布包时返回 HTTP 404

### Requirement: 公开扫码下载落地页与 Web 管理/登录入口
系统 SHALL 提供适配移动端的公开扫码下载落地页 `/app/download`，在 Vue 3 管理端提供客户端版本管理页，并在登录页展示已发布客户端下载入口。

#### Scenario: 手机浏览器与微信/QQ 扫码访问落地页
- **WHEN** 用户访问 `GET /app/download`
- **THEN** 页面无外部 CDN 依赖地展示 DinoRoar 图标、最新版本号、文件大小、发布时间、更新日志与下载按钮；当检测到微信/QQ/微博内置浏览器 UA 时，自动显示顶部引导遮罩提示用户在默认浏览器中打开下载；无发布包时显示友好空态

#### Scenario: 管理端上传、说明编辑、下架与二维码生成
- **WHEN** 管理员在「系统维护 → 客户端更新」（`/admin/app-update`）操作
- **THEN** 页面支持拖拽上传 APK 并显示实时进度条，遇 HTTP 409 时通过全站统一 `showConfirm()` 弹窗确认覆盖（严禁原生 `window.confirm`/`alert`），可编辑更新说明、一键下架，并渲染指向 `${origin}/app/download` 的二维码（支持手动切换域名、复制链接与保存二维码图片）

#### Scenario: Web 登录页展示客户端下载入口
- **WHEN** 用户打开 `/login` 登录页且服务端返回 `has_release: true`
- **THEN** 登录卡片底部显示下载入口按钮，点击通过 `BaseModal.vue`（支持防拖拽误触遮罩关闭与 `Escape` 关闭）弹出版本信息、扫码二维码与直接下载链接；未发布包时隐藏该入口

### Requirement: Android 启动静默检查与隐私防穿帮弹窗
Android 客户端 SHALL 在启动后网络路由就绪时静默检查更新，并严格避开伪装游戏与九宫格锁屏页面弹出更新提示。

#### Scenario: 启动静默发现新版但不打断伪装/锁屏
- **WHEN** 应用启动且网络路由就绪后检测到远端 `version_code > 本地 versionCode`
- **THEN** 应用仅在后台缓存最新更新状态，当导航栈顶为 `CamouflageGame` 或 `NineGridLock` 时禁止弹窗；仅当栈顶进入安全页（如 `Main` 或 `Login`）时自动弹出更新提示框

#### Scenario: 本次启动暂不更新
- **WHEN** 用户在更新弹窗点击「暂不更新」
- **THEN** 应用仅在内存记录该版本在本次进程生命周期内不再自动弹出（不写入磁盘 `SecurePrefs`），进程强杀重开后恢复提醒

### Requirement: Android 后台继续下载、L2 缓存复用与安全防误锁屏安装
Android 客户端 SHALL 将下载 APK 落盘至 L2 服务器公共缓存目录并执行 SHA-256 校验，支持后台继续下载与防误锁屏唤起系统安装器。

#### Scenario: 弹窗内进度下载、取消与后台继续下载
- **WHEN** 用户点击「立即更新」开始下载 APK
- **THEN** 弹窗内展示实时进度条与下载网速，提供「取消下载」（立即中断流并清理 `.download.tmp`）与「后台下载」（收起弹窗继续下载并在完成后于安全页面自动弹出安装提示）；若本地 L2 目录 `cacheDir/server_scoped/app_updates/` 已存在同 `version_code` 且 `SHA-256` 一致的 APK，则跳过下载直接触发安装

#### Scenario: 冷启动清理旧包与切服/断连中断下载
- **WHEN** 应用冷启动或执行切服/断连（`FULL_SERVER_RESET`）
- **THEN** 冷启动自动清理 `.tmp` 残片及 `version_code <= 本地 versionCode` 的旧 APK；切服或断连时立即取消正在进行的 APK 下载任务并随 L2 目录一并清空缓存（同服退登/换号 `USER_ONLY` 保留缓存）

#### Scenario: 未知来源安装授权与防误锁屏唤起安装器
- **WHEN** 安装包校验通过准备安装
- **THEN** 若系统尚未授予未知来源安装权限，先弹出说明引导并在跳转系统设置页前后成对调用 `ActivityStateTracker.onSystemExternalJumpStarted()` / `onSystemExternalJumpFinished()`，授权返回后自动续接安装；通过 `FileProvider` 调起系统安装器前调用 `ActivityStateTracker.markOneShotSystemExternalJump()`，防止切回应用时误触发恐龙锁屏

### Requirement: Android 设置页手动检查更新入口
Android 客户端 SHALL 在设置主菜单提供手动检查应用更新入口，反馈当前版本、后台下载进度与最新状态。

#### Scenario: 设置页手动检查更新
- **WHEN** 用户在设置主菜单点击「检查应用更新」
- **THEN** 若当前正在下载或已就绪则重新打开更新弹窗；否则忽略本次启动的“暂不更新”内存标记立即请求服务端，有新版直接弹出更新弹窗，无新版或未发布或网络异常时给出明确中文 Toast 提示

