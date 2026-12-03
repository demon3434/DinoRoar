# 提案：优化媒体播放体验：修复反代 TLS 重协商延迟 + 引入边下边播缓存机制与 UI 防双击优化

本提案规划修复宝塔 WAF（OpenResty）的 TLS 重协商配置缺陷，同时在 `DinoRoar-Android` 端引入现代化流媒体播放架构（边下边播与永久缓存），并对 UI 的大文件拉取操作引入防抖和防并发连击机制，彻底解决外网多媒体附件点击后需等待 10 多秒才开始加载的问题。

---

## 1. 背景与痛点

### 1.1 【已确认根因】服务端 TLS 重协商（SSL Renegotiation）导致首字节严重延迟

经 `curl -v` 实测，每次客户端请求 `https://dinoroar.example.com:56034/` 时，服务端均会触发**两次 TLS 重协商（renegotiation）**：

```
* schannel: remote party requests renegotiation
* schannel: renegotiating SSL/TLS connection
* schannel: SSL/TLS connection renegotiated
* schannel: remote party requests renegotiation   ← 第二次！
* schannel: renegotiating SSL/TLS connection
* schannel: SSL/TLS connection renegotiated
```

每次 TLS 重协商需要客户端与服务端再次完整交换密钥（1~2 个 RTT），在外网环境中 RTT 为 30~100ms 时，**两次重协商就会引入 60ms~400ms 的额外延迟**。但宝塔 WAF 的 Lua 过滤器与 SSL 会话处理叠加后，实测导致视频附件点击后首字节等待 **10 多秒**。

这是本次"视频附件点击需等很久才开始缓冲"的**真正根因**——不是带宽问题，是 TLS 握手延迟。

**根因分析**：宝塔 WAF（OpenResty/云锁）在每次连接上附加了 WAF 双重 SSL 检查逻辑，可能源于：
- `access_by_lua_block` 中的 WAF 逻辑触发了 SSL 会话的二次确认
- 宝塔云 WAF Docker 容器版的 SSL 通道存在固有的双重握手行为
- 当前 `location /api/attachments/download/` 块中的 `access_by_lua_block { ngx.exit(ngx.OK) }` 可能在特定版本中触发 WAF 对连接重新检查

### 1.2 客户端缺乏流媒体边下边播机制

Android 客户端目前采用"整包下载后播放"的机制，每次播放未缓存视频，都必须等待完整的网络文件下载完成（外网需 1.5 ~ 2.5 秒），无法做到即点即播。

### 1.3 缺乏 UI 防抖引发的带宽拥堵

在加载大附件（视频/录音/原图）期间，UI 缺乏直观的 Loading 态，且按钮没有锁定，导致用户在焦虑情绪下**反复狂击**，在 1 秒内生成多个重复的网络下载请求，使得外网上传通道更加拥挤。

### 1.4 播完未自动缓存

目前的网络加载是普通文件下载，每次用户重新进入日记都需要消耗流量重新下载，用户体验不佳。

---

## 2. 改造目标与范围

### Goals（目标）：
* **【服务端-最高优先级】修复 TLS 重协商**：在宝塔 WAF 的 Nginx 配置中，针对媒体接口 `location` 块修正引起重协商的 Lua 逻辑，使流媒体请求的首字节延迟降低至 200ms 以内（局域网 <50ms）。
* **【客户端】流媒体首帧秒开**：将 Android 端的媒体获取机制由"同步下载"改造成"ExoPlayer 边下边播（Range 请求）"，在 100ms 内开始播放，无需等待全量下载。
* **【客户端】边下边播与自动缓存**：利用 ExoPlayer 的分片持久化缓存技术（`SimpleCache`），实现边下边播的同时在后台同步存入本地，播完自动变成 100% 本地缓存，二次点开实现离线免下载秒开。
* **【客户端】UI 点击拦截与 Loading 态反馈**：在图片、视频、录音的拉取过程中，添加明显的 Loading（旋转进度圈），期间**置灰并禁用该附件区域的点击**，阻断用户连击行为。

### Non-Goals（非目标）：
* 不修改服务端的动态分发 `/api/attachments/download/{uuid}` API 接口逻辑。
* 不涉及 Android 端非媒体组件的重构。

---

## 3. 技术路线简述

### 3.1 服务端（宝塔 WAF / OpenResty Nginx）

在宝塔 WAF 的虚拟主机配置文件 `/www/cloud_waf/nginx/conf.d/vhost/dinoroar_example_com_0.conf` 中，对媒体接口的 `location` 块进行以下修正：

- **删除** `access_by_lua_block { ngx.exit(ngx.OK) }` — 该指令会提前终止访问阶段处理，在部分宝塔 WAF 版本中反而触发了额外的 SSL 重协商检查。
- **保留** `header_filter_by_lua_block { }` 和 `body_filter_by_lua_block { }` — 用于绕过 WAF 响应体扫描，不影响 SSL 会话。
- **验证** 主 `server` 块中无 `ssl_verify_client` 指令。
- 修改后执行 `docker exec cloudwaf_nginx nginx -s reload` 使配置生效。

### 3.2 客户端（Android / ExoPlayer / Media3）

* **ExoPlayer/Media3 缓存**：创建全局单例的 `SimpleCache` 缓存实例，配以 `CacheDataSource.Factory`，在请求视频 URL（附带 `?token=xxx`）时，未命中的分片由网络拉取并写入本地，命中的分片纯本地读取。
* **Compose 按钮置忙**：在 `LogDetailScreen` 附件的 `clickable` 中绑定 `isDownloading` 状态，当为真时锁定点击。
