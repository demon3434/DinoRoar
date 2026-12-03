# Design

## Context

详见 `proposal.md` 中的背景说明。当前 DinoRoar 部署架构由 `dinoroar-app`（FastAPI + SQLite + Vue3 静态资源）与 `dinoroar-stt`（SenseVoice-Small FP32 ONNX 推理容器）双容器组成，Android 客户端写日记页面（`LogCreateSections.kt` / `LogCreateSttComponents.kt`）固定使用 `MediaRecorder` 录制 `.m4a` 上传至 `/api/stt/transcribe`。

本设计需要在遵循项目代码规范（Python/前端单文件 ≤ 500 行、职责分层、安全锁屏防误触、运行时状态内存隔离）的前提下，参考同体系项目 `TraceItem` 的模型托管思路，为原生 Android（Kotlin + Jetpack Compose + Hilt）与 FastAPI 后端建立一套兼顾“强服务器满血推理”与“玩客云 1GB 内存零负担托管 + 手机端极速离线中文识别”的混合架构。

## Goals / Non-Goals

**Goals:**
- 同一套代码与 Docker 编排支持通过环境变量切换“带 `stt` 容器（强机）”与“纯 `app` 容器（玩客云等轻量主机）”两种部署形态。
- 服务端在两种形态下均作为局域网模型分发站：首次启动后台自动从国内高速镜像站（含多级兜底源）拉取中文离线模型并打包校验，峰值内存开销 < 10MB。
- 服务端启用 `stt` 容器时保留满血 FP32 `SenseVoiceSmall` 全精度模型，不牺牲任何中文识别率。
- Android 端收口所有语音配置至「设置 → 语音识别设置」二级菜单，写日记页保持极简纯粹；支持局域网流式下载模型、本地 `sherpa-onnx` 中文极速推理及零故障隔离的国产 ROM 系统语音兜底。

**Non-Goals:**
- 不在 Web 管理端（PC 浏览器）引入端侧 ONNX 模型下载与推理，本次客户端改造聚焦 Android 手账端。
- 不修改现有手账日记数据结构与云端同步协议（STT 仅产出纯文本插入编辑器）。
- 不将数百 MB 的语音模型文件直接打包进 Android APK 安装包内，保持安装包轻量。

## Decisions

### 1. 部署解耦：Docker Compose `profiles` + `STT_ENABLED` 双控机制
- **决策**：在 `docker-compose.yml` 中为 `stt` 服务声明 `profiles: ["stt"]`，并在 `backend/app/config.py` 中新增 `stt_enabled: bool = True`、`stt_models_dir`、`stt_auto_download_models: bool = True`。
  - 强性能主机（如 194）：`.env` 配置 `COMPOSE_PROFILES=stt` 与 `STT_ENABLED=true`，启动命令 `docker compose --env-file .env -f docker-compose.yaml up -d` 保持不变，双容器齐开。
  - 轻量主机（如玩客云及无需跑 STT 容器的测试机）：`.env` 配置 `COMPOSE_PROFILES=` 与 `STT_ENABLED=false`，仅启动 `dinoroar-app`，`/api/stt/status` 零延迟返回 `server_stt.enabled = false`。
- **备选方案与取舍**：若维护两份完全独立的 `docker-compose.yml` 容易在后续端口、挂载目录演进时出现配置漂移；`profiles` 原生机制可复用单一编排事实源。

