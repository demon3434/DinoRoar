# media-streaming-and-caching Specification

## Purpose
实现流媒体边下边播缓存与 UI 防双击优化，包括宝塔 WAF 反代 TLS 优化、Android Media3 流媒体播放与本地 LRU 缓存。

## Requirements

### Requirement: 反代服务器 TLS 优化与零缓冲透传
服务端反向代理（OpenResty）必须（MUST）支持多媒体接口 `/api/attachments/download/` 的 HTTP Range（HTTP 206 断点续传）请求，并且应当（SHALL）禁用代理缓冲区（Proxy Buffering），同时严禁（MUST NOT）在 HTTPS 请求建立后触发任何额外的 TLS 握手重协商（Renegotiation）。

#### Scenario: 客户端发起多媒体附件请求
- **WHEN** 客户端通过 HTTPS 请求 `/api/attachments/download/{uuid}` 接口时
- **THEN** 服务端直接响应请求且绝不发起 TLS 重协商，支持以 HTTP 206 状态码流式返回分片数据，且首字节延迟小于 200ms

### Requirement: Android 端多媒体边下边播与分片本地缓存
Android 客户端必须（MUST）使用 AndroidX Media3 (ExoPlayer) 核心框架，并通过全局单例的缓存模块（`SimpleCache`，最大保留 500MB，LRU 淘汰策略）实现视频及音频附件的流式播放和自动本地缓存。

#### Scenario: 首次播放网络媒体文件
- **WHEN** 用户首次点击播放未被缓存的网络多媒体附件时
- **THEN** 客户端通过 `CacheDataSource` 数据源分片请求数据，在 100ms 内开始渲染播放首帧（即边下边播），且后台线程同步将已下载分片持久化写入本地缓存

#### Scenario: 离线播放已缓存媒体文件
- **WHEN** 客户端在无网络连接状态下，用户再次点击播放已完全下载并缓存的视频或音频附件时
- **THEN** 播放器能够完全绕过网络，直接从本地 `SimpleCache` 读取分片并实现零延迟秒开播放

### Requirement: Android 客户端附件拉取 UI 状态拦截与防双击
Android 客户端在拉取/下载大体积附件（图片、视频、音频）时，必须（MUST）实现防重复点击的状态拦截机制，在加载期间锁定点击操作并展示清晰的加载反馈。

#### Scenario: 附件下载中禁止重复点击
- **WHEN** 用户点击拉取未缓存的附件，使得对应的下载状态 `isDownloading` 变为 true 时
- **THEN** 客户端界面将该附件的点击区设为禁用（`enabled = false`），将原有的播放或预览图标替换为旋转进度圈（`CircularProgressIndicator`），并在再次收到点击时直接丢弃不作任何处理

### Requirement: 静态图片分级强缓存响应头与选择性 JSON GZip 压缩
后端服务在分发静态资源与 API 响应时 MUST 提供分级缓存控制与按内容类型过滤的高效压缩：
1. 静态资源响应（HTTP 200/304）MUST 按路径前缀下发分级 `Cache-Control` 头部：
   - 内容不可变的 UUID 贴纸路径（`/static/uploads/stickers/`）：`public, max-age=2592000, immutable`；
   - 可同名覆盖的画布与合集封面上传路径（`/static/uploads/canvases/`、`/static/uploads/collections/`）：`public, max-age=86400`（配合 `ETag` 校验）；
   - 内置静态图片与字体（`/static/images/`、`/static/fonts/`）：`public, max-age=604800`；
   - 静态脚本与样式文件（`/static/js/`、`/static/css/`）：`public, max-age=0, must-revalidate`。
2. 服务端 MUST 启用选择性 GZip 压缩中间件：仅对声明 `Accept-Encoding: gzip`、响应体大于等于 `1024` 字节且 `Content-Type` 属于文本/JSON 白名单（`application/json`、`text/*`、`application/javascript`、`image/svg+xml`）的响应启用压缩；严禁对 `.webp`、`.png`、`.jpg`、`.gif` 及音视频等已压缩二进制响应执行无效 GZip 压缩，避免额外消耗轻量主机 CPU 与内存。

#### Scenario: 贴纸与画布静态请求返回分级强缓存响应头
- **WHEN** 客户端分别请求 `/static/uploads/stickers/series_1001/sample.webp`、`/static/uploads/canvases/series_2001/canvas_3001_16_9.jpg` 与 `/static/js/stickers.js`
- **THEN** 贴纸响应携带 `Cache-Control: public, max-age=2592000, immutable`，画布响应携带 `Cache-Control: public, max-age=86400` 与 `ETag`，脚本响应携带 `Cache-Control: public, max-age=0, must-revalidate`

#### Scenario: 大体积 JSON 配置响应开启 GZip 而图片二进制流跳过压缩
- **WHEN** 客户端携带 `Accept-Encoding: gzip` 分别请求全量贴纸配置接口 `GET /api/stickers/config`（大于 1024 字节）与贴纸图片 `.webp`
- **THEN** JSON 接口返回携带 `Content-Encoding: gzip` 的压缩响应显著缩减传输体积；`.webp` 图片响应不含 `Content-Encoding: gzip` 原样透传

### Requirement: 宝塔云 WAF 与 Nginx 静态图片与缩略图响应过滤豁免规范
反代运维优化规范文档（`docs/nginx_waf_media_optimization.md`）MUST 明确覆盖 `/static/uploads/`、静态图片后缀（`webp|png|jpg|jpeg|gif`）以及画布缩略图接口 `/api/canvases/instances/.*/thumb` 的 Nginx 优化配置：
1. 在上述 `location` 中 MUST 仅通过空的 `header_filter_by_lua_block { }` 与 `body_filter_by_lua_block { }` 覆盖屏蔽全局 WAF Lua 响应体扫描，严禁添加 `access_by_lua_block` 以免触发双次 TLS 重协商。
2. 静态图片与缩略图代理规则 MUST 设置 `gzip off`、启用 HTTP/1.1 长连接复用（`proxy_set_header Connection ""`），并原样保留后端返回的 `Cache-Control` 与 `ETag` 强缓存头部（不得覆盖降级为无缓存）。
3. 文档 MUST 提供配置重载与 `curl -I` 核验步骤（检查 `Cache-Control`、无 `Content-Encoding: gzip` 及首字节耗时）。

#### Scenario: 外网经宝塔云 WAF 反代拉取贴纸 WebP 与画布缩略图绕过 Lua 扫描
- **WHEN** 运维按规范完成 Nginx 配置重载后，外网客户端通过 HTTPS 拉取贴纸 `.webp` 或画布缩略图
- **THEN** 响应直接穿透不经 Lua 正则扫描，不触发额外 TLS 重协商，不执行二次 gzip 压缩，且完整透传后端分级 `Cache-Control` 与 `ETag` 头部
