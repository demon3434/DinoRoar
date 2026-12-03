## Context

本项目是“恐龙风暴”客户端原生 Android 应用设计方案。服务端已基于 FastAPI 提供 REST API，并配置了 Zeroconf 以便进行 mDNS（组播服务发现）广播。开发 Android 原生 App，旨在利用手机的原生麦克风录音、本地轻量存储（Room），以及后台局域网自动发现，提供流畅的孩子秘密日记记录与多媒体展示功能。

## Goals / Non-Goals

**Goals:**
- **局域网自动配对**：利用 Android NSD (Network Service Discovery) 自动寻找并解析 `_dinoroar._tcp.local` 组播服务，无需用户输入服务器 IP。
- **离线安全暂存**：支持手机无网络时就地加密暂存录音与日记至 Room 本地库。
- **九宫格解锁锁屏**：具备手势解锁防护层，默认解锁动作为特定恐龙序列，并支持与服务端标志同步重置。
- **离线与在线双端同步**：连网后自动将本地日志元数据及音频附件增量同步到服务器端。
- **良好播放性与交互反馈**：实现按键触觉按下动效，支持时光轴播放多媒体音视频，显示 Chart 情绪起伏与情绪天气动效。

**Non-Goals:**
- **公网连接及跨广域网穿透**：本阶段客户端仅专注于局域网（家庭 WiFi）直连自托管服务端，不考虑公网动态 DNS 穿透或内网穿透逻辑。
- **家长 Web 控制面板移植**：管理控制台（添加删除账户、重置密码等）仅留在 Web 管理端，Android 应用本身只作为孩子专属的“秘密日记本”应用，不提供家长管理后台界面。

## Decisions

### 1. 软件架构：MVVM (Model-View-ViewModel) 与 Jetpack Compose
- **决策**：使用 MVVM 架构配合 Kotlin Coroutines，结合 Jetpack Compose 进行声明式 UI 渲染。
- **理由**：
  - Jetpack Compose 是目前 Android 官方主推的高保真界面框架，易于开发微动效、情绪天气折线图等视觉元素。
  - MVVM 提供清晰的界面与数据解耦，在处理网络同步和离线 Room 数据库混合存取时非常安全稳定。
- **备选方案**：传统 XML 布局 + Activity 架构。因为交互及图形 Chart 动效较多，传统 XML 编写微动效和动态气象非常繁琐，故放弃。

### 2. 局域网连接：Android NSD vs 第三方 JmDNS 库
- **决策**：使用 Android 官方提供的 **Network Service Discovery (NSD) 服务发现框架**。
- **理由**：
  - NSD 属于 Android 原生系统 API，对手机系统底层组播特性的兼容性更好，免去了额外第三方库带来的不稳定。
  - NSD 极易与 Android Activity 的生命周期绑定。
- **备选方案**：JmDNS 第三方库。JmDNS 属于纯 Java 编写，容易在某些定制版安卓系统的 Multicast 锁上失效，且包体积较大，故放弃。

### 3. 数据存储：Room 数据库 + EncryptedSharedPreferences
- **决策**：使用 Room 保存本地离线日志与附件表结构，并使用 `EncryptedSharedPreferences` 存储用户登录 Token 与九宫格解锁手势密码。
- **理由**：
  - 用户的凭证与手势解锁必须高安全性物理加密。
  - Room 框架支持增量事务，易于处理同步合并逻辑。

### 4. 音频处理：MediaRecorder 录制 AAC / M4A 格式
- **决策**：使用 `MediaRecorder` 音频录制器，录制格式选定为 **AAC High Quality (M4A)**。
- **理由**：
  - AAC 对人声保留极好，且在 Android 真机上的录制驱动最成熟，生成的 `.m4a` 附件体积极小。
  - 后端 STT 容器已集成 FFmpeg 转码，可以将上传的 AAC 自动转成 16kHz WAV 供 ONNX 识别。

## Risks / Trade-offs

- **[Risk: 局域网内无法接收组播信号]** → 部分家用路由器默认关闭了 AP 隔离或组播广播功能，导致手机端无法通过 NSD 发现服务器。
  - **Mitigation**：如果自动扫描失败或超时（如 10 秒无响应），应用展示一个美观的“手动连接”选项，允许用户在极端路由器环境下手动输入 IP 和端口。
- **[Risk: 解锁重置未联网立即被破解]** → 如果服务端发起了解锁重置，但手机断网无法同步，用户可以使用历史手势锁，面临安全死锁风险。
  - **Mitigation**：每次锁屏解锁验证通过进入应用时，在后台向后端发送快速的同步握手包。只要同步成功便立刻刷新重置标记。