### 2. 模型矩阵与归档格式：全中文高精度选型 + 标准 `.zip` 流式归档
- **决策**：
  - **服务端推理容器**（启用时）：继续使用现有的 `sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17` 全精度 FP32 `model.onnx`（~894MB），保证服务器端最高中文精度。
  - **服务端托管供手机端下载的离线模型清单**：
    1. `sensevoice_small_int8`（主力推荐，约 228MB）：阿里通义 SenseVoiceSmall 2.34 亿参数 INT8 权重量化版，普通话/粤语/中英混杂字错率与 FP32 误差 < 0.5%，原生自带中文标点与逆文本归一化（ITN）。
    2. `paraformer_zh_small_int8`（轻量纯中文备选，约 75MB）：阿里达摩院纯中文非自回归轻量版（`model.int8.onnx` + `tokens.txt`），专为低存储/小内存安卓机型提供中文识别保障。
  - **归档格式采用标准 `.zip`（扁平化根目录存放模型文件与 `tokens.txt`）**：相比 `TraceItem` 使用的 `.tar.gz`，Android 原生标准库 `java.util.zip.ZipInputStream` 可在不引入第三方解压库的前提下，以 8KB 缓冲区流式解压至磁盘，客户端解压内存峰值从数百 MB 降至 < 2MB。
  - **四级镜像回退源**：`ModelScope 魔搭直链` → `HF-Mirror 国内镜像` → `ghfast.top / ghproxy.net GitHub 加速` → `GitHub Releases 官方直链`。所有临时文件均写入挂载盘 `${DATA_DIR}/stt_models/.staging/`，不占用玩客云 `/tmp`（内存盘）与 8GB eMMC 容器层，打包校验完成后通过 `Path.replace()` 原子生效。

### 3. Android 本地推理与双轨录音：引入官方 `sherpa-onnx` AAR + `PcmAudioRecorder`
- **决策**：
  - 从官方 `k2-fsa/sherpa-onnx` Release 引入预编译 Android JNI 库与 Kotlin API（限定 `arm64-v8a` 与 `armeabi-v7a` ABI），封装 `LocalSherpaEngine.kt`（管理 `OfflineRecognizer` 生命周期，单协程互斥锁保护加载、推理与 `release()`）。
  - 保留原有 `AudioRecorder.kt`（`MediaRecorder` 录制 `.m4a`）专供“服务端云端 STT”模式使用，零回归风险；新增 `PcmAudioRecorder.kt`（基于 `android.media.AudioRecord` 采集 `16kHz / MONO / PCM_16BIT` 样本并实时计算音量分贝/RMS 驱动 `CenterWaveHud` 动态音浪），专供手机本地 `sherpa-onnx` 零转码毫秒级直推。
  - 本地 SenseVoice 输出结果同步执行 `<|...|>` 标签剥离、RMS 静音门限拦截与背景英文幻觉词（`yes`/`yeah` 等）过滤，确保端云体验完全一致。

### 4. 国产手机系统自带语音防故障沙箱（`SystemSttEngine.kt`）
- **决策**：针对华为/小米/OPPO/vivo 等国产 ROM 阉割 GMS 语音框架或定制服务不规范的问题，实施 6 层安全隔离：
  1. **双层预检**：同时校验 `SpeechRecognizer.isRecognitionAvailable(context)` 与 `context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).isNotEmpty()`；未通过预检时在设置页直接置灰禁用，绝不允许选中或静默兜底。
  2. **无 UI 服务绑定**：仅调用 `SpeechRecognizer.createSpeechRecognizer(context)`，严禁 `startActivityForResult(ACTION_RECOGNIZE_SPEECH)`，彻底杜绝因跳转外部 Activity 触发 `MainActivity.onStop()` 误唤起恐龙九宫格安全锁屏。
  3. **主线程封闭**：所有 `SpeechRecognizer` 方法调用强制调度在 `Dispatchers.Main.immediate`。
  4. **3.5 秒看门狗协程**：松手调用 `stopListening()` 后启动 3.5 秒超时保护；若 ROM 未回调 `onResults`，自动提取已收到的 `onPartialResults` 文本，强制 `cancel()` + `destroy()` 并关闭 HUD，根绝全屏蒙层死锁。
  5. **即用即毁**：每次会话结束或取消立即 `destroy()`，释放麦克风硬件句柄，避免阻塞后续 `AudioRecord` / `MediaRecorder`。
  6. **显式兜底策略**：仅在服务端未开启 STT 且本地无已下载模型、同时系统语音预检通过时，才允许回退至系统语音；否则引导用户去设置页下载离线模型。

