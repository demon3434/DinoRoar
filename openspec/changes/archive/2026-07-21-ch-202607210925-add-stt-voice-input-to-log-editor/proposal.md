## Why

当前 Android 客户端的日记编辑页面（`LogCreateScreen`）仅支持键盘手动输入“日记标题”、“事情经过”和“我的感想”。尽管后端已集成基于 SenseVoice-Small ONNX 的 STT（语音转文本）转译服务，但客户端尚未对接。在移动端场景下，通过长按语音快速转写文本能显著降低用户的日记倾诉与写作门槛，大幅提升心声记录体验。

## What Changes

- **Android 客户端 UI 交互改造**：在 `LogCreateSections.kt` 中日记编辑页面的 3 个文本框标题（日记标题、事情经过、我的感想）同一行最右侧增加 `🎙️`（Studio Microphone）专属语音转写胶囊按钮。
- **Android 端长按录音与 HUD 弹窗**：实现长按（Hold to record）录音控制与上滑取消手势；录音时弹出居中半透明高斯模糊音浪浮层（Center Wave HUD），实时展现分贝律动与状态反馈。
- **FastAPI 主后端 STT 代理路由**：在主后端（`backend/app/routers/stt.py`）新增 `POST /api/stt/transcribe` 接口，透传代理客户端音频文件至 Docker 内部 STT 引擎容器（`http://stt:18000/api/transcribe`）。
- **Android 网络层与业务集成**：在 `DinoApiService.kt` 中定义 `transcribeAudio` 接口，并在录音完成后自动将转译结果追加入对应的文本框中。
- **文档同步**：按架构规范在 `../DinoRoar-Android/docs/` 同步更新 Android 端接口与开发协同文档。

## Capabilities

### New Capabilities
- `stt-voice-input`: 支持在日记编辑页面通过长按 `🎙️` 胶囊按钮录制音频并调用服务端 STT 服务将语音转换为文本填入标题、正文及感想框。

### Modified Capabilities
- （无已有需求规格变更）

## Impact

- **服务端影响**：`backend/app/routers/stt.py` 新增路由并注册至 `main.py`；依赖与 `stt` 容器的网络连通性。
- **Android 端影响**：`LogCreateScreen.kt`、`LogCreateContent.kt`、`LogCreateSections.kt` 及 `DinoApiService.kt` 修改；需要动态申请 `RECORD_AUDIO` 麦克风权限。
- **API 接口**：新增 `POST /api/stt/transcribe` multipart/form-data 接口。
