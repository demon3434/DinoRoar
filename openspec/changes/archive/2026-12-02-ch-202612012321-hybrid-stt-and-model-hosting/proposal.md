# Proposal

## Why

当前 DinoRoar 的语音转文字（STT）能力强依赖于在服务端额外部署高内存占用的 `dinoroar-stt`（SenseVoice FP32 ONNX）容器。当用户希望将服务端部署在玩客云（Amlogic S805，32位 ARMv7，1GB 内存）等低功耗轻量主机上时，服务端无法承载重型语音推理模型；同时即便在强性能主机场景下，出门断网离线写日记或追求极速响应时，手机端 ARM64 芯片执行本地离线推理也比上传音频转码更快、更契合本项目“离线优先”的核心定位。因此亟需构建一套“服务端 STT 按需可选部署 + 服务端国内镜像预拉取与模型托管分发 + 手机端离线/云端/系统三轨自适应切换”的混合语音识别架构。

## What Changes

- **部署编排支持强弱主机双形态**：通过 Docker Compose `profiles` 与环境变量 `STT_ENABLED` 解耦 `dinoroar-stt` 容器——强性能服务器继续运行满血 FP32 SenseVoice 容器；弱性能主机（如玩客云）仅运行 `dinoroar-app` 主服务，零推理内存负担。
- **服务端端侧模型多源预拉取与局域网分发**：`dinoroar-app` 启动时通过后台守护线程检查端侧中文语音模型归档（`sensevoice_small_int8` 中文多语高精度带标点模型、`paraformer_zh_small_int8` 达摩院纯中文轻量模型），按“ModelScope 魔搭主源 → HF-Mirror 国内镜像 → GitHub 加速代理 → GitHub 官方源”四级链路自动下载并原子打包为 `.zip`，提供 `GET /api/stt/status`、`GET /api/stt/models/{model_id}/download` 与 `POST /api/stt/models/sync` 接口。
- **Android 端集成离线 `sherpa-onnx` 与国产 ROM 防坑系统语音沙箱**：
  - 引入 `sherpa-onnx` 原生 JNI 引擎与 16kHz 单声道 PCM 采集器，支持手机本地秒级中文语音转写、标点恢复及静音/幻觉词过滤。
  - 引入带 6 层防御沙箱的 Android 系统原生 `SpeechRecognizer` 免下载兜底引擎（双层服务宿主预检、严禁外部 Activity 弹窗防误触恐龙锁屏、主线程强约束、3.5 秒看门狗防 HUD 死锁、句柄即用即毁防抢麦、拒绝阉割 ROM 静默盲兜底）。
- **语音识别管理统一收口至 Android 设置菜单**：在设置菜单新增二级页「🎙️ 语音识别设置」，支持全局启停语音输入功能（关闭时隐藏写日记页麦克风按钮并释放模型内存）、根据服务端是否部署 STT 动态展示/隐藏服务端识别服务、从服务端局域网流式下载与校验本地模型、切换激活模型与清理本地缓存。

## Capabilities

### New Capabilities
- `hybrid-stt-model-hosting`: 服务端端侧中文语音模型多源镜像预拉取与流式分发、服务端 STT 在线能力探测、Android 设置页语音引擎启停/下载/切换管理、本地 `sherpa-onnx` 离线推理以及国产手机系统语音安全沙箱能力。

### Modified Capabilities
- `stt-voice-input`: 调整日记编辑页语音输入与服务端 STT 代理行为——日记页麦克风受语音总开关控制并由统一多引擎调度器（服务端/手机本地模型/系统语音）路由执行；服务端 `POST /api/stt/transcribe` 支持在未部署 STT 容器时明确返回不可用状态而非盲目连接超时。

## Impact

- **后端代码 (`backend/`)**：修改 `app/config.py`、`app/main.py`、`app/routers/stt.py`，新增 `app/services/stt_model_catalog.py`、`app/services/stt_model_bootstrap.py`、`app/services/stt_service.py`。
- **部署配置**：更新 `docker-compose.yml`、`docker-compose.186.yml`、`.env.example`。
- **Android 客户端 (`android/`)**：集成 `sherpa-onnx` Android AAR，新增 `stt/` 模块（`SttModelManager.kt`、`LocalSherpaEngine.kt`、`SystemSttEngine.kt`、`SttCoordinator.kt`）、`media/PcmAudioRecorder.kt`、`ui/settings/SettingsVoiceSttSection.kt`，更新 `SettingsScreen.kt`、`SecurePrefs.kt`、`DinoApiService.kt`、`LogCreateSttComponents.kt` 及写日记页调用链。
- **协同文档 (`docs/android/`)**：新增中文对接与架构说明文档 `docs/android/语音识别双模架构与端侧模型托管对接文档.md`。