### 5. 状态仲裁与设置页交互收口（`SttModelManager.kt` + `SettingsVoiceSttSection.kt`）
- **决策**：
  - 将所有引擎启停、服务端模型下载、切换与缓存清理集中至 `SettingsScreen` 新增的二级菜单 `SettingMenuState.VOICE_STT`（代码独立拆分至 `SettingsVoiceSttSection.kt`，保持文件紧凑）。
  - `SecurePrefs` 新增用户隔离配置项：`isSttEnabled: Boolean`（默认 `true`）与 `selectedSttEngine: String`（可选值：`server`、`sensevoice_small_int8`、`paraformer_zh_small_int8`、`system`）。
  - **动态自适应仲裁（`resolveEffectiveEngine()`）**：
    - 当 `serverSttEnabled == true` 且用户选 `server`：若服务端在线则走服务端；若当前手机处于断网离线且本地已有下载模型，临时智能降级走本地模型保障离线可写。
    - 当 `serverSttEnabled == false`（如连接玩客云）：设置页隐藏服务端 STT 卡片；若历史配置仍为 `server`，自动回退至本地已下载模型（优先 `sensevoice_small_int8`），若未下载任何本地模型则回退至预检可用的 `system`，若系统语音亦不可用则返回 `NONE` 并在长按麦克风时 Toast 引导前往设置页下载。

## Risks / Trade-offs

- **[Risk] 首次部署时国内镜像站偶发网络抖动或链接变更导致服务端后台拉取模型较慢** → **Mitigation**：配置魔搭 ModelScope、HF-Mirror、GitHub 加速代理与官方源 4 级自动回退；下载在独立守护线程执行绝不阻塞主服务启动；`/api/stt/status` 暴露实时下载状态与百分比，并支持设置页触发 `/api/stt/models/sync` 手动重试。
- **[Risk] 用户在本地模型正在推理时进入设置页切换或删除模型引发 JNI 野指针崩溃** → **Mitigation**：`LocalSherpaEngine` 内部使用 Kotlin `Mutex` 串行化“加载 / 解码 / 释放”操作，确保推理流完成后才释放底层 C++ 句柄并删除磁盘目录。
- **[Risk] APK 引入 `sherpa-onnx` 原生 `.so` 库后安装包体积增加** → **Mitigation**：仅保留 `arm64-v8a`（及兼容旧机的 `armeabi-v7a`），剔除 `x86`/`x86_64` 模拟器库，模型权重全部走局域网按需下载，APK 增量控制在 ~15MB 以内。

## Migration Plan

1. **服务端升级**：直接构建并更新 `backend` 镜像。对于 186 测试服（当前未部署 `stt` 容器），在 `docker-compose.186.yml` 中配置 `STT_ENABLED=false` 与 `STT_AUTO_DOWNLOAD_MODELS=true`，容器启动后自动在 `/workspace/data/stt_models` 下载生成两个 `.zip` 模型包，原有 SQLite 数据库与上传图片完全无损兼容。对于后续 194 生产服（若用户指示部署），配置 `COMPOSE_PROFILES=stt` 与 `STT_ENABLED=true` 即可保留云端 STT 并新增端侧模型分发能力。
2. **客户端升级**：老用户升级 APK 后默认 `isSttEnabled=true`，连接有 STT 的服务器时无缝延续原有云端识别体验；连接无 STT 的服务器（如 186 或玩客云）时可在设置菜单一键下载启用离线模型。
3. **回滚策略**：新增文件均存放在独立目录 `data/stt_models/` 与手机私有目录 `files/stt_models/`，未改动任何核心业务数据库表结构，随时可无损回滚旧镜像。

