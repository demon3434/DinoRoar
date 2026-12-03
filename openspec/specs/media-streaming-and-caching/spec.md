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
