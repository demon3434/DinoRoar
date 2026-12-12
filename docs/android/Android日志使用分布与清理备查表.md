# 📋 Android 日志使用分布与清理备查表

> **文档用途**：列出当前 DinoRoar Android 项目中所有涉及日志输出的代码文件，包括日志级别、调用位置及处理状态，供未来代码审计与维护参考。
>
> **最后更新**：2026-07-22

---

## 📌 说明：三种日志来源

| 来源类型 | 说明 | 是否受全局开关控制 |
|----------|------|:-----------------:|
| `DiagnosticLogger.log(tag, level, msg)` | 内存诊断收集器，同时写 Logcat | ✅ 是（`ENABLE_DEBUG_LOGS`）|
| `android.util.Log.d/i/w/e(...)` | 直接写 Android Logcat，不经过收集器 | ❌ 否 |
| 模块内私有 `object Log` 代理 | 由模块局部开关决定走 Logcat 还是诊断收集器 | ✅ 部分是 |

---

## 一、核心日志框架文件

### `media/DiagnosticLogger.kt`
- **类型**：全局日志收集器单例（内存 + Logcat 双写）
- **全局开关**：`ENABLE_DEBUG_LOGS = false`（正式生产环境已关闭测试日志输出）
- **状态**：保留。该文件本身是日志基础设施。

---

## 二、媒体处理模块

### `media/MediaCompressor.kt`
- **模块局部开关**：`private object Log` 内的 `ENABLE_DIAGNOSTIC = false`
- **日志级别分布**：
  - `Log.d`：转码帧级调试信息（已通过开关静默）
  - `Log.i`：转码启动、完成信息（已通过开关静默）
  - `Log.w`：HEVC 回退、解码/编码器释放失败
  - `Log.e`：视频轨道缺失、转码失败等严重错误
- **状态**：`d/i` 调试日志已通过局部开关屏蔽，仅 `w/e` 错误日志输出。

### `media/AudioRecorder.kt`
- **日志类型**：直接 `Log.w/e`
- **日志级别分布**：
  - `Log.w`：重复录音警告、自定义采样率不支持警告
  - `Log.e`：MediaRecorder start/stop 异常
- **状态**：`Log.d` 调试级别已于发版清理中完全删除。

---

## 三、网络层模块

### `network/NsdHelper.kt`
- **日志类型**：直接 `Log.w/e`
- **日志级别分布**：
  - `Log.w`：子网广播发送失败
  - `Log.e`：MulticastLock 锁获取/释放失败、UDP 循环异常
- **状态**：全部 7 处 UDP 流程追踪 `Log.d` 已彻底删除。

### `network/ConnectionManager.kt`
- **日志类型**：直接 `Log.e`
- **日志级别分布**：
  - `Log.e`：连接探测失败、异常、Wi-Fi 状态检查失败
- **状态**：全部 3 处网络探测 `Log.d` 已彻底删除。

### `network/MediaCacheManager.kt`
- **日志类型**：`DiagnosticLogger.log()` + 直接 `Log.w`
- **日志级别分布**：
  - `DiagnosticLogger.log("I")`：数据源 Init/Start/End 追踪（受全局开关控制已静默）
  - `android.util.Log.w`：SimpleCache 损坏重试警告

### `network/AuthInterceptor.kt`
- **日志类型**：直接 `Log.i/w/e`
- **日志级别分布**：
  - `Log.w`：内网请求回退、服务端锁重置标志检测
  - `Log.i`：锁重置确认成功
  - `Log.e`：锁重置异常、请求重定向失败
- **状态**：保留（属于网络安全与解锁重置关键逻辑）。

---

## 四、数据同步模块

### `data/sync/SyncManager.kt`
- **日志类型**：直接 `Log.i/w/e`
- **日志级别分布**：
  - `Log.i`：网络恢复触发同步追踪、智能探活切换可用服务器地址
  - `Log.w`：自动同步异常告警、探活失败预警、部分多媒体附件未上传预警
  - `Log.e`：未认证错误、配置同步失败、后台调度失败、同步主流程异常
- **状态**：废除并发丢弃预警（升级为 Actor 批处理调度），保留异常诊断与网络探活追踪。

### `data/sync/DiaryLogSyncer.kt`
- **日志类型**：直接 `Log.i/w`
- **日志级别分布**：
  - `Log.i`：日志同步启动追踪、附件元数据回填对齐、状态对齐、层叠删除、Fetch-Before-Edit 单篇预拉取落库、云端权威静默收敛
  - `Log.w`：单篇预拉取网络异常降级预警、物理文件清理异常
