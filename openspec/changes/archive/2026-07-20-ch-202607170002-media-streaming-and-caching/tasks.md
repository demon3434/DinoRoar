# 实施任务书：流媒体边下边播缓存与 UI 防双击优化

本任务书指导开发人员逐步在宝塔 WAF 服务端和 Android 客户端（DinoRoar-Android）实施流媒体优化改造。

---

## 0. 【最高优先级】服务端修复：解决 TLS 重协商延迟

**背景**：经 `curl -v` 实测确认，当前宝塔 WAF（OpenResty）对每次 HTTPS 请求均触发两次 TLS 重协商，这是视频附件点击后需等待 10 多秒才开始加载的真正根因。

### ## ADDED Requirements
- **WHEN**: 修复服务端 TLS 重协商问题
- **THEN**: curl -v 测试结果中不再出现 `schannel: remote party requests renegotiation` 字样，视频附件首字节延迟降至 200ms 以内。

- [x] **Task 0.1**: SSH 登录宝塔 WAF 服务器（192.168.6.16，SSH 凭据见本地 server_info.md），查看当前反代配置文件：
  ```bash
  cat /www/cloud_waf/nginx/conf.d/vhost/dinoroar_example_com_0.conf
  ```

- [x] **Task 0.2**: 在 `/api/attachments/download/` 的 `location` 块中，**删除** `access_by_lua_block { ngx.exit(ngx.OK) }` 这一行，只保留 `header_filter_by_lua_block { }` 和 `body_filter_by_lua_block { }` 用于绕过响应体扫描：
  ```nginx
  location /api/attachments/download/ {
      # 只保留这两个空块，用于绕过 WAF 响应体过滤，不要加 access_by_lua_block
      header_filter_by_lua_block { }
      body_filter_by_lua_block { }

      proxy_pass http://dinoroar_example_com_0;
      proxy_http_version 1.1;
      proxy_set_header Connection "";
      # ... 其他 proxy_set_header 保持不变 ...
      proxy_buffering off;
      proxy_request_buffering off;
  }
  ```

- [x] **Task 0.3**: 同时检查主 `server` 块，确认没有 `ssl_verify_client` 指令，没有 `ngx.req.ssl_client_cert()` 调用。

- [x] **Task 0.4**: 语法检测并热重载 Nginx 配置：
  ```bash
  docker exec cloudwaf_nginx nginx -t && docker exec cloudwaf_nginx nginx -s reload
  ```

- [x] **Task 0.5**: 验证修复效果——在修改后再次用 curl -v 测试，确认不再出现 `renegotiation` 字样：
  ```bash
  curl -vsk https://dinoroar.example.com:56034/ 2>&1 | grep -i renegot
  # 期望输出：空（无重协商）
  ```
  同时更新 `docs/nginx_waf_media_optimization.md`，删除该配置文档中 `access_by_lua_block { ngx.exit(ngx.OK) }` 相关说明，标注此行已确认触发 TLS 重协商。

---

## 1. 准备阶段

### ## ADDED Requirements
- **WHEN**: 运行流媒体项目前
- **THEN**: Android 端必须成功引入 androidx.media3 核心库，且 Gradle 同步成功。

- [x] **Task 1.1**: 在 Android 端 `app/build.gradle.kts` 中添加 Media3 播放器和缓存所需的核心依赖：
  ```kotlin
  implementation("androidx.media3:media3-exoplayer:1.3.1")
  implementation("androidx.media3:media3-ui:1.3.1")
  implementation("androidx.media3:media3-datasource:1.3.1")
  ```

- [x] **Task 1.2**: 确认 Nginx 反向代理配置已开启 `HTTP 206` 并屏蔽 WAF 响应过滤器（已于 192.168.6.16 部署生效，参考后端 `docs/nginx_waf_media_optimization.md` 文档）。

---

## 2. ExoPlayer 与 边下边播缓存模块开发

- [x] **Task 2.1**: 创建 `MediaCacheManager` 工具单例类（路径：`com.example.dinoroar.network.MediaCacheManager`），完成以下逻辑：
  - 初始化 `SimpleCache` (使用 LRU 算法，设置最大缓冲为 500MB，存放于 cache 目录)。
  - 构建支持 Token Header 的 `CacheDataSource.Factory` 工厂方法。

- [x] **Task 2.2**: 改造视频组件播放机制：
  - 目前调用的是外部 Activity 播放下载完的文件。我们需要改造为使用 `ExoPlayer` 搭配 `CacheDataSource` 直接读取线上带鉴权 token 的分流 URL：
    ```
    https://dinoroar.example.com:56034/api/attachments/download/{uuid}?token={access_token}
    ```
  - 支持边下边播。

- [x] **Task 2.3**: 改造录音（M4A 留言语音）播放组件：
  - 将原先 `LogDetailScreen` 里的 `MediaPlayer` 替换为使用 `ExoPlayer` (搭配 `CacheDataSource` 数据源) 播放，同样实现边听边下，听完自动缓存。

---

## 3. UI 按钮锁定与防双击优化开发

- [x] **Task 3.1**: 在 `LogDetailScreen.kt` 和 `LogCreateScreen.kt` 的音视频及大图附件列表区域，引入 `var isDownloadingMap = remember { mutableStateMapOf<String, Boolean>() }` 状态。

- [x] **Task 3.2**: 针对"图片"附件的拉取：
  - 点按时，若本地文件不存在，在下载协程执行期间将对应的 UUID 状态设为 `true`。
  - 在下载状态为真时，显示 `CircularProgressIndicator`，且对应 Box 的 `clickable` 置为 `enabled = false`。
  - 下载成功并在数据库插入 `localFilePath` 后，将状态复位为 `false`，界面重新绘制。

- [x] **Task 3.3**: 针对"视频"和"录音"附件的拉取：
  - 点按时执行完全一致的拦截状态机，界面上播放小三角变为转圈圈，杜绝并发下载请求。

---

## 4. 验证与测试计划

- [ ] **Task 4.1**: 联机测试（WAF 外网联调测试）：
  - 手机流量外网下，首次打开包含 4.6MB 视频的日记，点击播放。
  - 观察 UI 是否立刻变成 Loading 态且按钮无法再次连击。
  - 观察视频是否在 100ms 内触发首帧秒播（即边下边播）。
  - 查看服务器 WAF `access.log`，观察是否有多个带有 `206` 状态码的分片请求，且请求中不再包含高并发的重复 HTTP 连接。

- [ ] **Task 4.2**: 缓存离线测试：
  - 视频和录音完整播放完毕后，关闭手机的流量和 Wi-Fi（离线状态）。
  - 再次在 App 内点开日记播放该视频与录音，验证是否可以完全不依赖网络直接本地秒开播放。
