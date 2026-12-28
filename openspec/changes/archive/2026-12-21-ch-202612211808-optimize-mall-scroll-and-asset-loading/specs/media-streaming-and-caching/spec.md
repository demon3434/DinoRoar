## ADDED Requirements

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