- **状态**：废除冲突打标告警，升级为 Atomic LWW 静默收敛与 Fetch-Before-Edit 机制，保留必要的生命周期与降级预警。

### `data/sync/AttachmentFileSyncer.kt`
- **日志类型**：直接 `Log.i/w/e`
- **日志级别分布**：
  - `Log.i`：删除成功、秒传成功、上传成功、自愈校准
  - `Log.w`：MD5 秒传失败回退、本地物理文件丢失预警
  - `Log.e`：物理文件/云端删除或上传失败
- **状态**：全部 5 处队列调试 `Log.d` 已彻底删除。

### `data/sync/StickerAssetSyncer.kt`
- **日志类型**：直接 `Log.e`
- **日志级别分布**：
  - `Log.e`：贴纸配置/库存同步失败异常
- **状态**：全部 7 处贴纸同步过程 `Log.i` 已彻底删除，已移除重复配置拉取。

### `data/sync/RelationshipSyncer.kt`
- **日志类型**：直接 `Log.i/e`
- **日志级别分布**：
  - `Log.i`：分类与人物同步启动追踪
  - `Log.e`：分类与人物同步失败优雅降级异常记录
- **状态**：保留 `i/e` 级别用于关键同步阶段与异常诊断。

### `data/sync/SyncWorker.kt`
- **日志类型**：直接 `Log.w/e`
- **日志级别分布**：
  - `Log.w`：后台同步重试
  - `Log.e`：后台同步异常
- **状态**：`Log.i` 后台启动调试日志已彻底删除。

---

## 五、界面层模块

### `ui/diary/LogCreateSttComponents.kt`
- **日志类型**：内部 `object Log` 代理到 `DiagnosticLogger`
- **日志级别分布**：
  - `Log.i`：语音识别流程阶段追踪（受全局开关控制已静默）
  - `Log.w`：权限拒绝、识别结果为噪声
  - `Log.e`：录音启动失败、STT API 失败

### `ui/diary/LogCreateViewModel.kt`
- **日志类型**：直接 `Log.w/e`
- **日志级别分布**：
  - `Log.w`：Fetch-Before-Edit 在线单篇预拉取失败降级警告
  - `Log.e`：随笔人物创建失败、贴纸配置拉取异常

### `ui/diary/LogCreateScreen.kt`
- **日志类型**：直接 `android.util.Log.e`

### `ui/diary/LogCreateHelpers.kt`
- **日志类型**：直接 `Log.e`

### `ui/diary/LogCreateMediaPreviewList.kt`
- **日志类型**：直接 `Log.e`

### `ui/diary/LogDetailScreen.kt`
- **日志类型**：`DiagnosticLogger.log()` + 直接 `android.util.Log.e`

### `ui/diary/VideoPlayerDialog.kt`
- **日志类型**：`DiagnosticLogger.log()`

---

## 六、工具类模块

### `utils/FileUtils.kt`
- **日志类型**：直接 `Log.e`
- **状态**：`Log.d` 已于此前删除，仅保留压缩/MD5 计算严重错误日志 `Log.e`。

---

## 七、入口 Activity

### `MainActivity.kt`
- **日志类型**：直接 `android.util.Log.e`
- **状态**：`Log.d` 网络探测与 `Log.i` 内网切换日志已彻底删除，仅保留网络回调注册/注销错误 `Log.e`。

---

## 八、发版日志清理状态核对记录

> 提示：项目中所有非必要的调试与过程追踪级别日志（`Log.d` / `Log.i`）均已在发版清理中彻底从 Kotlin 源码中移除，目前保留的均属于网络/IO/媒体硬件层必要的 `Log.e` 或 `Log.w` 错误/警告日志。

- [x] `DiagnosticLogger.kt`：`ENABLE_DEBUG_LOGS = false`
- [x] `MediaCompressor.kt`：内部 `ENABLE_DIAGNOSTIC = false`
- [x] `MainActivity.kt`：`Log.d/i` 调试日志已清除
- [x] `NsdHelper.kt`：7 处 `Log.d` 发现流程日志已清除
- [x] `ConnectionManager.kt`：3 处 `Log.d` 网络探测日志已清除
- [x] `SyncManager.kt`：3 处 `Log.i` 启动过程日志已清除
- [x] `DiaryLogSyncer.kt`：3 处 `Log.d` 调试日志已清除
- [x] `AttachmentFileSyncer.kt`：5 处 `Log.d` 队列日志已清除
- [x] `StickerAssetSyncer.kt`：7 处 `Log.i` 过程日志已清除
- [x] `SyncWorker.kt`：1 处 `Log.i` 后台启动日志已清除
- [x] `AudioRecorder.kt`：3 处 `Log.d` 录音状态日志已清除